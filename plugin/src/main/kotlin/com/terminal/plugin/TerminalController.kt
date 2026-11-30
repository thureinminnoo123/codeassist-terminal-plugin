package com.terminal.plugin

import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Process
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.terminal.plugin.engine.AndroidInstallPlatform
import com.terminal.plugin.engine.BootstrapInstaller
import com.terminal.plugin.engine.BootstrapRelease
import com.terminal.plugin.engine.InstallCancelled
import com.terminal.plugin.engine.InstallPhase
import com.terminal.plugin.engine.InstallState
import com.terminal.plugin.engine.Candidate
import com.terminal.plugin.engine.Completer
import com.terminal.plugin.engine.Completion
import com.terminal.plugin.engine.FileLink
import com.terminal.plugin.engine.FileLinks
import com.terminal.plugin.engine.FileSearch
import com.terminal.plugin.engine.LineKind
import com.terminal.plugin.engine.ProcessTree
import com.terminal.plugin.engine.ProjectFiles
import com.terminal.plugin.engine.PtyTerminal
import com.terminal.plugin.engine.SearchMatch
import com.terminal.plugin.engine.ShellRuntime
import com.terminal.plugin.engine.ShellSession
import com.terminal.plugin.engine.TerminalBuffer
import com.terminal.plugin.engine.TerminalSearch
import com.terminal.plugin.engine.TerminalSnapshot
import com.terminal.plugin.engine.shellQuote
import dev.ide.plugin.ui.UiContext
import java.io.File
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/** The project files that fit one tapped [link]. */
class LinkChoices(val link: FileLink, val paths: List<String>, val truncated: Boolean)

/** Where the installation of the Linux tools stands, while there is something to say about it. */
sealed class SetupStatus {
    object Offer : SetupStatus()
    class Working(val phase: InstallPhase, val done: Long, val total: Long) : SetupStatus()
    class Failed(val message: String) : SetupStatus()
    class Blocked(val message: String) : SetupStatus()
}

/**
 * Terminal state, kept outside composition so the shell and scrollback survive the panel being closed.
 * Public functions and Compose state belong to the main thread; [buffer] is written from any thread.
 */
