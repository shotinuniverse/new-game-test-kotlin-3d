package game.launcher

import game.shared.UpdateManifest
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.stream.Stream

/**
 * Каталог установки. Точка входа — неизменный `launcher.bat`: он читает `current.txt` и запускает
 * лаунчер из `versions/<версия>/lib`. Обновление распаковывает новую версию рядом и переключает
 * `current.txt`, поэтому файлы работающей версии никогда не заменяются на ходу.
 *
 * ```
 * <корень>/
 *   launcher.bat, launcher.sh, server.txt   — ставятся один раз, при распаковке архива
 *   current.txt                             — версия, которую запускают
 *   versions/<версия>/lib                   — лаунчер и игра: один classpath из jar-файлов
 * ```
 *
 * Ту же раскладку собирает задача `:launcher:publishUpdate`.
 */
class Install(val root: Path) {
    val versionsDir: Path get() = root.resolve(VERSIONS)

    /** Версия, которую запускают; null, если установка ещё пуста. */
    fun currentVersion(): String? =
        runCatching { Files.readString(root.resolve(CURRENT)).trim() }.getOrNull()?.takeIf { it.isNotEmpty() }

    /**
     * Если переустановка той же версии оборвалась после переноса старого каталога,
     * возвращает его на место до очистки `.update-*`.
     * Вызывается и из `launcher.bat`/`launcher.sh` до загрузки классов, и из самого лаунчера.
     */
    fun recoverInterruptedInstall() {
        val current = currentVersion()?.takeIf(::safeVersion) ?: return
        val versions = versionsDir.toAbsolutePath().normalize()
        if (!Files.isDirectory(versions)) return
        val target = versions.resolve(current).normalize()
        if (target.parent != versions) return
        if (Files.isDirectory(target.resolve("lib"))) return
        val previous = matchingBackup(versions, current) ?: return
        if (Files.exists(target)) {
            if (Files.isDirectory(target.resolve("lib"))) return
            deleteQuietly(target)
            if (Files.exists(target)) return
        }
        Files.move(previous, target)
    }

    private fun matchingBackup(versions: Path, current: String): Path? {
        val backups = Files.list(versions).use { dirs ->
            dirs.map { dir ->
                val previous = dir.resolve("previous").toAbsolutePath().normalize()
                if (!previous.startsWith(versions) || !Files.isDirectory(previous.resolve("lib"))) null
                else previous to backupVersion(previous)
            }.toList().filterNotNull()
        }
        val marked = backups.filter { it.second == current }.map { it.first }
        if (marked.size == 1) return marked.single()
        if (marked.size > 1) return null
        return backups.filter { it.second.isNullOrEmpty() }.map { it.first }.singleOrNull()
    }

    private fun backupVersion(previous: Path): String? =
        runCatching { Files.readString(previous.resolve(RECOVER_VERSION)).trim() }.getOrNull()?.takeIf { it.isNotEmpty() }

    /** Делает [version] той, которую запускает `launcher.bat`. */
    fun activate(version: String) = writeAtomically(root.resolve(CURRENT), version)

    fun lib(version: String): Path = versionsDir.resolve(version).resolve("lib")

    /** Контрольная сумма архива, из которого поставлена версия; null, если такой версии нет. */
    fun buildHash(version: String?): String? =
        version?.let { runCatching { Files.readString(versionsDir.resolve(it).resolve(BUILD)).trim() }.getOrNull() }

    /**
     * Работает ли этот лаунчер из каталога версии [version]: его классы загружены из её `lib`.
     * false — когда запущена другая версия или сборка из Gradle.
     */
    fun runsFrom(version: String): Boolean {
        val location = Install::class.java.protectionDomain.codeSource?.location ?: return false
        val from = runCatching { Path.of(location.toURI()) }.getOrNull() ?: return false
        // Из архива: .../lib/launcher.jar → lib; из каталога классов Gradle он и есть
        val classes = if (from.fileName.toString().endsWith(".jar")) from.parent ?: return false else from
        return runCatching { Files.isSameFile(classes, lib(version)) }.getOrDefault(false)
    }

    /** Удаляет остальные версии и недокачанные каталоги. Занятые файлами — например, запущенной игры — пропускаются. */
    fun clean(keep: String) {
        if (!Files.isDirectory(versionsDir)) return
        list(versionsDir).filter { it.fileName.toString() != keep }.forEach(::deleteQuietly)
    }

    companion object {
        const val VERSIONS = "versions"
        const val CURRENT = "current.txt"

        /** В каталоге версии: контрольная сумма архива, из которого она поставлена. */
        const val BUILD = "build.sha256"

        /** В резервной копии: версия, которой принадлежит `previous`. */
        const val RECOVER_VERSION = "recover.version"

        fun safeVersion(version: String): Boolean =
            UpdateManifest.SAFE_NAME.matches(version) &&
                version != "." && version != ".." &&
                !version.contains("..") &&
                !version.endsWith('.')
    }
}

/** Записывает файл так, чтобы читатель не увидел его наполовину: во временный, затем заменой. */
internal fun writeAtomically(target: Path, text: String) {
    val partial = target.resolveSibling("${target.fileName}.part")
    Files.writeString(partial, text)
    replace(partial, target)
}

internal fun replace(from: Path, to: Path) {
    try {
        Files.move(from, to, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    } catch (notAtomic: AtomicMoveNotSupportedException) {
        Files.move(from, to, StandardCopyOption.REPLACE_EXISTING)
    }
}

/** Удаляет файл или каталог с содержимым; то, что не удаляется (занято), остаётся. */
internal fun deleteQuietly(path: Path) {
    try {
        if (Files.isDirectory(path)) {
            list(path).forEach(::deleteQuietly)
        }
        Files.deleteIfExists(path)
    } catch (busy: IOException) {
        // Занят другим процессом — уберётся при следующем запуске
    }
}

private fun list(dir: Path): Stream<Path> = Files.list(dir)
