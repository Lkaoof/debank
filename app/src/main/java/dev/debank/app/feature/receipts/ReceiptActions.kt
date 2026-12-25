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

    fun open(context: Context, file: File): Result<Unit> = runCatching {
        val uri = fileUri(context, file)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, MIME_PDF)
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

    fun share(context: Context, file: File): Result<Unit> = runCatching {
        val uri = fileUri(context, file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = MIME_PDF
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newUri(context.contentResolver, file.name, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(send, null).apply {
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

    suspend fun saveToDownloads(context: Context, file: File): Result<String> =
        withContext(Dispatchers.IO) {
            val resolver = context.contentResolver
            val displayName = file.name
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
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
                Result.success(displayName)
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

    private fun fileUri(context: Context, file: File): Uri =
        FileProvider.getUriForFile(context, "${context.packageName}.files", file)
}
