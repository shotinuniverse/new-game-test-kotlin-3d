package game.launcher

import com.sun.net.httpserver.HttpServer
import game.shared.GameApi
import game.shared.UpdateManifest
import java.io.ByteArrayOutputStream
import java.net.InetSocketAddress
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.io.TempDir

/**
 * Установка и обновление против заглушки сервера: версии ложатся рядом, current.txt
 * переключается, а неудачная попытка не трогает ни работающую версию, ни свои следы.
 */
class InstallTest {
    @TempDir
    lateinit var tmp: Path

    private val stub = StubUpdates()
    private val install get() = Install(tmp)
    private val updater get() = Updater(install, stub.api)

    @AfterTest
    fun stopServer() = stub.server.stop(0)

    @Test
    fun `update button retries on login screen and skips an already installed release`() {
        assumeTrue(!java.awt.GraphicsEnvironment.isHeadless())
        lateinit var window: LauncherWindow
        lateinit var button: javax.swing.JButton
        fun find(component: java.awt.Component): javax.swing.JButton? {
            if (component is javax.swing.JButton && component.name == "updateGame") return component
            return (component as? java.awt.Container)?.components?.firstNotNullOfOrNull(::find)
        }
        fun awaitIdle() {
            repeat(500) {
                var ready = false
                javax.swing.SwingUtilities.invokeAndWait { ready = button.isEnabled }
                if (ready) return
                Thread.sleep(10)
            }
            error("Launcher did not finish the check")
        }
        javax.swing.SwingUtilities.invokeAndWait {
            val settings = Settings(URI.create("http://127.0.0.1:${stub.server.address.port}"))
            window = LauncherWindow(install, settings, SessionStore(tmp.resolve("session")), stub.api, tmp.resolve("log"))
            button = checkNotNull(find(window))
        }
        try {
            awaitIdle()
            publish("2.0")
            repeat(2) {
                javax.swing.SwingUtilities.invokeAndWait {
                    assertEquals("Обновить игру", button.text)
                    button.doClick(0)
                    assertFalse(button.isEnabled)
                }
                awaitIdle()
                assertEquals("2.0", install.currentVersion())
                assertEquals(1, stub.downloads.get())
            }
        } finally {
            javax.swing.SwingUtilities.invokeAndWait { window.dispose() }
        }
    }

    @Test
    fun `fresh install downloads the version and makes it current`() {
        val manifest = publish("1.0", jars = mapOf("game.jar" to "jar of 1.0", "shared.jar" to "shared"))
        val progress = mutableListOf<Int>()

        val outcome = updater.checkAndInstall { done, total -> progress += (done * 100 / total).toInt() }

        assertEquals(UpdateOutcome.Installed(manifest), outcome)
        assertEquals("1.0", install.currentVersion())
        assertEquals("jar of 1.0", Files.readString(install.lib("1.0").resolve("game.jar")))
        assertEquals("shared", Files.readString(install.lib("1.0").resolve("shared.jar")))
        assertEquals(manifest.sha256, install.buildHash("1.0"))
        assertEquals(100, progress.last())
        // Скрипты запуска кладутся распаковкой архива и при обновлении не меняются
        assertFalse(Files.exists(tmp.resolve("launcher.bat")))
        // После загрузки в каталоге версий осталась только сама версия
        assertEquals(listOf("1.0"), versionDirs())
    }

    @Test
    fun `same version is not downloaded again`() {
        publish("1.0")
        updater.checkAndInstall()
        val downloads = stub.downloads.get()

        val outcome = updater.checkAndInstall()

        assertEquals(UpdateOutcome.UpToDate(stub.manifest!!), outcome)
        assertEquals(downloads, stub.downloads.get())
    }

    @Test
    fun `new version lands beside the old one and becomes current`() {
        publish("1.0")
        updater.checkAndInstall()
        val progress = mutableListOf<Int>()

        val manifest = publish("2.0")
        val outcome = updater.checkAndInstall { done, total -> progress += (done * 100 / total).toInt() }

        assertEquals(UpdateOutcome.Installed(manifest), outcome)
        assertEquals("2.0", install.currentVersion())
        // Прежняя версия не тронута: её файлы могут быть ещё заняты запущенной игрой
        assertEquals("jar of 1.0", Files.readString(install.lib("1.0").resolve("game.jar")))
        assertEquals("jar of 2.0", Files.readString(install.lib("2.0").resolve("game.jar")))
        assertEquals(listOf("1.0", "2.0"), versionDirs())
        assertEquals(100, progress.last())
    }

