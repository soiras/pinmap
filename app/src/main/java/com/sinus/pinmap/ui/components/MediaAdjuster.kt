package com.sinus.pinmap.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImagePainter
import coil.compose.rememberAsyncImagePainter
import kotlin.math.max
import kotlin.math.min

private const val MAX_MEDIA_ZOOM = 4f

/**
 * 头像取景编辑器。
 *
 * 打开时按上次的缩放/偏移显示（无记录时为 1 倍、居中，即铺满圆）。
 * 缩放范围 1x–[MAX_MEDIA_ZOOM]，双击在 1x / 2x 之间切换。
 *
 * 圆和图片的几何关系全部在绘制/手势阶段用 painter.intrinsicSize 现算，
 * 不再依赖测量时机、也不手写 EXIF 判断。
 */
@Composable
fun MediaAdjuster(
    uri: String,
    initialScale: Float,
    initialOffsetX: Float,
    initialOffsetY: Float,
    onDismiss: () -> Unit,
    onConfirm: (scale: Float, offsetX: Float, offsetY: Float) -> Unit,
    onPickNew: () -> Unit
) {
    var zoom by remember { mutableFloatStateOf(initialScale.coerceIn(1f, MAX_MEDIA_ZOOM)) }
    var offsetX by remember { mutableFloatStateOf(initialOffsetX.coerceIn(-1f, 1f)) }
    var offsetY by remember { mutableFloatStateOf(initialOffsetY.coerceIn(-1f, 1f)) }
    var loaded by remember(uri) { mutableStateOf(false) }
    val painter = rememberAsyncImagePainter(
        model = uri,
        onState = { state -> loaded = state is AsyncImagePainter.State.Success }
    )

    // 返回 [圆直径, 当前缩放下的图片宽, 当前缩放下的图片高]；图片未就绪时返回 null
    fun metrics(canvasWidth: Int, canvasHeight: Int, zoomValue: Float): FloatArray? {
        val imageW = painter.intrinsicSize.width
        val imageH = painter.intrinsicSize.height
        if (!imageW.isFinite() || !imageH.isFinite() || imageW <= 0f || imageH <= 0f) return null
        val side = min(canvasWidth, canvasHeight).toFloat()
        if (side <= 0f) return null
        val cover = max(side / imageW, side / imageH)
        return floatArrayOf(side, imageW * cover * zoomValue, imageH * cover * zoomValue)
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(uri) {
                        detectTapGestures(
                            onDoubleTap = {
                                zoom = if (zoom > 1.01f) 1f else min(2f, MAX_MEDIA_ZOOM)
                                offsetX = 0f
                                offsetY = 0f
                            }
                        )
                    }
                    .pointerInput(uri) {
                        detectTransformGestures { _, pan, gestureZoom, _ ->
                            val current = metrics(size.width, size.height, zoom)
                                ?: return@detectTransformGestures
                            val overflowX = ((current[1] - current[0]) / 2f).coerceAtLeast(0f)
                            val overflowY = ((current[2] - current[0]) / 2f).coerceAtLeast(0f)
                            if (overflowX > 0f) {
                                offsetX = (offsetX - pan.x / overflowX).coerceIn(-1f, 1f)
                            }
                            if (overflowY > 0f) {
                                offsetY = (offsetY - pan.y / overflowY).coerceIn(-1f, 1f)
                            }
                            zoom = (zoom * gestureZoom).coerceIn(1f, MAX_MEDIA_ZOOM)
                        }
                    }
            ) {
                val side = min(size.width, size.height)
                if (side <= 0f) return@Canvas
                val center = Offset(size.width / 2f, size.height / 2f)
                val topLeft = Offset((size.width - side) / 2f, (size.height - side) / 2f)

                if (loaded) {
                    drawCoverCrop(
                        painter = painter,
                        scale = zoom,
                        offsetX = offsetX,
                        offsetY = offsetY,
                        containerSize = Size(side, side),
                        containerTopLeft = topLeft
                    )
                }

                // 圆外压暗 + 白色描边
                val circle = Rect(center = center, radius = side / 2f - 1f)
                val overlay = Path().apply {
                    fillType = PathFillType.EvenOdd
                    addRect(Rect(Offset.Zero, size))
                    addOval(circle)
                }
                drawPath(overlay, Color.Black.copy(alpha = 0.55f))
                drawCircle(
                    color = Color.White.copy(alpha = 0.9f),
                    radius = side / 2f - 1f,
                    center = center,
                    style = Stroke(width = 2f)
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = 24.dp, bottom = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = when {
                        !loaded -> "加载中…"
                        else -> "拖动调整位置，双指缩放，双击切换 1x / 2x"
                    },
                    color = Color.White.copy(alpha = 0.85f)
                )
                Spacer(Modifier.weight(1f))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = onPickNew) {
                        Text("重新选择", color = Color.White.copy(alpha = 0.85f))
                    }
                    Spacer(Modifier.width(8.dp))
                    TextButton(onClick = onDismiss) {
                        Text("取消", color = Color.White.copy(alpha = 0.85f))
                    }
                    Spacer(Modifier.weight(1f))
                    Button(
                        onClick = {
                            onConfirm(
                                zoom.coerceIn(1f, MAX_MEDIA_ZOOM),
                                offsetX.coerceIn(-1f, 1f),
                                offsetY.coerceIn(-1f, 1f)
                            )
                        },
                        enabled = loaded
                    ) {
                        Text("确定")
                    }
                }
            }
        }
    }
}
