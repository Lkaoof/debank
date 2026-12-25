package dev.debank.core.auth

import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.nio.file.attribute.PosixFilePermissions
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

interface SessionStore {
    suspend fun load(): SessionState?
    suspend fun save(state: SessionState)

    /** Local-only logout: remove persisted session material. */
    suspend fun clear() {}
}

class MemorySessionStore(var state: SessionState? = null) : SessionStore {
    override suspend fun load(): SessionState? = state

    override suspend fun save(state: SessionState) {
        this.state = state
    }

    override suspend fun clear() {
        state = null
    }
}

/** JSON session file readable only by its owner (0600), replaced atomically on save. */
class FileSessionStore(val path: Path) : SessionStore {
    override suspend fun load(): SessionState? = withContext(Dispatchers.IO) {
        try {
            if (!Files.exists(path)) return@withContext null
            val text = String(Files.readAllBytes(path), Charsets.UTF_8)
            SessionState.fromStorageJson(text)
        } catch (_: NoSuchFileException) {
            null
        }
    }

    override suspend fun save(state: SessionState) = withContext(Dispatchers.IO) {
        write(state)
    }

    override suspend fun clear() = withContext(Dispatchers.IO) {
        try {
            Files.deleteIfExists(path)
        } catch (_: java.io.IOException) {
        }
        val parent = path.toAbsolutePath().parent ?: return@withContext
        if (!Files.isDirectory(parent)) return@withContext
        val prefix = "${path.fileName}."
        try {
            Files.newDirectoryStream(parent).use { entries ->
                for (entry in entries) {
                    val name = entry.fileName.toString()
                    if (name.startsWith(prefix) && name.endsWith(".tmp")) {
                        try {
                            Files.deleteIfExists(entry)
                        } catch (_: java.io.IOException) {
                        }
                    }
                }
            }
        } catch (_: java.io.IOException) {
        }
    }

    private fun write(state: SessionState) {
        val absolute = path.toAbsolutePath()
        absolute.parent?.let { Files.createDirectories(it) }
        val tmp = path.resolveSibling("${path.fileName}.${UUID.randomUUID()}.tmp")
        try {
            Files.deleteIfExists(tmp)
            try {
                Files.createFile(
                    tmp,
                    PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")),
                )
            } catch (_: UnsupportedOperationException) {
                Files.createFile(tmp)
            }
            val bytes = state.toStorageJson().toByteArray(Charsets.UTF_8)
            FileChannel.open(tmp, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING).use { channel ->
                val buffer = ByteBuffer.wrap(bytes)
                while (buffer.hasRemaining()) {
                    channel.write(buffer)
                }
                channel.force(true)
            }
            try {
                Files.move(
                    tmp,
                    path,
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING,
                )
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING)
            }
            try {
                Files.setPosixFilePermissions(path, PosixFilePermissions.fromString("rw-------"))
            } catch (_: UnsupportedOperationException) {
            }
        } catch (e: Throwable) {
            try {
                Files.deleteIfExists(tmp)
            } catch (_: Exception) {
            }
            throw e
        }
    }
}
