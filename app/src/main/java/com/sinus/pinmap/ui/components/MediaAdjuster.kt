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
import kotlin.math.min

/**
 * 圆形头像显示区域调整器（整图可见模式）。
 *
 * 打开时图片完整显示（1 倍 = 适配），圆外压暗，圆内即最终头像范围；
 * 双指缩放、单指拖动调整取景，缩放到图片盖满圆形后才能确定；
 * 双击在「整图」和「刚好铺满」之间切换。
 *
 * 确定的参数与列表 / 详情共用：scale 以「铺满圆形」为 1 倍基准（≥1），
 * offset 为超出圆形范围的归一化平移量（-1~1）。
 */
@Composable
fun MediaAdjuster(
    uri: String,
    initialOffsetX: Float,
    initialOffsetY: Float,
    onDismiss: () -> Unit,
    onConfirm: (scale: Float, offsetX: Float, offsetY: Float) -> Unit,
    onPickNew: () -> Unit
) {
    var zoom by remember { mutableFloatStateOf(1f) }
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

            // 1 倍 = 整图适配到圆形选区的外接正方形
            val fitScalePx = if (imgW > 0f && imgH > 0f) {
                min(sidePx / imgW, sidePx / imgH)
            } else 0f
            val baseW = imgW * fitScalePx
            val baseH = imgH * fitScalePx
            val coverScalePx = if (imgW > 0f && imgH > 0f) {
                maxOf(sidePx / imgW, sidePx / imgH)
            } else 0f
            // 铺满所需的缩放倍率（相对 1 倍整图）
            val coverZoom = if (baseW > 0f && baseH > 0f) {
                maxOf(sidePx / baseW, sidePx / baseH)
            } else 1f

            val dispW = baseW * zoom
            val dispH = baseH * zoom
            val maxOverX = ((dispW - sidePx) / 2f).coerceAtLeast(0f)
            val maxOverY = ((dispH - sidePx) / 2f).coerceAtLeast(0f)
            val covered = dispW >= sidePx - 0.5f && dispH >= sidePx - 0.5f
            val tx = offsetX * maxOverX
            val ty = offsetY * maxOverY
            val imageW = with(density) { dispW.toDp() }
            val imageH = with(density) { dispH.toDp() }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        detectTransformGestures { _, pan, gestureZoom, _ ->
                            val newZoom = (zoom * gestureZoom).coerceIn(1f, 6f)
                            val newW = baseW * newZoom
                            val newH = baseH * newZoom
                            val overX = ((newW - sidePx) / 2f).coerceAtLeast(0f)
                            val overY = ((newH - sidePx) / 2f).coerceAtLeast(0f)
                            zoom = newZoom
                            if (overX > 0f) offsetX = (offsetX + pan.x / overX).coerceIn(-1f, 1f)
                            if (overY > 0f) offsetY = (offsetY + pan.y / overY).coerceIn(-1f, 1f)
                        }
                    }
                    .pointerInput(baseW, baseH, sidePx) {
                        detectTapGestures(onDoubleTap = {
                            if (baseW > 0f && baseH > 0f) {
                                zoom = if (zoom < coverZoom * 0.98f) {
                                    coverZoom.coerceAtMost(6f)
                                } else {
                                    1f
                                }
                            }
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
                text = when {
                    !imageReady -> "图片加载中…"
                    covered -> "拖动调整位置，双指缩放，双击切换整图/铺满"
                    else -> "放大到铺满圆形区域后才能确定，双击可快速铺满"
                },
                style = MaterialTheme.typography.bodyMedium,
                color = if (covered) Color.White else Color(0xFFFFC107),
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
                    if (!covered || coverScalePx <= 0f) {
                        Toast.makeText(context, "请先放大到铺满圆形区域", Toast.LENGTH_SHORT).show()
                        return@Button
                    }
                    // 换算成以「铺满」为 1 倍的存储倍率
                    val storedScale = (fitScalePx * zoom) / coverScalePx
                    onConfirm(storedScale.coerceAtLeast(1f), offsetX, offsetY)
                }) { Text("确定") }
            }
        }
    }
}
