package game.launcher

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
