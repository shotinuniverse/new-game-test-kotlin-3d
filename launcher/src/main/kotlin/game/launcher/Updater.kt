package game.launcher

import game.shared.ApiError
import game.shared.GameApi
import game.shared.UpdateManifest
import java.io.IOException
import java.io.OutputStream
import java.lang.reflect.Modifier
import java.net.ConnectException
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.util.jar.JarFile
import java.util.zip.CRC32
import java.util.zip.CheckedOutputStream
import java.util.zip.ZipInputStream

/** Итог сверки установки с сервером. */
sealed interface UpdateOutcome {
    /** Установленная версия совпадает с опубликованной. */
    data class UpToDate(val manifest: UpdateManifest) : UpdateOutcome

    /** Новая версия распакована в `versions/<версия>` и выбрана в `current.txt`. */
    data class Installed(val manifest: UpdateManifest) : UpdateOutcome

    /** Сервер недоступен или сборка не прошла проверку: установка не изменилась. */
    data class Failed(val reason: String) : UpdateOutcome
}

/**
 * Обновление установки по манифесту сервера: скачать архив, сверить контрольную сумму,
 * распаковать версию в `versions/<версия>` и переключить `current.txt`.
 */
class Updater(private val install: Install, private val api: GameApi) {

    /** Сверяет версию с сервером и ставит новую сборку, если она отличается. */
    fun checkAndInstall(progress: (done: Long, total: Long) -> Unit = { _, _ -> }): UpdateOutcome = try {
        install.recoverInterruptedInstall()
        val manifest = api.manifest()
        // Контрольная сумма тоже участвует: та же версия, пересобранная заново, обновлением считается
        val current = install.currentVersion()
        if (manifest.version == current && manifest.sha256.equals(install.buildHash(current), ignoreCase = true)) {
            UpdateOutcome.UpToDate(manifest)
        } else {
            install(manifest, progress)
            UpdateOutcome.Installed(manifest)
        }
    } catch (error: Exception) {
        UpdateOutcome.Failed(describe(error))
    }

    /**
     * Скачивает сборку [manifest] и делает её установленной. Пока сборка не прошла проверку,
     * ни текущая версия, ни `current.txt` не меняются; неудачная попытка убирается за собой.
     */
    fun install(manifest: UpdateManifest, progress: (done: Long, total: Long) -> Unit) {
        val version = manifest.version
        require(UpdateManifest.SAFE_NAME.matches(version) && !version.endsWith('.')) { "Недопустимая версия" }
        val target = install.versionsDir.resolve(version)
        Files.createDirectories(install.versionsDir)
        val work = Files.createTempDirectory(install.versionsDir, ".update-")
        val staging = work.resolve("new")
        val archive = work.resolve("bundle.zip")
        val previous = work.resolve("previous")
        try {
            download(manifest, archive, progress)
            extract(archive, version, staging)
            validateLibraries(staging.resolve("lib"))
            Files.writeString(staging.resolve(Install.BUILD), manifest.sha256.lowercase())
            // При повторной публикации номера не трогаем старую сборку до полной проверки.
            if (Files.exists(target)) {
                Files.writeString(target.resolve(Install.RECOVER_VERSION), "$version\n")
                Files.move(target, previous)
            }
            var moved = false
            try {
                Files.move(staging, target)
                moved = true
                install.activate(version)
            } catch (error: Exception) {
                try {
                    if (moved) Files.move(target, staging)
                    if (Files.exists(previous)) Files.move(previous, target)
                } catch (restoreError: Exception) {
                    error.addSuppressed(restoreError)
                }
                throw error
            }
            deleteQuietly(previous)
        } finally {
            if (!Files.exists(previous)) deleteQuietly(work)
        }
    }

