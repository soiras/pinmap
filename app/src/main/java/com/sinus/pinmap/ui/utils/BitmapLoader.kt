package com.sinus.pinmap.ui.utils

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.util.LruCache
import androidx.exifinterface.media.ExifInterface
import java.io.File

private const val DEFAULT_TARGET_PX = 512
private const val CACHE_BYTES = 12 * 1024 * 1024

private val bitmapCache = object : LruCache<String, Bitmap>(CACHE_BYTES) {
    override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
}

/**
 * 读取头像等图片：先按目标尺寸降采样，再按 EXIF 转正。
 * 结果按 [path] 与目标尺寸缓存，避免列表反复解码原图。
 */
fun loadAvatarBitmap(path: String): Bitmap? = loadOrientedBitmap(path, DEFAULT_TARGET_PX, useCache = true)

fun loadOrientedBitmap(
    path: String,
    targetPx: Int = DEFAULT_TARGET_PX,
    useCache: Boolean = false
): Bitmap? {
    val key = "$path@$targetPx"
    if (useCache) {
        bitmapCache.get(key)?.let { return it }
    }
    val filePath = toFilePath(path)
    val bitmap = decodeScaled(filePath, targetPx) ?: return null
    val oriented = applyExifRotation(filePath, bitmap)
    if (useCache) {
        bitmapCache.put(key, oriented)
    }
    return oriented
}

/** 库里存的是 file:// URI，解码前转成真实路径。 */
private fun toFilePath(uriOrPath: String): String =
    if (uriOrPath.startsWith("file://")) Uri.parse(uriOrPath).path ?: uriOrPath else uriOrPath

private fun decodeScaled(path: String, targetPx: Int): Bitmap? {
    if (!File(path).exists()) return null
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(path, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

    var sampleSize = 1
    while (minOf(bounds.outWidth, bounds.outHeight) / (sampleSize * 2) >= targetPx) {
        sampleSize *= 2
    }
    val options = BitmapFactory.Options().apply {
        inSampleSize = sampleSize
        inPreferredConfig = Bitmap.Config.ARGB_8888
    }
    return BitmapFactory.decodeFile(path, options)
}

private fun applyExifRotation(path: String, bitmap: Bitmap): Bitmap {
    val matrix: Matrix = try {
        when (ExifInterface(path).getAttributeInt(
            ExifInterface.TAG_ORIENTATION,
            ExifInterface.ORIENTATION_NORMAL
        )) {
            ExifInterface.ORIENTATION_ROTATE_90 -> Matrix().apply { postRotate(90f) }
            ExifInterface.ORIENTATION_ROTATE_180 -> Matrix().apply { postRotate(180f) }
            ExifInterface.ORIENTATION_ROTATE_270 -> Matrix().apply { postRotate(270f) }
            else -> return bitmap
        }
    } catch (_: Exception) {
        return bitmap
    }
    return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
}
