package com.sinus.pinmap.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlin.math.min

/**
 * 圆形头像显示区域调整器。
 *
 * 以「圆形选区的外接正方形」为裁剪基准（与列表 / 详情里的圆形头像完全一致）：
 * scale = 1 时图片刚好铺满正方形，圆形区域内不漏白；
 * scale 放大缩小，offset（-1~1）表示图片在可移动范围内的归一化平移量。
 * 因此纵向、横向都能拖动，不再受屏幕比例限制。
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
    var scale by remember { mutableFloatStateOf(initialScale.coerceAtLeast(1f)) }
    var offsetX by remember { mutableFloatStateOf(initialOffsetX.coerceIn(-1f, 1f)) }
    var offsetY by remember { mutableFloatStateOf(initialOffsetY.coerceIn(-1f, 1f)) }

    val painter = coil.compose.rememberAsyncImagePainter(uri)
    val intrinsic = painter.intrinsicSize
    val imgW = intrinsic.width.takeIf { it.isFinite() } ?: 0f
    val imgH = intrinsic.height.takeIf { it.isFinite() } ?: 0f

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
        ) {
            val density = LocalDensity.current
            val sideDp = minOf(maxWidth, maxHeight)
            val sidePx = with(density) { sideDp.toPx() }

            // 以圆形选区的外接正方形为基准
            val cropScale = if (sidePx > 0f && imgW > 0f && imgH > 0f) {
                maxOf(sidePx / imgW, sidePx / imgH)
            } else 1f
            val cropW = imgW * cropScale
            val cropH = imgH * cropScale

            fun overflowX(s: Float) = (cropW * s - sidePx) / 2f
            fun overflowY(s: Float) = (cropH * s - sidePx) / 2f

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            val newScale = (scale * zoom).coerceIn(1f, 5f)
                            val ox = overflowX(newScale)
                            val oy = overflowY(newScale)
                            scale = newScale
                            if (ox > 0f) offsetX = (offsetX + pan.x / ox).coerceIn(-1f, 1f)
                            if (oy > 0f) offsetY = (offsetY + pan.y / oy).coerceIn(-1f, 1f)
                        }
                    }
            ) {
                Image(
                    painter = painter,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(sideDp)
                        .graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                            translationX = offsetX * overflowX(scale)
                            translationY = offsetY * overflowY(scale)
                        }
                )
            }

            // 圆形选区外的遮罩 + 圆形描边
            Canvas(modifier = Modifier.fillMaxSize()) {
                val r = min(size.width, size.height) / 2f
                val cx = size.width / 2f
                val cy = size.height / 2f
                val mask = Path().apply {
                    fillType = PathFillType.EvenOdd
                    addRect(Rect(0f, 0f, size.width, size.height))
                    addOval(Rect(cx - r, cy - r, cx + r, cy + r))
                }
                drawPath(mask, Color.Black.copy(alpha = 0.55f))
                drawCircle(color = Color.White, radius = r, center = androidx.compose.ui.geometry.Offset(cx, cy), style = Stroke(width = 2.dp.toPx()))
            }

            Text(
                "拖动调整位置，双指缩放",
                style = MaterialTheme.typography.bodyMedium,
                color = Color.White,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(16.dp)
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomCenter)
                    .padding(16.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = onPickNew) { Text("重新选择", color = Color.White) }
                TextButton(onClick = onDismiss) { Text("取消", color = Color.White) }
                Button(onClick = { onConfirm(scale, offsetX, offsetY) }) { Text("确定") }
            }
        }
    }
}