    @Test
    fun `same version rebuilt with other content is updated too`() {
        publish("1.0")
        updater.checkAndInstall()
        val rebuilt = bundle("1.0", jars = mapOf("game.jar" to "jar of 1.0", "extra.jar" to "added"))

        stub.manifest = manifest("1.0", rebuilt)
        stub.archive = rebuilt
        val outcome = updater.checkAndInstall()

        assertTrue(outcome is UpdateOutcome.Installed)
        assertEquals("added", Files.readString(install.lib("1.0").resolve("extra.jar")))
    }

    @Test
    fun `failed rebuild preserves installed files and permits retry`() {
        val first = publish("1.0")
        updater.checkAndInstall()
        val rebuilt = publish("1.0", mapOf("game.jar" to "new"))
        stub.manifest = rebuilt.copy(sha256 = "0".repeat(64))
        assertTrue(updater.checkAndInstall() is UpdateOutcome.Failed)
        assertEquals("jar of 1.0", Files.readString(install.lib("1.0").resolve("game.jar")))
        assertEquals(first.sha256, install.buildHash("1.0"))
        assertEquals(listOf("1.0"), versionDirs())
        stub.manifest = rebuilt
        assertEquals(UpdateOutcome.Installed(rebuilt), updater.checkAndInstall())
        assertEquals("new", Files.readString(install.lib("1.0").resolve("game.jar")))
    }

    @Test
    fun `corrupted download keeps the current version and leaves no traces`() {
        publish("1.0")
        updater.checkAndInstall()
        val next = publish("2.0")
        stub.manifest = next.copy(sha256 = "0".repeat(64))

        val outcome = updater.checkAndInstall()

        assertEquals(UpdateOutcome.Failed("архив повредился при загрузке (не сошлась контрольная сумма)"), outcome)
        assertEquals("1.0", install.currentVersion())
        assertEquals(listOf("1.0"), versionDirs())
    }

    @Test
    fun `archive entry escaping the version folder is rejected`() {
        val evil = bundle("1.0", extra = mapOf("versions/1.0/lib/../../../escape.jar" to "x"))
        stub.manifest = manifest("1.0", evil)
        stub.archive = evil

        val outcome = updater.checkAndInstall()

        assertTrue(outcome is UpdateOutcome.Failed)
        assertNull(install.currentVersion())
        assertFalse(Files.exists(tmp.parent.resolve("escape.jar")))
    }

    @Test
    fun `archive without jars is not installed`() {
        val empty = bundle("1.0", jars = emptyMap())
        stub.manifest = manifest("1.0", empty)
        stub.archive = empty

        assertEquals(UpdateOutcome.Failed("в архиве нет lib/*.jar"), updater.checkAndInstall())
        assertNull(install.currentVersion())
    }

    @Test
    fun `unreachable server and missing publication are reported, not thrown`() {
        val offline = Updater(install, GameApi(URI.create("http://127.0.0.1:1")))
        assertEquals(UpdateOutcome.Failed("сервер недоступен"), offline.checkAndInstall())

        stub.manifest = null
        assertEquals(UpdateOutcome.Failed("на сервере нет опубликованных сборок"), updater.checkAndInstall())
    }

    @Test
    fun `activate switches the started version and replaces the previous record`() {
        install.activate("1.0")
        assertEquals("1.0", install.currentVersion())

        install.activate("2.0")
        assertEquals("2.0", install.currentVersion())
        assertFalse(Files.exists(tmp.resolve("current.txt.part")))

        Files.writeString(tmp.resolve("current.txt"), "  \n")
        assertNull(install.currentVersion())
    }

    @Test
    fun `clean removes other versions and unfinished downloads`() {
        Files.createDirectories(install.lib("1.0"))
        Files.createDirectories(install.lib("2.0"))
        Files.createDirectories(install.versionsDir.resolve("3.0.part"))
        Files.createDirectories(install.versionsDir.resolve("4.0.download"))

        install.clean(keep = "2.0")

        assertTrue(Files.isDirectory(install.lib("2.0")))
        assertTrue(Files.notExists(install.versionsDir.resolve("1.0")))
        assertTrue(Files.notExists(install.versionsDir.resolve("3.0.part")))
        assertTrue(Files.notExists(install.versionsDir.resolve("4.0.download")))
    }

    @Test
    fun `clean without any versions does nothing`() {
        install.clean(keep = "1.0")
        assertFalse(Files.exists(install.versionsDir))
    }

