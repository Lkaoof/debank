package dev.debank.cli

import dev.debank.core.auth.FileSessionStore
import dev.debank.core.client.TBankClient
import dev.debank.core.errors.TBankException
import dev.debank.core.transport.OkHttpEngine
import dev.debank.core.transport.RateLimiter
import dev.debank.core.transport.Redact
import kotlinx.coroutines.runBlocking
import kotlin.system.exitProcess

fun main(args: Array<String>) {
    exitProcess(runCli(args))
}

fun runCli(args: Array<String>): Int {
    val parsed = try {
        CliArgs.parse(args)
    } catch (e: UsageException) {
        System.err.println("error: ${e.message}")
        System.err.println("Run 'debank --help' for usage.")
        return 2
    }
    if (parsed == null) {
        println(CliArgs.usage())
        return 0
    }
    val sessionPath = CliArgs.resolveSessionPath(parsed)
    val attemptsPath = CliArgs.attemptsPath(sessionPath)
    val io = ConsoleIO()
    val client = TBankClient(
        transport = OkHttpEngine(rateLimiter = RateLimiter()),
        store = FileSessionStore(sessionPath),
    )
    return try {
        runBlocking {
            client.load()
            val commands = Commands(client, io, AttemptsStore(attemptsPath), sessionPath)
            commands.dispatch(parsed)
        }
    } catch (e: UsageException) {
        System.err.println("error: ${e.message}")
        System.err.println("Run 'debank --help' for usage.")
        2
    } catch (e: CliException) {
        System.err.println("error: ${Redact.redact(e.message ?: "failed")}")
        e.exitCode
    } catch (e: TBankException) {
        System.err.println("error: ${Redact.redact(readableError(e))}")
        1
    } catch (e: Exception) {
        System.err.println("error: ${Redact.redact(e.message ?: e.javaClass.simpleName)}")
        1
    } finally {
        client.close()
    }
}

fun readableError(error: Throwable): String {
    val message = error.message?.takeIf { it.isNotBlank() }
    return message ?: error.javaClass.simpleName
}
