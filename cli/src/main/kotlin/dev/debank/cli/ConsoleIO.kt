package dev.debank.cli

import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.PrintStream

/** Terminal input/output. Secrets are read without echo when a console is attached. */
class ConsoleIO(
    private val console: java.io.Console? = System.console(),
    private val input: BufferedReader = BufferedReader(InputStreamReader(System.`in`)),
    private val out: PrintStream = System.out,
) {
    fun hasConsole(): Boolean = console != null

    /** Read a secret (OTP/password/PIN/code) from the console, falling back to stdin. */
    fun readSecret(prompt: String): String {
        out.print(prompt)
        out.flush()
        val attached = console
        if (attached != null) {
            val chars = attached.readPassword()
                ?: throw CliException("no input for prompt", 1)
            return String(chars)
        }
        val line = input.readLine() ?: throw CliException("no input for prompt", 1)
        return line
    }

    /** Read a non-secret line from the console, falling back to stdin. */
    fun readLine(prompt: String): String {
        out.print(prompt)
        out.flush()
        val attached = console
        if (attached != null) {
            return attached.readLine() ?: throw CliException("no input for prompt", 1)
        }
        return input.readLine() ?: throw CliException("no input for prompt", 1)
    }
}
