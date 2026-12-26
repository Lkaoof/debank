package dev.debank.app.feature.receipts

import android.app.Activity
import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object ReceiptActions {
    private const val MIME_PDF = "application/pdf"
    private const val MAX_DISPLAY_NAME_BASE = 80
    private const val DEFAULT_PDF_NAME = "document.pdf"
    private const val SHARED_DIR_NAME = "shared"

    private val sharedLock = Any()

    suspend fun open(context: Context, file: File, displayName: String? = null): Result<Unit> {
        val safeName = sanitizePdfName(displayName, file.name)
        val shared = withContext(Dispatchers.IO) { sharedFile(file, safeName) }
        return withContext(Dispatchers.Main.immediate) {
            runCatching {
                val uri = fileUri(context, shared)
                val intent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, MIME_PDF)
                    putExtra(Intent.EXTRA_TITLE, safeName)
                    clipData = ClipData.newUri(context.contentResolver, safeName, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    if (context !is Activity) {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                }
                context.startActivity(intent)
            }.recoverCatching { error ->
                throw IllegalStateException(
                    if (error is android.content.ActivityNotFoundException) {
                        "Не найдено приложение для просмотра PDF"
                    } else {
                        "Не удалось открыть PDF"
                    },
                    error,
                )
            }
        }
    }

    suspend fun share(context: Context, file: File, displayName: String? = null): Result<Unit> {
        val safeName = sanitizePdfName(displayName, file.name)
        val shared = withContext(Dispatchers.IO) { sharedFile(file, safeName) }
        return withContext(Dispatchers.Main.immediate) {
            runCatching {
                val uri = fileUri(context, shared)
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = MIME_PDF
                    putExtra(Intent.EXTRA_STREAM, uri)
                    putExtra(Intent.EXTRA_TITLE, safeName)
                    clipData = ClipData.newUri(context.contentResolver, safeName, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                val chooser = Intent.createChooser(send, safeName).apply {
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    if (context !is Activity) {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                }
                context.startActivity(chooser)
            }.recoverCatching { error ->
                throw IllegalStateException(
                    if (error is android.content.ActivityNotFoundException) {
                        "Не найдено приложение для отправки PDF"
                    } else {
                        "Не удалось поделиться PDF"
                    },
                    error,
                )
            }
        }
    }

    suspend fun saveToDownloads(
        context: Context,
        file: File,
        displayName: String? = null,
    ): Result<String> =
        withContext(Dispatchers.IO) {
            val resolver = context.contentResolver
            val safeName = sanitizePdfName(displayName, file.name)
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, safeName)
                put(MediaStore.MediaColumns.MIME_TYPE, MIME_PDF)
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            var uri: Uri? = null
            try {
                uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: return@withContext Result.failure(
                        IOException("Не удалось сохранить PDF в Загрузки"),
                    )
                val output = resolver.openOutputStream(uri)
                    ?: throw IOException("Не удалось открыть файл для записи")
                output.use { out ->
                    file.inputStream().use { input -> input.copyTo(out) }
                }
                val done = ContentValues().apply {
                    put(MediaStore.MediaColumns.IS_PENDING, 0)
                }
                resolver.update(uri, done, null, null)
                val savedName = queryDisplayName(resolver, uri) ?: safeName
                Result.success(savedName)
            } catch (e: CancellationException) {
                if (uri != null) {
                    try {
                        resolver.delete(uri, null, null)
                    } catch (_: Exception) {
                    }
                }
                throw e
            } catch (e: Exception) {
                if (uri != null) {
                    try {
                        resolver.delete(uri, null, null)
                    } catch (_: Exception) {
                    }
                }
                Result.failure(e)
            }
        }

    /**
     * Copies [file] to a per-parent `shared/` directory under its sanitized
     * display name for FileProvider sharing. The directory is cleared on each
     * call so aliases never accumulate; on failure the original cached file is
     * used instead.
     */
    private fun sharedFile(file: File, safeName: String): File {
        synchronized(sharedLock) {
            return try {
                val parent = file.parentFile ?: return file
                val sharedDir = File(parent, SHARED_DIR_NAME)
                if (sharedDir.exists()) {
                    if (sharedDir.isDirectory) {
                        sharedDir.listFiles()?.forEach { it.deleteRecursively() }
                    } else {
                        sharedDir.delete()
                    }
                }
                if (!sharedDir.isDirectory && !sharedDir.mkdirs()) return file
                val target = File(sharedDir, safeName)
                if (target.canonicalFile == file.canonicalFile) return file
                file.copyTo(target, overwrite = true)
                target
            } catch (_: Exception) {
                file
            }
        }
    }

    private fun queryDisplayName(resolver: android.content.ContentResolver, uri: Uri): String? =
        try {
            resolver.query(
                uri,
                arrayOf(MediaStore.MediaColumns.DISPLAY_NAME),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }?.takeIf { it.isNotBlank() }
        } catch (_: Exception) {
            null
        }

    private fun sanitizePdfName(displayName: String?, fallback: String): String {
        fun clean(raw: String): String {
            val leaf = raw.substringAfterLast('/').substringAfterLast('\\')
            val safe = buildString {
                for (ch in leaf) {
                    when {
                        ch.code < 0x20 || ch.code == 0x7F -> Unit
                        isAllowedPdfNameChar(ch) -> append(ch)
                        else -> append('_')
                    }
                }
            }.trim()
            if (safe.isBlank()) return ""
            val withoutExt = if (safe.endsWith(".pdf", ignoreCase = true)) {
                safe.dropLast(4)
            } else {
                safe
            }
            val base = withoutExt
                .trim()
                .trim('.', ' ')
                .take(MAX_DISPLAY_NAME_BASE)
                .trim()
                .trim('.', ' ')
            if (base.isBlank()) return ""
            return "$base.pdf"
        }
        clean(displayName.orEmpty()).takeIf { it.isNotEmpty() }?.let { return it }
        return clean(fallback).takeIf { it.isNotEmpty() } ?: DEFAULT_PDF_NAME
    }

    private fun isAllowedPdfNameChar(ch: Char): Boolean =
        ch in 'A'..'Z' ||
            ch in 'a'..'z' ||
            ch in 'А'..'Я' ||
            ch in 'а'..'я' ||
            ch == 'Ё' ||
            ch == 'ё' ||
            ch in '0'..'9' ||
            ch == '_' ||
            ch == '-' ||
            ch == '.' ||
            ch == '(' ||
            ch == ')' ||
            ch == ' '

    private fun fileUri(context: Context, file: File): Uri =
        FileProvider.getUriForFile(context, "${context.packageName}.files", file)
}
