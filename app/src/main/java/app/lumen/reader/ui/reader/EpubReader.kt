@file:OptIn(ExperimentalReadiumApi::class)

package app.lumen.reader.ui.reader

import android.os.Bundle
import android.view.View
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsIgnoringVisibility
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.fragment.app.FragmentActivity
import androidx.fragment.app.FragmentContainerView
import androidx.fragment.app.commitNow
import app.lumen.reader.LumenApp
import app.lumen.reader.data.BookEntity
import app.lumen.reader.ui.findFragmentActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.readium.r2.navigator.epub.EpubNavigatorFactory
import org.readium.r2.navigator.epub.EpubNavigatorFragment
import org.readium.r2.navigator.epub.EpubPreferences
import org.readium.r2.navigator.input.InputListener
import org.readium.r2.navigator.input.TapEvent
import org.readium.r2.navigator.preferences.Theme
import org.readium.r2.navigator.util.DirectionalNavigationAdapter
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.shared.publication.Link
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.publication.services.locateProgression
import kotlin.math.roundToInt
import org.readium.r2.navigator.preferences.Color as ReadiumColor
import org.readium.r2.navigator.preferences.FontFamily as ReadiumFontFamily
import org.readium.r2.navigator.preferences.TextAlign as ReadiumTextAlign

private const val NAVIGATOR_TAG = "lumen-epub-navigator"

/**
 * Движок EPUB (и FB2, конвертированного в EPUB) на Readium Kotlin Toolkit.
 * Постраничное чтение с анимацией, режим прокрутки, оглавление, запоминание позиции.
 * Панели, «Аа» и ползунок — общие с остальными движками (через ReaderController).
 */
@Composable
fun EpubReader(book: BookEntity, settings: ReaderSettings, controller: ReaderController, onTap: () -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext as LumenApp
    val activity = remember(context) { context.findFragmentActivity() }

    val opened by produceState<Result<Publication>?>(null, book.id) {
        value = withContext(Dispatchers.IO) { runCatching { app.opener.open(book) } }
    }
    val result = opened
    DisposableEffect(result) {
        onDispose { result?.getOrNull()?.close() }
    }

    when {
        result == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(Modifier.size(28.dp), color = settings.theme.dim, strokeWidth = 2.dp)
        }
        result.isFailure -> ReaderMessage(settings.theme, "Не удалось открыть книгу", result.exceptionOrNull()?.message.orEmpty())
        activity == null -> ReaderMessage(settings.theme, "Внутренняя ошибка", "Экран чтения EPUB требует FragmentActivity.")
        else -> EpubContent(result.getOrThrow(), activity, book, settings, controller, onTap)
    }
}

