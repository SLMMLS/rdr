package app.lumen.reader.ui.reader

import android.content.Context
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class ReaderFont(val label: String) {
    SERIF("С засечками"),
    SANS("Без засечек"),
    MONO("Моно"),
}

/** Темы чтения. Интерфейс вокруг (стекло) всегда тёмный, меняется только «страница». */
enum class ReaderTheme(val label: String, val bg: Color, val fg: Color, val dim: Color) {
    BLACK("Чёрная", Color(0xFF000000), Color(0xFFD9D6CF), Color(0xFF8B8982)),
    GRAPHITE("Графит", Color(0xFF1B1C20), Color(0xFFDAD8D3), Color(0xFF8E8D89)),
    SEPIA("Сепия", Color(0xFFF0E5CD), Color(0xFF433422), Color(0xFF8C7A5C)),
    PAPER("Бумага", Color(0xFFF7F5F0), Color(0xFF1D1C1A), Color(0xFF8A8780)),
}

data class ReaderSettings(
    val fontSize: Float = 19f,
    val lineHeight: Float = 1.5f,
    val margin: Float = 22f,
    val font: ReaderFont = ReaderFont.SERIF,
    val theme: ReaderTheme = ReaderTheme.BLACK,
    val paged: Boolean = true, // «Страницы» или «Прокрутка» (для EPUB)
)

/** Мост между движком чтения и общим интерфейсом (ползунок, подпись, сохранение позиции). */
@Stable
class ReaderController {
    var progress by mutableFloatStateOf(0f)
    var label by mutableStateOf("")
    var position by mutableStateOf("")
    var seekRequest by mutableStateOf<Float?>(null)

    /** Оглавление книги (пусто, если движок его не даёт). */
    var toc by mutableStateOf<List<TocEntry>>(emptyList())

    /** Движок умеет и страницы, и прокрутку — тогда в «Аа» появляется переключатель. */
    var pagedSupported by mutableStateOf(false)
}

class TocEntry(val title: String, val depth: Int, val go: () -> Unit)

class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("reader_settings", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(load())
    val state: StateFlow<ReaderSettings> = _state.asStateFlow()

    fun update(change: (ReaderSettings) -> ReaderSettings) {
        val next = change(_state.value)
        _state.value = next
        prefs.edit()
            .putFloat("fontSize", next.fontSize)
            .putFloat("lineHeight", next.lineHeight)
            .putFloat("margin", next.margin)
            .putString("font", next.font.name)
            .putString("theme", next.theme.name)
            .putBoolean("paged", next.paged)
            .apply()
    }

    private fun load(): ReaderSettings {
        val d = ReaderSettings()
        return ReaderSettings(
            fontSize = prefs.getFloat("fontSize", d.fontSize),
            lineHeight = prefs.getFloat("lineHeight", d.lineHeight),
            margin = prefs.getFloat("margin", d.margin),
            font = runCatching { ReaderFont.valueOf(prefs.getString("font", null) ?: d.font.name) }.getOrDefault(d.font),
            theme = runCatching { ReaderTheme.valueOf(prefs.getString("theme", null) ?: d.theme.name) }.getOrDefault(d.theme),
            paged = prefs.getBoolean("paged", d.paged),
        )
    }
}
