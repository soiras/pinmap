package com.sinus.pinmap.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import coil.compose.AsyncImagePainter
import coil.compose.rememberAsyncImagePainter

/**
 * 按「头像裁剪参数」显示图片：scale + 归一化偏移，基准是铺满容器。
 *
 * 统一交给 [drawCoverCrop] 在绘制阶段取 intrinsicSize，
 * 列表/详情/编辑页的取景因此严格一致，也不会受 EXIF 旋转影响。
 */
@Composable
fun MediaImageView(
    uri: String?,
    modifier: Modifier = Modifier,
    shape: Shape = CircleShape,
    scale: Float = 1f,
    offsetX: Float = 0f,
    offsetY: Float = 0f
) {
    if (uri == null) return
    // 加载状态用 onState 记录：状态变化会触发重绘（Canvas 不会感知 painter 内部变化）
    var loaded by remember(uri) { mutableStateOf(false) }
    val painter = rememberAsyncImagePainter(
        model = uri,
        onState = { state -> loaded = state is AsyncImagePainter.State.Success }
    )
    Box(modifier = modifier.clip(shape)) {
        Canvas(Modifier.fillMaxSize()) {
            if (loaded) {
                drawCoverCrop(
                    painter = painter,
                    scale = scale,
                    offsetX = offsetX,
                    offsetY = offsetY
                )
            }
        }
    }
}
