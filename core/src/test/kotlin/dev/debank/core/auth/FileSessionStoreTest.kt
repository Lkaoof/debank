package dev.debank.core.auth

import com.google.common.truth.Truth.assertThat
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class FileSessionStoreTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `missing file loads as null`() {
        val path = tempFolder.root.toPath().resolve("nested/session.json")
        val store = FileSessionStore(path)
        assertThat(runBlocking { store.load() }).isNull()
        assertThat(Files.exists(path)).isFalse()
    }

    @Test
    fun `round trips state with owner-only file mode`() {
        val path = tempFolder.root.toPath().resolve("nested/session.json")
        val store = FileSessionStore(path)
        val state = testState(now = 123.5)
        runBlocking { store.save(state) }

        assertThat(Files.exists(path)).isTrue()
        assertThat(PosixFilePermissions.toString(Files.getPosixFilePermissions(path))).isEqualTo("rw-------")
        assertThat(String(Files.readAllBytes(path), Charsets.UTF_8)).contains("\"device_id\"")
        assertThat(runBlocking { store.load() }).isEqualTo(state)
    }

    @Test
    fun `overwrites atomically and leaves no temp files`() {
        val dir = tempFolder.root.toPath().resolve("nested")
        val path = dir.resolve("session.json")
        val store = FileSessionStore(path)
        val first = testState(now = 1.0)
        val second = testState(now = 2.0).copy(accessToken = "access-new", refreshToken = "refresh-new")
        runBlocking {
            store.save(first)
            store.save(second)
        }
        assertThat(runBlocking { store.load() }).isEqualTo(second)
        val stream = Files.list(dir)
        val entries = try {
            stream.toList()
        } finally {
            stream.close()
        }
        assertThat(entries).containsExactly(path)
        assertThat(PosixFilePermissions.toString(Files.getPosixFilePermissions(path))).isEqualTo("rw-------")
    }

    @Test
    fun `clear removes session and any leftover temp files`() {
        val dir = tempFolder.root.toPath().resolve("nested")
        val path = dir.resolve("session.json")
        val store = FileSessionStore(path)
        runBlocking { store.save(testState(now = 1.0)) }
        Files.writeString(dir.resolve("session.json.stale.tmp"), "partial")
        runBlocking { store.clear() }
        assertThat(Files.exists(path)).isFalse()
        assertThat(runBlocking { store.load() }).isNull()
        val stream = Files.list(dir)
        val entries = try {
            stream.toList()
        } finally {
            stream.close()
        }
        assertThat(entries).isEmpty()
    }
}
