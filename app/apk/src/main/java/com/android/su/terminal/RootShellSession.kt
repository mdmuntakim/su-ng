package com.android.su.terminal

import com.topjohnwu.superuser.Shell
import timber.log.Timber
import java.io.OutputStream
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/**
 * An interactive root shell attached to a real PTY (via busybox `script`).
 *
 * Unlike [runSuCommand], this keeps stdin open so the user can type into the
 * shell. Output is streamed into a [TerminalEmulator], which gives full ANSI /
 * 256-colour / cursor handling and scrollback.
 */
class RootShellSession(
    private val emulator: TerminalEmulator,
    private val columns: Int = 120,
    private val rows: Int = 40,
) {
    private val closed = AtomicBoolean(false)

    @Volatile
    private var process: Process? = null

    @Volatile
    private var writer: OutputStream? = null

    private val busyboxPath: String by lazy {
        runCatching {
            Shell.cmd("readlink /proc/self/exe").exec().out.firstOrNull()
        }.getOrNull() ?: "/data/adb/magisk/busybox"
    }

    fun start() {
        thread(name = "root-shell", isDaemon = true) {
            try {
                val inner = buildString {
                    append("stty cols $columns rows $rows 2>/dev/null; ")
                    append("export TERM=xterm-256color HOME=/ ")
                    append("PS1='\\u@\\h:\\w# '; ")
                    append("exec /system/bin/sh -i")
                }
                val script = "$busyboxPath script -q -c ${inner.shellQuoted()} /dev/null"
                val p = ProcessBuilder("su", "-c", script)
                    .redirectErrorStream(true)
                    .start()
                process = p
                writer = p.outputStream

                emulator.appendLineOnMain(
                    "\u001b[32mroot shell\u001b[0m @ localhost — " +
                        "type \u001b[1mexit\u001b[0m to close"
                )

                val buffer = ByteArray(8192)
                p.inputStream.use { input ->
                    while (!closed.get()) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        emulator.appendOnMain(buffer.copyOf(n), n)
                    }
                }
                val code = p.waitFor()
                if (!closed.get()) {
                    emulator.appendLineOnMain("\r\n[process exited: $code]")
                }
            } catch (e: Exception) {
                Timber.e(e, "root shell failed")
                emulator.appendLineOnMain("! Unable to start root shell: ${e.message}")
            }
        }
    }

    fun write(bytes: ByteArray) {
        if (closed.get()) return
        try {
            writer?.apply {
                write(bytes)
                flush()
            }
        } catch (e: Exception) {
            Timber.w(e, "root shell write failed")
        }
    }

    fun write(text: String) = write(text.toByteArray(Charsets.UTF_8))

    fun close() {
        if (!closed.compareAndSet(false, true)) return
        runCatching {
            writer?.apply {
                write("exit\r".toByteArray(Charsets.UTF_8))
                flush()
            }
        }
        runCatching { process?.destroy() }
    }
}
