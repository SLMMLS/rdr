package app.lumen.reader.ui.glass

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.lumen.reader.ui.theme.Lumen
import dev.chrisbanes.haze.*
import dev.chrisbanes.haze.blur.*

/**
 * Состояние размытия. Экран кладёт сюда HazeState — и всё «стекло» внутри размывает то, что лежит под ним.
 * null — размытия нет (обычная полупрозрачная панель): так рисуем стекло внутри прокручиваемого содержимого.
 *
 * Android 12+ — настоящее размытие. Android 11 — система не умеет (RenderEffect появился в API 31),
 * поэтому Haze рисует тёмную полупрозрачную подложку (fallbackColorEffect).
 */
val LocalHazeState = staticCompositionLocalOf<HazeState?> { null }

@Composable
private fun rememberGlassStyle(): HazeBlurStyle = remember {
    HazeBlurStyle {
        blurRadius(26.dp)
        noiseFactor(0.04f)
        backgroundColor(Color.Black)
        colorEffects(listOf(HazeColorEffect.tint(Color.White.copy(alpha = 0.05f))))
        fallbackColorEffect(HazeColorEffect.tint(Color(0xFF16161B).copy(alpha = 0.88f)))
    }
}

@Composable
fun GlassSurface(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(24.dp),
    onClick: (() -> Unit)? = null,
    fill: Brush = Brush.linearGradient(listOf(Color.White.copy(alpha = 0.10f), Color.White.copy(alpha = 0.03f))),
    content: @Composable BoxScope.() -> Unit,
) {
    val haze = LocalHazeState.current
    val style = rememberGlassStyle()
    val base = if (haze != null) {
        Modifier.clip(shape).hazeBlur(input = HazeInput.Backdrop(haze), style = style)
    } else {
        Modifier.clip(shape).background(Color(0xFF101013).copy(alpha = 0.72f))
    }
    Box(
        modifier = modifier
            .then(base)
            .background(fill)
            .border(
                width = 1.dp,
                brush = Brush.linearGradient(listOf(Lumen.EdgeHi, Lumen.EdgeLo, Lumen.EdgeHi.copy(alpha = 0.12f))),
                shape = shape,
            )
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        content = content,
    )
}

@Composable
fun GlassIconButton(
    icon: ImageVector,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 46.dp,
    tint: Color = Lumen.Text,
) {
    GlassSurface(modifier = modifier.size(size), shape = CircleShape, onClick = onClick) {
        Icon(icon, description, tint = tint, modifier = Modifier.align(Alignment.Center).size(22.dp))
    }
}

/** Тёмный фон с мягкими световыми пятнами. Главное пятно окрашивается в цвет книги, которую читаете. */
@Composable
fun AuroraBackground(glow: Color, modifier: Modifier = Modifier) {
    val main by animateColorAsState(glow, tween(900), label = "aurora")
    Box(
        modifier
            .fillMaxSize()
            .background(Color.Black)
            .drawBehind {
                val w = size.width
                val h = size.height
                drawRect(
                    brush = Brush.radialGradient(
                        listOf(main.copy(alpha = 0.40f), Color.Transparent),
                        center = Offset(w * 0.88f, h * 0.04f),
                        radius = w * 1.05f,
                    ),
                )
                drawRect(
                    brush = Brush.radialGradient(
                        listOf(Color(0xFF2A3A8C).copy(alpha = 0.22f), Color.Transparent),
                        center = Offset(w * 0.02f, h * 0.62f),
                        radius = w * 0.95f,
                    ),
                )
            },
    )
}
