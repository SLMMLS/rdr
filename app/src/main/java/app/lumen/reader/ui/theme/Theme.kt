package app.lumen.reader.ui.theme

import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp

/**
 * Палитра Lumen: настоящий чёрный (на OLED он «выключает» пиксели), поверх — стеклянные слои.
 * Единственный яркий акцент — «свет лампы»: прогресс чтения, главная кнопка.
 */
object Lumen {
    val Text = Color(0xFFF1EEE7)                       // тёплый «бумажный» белый
    val TextDim = Color(0xFFF1EEE7).copy(alpha = 0.62f)
    val TextFaint = Color(0xFFF1EEE7).copy(alpha = 0.38f)
    val Lamp = Color(0xFFF0C987)
    val EdgeHi = Color.White.copy(alpha = 0.34f)       // блик на кромке стекла
    val EdgeLo = Color.White.copy(alpha = 0.05f)
}

@Composable
fun LumenTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Lumen.Lamp,
            onPrimary = Color.Black,
            background = Color.Black,
            onBackground = Lumen.Text,
            surface = Color.Black,
            onSurface = Lumen.Text,
        ),
    ) {
        CompositionLocalProvider(LocalContentColor provides Lumen.Text, content = content)
    }
}

/** Короткая обёртка над Text: заголовки — с засечками (книжный характер), интерфейс — без. */
@Composable
fun LText(
    text: String,
    modifier: Modifier = Modifier,
    size: TextUnit = 14.sp,
    color: Color = Lumen.Text,
    weight: FontWeight = FontWeight.Normal,
    serif: Boolean = false,
    maxLines: Int = Int.MAX_VALUE,
    align: TextAlign? = null,
    lineHeight: TextUnit = TextUnit.Unspecified,
    spacing: TextUnit = TextUnit.Unspecified,
) {
    Text(
        text = text,
        modifier = modifier,
        color = color,
        fontSize = size,
        fontWeight = weight,
        fontFamily = if (serif) FontFamily.Serif else null,
        letterSpacing = spacing,
        textAlign = align,
        lineHeight = lineHeight,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
    )
}
