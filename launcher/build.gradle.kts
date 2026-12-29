import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

plugins {
    kotlin("jvm")
    application
}

kotlin {
    jvmToolchain(21)
}

dependencies {
    implementation(project(":shared"))
    testImplementation(kotlin("test"))
    testRuntimeOnly("org.junit.platform:junit-platform-launcher:1.10.1")
}

tasks.test {
    useJUnitPlatform()
    maxParallelForks = 1
}

application {
    mainClass.set("game.launcher.LauncherKt")
}

val publishUpdate by tasks.registering {
    group = "distribution"
    description = "Собирает лаунчер и игру в архив версии и публикует его для лаунчера (архив + manifest.txt)"
    dependsOn(":client:installDist", "installDist", ":server:bootJar")

    val clientLib = project(":client").layout.buildDirectory.dir("install/client/lib")
    val launcherLib = layout.buildDirectory.dir("install/launcher/lib")
    val scripts = layout.projectDirectory.dir("distribution")
    val output = layout.buildDirectory.dir("publish")
    inputs.dir(clientLib)
    inputs.dir(launcherLib)
    inputs.dir(scripts)
    // Локальный запуск сервера переиспользует пакет до изменения входных файлов.
    // Обычная публикация по-прежнему всегда создаёт новую версию.
    if (project.hasProperty("localLauncherUpdate")) {
        val localUpdates = rootProject.file(".local/launcher-updates")
        require(file(project.property("updatesDir") as String).canonicalFile == localUpdates.canonicalFile)
        inputs.file(project(":server").layout.buildDirectory.file("libs/server.jar"))
        inputs.file(rootProject.file("shared/src/main/kotlin/game/shared/GameProtocol.kt"))
        outputs.dir(localUpdates)
    } else {
        outputs.upToDateWhen { false }
    }

    doLast {
        val stamp = LocalDateTime.now()
        // Свойства: -PgameVersion, -PgameServer, -Pnotes, -PupdatesDir, -PinstallDir
        val version = (findProperty("gameVersion") as String?)?.trim()?.takeIf { it.isNotEmpty() }
            ?: stamp.format(DateTimeFormatter.ofPattern("yyyyMMdd.HHmmss"))
        require(Regex("[A-Za-z0-9._-]+").matches(version)) {
            "Version may only use letters, digits, '.', '_' and '-': $version"
        }
        val server = (findProperty("gameServer") as String?)?.trim()?.takeIf { it.isNotEmpty() }
            ?: "http://127.0.0.1:8080"
        val note = (findProperty("notes") as String?)?.trim()?.takeIf { it.isNotEmpty() }
            ?: "Сборка от ${stamp.format(DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm"))}"
        val updates = (findProperty("updatesDir") as String?)?.let { file(it) }
            ?: rootProject.file("server/updates")
        val installDir = (findProperty("installDir") as String?)?.let { file(it) }

        // Лаунчер и игра делят один lib: общие jar-файлы (shared, kotlin-stdlib) кладутся один раз
        val jars = listOf(clientLib.get().asFile, launcherLib.get().asFile)
            .flatMap { it.listFiles { file: File -> file.extension == "jar" }!!.toList() }
            .associateBy { it.name } + ("server.jar" to project(":server").layout.buildDirectory.file("libs/server.jar").get().asFile)

        val publishDir = output.get().asFile.apply { mkdirs() }
        val partial = publishDir.resolve("game-$version.zip.part")
        writeBundle(partial, version, server, jars, scripts.asFile)

        val sha256 = sha256(partial)
        val protocol = protocolVersion()
        val manifest = buildString {
            append("version=").append(version).append('\n')
            append("file=game-").append(version).append(".zip\n")
            append("sha256=").append(sha256).append('\n')
            append("size=").append(partial.length()).append('\n')
            append("protocol=").append(protocol).append('\n')
            append("note=").append(note).append('\n')
        }

        // Сначала архив, затем манифест: лаунчер узнаёт о версии только вместе с её файлом
        updates.mkdirs()
        val archive = updates.resolve("game-$version.zip")
        replace(partial.toPath(), archive.toPath())
        val manifestNext = updates.resolve("manifest.txt.new")
        manifestNext.writeText(manifest, Charsets.UTF_8)
        replace(manifestNext.toPath(), updates.resolve("manifest.txt").toPath())
        // Прежний архив больше не нужен: отдаётся только названный в манифесте
        updates.listFiles { file: File -> file.name.startsWith("game-") && file.name.endsWith(".zip") && file != archive }
            ?.forEach { it.delete() }

        println("Published version $version (${archive.length()} bytes): $archive")
        println("The launcher takes it from ${updates.resolve("manifest.txt")}")
        if (installDir != null) {
            unpack(archive, installDir)
            installDir.resolve("versions/$version/build.sha256").writeText(sha256)
            println("Installed to ${installDir.resolve("launcher.bat")}")
        }
    }
}

/** Архив — образ установки: та же раскладка, что описана у game.launcher.Install. */
fun writeBundle(
    into: File,
    version: String,
    server: String,
    jars: Map<String, File>,
    scripts: File,
) {
    ZipOutputStream(BufferedOutputStream(FileOutputStream(into))).use { zip ->
        fun add(name: String, bytes: ByteArray) {
            zip.putNextEntry(ZipEntry(name))
            zip.write(bytes)
            zip.closeEntry()
        }
        for ((name, jar) in jars.toSortedMap()) add("versions/$version/lib/$name", jar.readBytes())
        add("current.txt", "$version\n".toByteArray())
        add("server.txt", "$server\n".toByteArray())
        // Пакетному файлу нужны CRLF, скрипту для sh — LF: в каком виде они ни лежат в репозитории
        add("launcher.bat", File(scripts, "launcher.bat").readText().replace(Regex("\\r?\\n"), "\r\n").toByteArray(Charsets.US_ASCII))
        add("launcher.sh", File(scripts, "launcher.sh").readText().replace(Regex("\\r\\n"), "\n").toByteArray(Charsets.US_ASCII))
    }
}

fun unpack(archive: File, into: File) {
    ZipFile(archive).use { zip ->
        val entries = zip.entries()
        while (entries.hasMoreElements()) {
            val entry = entries.nextElement()
            val target = into.toPath().resolve(entry.name).normalize()
            require(target.startsWith(into.toPath().normalize())) { "Unsafe archive entry: ${entry.name}" }
            if (entry.isDirectory) {
                target.toFile().mkdirs()
            } else {
                target.toFile().parentFile?.mkdirs()
                zip.getInputStream(entry).use { input -> target.toFile().outputStream().use { input.copyTo(it) } }
            }
        }
    }
}

fun protocolVersion(): String {
    val source = rootProject.file("shared/src/main/kotlin/game/shared/GameProtocol.kt").readText()
    return Regex("""const val VERSION = (\d+)""").find(source)?.groupValues?.get(1)
        ?: error("GameProtocol.VERSION is missing")
}

fun sha256(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            digest.update(buffer, 0, read)
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xFF) }
}

/** Замена одним шагом, чтобы читатель не увидел файл наполовину. */
fun replace(from: Path, to: Path) {
    try {
        Files.move(from, to, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    } catch (notAtomic: AtomicMoveNotSupportedException) {
        Files.move(from, to, StandardCopyOption.REPLACE_EXISTING)
    }
}