    private fun download(manifest: UpdateManifest, into: Path, progress: (Long, Long) -> Unit) {
        val digest = MessageDigest.getInstance("SHA-256")
        var received = 0L
        api.download({ done -> progress(done, manifest.size) }) { input ->
            Files.newOutputStream(into).use { output ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    digest.update(buffer, 0, read)
                    output.write(buffer, 0, read)
                    received += read
                }
            }
        }
        val actual = digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xFF) }
        if (!actual.equals(manifest.sha256, ignoreCase = true) || received != manifest.size) {
            throw IOException("архив повредился при загрузке (не сошлась контрольная сумма)")
        }
    }

    /** Распаковывает `versions/<версия>/…` архива в [staging]; записи с выходом за его пределы отвергаются. */
    private fun extract(archive: Path, version: String, staging: Path) {
        val prefix = "${Install.VERSIONS}/$version/"
        ZipInputStream(Files.newInputStream(archive)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                // Скрипты запуска ставятся при распаковке архива, при обновлении они не меняются
                if (entry.isDirectory || !entry.name.startsWith(prefix)) continue
                val target = staging.resolve(entry.name.removePrefix(prefix)).normalize()
                if (!target.startsWith(staging.normalize())) throw IOException("в архиве недопустимый путь: ${entry.name}")
                Files.createDirectories(target.parent)
                Files.newOutputStream(target).use { zip.copyTo(it) }
            }
        }
    }

    private fun validateLibraries(lib: Path) {
        val jars = if (Files.isDirectory(lib)) Files.list(lib).use { files ->
            files.filter { Files.isRegularFile(it) && it.fileName.toString().endsWith(".jar") }.toList()
        } else emptyList()
        if (jars.isEmpty()) throw IOException("в архиве нет lib/*.jar")
        for (path in jars) {
            try {
                JarFile(path.toFile()).use { jar ->
                    for (entry in jar.entries()) {
                        if (entry.isDirectory) continue
                        val crc = CRC32()
                        val size = jar.getInputStream(entry).use { input ->
                            input.transferTo(CheckedOutputStream(OutputStream.nullOutputStream(), crc))
                        }
                        if (size != entry.size || crc.value != entry.crc) {
                            throw IOException("повреждена запись ${entry.name}")
                        }
                    }
                }
            } catch (error: IOException) {
                throw IOException("не удалось проверить ${path.fileName}: ${error.message}", error)
            }
        }
        validateEntryPoints(jars)
    }

    private fun validateEntryPoints(jars: List<Path>) {
        // Источники классов ограничены распакованными JAR, включая их multi-release записи.
        val loader = object : ClassLoader(getPlatformClassLoader()) {
            override fun findClass(name: String): Class<*> {
                val entryName = name.replace('.', '/') + ".class"
                for (path in jars) {
                    val bytes = JarFile(path.toFile(), true, JarFile.OPEN_READ, Runtime.version()).use { jar ->
                        val entry = jar.getJarEntry(entryName) ?: return@use null
                        jar.getInputStream(entry).use { it.readBytes() }
                    } ?: continue
                    return defineClass(name, bytes, 0, bytes.size)
                }
                throw ClassNotFoundException(name)
            }
        }
        for (name in listOf("game.client.ClientKt", "game.launcher.LauncherKt")) {
            val main = try {
                Class.forName(name, false, loader).getMethod("main", Array<String>::class.java)
            } catch (error: ReflectiveOperationException) {
                throw IOException("не удалось найти класс запуска или публичный main(String[]) в $name", error)
            } catch (error: LinkageError) {
                throw IOException("не удалось загрузить класс запуска $name: ${error.message}", error)
            }
            if (!Modifier.isStatic(main.modifiers) || main.returnType != Void.TYPE) {
                throw IOException("в классе $name требуется public static void main(String[])")
            }
        }
    }
}

/** Причина отказа языком пользователя. */
internal fun describe(error: Throwable): String = when {
    error is ApiError && error.status == 404 -> "на сервере нет опубликованных сборок"
    error is ConnectException -> "сервер недоступен"
    else -> error.message?.takeIf { it.isNotBlank() } ?: error.toString()
}