    @Test
    fun `launcher started outside the installation does not run from it`() {
        publish("1.0")
        updater.checkAndInstall()

        // Классы этого теста загружены не из versions/1.0/lib — как у лаунчера, запущенного из Gradle
        assertFalse(install.runsFrom("1.0"))
    }

    private fun versionDirs(): List<String> =
        Files.list(install.versionsDir).use { dirs -> dirs.map { it.fileName.toString() }.toList().sorted() }

    /** Публикует на заглушке архив версии и возвращает его манифест. */
    private fun publish(
        version: String,
        jars: Map<String, String> = mapOf("game.jar" to "jar of $version"),
    ): UpdateManifest {
        val archive = bundle(version, jars = jars)
        stub.archive = archive
        return manifest(version, archive).also { stub.manifest = it }
    }

    private fun manifest(version: String, archive: ByteArray) = UpdateManifest(
        version = version,
        file = "game-$version.zip",
        sha256 = sha256(archive),
        size = archive.size.toLong(),
        notes = listOf("Что нового в $version"),
    )
}

class SessionStoreTest {
    @TempDir
    lateinit var tmp: Path

    @Test
    fun `saved account is restored until cleared`() {
        val store = SessionStore(tmp.resolve("home").resolve("session.txt"))
        assertNull(store.load())

        store.save(Account("t0k3n", "bob"))
        assertEquals(Account("t0k3n", "bob"), store.load())

        store.clear()
        assertNull(store.load())
    }

    @Test
    fun `file without a token is ignored`() {
        val file = tmp.resolve("session.txt")
        Files.writeString(file, "username=bob\n")
        assertNull(SessionStore(file).load())
        Files.writeString(file, "not a key value line\n")
        assertNull(SessionStore(file).load())
    }
}

class SettingsTest {
    @TempDir
    lateinit var tmp: Path

    @Test
    fun `server address comes from server txt or the default`() {
        assumeTrue(System.getenv("GAME_SERVER") == null) { "GAME_SERVER overrides server.txt" }

        val defaults = Settings.load(tmp)
        assertEquals("http://127.0.0.1:8080", defaults.server.toString())
        assertEquals("http://127.0.0.1:8080/game", defaults.gameEndpoint.toString())

        Files.writeString(tmp.resolve("server.txt"), "http://10.0.0.5:9000/\n")
        val custom = Settings.load(tmp)
        assertEquals("http://10.0.0.5:9000", custom.server.toString())
        assertEquals("http://10.0.0.5:9000/game", custom.gameEndpoint.toString())
    }

    @Test
    fun `unreadable server address falls back to the default`() {
        assumeTrue(System.getenv("GAME_SERVER") == null) { "GAME_SERVER overrides server.txt" }

        Files.writeString(tmp.resolve("server.txt"), "not an address")
        assertEquals("http://127.0.0.1:8080", Settings.load(tmp).server.toString())
    }
}

/** Сервер обновлений в тесте: отдаёт манифест и архив, которые ему задали. */
private class StubUpdates {
    @Volatile
    var manifest: UpdateManifest? = null

    @Volatile
    var archive: ByteArray = ByteArray(0)

    val downloads = AtomicInteger()

    val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).also { http ->
        http.createContext(GameApi.MANIFEST) { exchange ->
            val current = manifest
            if (current == null) {
                exchange.sendResponseHeaders(404, -1)
                exchange.close()
                return@createContext
            }
            val bytes = current.encode().toByteArray()
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        http.createContext(GameApi.DOWNLOAD) { exchange ->
            downloads.incrementAndGet()
            val bytes = archive
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        http.start()
    }

    val api = GameApi(URI.create("http://127.0.0.1:${server.address.port}"))
}

/** Архив в раскладке задачи publishUpdate: образ установки с файлами запуска и versions/<версия>/lib. */
private fun bundle(version: String, jars: Map<String, String> = mapOf("game.jar" to "jar of $version"), extra: Map<String, String> = emptyMap()): ByteArray {
    val out = ByteArrayOutputStream()
    ZipOutputStream(out).use { zip ->
        fun put(name: String, content: String) {
            zip.putNextEntry(ZipEntry(name))
            zip.write(content.toByteArray())
            zip.closeEntry()
        }
        put("launcher.bat", "@echo off")
        put("current.txt", "$version\n")
        put("server.txt", "http://127.0.0.1:8080\n")
        jars.forEach { (name, content) -> put("versions/$version/lib/$name", content) }
        extra.forEach { (name, content) -> put(name, content) }
    }
    return out.toByteArray()
}

private fun sha256(bytes: ByteArray): String =
    MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it.toInt() and 0xFF) }
