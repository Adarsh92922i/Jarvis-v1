package com.example.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStreamReader

data class DecodedAttachmentResult(
    val displayName: String,
    val mimeType: String,
    val bitmaps: List<Bitmap> = emptyList(),
    val extractedText: String? = null
)

object DocumentAttachmentHelper {

    suspend fun decodeUri(context: Context, uri: Uri): DecodedAttachmentResult? = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val mime = resolver.getType(uri).orEmpty().lowercase()
        val displayName = resolveDisplayName(context, uri)
        val lowerName = displayName.lowercase()

        when {
            mime.startsWith("image/") -> {
                val bmp = ImageStorageHelper.decodeScaledBitmap(context, uri) ?: return@withContext null
                DecodedAttachmentResult(
                    displayName = displayName,
                    mimeType = mime.ifBlank { "image/*" },
                    bitmaps = listOf(bmp)
                )
            }
            mime == "application/pdf" || lowerName.endsWith(".pdf") -> {
                val pages = renderPdfPages(context, uri, maxPages = 4)
                if (pages.isEmpty()) return@withContext null
                DecodedAttachmentResult(
                    displayName = displayName,
                    mimeType = "application/pdf",
                    bitmaps = pages
                )
            }
            else -> {
                val text = readTextSafely(context, uri)
                if (text != null) {
                    DecodedAttachmentResult(
                        displayName = displayName,
                        mimeType = mime.ifBlank { "text/plain" },
                        extractedText = text
                    )
                } else {
                    // Fallback attempt as image
                    val bmp = ImageStorageHelper.decodeScaledBitmap(context, uri)
                    if (bmp != null) {
                        DecodedAttachmentResult(
                            displayName = displayName,
                            mimeType = "image/*",
                            bitmaps = listOf(bmp)
                        )
                    } else null
                }
            }
        }
    }

    private fun resolveDisplayName(context: Context, uri: Uri): String {
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0) {
                            val name = cursor.getString(idx)
                            if (!name.isNullOrBlank()) return name
                        }
                    }
                }
        }
        return uri.lastPathSegment?.substringAfterLast('/')?.ifBlank { "Attachment" } ?: "Attachment"
    }

    private fun renderPdfPages(context: Context, uri: Uri, maxPages: Int): List<Bitmap> {
        val pages = mutableListOf<Bitmap>()
        runCatching {
            context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    val count = minOf(renderer.pageCount, maxPages)
                    for (i in 0 until count) {
                        renderer.openPage(i).use { page ->
                            val scale = (1080f / page.width.coerceAtLeast(1)).coerceIn(0.6f, 2.0f)
                            val w = (page.width * scale).toInt().coerceIn(320, 1440)
                            val h = (page.height * scale).toInt().coerceIn(320, 2048)
                            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                            Canvas(bmp).drawColor(Color.WHITE)
                            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            pages.add(bmp)
                        }
                    }
                }
            }
        }
        return pages
    }

    private fun readTextSafely(context: Context, uri: Uri): String? {
        return runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { reader ->
                    val sb = StringBuilder()
                    val buf = CharArray(2048)
                    while (sb.length < 24_000) {
                        val read = reader.read(buf)
                        if (read <= 0) break
                        sb.append(buf, 0, read)
                    }
                    val content = sb.toString()
                    // Reject binary blobs containing many null bytes
                    if (content.count { it == '\u0000' } > 4) return@runCatching null
                    content.trim().takeIf { it.isNotBlank() }
                }
            }
        }.getOrNull()
    }
}
