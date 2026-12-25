package dev.debank.cli

import java.nio.file.Path
import java.nio.file.Paths

/** Bad command line: printed with exit code 2. */
class UsageException(message: String) : RuntimeException(message)

/** Runtime failure that is not a core TBankException: printed with [exitCode]. */
class CliException(message: String, val exitCode: Int = 1) : RuntimeException(message)

data class CommandSpec(
    val name: String,
    val summary: String,
    val usage: String,
    val valueOptions: Set<String>,
    val flags: Set<String> = emptySet(),
    val required: Set<String> = emptySet(),
    val repeatable: Set<String> = emptySet(),
)

class ParsedCommand(
    val name: String,
    private val values: Map<String, List<String>>,
    val flags: Set<String>,
) {
    fun value(name: String): String? = values[name]?.lastOrNull()

    fun require(name: String): String =
        value(name) ?: throw UsageException("missing required option --$name")

    fun all(name: String): List<String> = values[name] ?: emptyList()

    fun flag(name: String): Boolean = name in flags
}

object CliArgs {
    const val DEFAULT_SESSION = "~/.config/debank/session.json"

    val specs: List<CommandSpec> = listOf(
        CommandSpec(
            name = "login",
            summary = "Log in by phone (interactive; secrets are read from the terminal)",
            usage = "login --phone +7XXXXXXXXXX",
            valueOptions = setOf("phone"),
            required = setOf("phone"),
        ),
        CommandSpec(
            name = "status",
            summary = "Show session status (never prints tokens or cookies)",
            usage = "status",
            valueOptions = emptySet(),
        ),
        CommandSpec(
            name = "accounts",
            summary = "List accounts with balances and masked cards",
            usage = "accounts",
            valueOptions = emptySet(),
        ),
        CommandSpec(
            name = "operations",
            summary = "List operations for the last N days (default 30)",
            usage = "operations [--days N]",
            valueOptions = setOf("days"),
        ),
        CommandSpec(
            name = "receipt",
            summary = "Download a payment receipt PDF",
            usage = "receipt --payment-id ID --out FILE",
            valueOptions = setOf("payment-id", "out"),
            required = setOf("payment-id", "out"),
        ),
        CommandSpec(
            name = "resolve-phone",
            summary = "List transfer recipients for a phone number",
            usage = "resolve-phone --phone +7XXXXXXXXXX",
            valueOptions = setOf("phone"),
            required = setOf("phone"),
        ),
        CommandSpec(
            name = "qr-resolve",
            summary = "Resolve a GOST payment QR (read-only)",
            usage = "qr-resolve --qr TEXT | --qr-file FILE",
            valueOptions = setOf("qr", "qr-file"),
        ),
        CommandSpec(
            name = "pay-phone",
            summary = "Pay by phone via T-Bank/SBP (prints summary, executes only with --yes)",
            usage = "pay-phone --phone +7XXXXXXXXXX --amount 1.00 [--account ACC] " +
                "[--bank INDEX|POINTER_LINK_ID] [--message TEXT] [--key KEY] [--yes]",
            valueOptions = setOf("phone", "amount", "account", "bank", "message", "key"),
            flags = setOf("yes"),
            required = setOf("phone", "amount"),
        ),
        CommandSpec(
            name = "pay-qr",
            summary = "Pay by GOST R 56042-2014 payment QR (prints summary, executes only with --yes)",
            usage = "pay-qr --qr TEXT|--qr-file FILE [--amount 1.00] [--account ACC] " +
                "[--comment TEXT] [--nds 322|323] [--field k=v ...] [--provider ID] " +
                "[--group G] [--key KEY] [--yes]",
            valueOptions = setOf(
                "qr", "qr-file", "amount", "account", "comment", "nds",
                "field", "provider", "group", "key",
            ),
            flags = setOf("yes"),
            repeatable = setOf("field"),
        ),
        CommandSpec(
            name = "pay-retry",
            summary = "Resend a stored payment with the same idempotency key (alias: reconcile)",
            usage = "pay-retry --key KEY [--yes]",
            valueOptions = setOf("key"),
            flags = setOf("yes"),
            required = setOf("key"),
        ),
        CommandSpec(
            name = "logout",
            summary = "Delete the stored session file",
            usage = "logout",
            valueOptions = emptySet(),
        ),
    )