@Composable
private fun EpubContent(
    publication: Publication,
    activity: FragmentActivity,
    book: BookEntity,
    st: ReaderSettings,
    controller: ReaderController,
    onTap: () -> Unit,
) {
    val fm = activity.supportFragmentManager
    val containerId = remember { View.generateViewId() }
    var navigator by remember { mutableStateOf<EpubNavigatorFragment?>(null) }
    val currentOnTap by rememberUpdatedState(onTap)
    val bars = WindowInsets.systemBarsIgnoringVisibility.asPaddingValues()
    val initialLocator = remember(book.id) { parseLocator(book.position) }
    val preferences = st.toEpubPreferences()
    val background = st.theme.bg.toArgb()

    // Закрыли экран — убираем фрагмент и очищаем общий интерфейс.
    DisposableEffect(publication) {
        onDispose {
            controller.toc = emptyList()
            controller.pagedSupported = false
            val fragment = fm.findFragmentByTag(NAVIGATOR_TAG)
            if (fragment != null && !fm.isDestroyed) {
                fm.commitNow(allowStateLoss = true) { remove(fragment) }
            }
        }
    }

    // Фрагмент навигатора живёт в контейнере внутри Compose. Добавляем его, когда контейнер уже на экране.
    AndroidView(
        modifier = Modifier
            .fillMaxSize()
            .padding(top = bars.calculateTopPadding() + 6.dp, bottom = bars.calculateBottomPadding() + 6.dp),
        factory = { ctx ->
            FragmentContainerView(ctx).apply {
                id = containerId
                setBackgroundColor(background)
                post {
                    if (fm.isDestroyed) return@post
                    fm.findFragmentByTag(NAVIGATOR_TAG)?.let { old ->
                        fm.commitNow(allowStateLoss = true) { remove(old) }
                    }
                    fm.fragmentFactory = EpubNavigatorFactory(publication).createFragmentFactory(
                        initialLocator = initialLocator,
                        initialPreferences = preferences,
                    )
                    fm.commitNow(allowStateLoss = true) {
                        add(containerId, EpubNavigatorFragment::class.java, Bundle(), NAVIGATOR_TAG)
                    }
                    navigator = fm.findFragmentByTag(NAVIGATOR_TAG) as? EpubNavigatorFragment
                }
            }
        },
        update = { view -> view.setBackgroundColor(background) },
    )

    // Подключаем жесты, оглавление и слежение за позицией, как только навигатор появился.
    LaunchedEffect(navigator) {
        val nav = navigator ?: return@LaunchedEffect
        controller.pagedSupported = true

        // Как в Apple Books: края экрана листают (с анимацией), центр показывает и прячет панели.
        nav.addInputListener(
            DirectionalNavigationAdapter(nav, horizontalEdgeThresholdPercent = 0.22, animatedTransition = true),
        )
        nav.addInputListener(
            object : InputListener {
                override fun onTap(event: TapEvent): Boolean {
                    currentOnTap()
                    return true
                }
            },
        )

        controller.toc = flattenToc(publication.tableOfContents) { link -> nav.go(link, animated = false) }

        nav.currentLocator.collect { locator ->
            val progress = (locator.locations.totalProgression ?: 0.0).toFloat().coerceIn(0f, 1f)
            val percent = (progress * 100).roundToInt()
            val chapter = locator.title?.trim().orEmpty()
            controller.progress = progress
            controller.label = if (chapter.isEmpty()) "$percent%" else "$percent%  —  ${chapter.take(42)}"
            controller.position = "epub:" + locator.toJSON().toString()
        }
    }

    // Перемотка ползунком (с небольшой задержкой, чтобы не дёргать WebView на каждый пиксель).
    LaunchedEffect(controller.seekRequest, navigator) {
        val nav = navigator ?: return@LaunchedEffect
        val fraction = controller.seekRequest ?: return@LaunchedEffect
        delay(120)
        publication.locateProgression(fraction.toDouble())?.let { nav.go(it, animated = false) }
        controller.seekRequest = null
    }

    // Тема, шрифт, размер, поля, «страницы/прокрутка» — применяем на лету.
    LaunchedEffect(navigator, st) {
        navigator?.submitPreferences(st.toEpubPreferences())
    }
}

/** Наши настройки «Аа» → настройки Readium. Стили издателя отключаем, чтобы вид был единым у всех книг. */
internal fun ReaderSettings.toEpubPreferences(): EpubPreferences = EpubPreferences(
    backgroundColor = ReadiumColor(theme.bg.toArgb()),
    textColor = ReadiumColor(theme.fg.toArgb()),
    theme = when {
        theme == ReaderTheme.SEPIA -> Theme.SEPIA
        theme.bg.luminance() < 0.3f -> Theme.DARK
        else -> Theme.LIGHT
    },
    fontFamily = when (font) {
        ReaderFont.SERIF -> ReadiumFontFamily.SERIF
        ReaderFont.SANS -> ReadiumFontFamily.SANS_SERIF
        ReaderFont.MONO -> ReadiumFontFamily.MONOSPACE
    },
    fontSize = fontSize / 16.0,
    lineHeight = lineHeight.toDouble(),
    pageMargins = margin / 22.0,
    publisherStyles = false,
    textAlign = ReadiumTextAlign.JUSTIFY,
    hyphens = true,
    scroll = !paged,
)

private fun parseLocator(position: String): Locator? =
    if (!position.startsWith("epub:")) {
        null
    } else {
        runCatching { Locator.fromJSON(JSONObject(position.removePrefix("epub:"))) }.getOrNull()
    }

private fun flattenToc(links: List<Link>, depth: Int = 0, go: (Link) -> Unit): List<TocEntry> {
    val out = ArrayList<TocEntry>()
    for (link in links) {
        out.add(TocEntry(link.title?.trim().orEmpty().ifEmpty { "…" }, depth) { go(link) })
        out.addAll(flattenToc(link.children, depth + 1, go))
    }
    return out
}
