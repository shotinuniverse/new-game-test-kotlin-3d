package game.launcher

import game.shared.GameProtocol
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths

/**
 * Каталоги установки: здесь лежат jar-файлы игры, скрипты запуска и version.txt.
 * В разработке каталог задаётся свойством game.install.dir; у установленного
 * лаунчера он определяется по положению собственного jar-файла.
 */
class InstallPaths(serverUrl: String) {
    /** Корень сервера со слешем в конце — от него строятся адреса запросов. */
    val server: URI = URI.create(if (serverUrl.endsWith("/")) serverUrl else "$serverUrl/")

    val install: Path = Paths.get(System.getProperty("game.install.dir") ?: detectInstallDir()).toAbsolutePath()
    val lib: Path get() = install.resolve("lib")
    val launcherScript: Path get() = install.resolve("launcher.bat")
    val versionFile: Path get() = install.resolve("version.txt")

    /** Адрес игры, который передаётся клиенту: тот же сервер, что и у лаунчера. */
    val gameEndpoint: URI get() = server.resolve(GameProtocol.PATH.trimStart('/'))

    /** Каталог рядом с установкой, куда распаковывается новая версия. */
    fun stagingDir(): Path = install.resolveSibling(install.fileName.toString() + ".update")

    private fun detectInstallDir(): String {
        val location = InstallPaths::class.java.protectionDomain.codeSource?.location
        if (location != null) {
            val jar = runCatching { Paths.get(location.toURI()) }.getOrNull()
            // lib/launcher.jar → lib → каталог установки
            val dir = jar?.parent?.parent
            if (dir != null && Files.isDirectory(dir.resolve("lib"))) return dir.toString()
        }
        // Запуск из Gradle или IDE: рабочая папка вместо установки
        return System.getProperty("user.dir")
    }
}
