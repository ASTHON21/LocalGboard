// File: app/src/main/java/com/localime/app/data/ClipboardStore.kt
package com.localime.app.data

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import java.io.File
import java.io.FileOutputStream

/**
 * Safe offline clipboard capture & thumbnail manager.
 *
 * - Skips clips marked sensitive (API 33+ EXTRA_IS_SENSITIVE)
 * - Scales copied images down to lightweight PNG thumbnails inside filesDir/clip_images
 * - Never touches external storage or network
 * - Purges unpinned items and their thumbnail files after 1 hour
 */
object ClipboardStore {

    private const val IMAGE_DIR_NAME = "clip_images"
    private const val MAX_THUMB_DIM_PX = 360
    private const val MAX_SOURCE_IMAGE_BYTES = 12L * 1024L * 1024L

    fun getImageDir(context: Context): File {
        return File(context.applicationContext.filesDir, IMAGE_DIR_NAME).apply {
            if (!exists()) mkdirs()
        }
    }

    fun captureCurrentPrimaryClip(
        context: Context,
        dbHelper: ImeDatabaseHelper
    ): Boolean {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            ?: return false
        val clip = try {
            cm.primaryClip
        } catch (_: SecurityException) {
            return false
        } ?: return false

        val desc = clip.description ?: return false
        if (isSensitiveClip(desc)) return false
        if (clip.itemCount <= 0) return false

        val item = clip.getItemAt(0) ?: return false

        // 1. Check image URI first (e.g. screenshot or copied photo)
        val uri = item.uri
        if (uri != null && isImageUri(context, desc, uri)) {
            val savedPath = saveThumbnailFromUri(context, uri)
            if (savedPath != null) {
                val label = desc.label?.toString()?.takeIf { it.isNotBlank() } ?: "截图/图片"
                dbHelper.saveClipboardImage(savedPath, label)
                return true
            }
        }

        // 2. Plain text clip
        val text = try {
            item.coerceToText(context)?.toString()
        } catch (_: Exception) {
            null
        }
        val cleanText = text?.let { DictSanitizer.sanitizeClipboardText(it) } ?: return false
        if (cleanText.isBlank()) return false

        dbHelper.saveClipboardText(cleanText)
        return true
    }

    fun isSensitiveClip(desc: ClipDescription): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val extras = desc.extras
            if (extras != null && extras.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE, false)) {
                return true
            }
        }
        return false
    }

    fun deleteImageFileQuietly(path: String?) {
        if (path.isNullOrBlank()) return
        try {
            val file = File(path)
            if (file.exists()) file.delete()
        } catch (_: Exception) {
            // Best-effort local cleanup
        }
    }

    private fun isImageUri(context: Context, desc: ClipDescription, uri: Uri): Boolean {
        if (desc.hasMimeType("image/*")) return true
        val resolved = try {
            context.contentResolver.getType(uri)
        } catch (_: Exception) {
            null
        }
        return resolved?.startsWith("image/") == true
    }

    private fun saveThumbnailFromUri(context: Context, uri: Uri): String? {
        return try {
            val resolver = context.contentResolver
            val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, boundsOpts)
            } ?: return null

            val srcW = boundsOpts.outWidth
            val srcH = boundsOpts.outHeight
            if (srcW <= 0 || srcH <= 0 || srcW > 12_000 || srcH > 12_000) return null

            val fdLength = try {
                resolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L
            } catch (_: Exception) {
                -1L
            }
            if (fdLength > MAX_SOURCE_IMAGE_BYTES) return null

            var sampleSize = 1
            while (maxOf(srcW / sampleSize, srcH / sampleSize) > MAX_THUMB_DIM_PX * 2) {
                sampleSize *= 2
            }

            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.RGB_565
            }
            val decoded = resolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, decodeOpts)
            } ?: return null

            val maxDim = maxOf(decoded.width, decoded.height)
            val finalBitmap = if (maxDim > MAX_THUMB_DIM_PX) {
                val scale = MAX_THUMB_DIM_PX.toFloat() / maxDim.toFloat()
                val dstW = (decoded.width * scale).toInt().coerceAtLeast(1)
                val dstH = (decoded.height * scale).toInt().coerceAtLeast(1)
                Bitmap.createScaledBitmap(decoded, dstW, dstH, true).also {
                    if (it !== decoded) decoded.recycle()
                }
            } else {
                decoded
            }

            val outFile = File(
                getImageDir(context),
                "clip_${System.currentTimeMillis()}_${System.nanoTime() and 0xFFFF}.png"
            )
            FileOutputStream(outFile).use { fos ->
                finalBitmap.compress(Bitmap.CompressFormat.PNG, 90, fos)
                fos.flush()
            }
            finalBitmap.recycle()
            outFile.absolutePath
        } catch (_: Exception) {
            null
        }
    }

    fun copyTextToSystemClipboard(context: Context, text: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        cm.setPrimaryClip(ClipData.newPlainText("LocalGboard", text))
    }
}
