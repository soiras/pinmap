package com.sinus.pinmap.ui.components

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.painter.Painter
import kotlin.math.max

/**
 * 以「图片铺满容器」为 1 倍，按 [scale]（≥1）和归一化偏移绘制图片。
 *
 * 尺寸直接取自 [painter] 的 intrinsicSize —— 绘制阶段拿到的已经是解码并应用过
 * EXIF 旋转后的真实尺寸，不再依赖任何 measure 时机或手写的旋转判断。
 *
 * 偏移语义与裁剪保存时一致：offset 对「该轴可移动余量」归一化，
 * +1 表示图片贴左/上边缘（露出的内容在右侧/下方），-1 反之。
 */
fun DrawScope.drawCoverCrop(
    painter: Painter,
    scale: Float,
    offsetX: Float,
    offsetY: Float,
    containerSize: Size = size,
    containerTopLeft: Offset = Offset.Zero
) {
    val imageW = painter.intrinsicSize.width
    val imageH = painter.intrinsicSize.height
    if (!imageW.isFinite() || !imageH.isFinite() || imageW <= 0f || imageH <= 0f) return
    if (containerSize.width <= 0f || containerSize.height <= 0f) return

    val cover = max(containerSize.width / imageW, containerSize.height / imageH)
    val factor = scale.coerceAtLeast(1f) * cover
    val drawW = imageW * factor
    val drawH = imageH * factor

    val overflowX = ((drawW - containerSize.width) / 2f).coerceAtLeast(0f)
    val overflowY = ((drawH - containerSize.height) / 2f).coerceAtLeast(0f)
    val left = containerTopLeft.x + (containerSize.width - drawW) / 2f +
        offsetX.coerceIn(-1f, 1f) * overflowX
    val top = containerTopLeft.y + (containerSize.height - drawH) / 2f +
        offsetY.coerceIn(-1f, 1f) * overflowY

    translate(left = left, top = top) {
        with(painter) {
            draw(size = Size(drawW, drawH))
        }
    }
}
