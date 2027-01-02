package game.launcher

import game.shared.GameApi
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import javax.swing.JFrame
import javax.swing.SwingUtilities
import javax.swing.UIManager
import kotlin.system.exitProcess

private const val LOG_FILE = "launcher.log"
private const val CLIENT_MAIN = "game.client.ClientKt"

// Счётчик поколений перезапуска защищает от бесконечного цикла, если новая версия снова просит замену
private const val GENERATION = "game.launcher.generation"
private const val MAX_GENERATIONS = 3

fun main(args: Array<String>) {
    // Корень установки передаёт launcher.bat: каталог с current.txt и versions
    val root = args.firstOrNull()?.let { Path.of(it).toAbsolutePath().normalize() }
    if (root == null) {
        System.err.println("Usage: launcher <install directory> — the folder that holds launcher.bat")
        exitProcess(2)
    }
    val log = root.resolve(LOG_FILE)
    Log.init(log)
    val install = Install(root)
    val settings = Settings.load(root)
    install.recoverInterruptedInstall()
    // Прежние версии больше не запускаются — убираем, пока никто не держит их файлы
    install.currentVersion()?.let(install::clean)
    SwingUtilities.invokeAndWait {
        runCatching { UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName()) }
        LauncherWindow(install, settings, SessionStore(), GameApi(settings.server), log).apply {
            defaultCloseOperation = JFrame.EXIT_ON_CLOSE
            isVisible = true
        }
    }
}

/**
 * Запускает лаунчер установленной версии [version] вместо работающего и сообщает, удалось ли.
 * Новая версия лежит в своём каталоге, поэтому работающему процессу остаётся просто выйти:
 * его файлы заменять на ходу не нужно.
 */
internal fun relaunch(install: Install, version: String, log: Path): Boolean {
    val generation = System.getProperty(GENERATION)?.toIntOrNull() ?: 0
    if (generation >= MAX_GENERATIONS) return false
    return runCatching {
        val lib = install.lib(version)
        val cp = Files.list(lib).use { stream ->
            stream.filter { it.toString().endsWith(".jar") }
                .map { it.toString() }
                .reduce { a, b -> "$a;$b" }
                ?.orElseThrow { IOException("No JARs in $lib") }
        }
        ProcessBuilder(
            javaBin(gui = true), "-D$GENERATION=${generation + 1}",
            "-cp", cp,
            "game.launcher.LauncherKt", install.root.toString(),
        ).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.appendTo(log.toFile())).start()
        true
    }.getOrDefault(false)
}

/** Исполняемый файл той же Java, что работает сейчас; [gui] — без окна консоли (javaw в Windows). */
internal fun javaBin(gui: Boolean): String {
    val windows = System.getProperty("os.name").lowercase().contains("win")
    val executable = when {
        gui && windows -> "javaw.exe"
        windows -> "java.exe"
        else -> "java"
    }
    val candidate = Path.of(System.getProperty("java.home"), "bin", executable)
    return if (Files.isRegularFile(candidate)) candidate.toString() else executable
}

/** Запуск игры установленной версии. */
internal class GameRunner(private val install: Install, private val gameEndpoint: String, private val log: Path) {

    /** Токен сессии передаётся окружением, а не командной строкой — его не видно в списке процессов. */
    fun start(version: String, token: String?): Process = try {
        val lib = install.lib(version)
        val cp = Files.list(lib).use { stream ->
            stream.filter { it.toString().endsWith(".jar") }
                .map { it.toString() }
                .reduce { a, b -> "$a;$b" }
                ?.orElseThrow { IOException("No JARs in $lib") }
        }
        ProcessBuilder(
            javaBin(gui = true), "-Dstdout.encoding=UTF-8", "-Dstderr.encoding=UTF-8",
            "-cp", cp,
            CLIENT_MAIN, gameEndpoint.toString(),
        ).apply {
            directory(install.root.toFile())
            token?.let { environment()["GAME_TOKEN"] = it }
            // Вывод игры дописывается в журнал лаунчера: своей консоли у неё нет
            redirectErrorStream(true)
            redirectOutput(ProcessBuilder.Redirect.appendTo(log.toFile()))
        }.start()
    } catch (error: IOException) {
        throw IOException("${error.message} (java: ${javaBin(gui = true)})", error)
    }
}
