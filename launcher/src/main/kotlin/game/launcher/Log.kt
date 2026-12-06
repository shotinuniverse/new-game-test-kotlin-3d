package game.launcher

import java.io.BufferedOutputStream
import java.io.IOException
import java.io.OutputStream
import java.io.PrintStream
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * Журнал лаунчера в `launcher.log`: у окна, запущенного через javaw, нет консоли, поэтому
 * всё, что лаунчер и запущенная им игра пишут в стандартный вывод, попадает в файл.
 */
object Log {
    fun init(file: Path) {
        try {
            val into = BufferedOutputStream(Files.newOutputStream(file, StandardOpenOption.CREATE, StandardOpenOption.APPEND))
            val out = PrintStream(Tee(into, System.out), true, Charsets.UTF_8)
            val err = PrintStream(Tee(into, System.err), true, Charsets.UTF_8)
            out.println("--- ${LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME)} launcher started ---")
            System.setOut(out)
            System.setErr(err)
        } catch (unwritable: IOException) {
            // Журнал не завёлся — остаётся консоль
        }
    }

    /** Пишет в журнал и заодно в прежний поток: под Gradle вывод виден и в терминале. */
    private class Tee(private val log: OutputStream, private val console: OutputStream) : OutputStream() {
        override fun write(value: Int) {
            log.write(value)
            console(value)
        }

        override fun write(bytes: ByteArray, offset: Int, length: Int) {
            log.write(bytes, offset, length)
            console(bytes, offset, length)
        }

        override fun flush() {
            log.flush()
            runCatching { console.flush() }
        }

        // Консоли у javaw нет — ошибки в неё не должны ронять журнал
        private fun console(value: Int) = runCatching { console.write(value) }
        private fun console(bytes: ByteArray, offset: Int, length: Int) = runCatching { console.write(bytes, offset, length) }
    }
}
