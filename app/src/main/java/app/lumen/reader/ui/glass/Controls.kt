package app.lumen.reader.ui.glass

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.lumen.reader.ui.theme.LText
import app.lumen.reader.ui.theme.Lumen

@Composable
fun PillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    icon: ImageVector? = null,
) {
    Row(
        modifier
            .clip(CircleShape)
            .background(if (primary) Lumen.Lamp else Color.White.copy(alpha = 0.10f))
            .border(1.dp, if (primary) Color.Transparent else Color.White.copy(alpha = 0.16f), CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (icon != null) {
            Icon(icon, null, tint = if (primary) Color.Black else Lumen.Text, modifier = Modifier.size(18.dp))
        }
        LText(
            text,
            size = 14.sp,
            weight = FontWeight.SemiBold,
            color = if (primary) Color.Black else Lumen.Text,
        )
    }
}

/** Свой ползунок: тонкая дорожка, цвет лампы, никаких Material-деталей. Значение — от 0 до 1. */
@Composable
fun LumenSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    onFinished: () -> Unit = {},
) {
    val change by rememberUpdatedState(onValueChange)
    val finish by rememberUpdatedState(onFinished)
    var widthPx by remember { mutableFloatStateOf(1f) }

    Box(
        modifier
            .height(34.dp)
            .onSizeChanged { widthPx = it.width.toFloat().coerceAtLeast(1f) }
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    change((offset.x / widthPx).coerceIn(0f, 1f))
                    finish()
                }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { offset -> change((offset.x / widthPx).coerceIn(0f, 1f)) },
                    onDragEnd = { finish() },
                    onDragCancel = { finish() },
                ) { pointer, _ ->
                    pointer.consume()
                    change((pointer.position.x / widthPx).coerceIn(0f, 1f))
                }
            },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val cy = size.height / 2f
            val track = 4.dp.toPx()
            val v = value.coerceIn(0f, 1f)
            drawRoundRect(
                Color.White.copy(alpha = 0.16f),
                Offset(0f, cy - track / 2f),
                Size(size.width, track),
                CornerRadius(track / 2f),
            )
            drawRoundRect(
                Lumen.Lamp,
                Offset(0f, cy - track / 2f),
                Size(size.width * v, track),
                CornerRadius(track / 2f),
            )
            drawCircle(Color.White, 9.dp.toPx(), Offset(size.width * v, cy))
        }
    }
}