    private val aliases = mapOf("reconcile" to "pay-retry")

    /** Returns null when help was requested. */
    fun parse(args: Array<String>): ParsedCommand? {
        if (args.isEmpty()) throw UsageException("no command given")
        var session: String? = null
        var i = 0
        while (i < args.size) {
            val tok = args[i]
            if (tok == "--help" || tok == "-h") return null
            if (tok == "--session") {
                if (i + 1 >= args.size) throw UsageException("--session requires a value")
                session = args[i + 1]
                i += 2
            } else if (tok.startsWith("--session=")) {
                session = tok.substringAfter("=")
                i++
            } else if (tok.startsWith("-")) {
                throw UsageException("unknown option '$tok' before command")
            } else {
                break
            }
        }
        if (i >= args.size) throw UsageException("no command given")
        val rawCommand = args[i]
        i++
        if (rawCommand == "help") return null
        val commandName = aliases[rawCommand] ?: rawCommand
        val spec = specs.firstOrNull { it.name == commandName }
            ?: throw UsageException("unknown command '$rawCommand'")

        val values = LinkedHashMap<String, MutableList<String>>()
        val flags = LinkedHashSet<String>()
        while (i < args.size) {
            val tok = args[i]
            if (tok == "--help" || tok == "-h") return null
            if (!tok.startsWith("--")) throw UsageException("unexpected argument '$tok'")
            val eq = tok.indexOf('=')
            val name = if (eq >= 0) tok.substring(2, eq) else tok.substring(2)
            val inline = if (eq >= 0) tok.substring(eq + 1) else null
            if (name in spec.flags) {
                if (inline != null) throw UsageException("--$name does not take a value")
                flags.add(name)
                i++
            } else if (name in spec.valueOptions || name == "session") {
                val value = if (inline != null) {
                    i++
                    inline
                } else {
                    if (i + 1 >= args.size) throw UsageException("--$name requires a value")
                    val next = args[i + 1]
                    i += 2
                    next
                }
                if (name == "session") {
                    session = value
                } else if (name in spec.repeatable) {
                    values.getOrPut(name) { mutableListOf() }.add(value)
                } else {
                    values[name] = mutableListOf(value)
                }
            } else {
                throw UsageException("unknown option '--$name' for '$commandName'")
            }
        }
        for (required in spec.required) {
            if (values[required].isNullOrEmpty()) {
                throw UsageException("missing required option --$required")
            }
        }
        if (session != null) values["session"] = mutableListOf(session)
        return ParsedCommand(commandName, values, flags)
    }

    fun resolveSessionPath(parsed: ParsedCommand): Path {
        val raw = parsed.value("session") ?: DEFAULT_SESSION
        val home = System.getProperty("user.home") ?: "."
        val expanded = when {
            raw == "~" -> home
            raw.startsWith("~/") -> home + raw.substring(1)
            else -> raw
        }
        return Paths.get(expanded).toAbsolutePath().normalize()
    }

    fun attemptsPath(sessionPath: Path): Path =
        sessionPath.resolveSibling(sessionPath.fileName.toString() + ".attempts.json")

    fun usage(): String = buildString {
        appendLine("Usage: debank [--session PATH] <command> [options]")
        appendLine()
        appendLine("Global options:")
        appendLine("  --session PATH   Session file (default $DEFAULT_SESSION); attempts are stored")
        appendLine("                   next to it as <session>.attempts.json")
        appendLine("  --help, -h       Show this help and exit")
        appendLine()
        appendLine("Commands:")
        for (spec in specs) {
            appendLine("  ${spec.usage}")
            appendLine("      ${spec.summary}")
        }
        appendLine()
        appendLine("Secrets (OTP, password, PIN, confirmation code) are read interactively and")
        appendLine("never accepted as command-line flags. Payments never auto-retry; use")
        appendLine("pay-retry --key KEY --yes after an outcome-unknown payment.")
    }.trimEnd()
}
