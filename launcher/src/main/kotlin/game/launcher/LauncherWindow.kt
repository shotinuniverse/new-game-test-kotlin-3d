package game.launcher

import game.shared.ApiError
import game.shared.GameApi
import java.awt.BorderLayout
import java.awt.CardLayout
import java.awt.Color
import java.awt.FlowLayout
import java.awt.Font
import java.awt.GridBagConstraints
import java.awt.GridBagLayout
import java.awt.Insets
import java.io.IOException
import java.nio.file.Path
import java.util.concurrent.Executors
import javax.swing.BorderFactory
import javax.swing.JButton
import javax.swing.JComponent
import javax.swing.JFrame
import javax.swing.JLabel
import javax.swing.JPanel
import javax.swing.JPasswordField
import javax.swing.JProgressBar
import javax.swing.JScrollPane
import javax.swing.JTextArea
import javax.swing.JTextField
import javax.swing.SwingUtilities
import kotlin.system.exitProcess

/**
 * Окно лаунчера. Схема работы: при старте сверяет версию с сервером и ставит новую сборку,
 * затем восстанавливает сохранённый вход (или предлагает войти) и запускает игру.
 * Сеть и ожидание процесса игры идут в рабочем потоке, интерфейс меняется только в потоке Swing.
 */
class LauncherWindow(
    private val install: Install,
    private val settings: Settings,
    private val sessions: SessionStore,
    private val api: GameApi,
    private val log: Path,
) : JFrame("Игра — лаунчер") {
    private val runner = GameRunner(install, settings.gameEndpoint.toString(), log)
    private val updater = Updater(install, api)

    // Оба поля читаются потоком интерфейса, а меняются рабочим — по одному значению за раз
    @Volatile
    private var version: String? = install.currentVersion()

    @Volatile
    private var account: Account? = null

    private val worker = Executors.newSingleThreadExecutor { task ->
        Thread(task, "launcher").apply { isDaemon = true }
    }

    private val cards = JPanel()
    private val username = JTextField(16)
    private val password = JPasswordField(16)
    private val loginButton = JButton("Войти")
    private val registerButton = JButton("Создать аккаунт")
    private val guestButton = JButton("Играть гостем")
    private val hello = JLabel()
    private val notes = JTextArea(6, 40)
    private val playButton = JButton("Играть")
    private val logoutButton = JButton("Сменить аккаунт")
    private val updateButton = JButton("Обновить игру").apply { name = "updateGame" }
    private val versionLabel = JLabel(installedLine())
    private val progress = JProgressBar(0, 100)
    private val status = JTextArea(2, 40)

    init {
        defaultCloseOperation = EXIT_ON_CLOSE
        contentPane = JPanel(BorderLayout(0, 12)).apply {
            border = BorderFactory.createEmptyBorder(18, 20, 14, 20)
            add(JLabel("Сервер: ${settings.server}").apply { foreground = Color(0x70, 0x70, 0x70) }, BorderLayout.NORTH)
            add(cards.apply {
                layout = CardLayout()
                add(loginCard(), LOGIN)
                add(mainCard(), PLAY)
            }, BorderLayout.CENTER)
            add(footer(), BorderLayout.SOUTH)
        }
        setSize(560, 546)
        minimumSize = size
        setLocationRelativeTo(null)

        loginButton.addActionListener { signIn(register = false) }
        registerButton.addActionListener { signIn(register = true) }
        guestButton.addActionListener { playGuest() }
        playButton.addActionListener { play(account?.token) }
        logoutButton.addActionListener { signOut() }

        updateButton.addActionListener { checkUpdates(manual = true) }
        checkUpdates(manual = false)
    }

    /** Панель входа: логин и пароль, регистрация, гостевой вход. */
    private fun loginCard(): JPanel = JPanel(GridBagLayout()).apply {
        add(
            JLabel("Вход в игру").apply { font = font.deriveFont(Font.BOLD, 22f) },
            at(gridy = 0, width = 2, insets = Insets(4, 4, 18, 4)),
        )
        add(JLabel("Логин:"), at(gridy = 1, anchor = GridBagConstraints.LINE_END))
        add(username, at(gridx = 1, gridy = 1, fill = GridBagConstraints.HORIZONTAL))
        add(JLabel("Пароль:"), at(gridy = 2, anchor = GridBagConstraints.LINE_END))
        add(password, at(gridx = 1, gridy = 2, fill = GridBagConstraints.HORIZONTAL))
        add(
            JPanel(FlowLayout(FlowLayout.CENTER, 8, 6)).apply { add(loginButton); add(registerButton) },
            at(gridy = 3, width = 2, insets = Insets(18, 4, 4, 4)),
        )
        add(
            JPanel(FlowLayout(FlowLayout.CENTER, 8, 2)).apply { add(guestButton) },
            at(gridy = 4, width = 2),
        )
        add(
            JLabel(
                "<html>Прогресс хранится на сервере за логином:<br>" +
                    "новый логин начинает с нуля, старый продолжает.</html>",
            ),
            at(gridy = 5, width = 2, insets = Insets(14, 4, 4, 4)),
        )
    }

    /** Панель игры: кто вошёл, что нового в версии, запуск. */
    private fun mainCard(): JPanel = JPanel(GridBagLayout()).apply {
        add(
            hello.apply { font = font.deriveFont(Font.BOLD, 17f) },
            at(gridy = 0, width = 2, fill = GridBagConstraints.HORIZONTAL, insets = Insets(4, 4, 14, 4)),
        )
        add(JLabel("Что нового в этой версии:"), at(gridy = 1, width = 2, anchor = GridBagConstraints.LINE_START))
        add(
            JScrollPane(notes.apply {
                isEditable = false
                lineWrap = true
                wrapStyleWord = true
            }).apply { border = BorderFactory.createLineBorder(Color(0xD0, 0xD0, 0xD0)) },
            at(gridy = 2, width = 2, fill = GridBagConstraints.BOTH, weighty = 1.0, insets = Insets(4, 4, 14, 4)),
        )
        add(
            playButton.apply { font = font.deriveFont(Font.BOLD, 18f) },
            at(gridy = 3, width = 2, fill = GridBagConstraints.HORIZONTAL, insets = Insets(4, 70, 10, 70)),
        )
        add(logoutButton, at(gridy = 4, width = 2))
    }

    /** Всегда видимые строка состояния и прогресс обновления. */
    private fun footer(): JComponent = JPanel(BorderLayout(0, 6)).apply {
        add(JPanel(BorderLayout(8, 0)).apply {
            add(versionLabel, BorderLayout.CENTER)
            add(updateButton, BorderLayout.EAST)
        }, BorderLayout.NORTH)
        progress.isStringPainted = true
        add(progress, BorderLayout.CENTER)
        add(
            status.apply {
                isEditable = false
                lineWrap = true
                wrapStyleWord = true
                isOpaque = false
            },
            BorderLayout.SOUTH,
        )
    }

    private fun checkUpdates(manual: Boolean) {
        setBusy(true)
        updateButton.text = "Проверяем…"
        progress.value = 0
        progress.isIndeterminate = true
        setStatus("Проверяем обновления…", warning = false)
        background {
            var lastPercent = -1
            val outcome = updater.checkAndInstall { done, total ->
                val percent = percent(done, total)
                if (percent != lastPercent) {
                    lastPercent = percent
                    onUi {
                        progress.isIndeterminate = false
                        progress.value = percent
                        updateButton.text = if (percent == 100) "Установка…" else "Загрузка…"
                        setStatus(if (percent == 100) "Проверяем и устанавливаем сборку…" else "Загружаем обновление…", false)
                    }
                }
            }
            var failure: String? = null
            var notesText = ""
            when (outcome) {
                is UpdateOutcome.UpToDate -> {
                    version = outcome.manifest.version
                    notesText = listed(outcome.manifest.notes)
                }
                is UpdateOutcome.Installed -> {
                    val installed = outcome.manifest.version
                    version = installed
                    notesText = listed(outcome.manifest.notes)
                    // Пока работает прежний лаунчер — новую версию запускает он сам, а этот процесс выходит
                    if (!manual && !install.runsFrom(installed) && relaunch(install, installed, log)) exitProcess(0)
                }
                is UpdateOutcome.Failed -> {
                    failure = outcome.reason
                    notesText = "Не удалось узнать, что нового: $failure"
                }
            }
            val installed = version
            onUi {
                progress.isIndeterminate = false
                progress.value = if (outcome is UpdateOutcome.Installed) 100 else 0
                versionLabel.text = installedLine()
                updateButton.text = "Обновить игру"
                if (!manual || failure == null) notes.text = notesText
                if (manual) {
                    when (outcome) {
                        is UpdateOutcome.UpToDate -> setStatus("Уже установлена последняя версия $installed.", false)
                        is UpdateOutcome.Installed -> setStatus("Игра обновлена до версии $installed. Можно играть.", false)
                        is UpdateOutcome.Failed -> setStatus("Не удалось обновить игру. ${outcome.reason}", true)
                    }
                    setBusy(false)
                }
            }
            if (!manual) {
                restore(installed, failure)
                onUi { setBusy(false) }
            }
        }
    }

    /** Живая сохранённая сессия входит сама; остальные случаи возвращают на панель входа. */
    private fun restore(installed: String?, failure: String?) {
        if (installed == null) {
            onUi { setStatus("Игра не установлена: $failure", warning = true) }
            return
        }
        val saved = sessions.load()
        if (saved == null) {
            onUi {
                show(LOGIN)
                if (failure == null) setStatus("Войдите — прогресс хранится за логином", warning = false)
                else setStatus("Установлена версия $installed, но обновиться не удалось: $failure", warning = true)
            }
            return
        }
        val checked = runCatching { api.me(saved.token) }
        val error = checked.exceptionOrNull()
        when {
            error == null && checked.getOrNull() != null -> onUi { enter(saved) }
            // Ответ 401: сессия истекла или отозвана — сохранить нечего
            error == null -> {
                sessions.clear()
                onUi { show(LOGIN); setStatus("Сохранённый вход истёк — войдите заново", warning = true) }
            }
            // Сервер не ответил: сохранённый вход не трогаем, игра сама попробует подключиться
            else -> onUi {
                enter(saved)
                setStatus("Сервер недоступен: ${describe(error)}. Игре может не хватить соединения.", warning = true)
            }
        }
    }

    /** Вход или регистрация: токен сохраняется, чтобы в следующий раз не вводить пароль. */
    private fun signIn(register: Boolean) {
        val user = username.text.trim()
        val secret = String(password.password)
        if (user.isEmpty() || secret.isEmpty()) {
            setStatus("Введите логин и пароль", warning = true)
            return
        }
        setBusy(true)
        background {
            val opened = runCatching { if (register) api.register(user, secret) else api.login(user, secret) }
            onUi {
                setBusy(false)
                val session = opened.getOrNull()
                if (session == null) {
                    password.text = ""
                    setStatus(failure(opened.exceptionOrNull()), warning = true)
                } else {
                    enter(Account(session.token, session.username))
                }
            }
        }
    }

    /** Гость без логина. Если сервер не отвечает, игра всё равно запускается — без сервера. */
    private fun playGuest() {
        setBusy(true)
        background {
            val guest = runCatching { api.guest() }
            onUi {
                setBusy(false)
                val session = guest.getOrNull()
                val error = guest.exceptionOrNull()
                when {
                    session != null -> enter(Account(session.token, session.username))
                    error is ApiError -> setStatus(failure(error), warning = true)
                    else -> {
                        account = null
                        setStatus("Сервер недоступен — игра запускается без сервера, прогресс не сохраняется", warning = true)
                        play(null)
                    }
                }
            }
        }
    }

    private fun enter(signedIn: Account) {
        account = signedIn
        sessions.save(signedIn)
        hello.text = "Вы вошли как ${signedIn.username}"
        show(PLAY)
        setStatus(installedLine(), warning = false)
    }

    private fun signOut() {
        val signedIn = account ?: return
        account = null
        background { runCatching { api.logout(signedIn.token) } }
        sessions.clear()
        password.text = ""
        show(LOGIN)
        setStatus("Вы вышли из аккаунта", warning = false)
    }

    /** Запускает игру установленной версии; окно лаунчера прячется, пока игра открыта. */
    private fun play(token: String?) {
        val installed = version
        if (installed == null) {
            setStatus("Игра не установлена: не удалось скачать обновление", warning = true)
            return
        }
        setBusy(true)
        setStatus("Запускаем игру…", warning = false)
        background {
            try {
                val game = runner.start(installed, token)
                onUi { isVisible = false }
                val code = game.waitFor()
                onUi {
                    isVisible = true
                    setBusy(false)
                    if (code == 0) setStatus(installedLine(), warning = false)
                    else setStatus("Игра завершилась с ошибкой (код $code). Подробности — в launcher.log", warning = true)
                }
            } catch (error: IOException) {
                onUi {
                    setBusy(false)
                    setStatus("Не удалось запустить игру: ${describe(error)}", warning = true)
                }
            }
        }
    }

    private fun installedLine() = version?.let { "Установлена версия $it" } ?: "Игра не установлена"

    /** Строки манифеста «что нового»; пустой список выходит и таким, чтобы не оставлять окно пустым. */
    private fun listed(notes: List<String>) = notes.joinToString("\n").ifEmpty { "К этой версии ничего не написано" }

    /** Причина отказа сервера языком пользователя. */
    private fun failure(error: Throwable?): String = when {
        error is ApiError && error.status == 400 -> "Логин — 3–20 букв, цифр или «_»; пароль — от 4 символов"
        error is ApiError && error.status == 401 -> "Неверный логин или пароль"
        error is ApiError && error.status == 409 -> "Это имя уже занято"
        error is ApiError -> "Сервер ответил ошибкой: ${error.body}"
        else -> "Сервер недоступен: ${error?.let(::describe) ?: "нет соединения"}"
    }

    private fun show(card: String) {
        (cards.layout as CardLayout).show(cards, card)
        rootPane.defaultButton = if (card == PLAY) playButton else loginButton
    }

    private fun setBusy(busy: Boolean) {
        listOf(loginButton, registerButton, guestButton, updateButton, playButton, logoutButton)
            .forEach { it.isEnabled = !busy }
    }

    private fun setStatus(text: String, warning: Boolean) {
        status.text = text
        status.foreground = if (warning) Color(0xA8, 0x2A, 0x2A) else Color(0x50, 0x50, 0x50)
    }

    private fun percent(done: Long, total: Long): Int =
        if (total <= 0) 0 else (done * 100 / total).toInt().coerceIn(0, 100)

    private fun at(
        gridx: Int = 0,
        gridy: Int = 0,
        width: Int = 1,
        fill: Int = GridBagConstraints.NONE,
        anchor: Int = GridBagConstraints.CENTER,
        weighty: Double = 0.0,
        insets: Insets = Insets(4, 4, 4, 4),
    ) = GridBagConstraints(gridx, gridy, width, 1, 1.0, weighty, anchor, fill, insets, 0, 0)

    private fun background(block: () -> Unit) = worker.submit { block() }

    private fun onUi(block: () -> Unit) = SwingUtilities.invokeLater(block)

    private companion object {
        const val LOGIN = "login"
        const val PLAY = "play"
    }
}