class TerminalController(
    val number: Int = 1,
    /** Set for a full (PTY) terminal tab, which has no line-based shell of its own. */
    val full: PtyTerminal? = null,
) {
    /** The set this terminal belongs to, or null when it stands alone, as in the preview. */
    var tabs: TerminalTabs? = null

    private val main by lazy { Handler(Looper.getMainLooper()) }
    private val worker by lazy {
        Executors.newSingleThreadExecutor { task -> Thread(task, "cat-worker").apply { isDaemon = true } }
    }

    // Apart from [worker], so that searching a large project never delays Stop or completion.
    private val linkWorker by lazy {
        Executors.newSingleThreadExecutor { task -> Thread(task, "cat-links").apply { isDaemon = true } }
    }

    val buffer = TerminalBuffer()
    private val viewers = AtomicInteger()
    private val publishScheduled = AtomicBoolean()

    /** What the screen shows. Published at most every [FRAME_MILLIS], however fast output arrives. */
    var snapshot by mutableStateOf(TerminalSnapshot.EMPTY)
        private set
    var running by mutableStateOf(false)
        private set
    var startedAt by mutableStateOf(0L)
        private set
    var lastExit by mutableStateOf<Int?>(null)
        private set
    var directory by mutableStateOf(FALLBACK_DIRECTORY)
        private set
    var projectPath by mutableStateOf<String?>(null)
        private set

    var input by mutableStateOf(TextFieldValue(""))
        private set
    var candidates by mutableStateOf<List<Candidate>>(emptyList())
        private set
    val history = mutableStateListOf<String>()
    private var historyIndex by mutableStateOf(-1)
    private var historyDraft = ""
    val canGoNewer: Boolean get() = historyIndex >= 0

    /** Null once the Linux tools are installed, and on devices they weren't built for. Shared by all tabs. */
    val setup: SetupStatus? get() = setupStatus
    private val installer by lazy {
        BootstrapInstaller(File(APP_FILES), BootstrapRelease.current, AndroidInstallPlatform(::environment))
    }

    // ---- Selecting, activity and hidden input ---------------------------------------------------------

    /** A frozen copy of the recent output while it is shown for selecting several lines, else null. */
    var selectableText by mutableStateOf<String?>(null)
        private set

    fun openTextSelection() {
        // A frozen copy: a selection can't survive rows that move or are dropped.
        selectableText = buffer.plainText().trimEnd('\n').split('\n').takeLast(SELECTABLE_LINES)
            .joinToString("\n")
    }

    fun closeTextSelection() {
        selectableText = null
    }

    /** When the running command last printed something. */
    @Volatile var lastOutputAt = 0L
        private set

    /** The shell's process id, or 0. */
    val shellPid: Int get() = session?.pid ?: 0

    /** The user's own choice for the line being typed; null leaves it to the prompt's wording. */
    private var hideChoice by mutableStateOf<Boolean?>(null)

    /** What is typed stays hidden: it is masked, and not repeated in the output. */
    val hideInput: Boolean by derivedStateOf {
        running && (hideChoice ?: (typedHidden || snapshot.lines.lastOrNull().let { line ->
            line != null && line.kind == LineKind.OUTPUT && SECRET_PROMPT.containsMatchIn(line.text)
        }))
    }

    /** Set while the input line holds something typed as hidden, so later output doesn't reveal it. */
    private var typedHidden by mutableStateOf(false)

    fun toggleHideInput() {
        val hide = !hideInput
        // Showing the input again must not show what was typed while it was hidden.
        if (!hide && typedHidden) {
            replaceInput("")
            typedHidden = false
        }
        hideChoice = hide
        if (hide && input.text.length > 0) typedHidden = true
    }

    private fun commandEnded() {
        if (typedHidden) replaceInput("")
        typedHidden = false
        hideChoice = null
    }

    /** Offers [command] in the history, for commands the terminal itself starts. */
    fun remember(command: String) {
        if (history.lastOrNull() != command) history.add(command)
        if (history.size > MAX_HISTORY) history.removeAt(0)
    }

    // ---- Search state ---------------------------------------------------------------------------------

    var searchOpen by mutableStateOf(false)
        private set
    var searchQuery by mutableStateOf("")
        private set
    private var selectedMatch by mutableStateOf<SearchMatch?>(null)

    /** Bumped each time the screen should scroll to the current match. */
    var searchJump by mutableStateOf(0)
        private set

    /** The last [searchJump] that was scrolled to, so scrolling away isn't undone. */
    var revealedJump = 0

    val searchMatches: List<SearchMatch> by derivedStateOf {
        if (searchOpen) TerminalSearch.find(snapshot.lines, searchQuery) else emptyList()
    }
    val searchIndex: Int get() = TerminalSearch.indexOf(searchMatches, selectedMatch)

    /** Files to choose from when a link names more than one. */
    var linkChoices by mutableStateOf<LinkChoices?>(null)
        private set
    private var linkRequest = 0

    // View preferences, remembered while the IDE runs.
    var follow by mutableStateOf(true)
    var wrap by mutableStateOf(true)

    /** Seconds a command may run before it is stopped; 0 for no limit. */
    var timeoutSeconds by mutableStateOf(0)
        private set

    /** Set by the Ctrl key: the next letter is a shortcut instead of text. */
    var ctrlArmed by mutableStateOf(false)
        private set
    var fontSize by mutableFloatStateOf(12.5f)
    var scrollIndex = 0

    @Volatile private var session: ShellSession? = null
    @Volatile private var commandStarted = 0L
    private var commandId = 0
    private var stopping = false

    /** Set when the bootstrap shell dies before it is ready, so the system shell is used instead. */
    private var bootstrapFailed = false

    init {
        buffer.onChange = { schedulePublish() }
        // The tab strip shows a running shell, and asks before closing it.
        full?.onAliveChanged = { running = it }
    }

    private var fullSize: Pair<Int, Int>? = null

    /** Replaces the full terminal's shell with a new one. */
    fun restartFullTerminal() {
        full?.reset()
        fullSize?.let { (columns, rows) -> sizeFullTerminal(columns, rows) }
    }

    /** The command that is installing the full terminal's package, or 0. */
    private var ptyInstallCommand = 0

    /** Opens a full terminal tab. The package it needs is installed first when it is missing. */
    fun openFullTerminal() {
        val runtime = shellRuntime()
        val problem = PtyTerminal.problem(runtime)
        when {
            problem == null -> tabs?.addFull()
            !PtyTerminal.canInstall(runtime) -> buffer.appendMessage(problem, LineKind.ERROR)
            running -> buffer.appendMessage(
                "The full terminal needs a package first. Try again when this command has finished.",
                LineKind.INFO,
            )
            else -> {
                buffer.appendMessage("Installing the package the full terminal needs (once only)…", LineKind.INFO)
                // The shell reports the end through the main thread, so the id is set before it is checked.
                run(PtyTerminal.INSTALL_COMMAND)
                ptyInstallCommand = commandId
            }
        }
    }

    private fun afterCommand(exitCode: Int) {
        val installed = ptyInstallCommand != 0 && ptyInstallCommand == commandId
        ptyInstallCommand = 0
        if (!installed) return
        val problem = PtyTerminal.problem(shellRuntime())
        val list = tabs
        when {
            exitCode != 0 || problem != null -> buffer.appendMessage(
                "The package could not be installed. Check the internet connection and try again.",
                LineKind.ERROR,
            )
            list == null || !list.canAdd -> buffer.appendMessage(
                "Installed. Close a tab, then open the full terminal again.",
                LineKind.INFO,
            )
            else -> list.addFull()
        }
    }

    /** Starts the full terminal's shell once the screen's size is known, and follows later size changes. */
    fun sizeFullTerminal(columns: Int, rows: Int) {
        val terminal = full ?: return
        fullSize = columns to rows
        if (terminal.emulator != null) {
            terminal.resize(columns, rows)
        } else {
            val start = listOfNotNull(projectPath, FALLBACK_DIRECTORY, "/").first { File(it).isDirectory }
            directory = start
            terminal.start(shellRuntime(), File(start), environment(), columns, rows)
        }
    }

    fun attach() {
        viewers.incrementAndGet()
        snapshot = buffer.snapshot()
    }

    fun detach() {
        viewers.decrementAndGet()
    }

    private fun schedulePublish() {
        if (viewers.get() > 0 && publishScheduled.compareAndSet(false, true)) {
            main.postDelayed({
                publishScheduled.set(false)
                snapshot = buffer.snapshot()
            }, FRAME_MILLIS)
        }
    }

    /** Called when the panel is shown and whenever the open project changes. */
    fun open(project: String?, activeFile: String?) {
        refreshSetup()
        val changed = project != projectPath
        if (changed) dismissLinkChoices()
        projectPath = project
        if (full != null) return
        if (session == null) {
            startSession(project ?: activeFile?.let { File(it).parent } ?: FALLBACK_DIRECTORY)
        } else if (changed && project != null && !running) {
            goToProject()
        }
    }

    // ---- Linux tools ----------------------------------------------------------------------------------

    private fun refreshSetup() {
        // A running installation, and the reason one failed, stay on screen.
        if (setup is SetupStatus.Working || setup is SetupStatus.Failed) return
        // The packages are built for this processor and for the app that owns this folder.
        val supported = Build.SUPPORTED_ABIS.firstOrNull() == "arm64-v8a" && File(APP_FILES).canWrite()
        setupStatus = if (!supported) {
            null
        } else {
            when (installer.state()) {
                InstallState.INSTALLED -> null
                InstallState.MISSING -> SetupStatus.Offer
                InstallState.BLOCKED -> SetupStatus.Blocked(
                    "$APP_FILES/usr has files but no bash. Move or delete that folder.",
                )
            }
        }
    }

    /** Downloads and sets up the bootstrap. It carries on while the panel is closed. */
    fun install() {
        if (setup is SetupStatus.Working) return
        installCancelled.set(false)
        setupStatus = SetupStatus.Working(InstallPhase.DOWNLOADING, 0, BootstrapRelease.current.size)
        thread(name = "cat-setup", isDaemon = true) {
            val failure = try {
                installer.install(
                    { phase, done, total -> main.post { setupStatus = SetupStatus.Working(phase, done, total) } },
                    { installCancelled.get() },
                )
                null
            } catch (e: Exception) {
                e
            }
            // Posted after every progress report, so none of them can overwrite the result.
            main.post { finishInstall(failure) }
        }
    }

    fun cancelInstall() {
        installCancelled.set(true)
    }

    private fun finishInstall(failure: Exception?) {
        when (failure) {
            null -> {
                setupStatus = null
                // The tab that started the installation may be closed by now, so tell the ones that are open.
                (tabs?.all?.toList() ?: listOf(this)).forEach { it.linuxReady() }
            }
            is InstallCancelled -> setupStatus = SetupStatus.Offer
            // The class name matters for network errors, whose message may be only a host name.
            else -> setupStatus = SetupStatus.Failed("${failure.javaClass.simpleName}: ${failure.message.orEmpty()}")
        }
    }

    private fun linuxReady() {
        bootstrapFailed = false
        if (full != null) return
        if (running) {
            buffer.appendMessage("Linux tools are ready. Restart the shell to use bash.", LineKind.INFO)
        } else {
            restart("Linux tools are ready.")
        }
    }

    // ---- Commands -------------------------------------------------------------------------------------

    fun submit() {
        ctrlArmed = false
        val line = input.text
        if (running) {
            // The running program is reading stdin: send the line to it, blank lines included.
            // Decided before anything is appended, which changes what the last line is.
            val hidden = hideInput
            buffer.appendMessage(if (hidden) "(hidden input sent)" else line, LineKind.INFO)
            session?.sendInput(line)
            replaceInput("")
            typedHidden = false
            hideChoice = null
            follow = true
            return
        }
        val command = line.trim()
        if (command.isEmpty()) return
        if (history.lastOrNull() != command) history.add(command)
        if (history.size > MAX_HISTORY) history.removeAt(0)
        replaceInput("")
        run(command)
    }

    fun run(command: String) {
        if (running) return
        follow = true
        candidates = emptyList()
        if (command == "clear") {
            clear()
            return
        }
        val shell = session ?: startSession(directory)
        commandId++
        stopping = false
        running = true
        lastExit = null
        startedAt = System.currentTimeMillis()
        commandStarted = startedAt
        lastOutputAt = startedAt
        commandEnded()
        buffer.appendMessage("\$ $command", LineKind.COMMAND)
        // Some Android terminal guides use paths that don't exist on current devices.
        shell.execute(if (command in OBSOLETE_SDCARD) "cd /storage/emulated/0" else command)
        startTimeout(commandId, timeoutSeconds)
    }

    private fun startTimeout(id: Int, seconds: Int) {
        if (seconds <= 0) return
        main.postDelayed({
            // A command that already ended, or is already being stopped, is left alone.
            if (running && commandId == id && !stopping) {
                buffer.appendMessage("Timed out after ${durationLabel(seconds)}; stopping.", LineKind.ERROR)
                stop()
            }
        }, seconds * 1_000L)
    }

    /** Moves to the next time limit. It applies from the next command on. */
    fun cycleTimeout() {
        timeoutSeconds = TIMEOUTS[(TIMEOUTS.indexOf(timeoutSeconds) + 1) % TIMEOUTS.size]
    }

    fun changeDirectory(path: String) = run("cd ${shellQuote(path)}")

    fun goToProject() {
        val project = projectPath ?: return
        val word = shellQuote(project)
        run("cd $word && export PROJECT=$word")
    }

    fun clear() {
        buffer.clear()
        selectedMatch = null
        dismissLinkChoices()
        follow = true
    }

    /** Interrupt the running command: SIGINT, then SIGKILL, then a fresh shell. A second tap skips ahead. */
    fun stop() {
        val shell = session ?: return
        if (!running) return
        if (stopping) {
            restart("Stopped. Shell restarted; variables were reset.")
            return
        }
        stopping = true
        val id = commandId
        fun stillRunning() = running && commandId == id && session === shell

        worker.execute {
            val children = ProcessTree.descendants(shell.pid)
            children.forEach { Process.sendSignal(it, SIGINT) }
            main.post {
                if (!stillRunning()) return@post
                if (children.isEmpty()) {
                    // A loop made only of shell built-ins has no child to signal.
                    restart("Stopped. Shell restarted; variables were reset.")
                    return@post
                }
                main.postDelayed({
                    if (!stillRunning()) return@postDelayed
                    worker.execute { ProcessTree.descendants(shell.pid).forEach { Process.killProcess(it) } }
                    main.postDelayed({
                        if (stillRunning()) restart("Stopped. Shell restarted; variables were reset.")
                    }, 900L)
                }, 700L)
            }
        }
    }

    fun restart(reason: String = "Shell restarted.") {
        endSession()
        lastExit = null
        buffer.endOutput()
        buffer.appendMessage(reason, LineKind.INFO)
        refreshSetup()
        startSession(directory)
    }

    /** Called once, when the tab is closed. */
    fun dispose() {
        dismissLinkChoices()
        full?.close()
        endSession()
        // Work already queued, such as ending the processes, still runs.
        worker.shutdown()
        linkWorker.shutdown()
    }

    fun copyPreferences(from: TerminalController) {
        wrap = from.wrap
        fontSize = from.fontSize
        timeoutSeconds = from.timeoutSeconds
    }

    /** Ends the shell and the processes it started. */
    private fun endSession() {
        val old = session
        session = null
        if (old != null) {
            worker.execute {
                // List the children first: once the shell dies they are re-parented and can't be found.
                val children = ProcessTree.descendants(old.pid)
                old.close()
                children.forEach { Process.killProcess(it) }
            }
        }
        running = false
        stopping = false
        ptyInstallCommand = 0
        commandEnded()
    }

    private fun startSession(requested: String): ShellSession {
        val start = listOfNotNull(requested, projectPath, FALLBACK_DIRECTORY, "/")
            .first { File(it).isDirectory }
        directory = start
        val runtime = shellRuntime()
        lateinit var created: ShellSession
        created = ShellSession(runtime, File(start), environment(), object : ShellSession.Listener {
            override fun onOutput(text: CharSequence) {
                if (session === created) {
                    lastOutputAt = System.currentTimeMillis()
                    buffer.append(text)
                }
            }

            override fun onCommandFinished(exitCode: Int, directory: String) {
                if (session !== created) return
                buffer.endOutput()
                val seconds = (System.currentTimeMillis() - commandStarted) / 1000.0
                val took = String.format(Locale.US, "%.1fs", seconds)
                if (exitCode != 0) {
                    val label = if (exitCode == 130) "interrupted" else "exit $exitCode"
                    buffer.appendMessage("✗ $label · $took", LineKind.ERROR)
                } else if (seconds >= 2) {
                    buffer.appendMessage("✓ $took", LineKind.INFO)
                }
                main.post {
                    if (session !== created) return@post
                    if (directory.isNotEmpty()) this@TerminalController.directory = directory
                    lastExit = exitCode
                    running = false
                    commandEnded()
                    afterCommand(exitCode)
                }
            }

            override fun onExit(exitCode: Int?, error: String?) {
                main.post {
                    val current = session
                    if (current !== created) return@post
                    session = null
                    running = false
                    ptyInstallCommand = 0
                    lastExit = exitCode ?: -1
                    buffer.endOutput()
                    buffer.appendMessage(
                        error ?: "Shell exited ($exitCode). The next command starts a new one.",
                        if (error != null || exitCode != 0) LineKind.ERROR else LineKind.INFO,
                    )
                    if (created.runtime.isBootstrap && created.pid == 0) {
                        // It never got ready. Without this every new shell would fail the same way.
                        bootstrapFailed = true
                        buffer.appendMessage(
                            "bash could not start, so /system/bin/sh is used. Run the command again. " +
                                "Restart tries bash once more.",
                            LineKind.INFO,
                        )
                        startSession(this@TerminalController.directory)
                    }
                }
            }
        })
        session = created
        created.start()
        return created
    }

    private fun shellRuntime(): ShellRuntime =
        (if (bootstrapFailed) null else ShellRuntime.bootstrap(System.getenv("PATH").orEmpty()))
            ?: ShellRuntime.system

    /** The running shell's variables, so that `~`, `$HOME` and its commands resolve as they do in it. */
    private fun shellVariables(): Map<String, String> =
        environment() + (session?.runtime ?: shellRuntime()).environment

    private fun environment(): Map<String, String> {
        val temp = File(System.getProperty("java.io.tmpdir") ?: "/data/local/tmp")
        val home = File(temp.parentFile ?: temp, "files/cat-terminal-home")
        val usableHome = if (home.isDirectory || home.mkdirs()) home else temp
        return buildMap {
            put("HOME", usableHome.path)
            put("TMPDIR", temp.path)
            put("TERM", "xterm-256color")
            projectPath?.let { put("PROJECT", it) }
        }
    }

    // ---- Input line -----------------------------------------------------------------------------------

    fun onInputChange(value: TextFieldValue) {
        if (ctrlArmed && value.text.length == input.text.length + 1 && input.selection.collapsed) {
            val at = value.selection.end - 1
            if (at >= 0 && value.text.removeRange(at, at + 1) == input.text) {
                control(value.text[at])
                return
            }
        }
        if (value.text != input.text) {
            candidates = emptyList()
            historyIndex = -1
        }
        typedHidden = value.text.length > 0 && hideInput
        input = value
    }

    private fun setInput(text: String, cursor: Int) {
        input = TextFieldValue(text, TextRange(cursor))
        candidates = emptyList()
        historyIndex = -1
    }

    private fun replaceInput(text: String) {
        setInput(text, text.length)
    }

    fun toggleCtrl() {
        ctrlArmed = !ctrlArmed
    }

    /** Ctrl + [key]. There is no PTY, so these act on the terminal and its input line, like the shell's own. */
    fun control(key: Char) {
        ctrlArmed = false
        val text = input.text
        val cursor = input.selection.end.coerceIn(0, text.length)
        when (key.lowercaseChar()) {
            'c' -> if (running) stop() else replaceInput("")
            'l' -> clear()
            'f' -> openSearch()
            'a' -> input = input.copy(selection = TextRange(0))
            'e' -> input = input.copy(selection = TextRange(text.length))
            'u' -> setInput(text.substring(cursor), 0)
            'k' -> setInput(text.substring(0, cursor), cursor)
            'w' -> {
                var start = cursor
                while (start > 0 && text[start - 1] == ' ') start--
                while (start > 0 && text[start - 1] != ' ') start--
                setInput(text.removeRange(start, cursor), start)
            }
        }
    }

    /** Backs out one step: from Ctrl, then from the suggestions, then clears the input line. */
    fun escape() {
        when {
            ctrlArmed -> ctrlArmed = false
            candidates.isNotEmpty() -> candidates = emptyList()
            else -> replaceInput("")
        }
    }

    fun useHistory(command: String) = replaceInput(command)

    fun insert(text: String) {
        val value = input
        val start = value.selection.min
        setInput(value.text.replaceRange(start, value.selection.max, text), start + text.length)
    }

    fun moveCursor(delta: Int) {
        val value = input
        var target = (value.selection.end + delta).coerceIn(0, value.text.length)
        // Don't stop between the halves of a surrogate pair.
        if (target > 0 && target < value.text.length && Character.isLowSurrogate(value.text[target])) {
            target = (target + delta).coerceIn(0, value.text.length)
        }
        input = value.copy(selection = TextRange(target))
    }

    fun historyOlder() {
        if (history.isEmpty()) return
        if (historyIndex < 0) historyDraft = input.text
        val index = if (historyIndex < 0) history.lastIndex else (historyIndex - 1).coerceAtLeast(0)
        replaceInput(history[index])
        historyIndex = index
    }

    fun historyNewer() {
        if (historyIndex < 0) return
        val index = historyIndex + 1
        if (index > history.lastIndex) {
            replaceInput(historyDraft)
        } else {
            replaceInput(history[index])
            historyIndex = index
        }
    }

    fun complete() {
        if (running) return
        val value = input
        val cwd = directory
        val variables = shellVariables()
        worker.execute {
            val searchPath = (variables["PATH"] ?: System.getenv("PATH").orEmpty())
                .split(':').filter { it.isNotEmpty() }
            val result = Completer.complete(value.text, value.selection.end, cwd, variables, searchPath)
            main.post {
                // Drop the answer if the user kept typing.
                if (input.text == value.text && input.selection == value.selection) apply(result)
            }
        }
    }

    fun accept(candidate: Candidate) = apply(Completer.accept(input.text, input.selection.end, candidate))

    private fun apply(completion: Completion) {
        setInput(completion.text, completion.cursor)
        candidates = completion.candidates
    }

    // ---- Search ---------------------------------------------------------------------------------------

    fun openSearch() {
        searchOpen = true
        // Output keeps arriving; the screen stays where the reader is.
        follow = false
        selectNewestMatch()
    }

    fun closeSearch() {
        searchOpen = false
        selectedMatch = null
    }

    fun onSearchQueryChange(query: String) {
        if (query == searchQuery) return
        searchQuery = query
        selectNewestMatch()
    }

    private fun selectNewestMatch() {
        selectedMatch = searchMatches.lastOrNull()
        searchJump++
    }

    /** Move [delta] matches: negative is towards older output. Wraps around at both ends. */
    fun moveSearch(delta: Int) {
        val matches = searchMatches
        if (matches.size == 0) return
        selectedMatch = matches[(searchIndex + delta + matches.size) % matches.size]
        searchJump++
    }

    // ---- Links ----------------------------------------------------------------------------------------

    /**
     * Opens the file a link names: first relative to the working directory and the project root, then by
     * searching the whole project. When several files fit, they are offered in [linkChoices].
     */
    fun openLink(context: UiContext, link: FileLink) {
        val cwd = directory
        val project = projectPath
        val variables = shellVariables()
        val request = ++linkRequest
        linkChoices = null
        linkWorker.execute {
            val direct = sequenceOf(cwd, project)
                .filterNotNull()
                .map { Completer.resolve(link.path, it, variables) }
                .firstOrNull { it.isFile }
            val search = when {
                direct != null -> FileSearch(listOf(direct), false)
                project != null -> ProjectFiles.find(File(project), link.path)
                else -> FileSearch(emptyList(), false)
            }
            val paths = search.files.map { it.absoluteFile.normalize().path }
            main.post {
                // A newer tap, or another project, replaces this one.
                if (request != linkRequest || project != projectPath) return@post
                when {
                    paths.size == 0 -> say(
                        if (search.truncated) {
                            "File not found: ${link.path} (the project is too large to search completely)"
                        } else {
                            "File not found: ${link.path}"
                        },
                    )
                    // After a partial search, one hit may not be the only one, so it is offered instead.
                    paths.size == 1 && !search.truncated -> openPath(context, paths[0], link.line, link.column)
                    else -> linkChoices = LinkChoices(link, paths, search.truncated)
                }
            }
        }
    }

    fun chooseLink(context: UiContext, path: String) {
        val choices = linkChoices ?: return
        dismissLinkChoices()
        openPath(context, path, choices.link.line, choices.link.column)
    }

    /** A message for a full terminal tab, whose screen belongs to the shell. */
    var notice by mutableStateOf<String?>(null)

    private fun say(message: String) {
        if (full != null) notice = message else buffer.appendMessage(message, LineKind.INFO)
    }

    fun dismissLinkChoices() {
        linkRequest++
        linkChoices = null
    }

    private fun openPath(context: UiContext, path: String, line: Int, column: Int) {
        val project = projectPath
        if (project == null || !path.startsWith("$project/")) {
            say("Only files in the open project can be opened: $path")
            return
        }
        linkWorker.execute {
            val file = File(path)
            val offset = if (line > 0 && file.length() < MAX_LINKED_FILE) {
                runCatching { FileLinks.offsetOf(file.readText(), line, column) }.getOrDefault(0)
            } else {
                0
            }
            main.post { context.openFile(path, offset) }
        }
    }

    // ---- Preview --------------------------------------------------------------------------------------

    /** Fills the screen with fixed content, for `@Preview`; starts no shell and no threads. */
    fun showSample(project: String) {
        projectPath = project
        directory = "$project/app"
        buffer.appendMessage("\$ ls", LineKind.COMMAND)
        // Whole lines only: the preview interpreter can't run the character-level parser behind `append`.
        buffer.appendMessage("build  module.toml  src", LineKind.OUTPUT)
        buffer.appendMessage("\$ cat src/Missing.kt", LineKind.COMMAND)
        buffer.appendMessage("cat: src/Missing.kt: No such file or directory", LineKind.OUTPUT)
        buffer.appendMessage("✗ exit 1 · 0.0s", LineKind.ERROR)
        history.add("ls")
        lastExit = 1
        snapshot = buffer.snapshot()
    }

    companion object {
        // One installation for the whole IDE: two at once would write over each other.
        private var setupStatus by mutableStateOf<SetupStatus?>(null)
        private val installCancelled = AtomicBoolean()

        private const val FALLBACK_DIRECTORY = "/storage/emulated/0"
        private const val APP_FILES = "/data/data/com.tyron.code/files"
        private const val FRAME_MILLIS = 50L
        private const val MAX_HISTORY = 200
        private const val MAX_LINKED_FILE = 4L * 1024 * 1024
        private const val SIGINT = 2
        private const val SELECTABLE_LINES = 600
        /** A prompt still waiting for its answer, such as `Password:` or `Enter passphrase for key 'x':`. */
        private val SECRET_PROMPT = Regex(
            "(password|passphrase|passcode|token|secret|api[ _-]?key|\\bpin\\b)[^:?]{0,80}[:?]\\s*$",
            RegexOption.IGNORE_CASE,
        )
        private val TIMEOUTS = listOf(0, 30, 60, 300, 600)

        fun durationLabel(seconds: Int): String = if (seconds < 60) "${seconds}s" else "${seconds / 60}m"
        private val OBSOLETE_SDCARD = setOf("cd /storage/sdcard", "cd storage/sdcard", "cd /sdcard")
    }
}
