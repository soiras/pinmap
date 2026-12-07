package com.sinus.pinmap.ui.components

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 读取图片的真实显示宽高。
 *
 * 两个坑：
 * 1. Coil 的 painter.intrinsicSize 要等第一次绘制后才有值，用它算裁剪参数会一直是 0；
 * 2. BitmapFactory 读到的原始宽高不含 EXIF 旋转，而 Coil 显示时会按 EXIF 转正，
 *    竖拍照片会因此把宽高读反，裁剪基准全错。
 * 这里读图片头 + EXIF 方向，返回与显示一致的宽高。
 */
@Composable
fun rememberImageIntrinsicSize(uri: String): IntSize {
    val context = LocalContext.current
    var size by remember(uri) { mutableStateOf(IntSize.Zero) }
    LaunchedEffect(uri) {
        size = withContext(Dispatchers.IO) {
            runCatching {
                val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(Uri.parse(uri))?.use {
                    BitmapFactory.decodeStream(it, null, options)
                }
                var width = options.outWidth
                var height = options.outHeight
                val orientation = context.contentResolver.openInputStream(Uri.parse(uri))?.use { stream ->
                    runCatching {
                        ExifInterface(stream).getAttributeInt(
                            ExifInterface.TAG_ORIENTATION,
                            ExifInterface.ORIENTATION_NORMAL
                        )
                    }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
                } ?: ExifInterface.ORIENTATION_NORMAL
                if (orientation == ExifInterface.ORIENTATION_ROTATE_90 ||
                    orientation == ExifInterface.ORIENTATION_ROTATE_270 ||
                    orientation == ExifInterface.ORIENTATION_TRANSPOSE ||
                    orientation == ExifInterface.ORIENTATION_TRANSVERSE
                ) {
                    val swapped = width
                    width = height
                    height = swapped
                }
                IntSize(width, height)
            }.getOrDefault(IntSize.Zero)
        }
    }
    return size
}
