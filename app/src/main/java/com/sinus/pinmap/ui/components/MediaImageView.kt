package com.sinus.pinmap.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.sinus.pinmap.ui.utils.loadAvatarBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * 按显示参数（scale + 归一化偏移）裁剪显示图片。
 *
 * 实现方式：从原图里取一个「源窗口」直接画到容器，而不是先裁成容器大小再平移。
 * 这样窗口始终在原图内部，任何 scale/offset 下都不会露出空白，
 * 与调整框（整图在圆窗内平移）的几何含义一致。
 *
 * scale=1 / offset=0 时 = 普通 Crop 居中效果。
 */
@Composable
fun MediaImageView(
    uri: String,
    modifier: Modifier = Modifier,
    shape: Shape,
    scale: Float = 1f,
    offsetX: Float = 0f,
    offsetY: Float = 0f
) {
    var decodeFailed by remember(uri) { mutableStateOf(false) }
    val image by produceState<ImageBitmap?>(initialValue = null, uri) {
        val bitmap = withContext(Dispatchers.IO) { loadAvatarBitmap(uri) }
        decodeFailed = bitmap == null
        value = bitmap?.asImageBitmap()
    }

    Box(modifier = modifier.clip(shape)) {
        val bitmap = image
        if (bitmap == null && decodeFailed) {
            // 本地解码失败时退回 Coil，至少还能显示出来
            Image(
                painter = coil.compose.rememberAsyncImagePainter(uri),
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
        } else {
            Canvas(modifier = Modifier.fillMaxSize()) {
                if (bitmap == null) return@Canvas
                val srcW = bitmap.width.toFloat()
                val srcH = bitmap.height.toFloat()
                if (srcW <= 0f || srcH <= 0f || size.width <= 0f || size.height <= 0f) return@Canvas

                // 铺满容器所需倍数，再乘用户缩放
                val cover = max(size.width / srcW, size.height / srcH)
                val factor = cover * scale.coerceAtLeast(1f)
                val visibleW = size.width / factor
                val visibleH = size.height / factor
                val maxLeft = (srcW - visibleW).coerceAtLeast(0f)
                val maxTop = (srcH - visibleH).coerceAtLeast(0f)
                val left = (maxLeft / 2f - offsetX.coerceIn(-1f, 1f) * maxLeft / 2f).coerceAtLeast(0f)
                val top = (maxTop / 2f - offsetY.coerceIn(-1f, 1f) * maxTop / 2f).coerceAtLeast(0f)

                val leftPx = left.roundToInt().coerceIn(0, (bitmap.width - 1).coerceAtLeast(0))
                val topPx = top.roundToInt().coerceIn(0, (bitmap.height - 1).coerceAtLeast(0))
                drawImage(
                    image = bitmap,
                    srcOffset = IntOffset(leftPx, topPx),
                    srcSize = IntSize(
                        visibleW.roundToInt().coerceIn(1, bitmap.width - leftPx),
                        visibleH.roundToInt().coerceIn(1, bitmap.height - topPx)
                    ),
                    dstOffset = IntOffset.Zero,
                    dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()),
                    filterQuality = FilterQuality.Medium
                )
            }
        }
    }
}
