package com.sinus.pinmap.ui.components

import android.graphics.BitmapFactory
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.min

private const val MAX_MEDIA_ZOOM = 4f

/**
 * 圆形头像显示区域调整器。
 *
 * 打开时直接显示上次保存的取景（无历史时按「刚好盖满圆形」显示），
 * 图片任何时候都不会小于圆形直径；双指缩放、单指拖动调整，
 * 双击在 1x 与 2x 之间切换。
 *
 * 参数与列表 / 详情 / 地图共用：scale 以「盖满圆形」为 1 倍基准（>=1），
 * offset 为超出圆形范围的归一化平移量（-1~1）。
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
    val context = LocalContext.current

    val painter = coil.compose.rememberAsyncImagePainter(uri)

    // painter.intrinsicSize 要等第一次绘制后才有值，用它算尺寸会一直是 0（整屏全黑），
    // 这里直接读图片头拿宽高。
    var imageSize by remember(uri) { mutableStateOf(IntSize.Zero) }
    LaunchedEffect(uri) {
        imageSize = withContext(Dispatchers.IO) {
            runCatching {
                val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(Uri.parse(uri))?.use {
                    BitmapFactory.decodeStream(it, null, options)
                }
                IntSize(options.outWidth, options.outHeight)
            }.getOrDefault(IntSize.Zero)
        }
    }
    val imgW = imageSize.width.toFloat()
    val imgH = imageSize.height.toFloat()
    val imageReady = imgW > 0f && imgH > 0f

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

            // 1 倍 = 图片短边刚好等于圆直径（盖满圆形）
            val coverScalePx = if (imageReady) max(sidePx / imgW, sidePx / imgH) else 0f
            val baseW = imgW * coverScalePx
            val baseH = imgH * coverScalePx
            val dispW = baseW * zoom
            val dispH = baseH * zoom
            val maxOverX = ((dispW - sidePx) / 2f).coerceAtLeast(0f)
            val maxOverY = ((dispH - sidePx) / 2f).coerceAtLeast(0f)
            val tx = offsetX * maxOverX
            val ty = offsetY * maxOverY
            val imageW = with(density) { dispW.toDp() }
            val imageH = with(density) { dispH.toDp() }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(imageReady) {
                        detectTransformGestures { _, pan, gestureZoom, _ ->
                            if (!imageReady) return@detectTransformGestures
                            val newZoom = (zoom * gestureZoom).coerceIn(1f, MAX_MEDIA_ZOOM)
                            val newOverX = ((baseW * newZoom - sidePx) / 2f).coerceAtLeast(0f)
                            val newOverY = ((baseH * newZoom - sidePx) / 2f).coerceAtLeast(0f)
                            zoom = newZoom
                            if (newOverX > 0f) offsetX = (offsetX + pan.x / newOverX).coerceIn(-1f, 1f)
                            if (newOverY > 0f) offsetY = (offsetY + pan.y / newOverY).coerceIn(-1f, 1f)
                        }
                    }
                    .pointerInput(imageReady) {
                        detectTapGestures(onDoubleTap = {
                            if (!imageReady) return@detectTapGestures
                            zoom = if (zoom > 1.05f) 1f else 2f
                        })
                    }
            ) {
                if (imageReady) {
                    Image(
                        painter = painter,
                        contentDescription = null,
                        contentScale = ContentScale.FillBounds,
                        modifier = Modifier
                            .align(Alignment.Center)
                            .size(imageW, imageH)
                            .graphicsLayer {
                                translationX = tx
                                translationY = ty
                            }
                    )
                }
            }

            // 圆形选区外的遮罩 + 描边（图片尺寸未知时不画，避免整屏被遮黑）
            if (imageReady) Canvas(modifier = Modifier.fillMaxSize()) {
                val r = min(size.width, size.height) / 2f
                val cx = size.width / 2f
                val cy = size.height / 2f
                val mask = Path().apply {
                    fillType = PathFillType.EvenOdd
                    addRect(Rect(0f, 0f, size.width, size.height))
                    addOval(Rect(cx - r, cy - r, cx + r, cy + r))
                }
                drawPath(mask, Color.Black.copy(alpha = 0.6f))
                drawCircle(
                    color = Color.White,
                    radius = r,
                    center = Offset(cx, cy),
                    style = Stroke(width = 2.dp.toPx())
                )
            }

            Text(
                text = if (imageReady) "拖动调整位置，双指缩放，双击切换 1x / 2x" else "图片加载中…",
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
                Button(onClick = {
                    if (!imageReady) {
                        Toast.makeText(context, "图片还在加载", Toast.LENGTH_SHORT).show()
                        return@Button
                    }
                    onConfirm(zoom.coerceAtLeast(1f), offsetX, offsetY)
                }) { Text("确定") }
            }
        }
    }
}
