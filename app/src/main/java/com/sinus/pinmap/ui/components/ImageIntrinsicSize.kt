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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 读取图片真实宽高。
 *
 * Coil 的 painter.intrinsicSize 要等第一次绘制后才有值，用它算裁剪参数会一直是 0，
 * 所以这里直接读图片头。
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
                IntSize(options.outWidth, options.outHeight)
            }.getOrDefault(IntSize.Zero)
        }
    }
    return size
}
