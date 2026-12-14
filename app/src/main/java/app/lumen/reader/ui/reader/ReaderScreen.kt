package app.lumen.reader.ui.reader

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import app.lumen.reader.data.BookEntity
import app.lumen.reader.data.Engine
import app.lumen.reader.data.Format
import app.lumen.reader.data.fmt
import app.lumen.reader.ui.LibraryViewModel
import app.lumen.reader.ui.dashboard.BookCover
import app.lumen.reader.ui.findActivity
import app.lumen.reader.ui.glass.GlassIconButton
import app.lumen.reader.ui.glass.GlassSurface
import app.lumen.reader.ui.glass.LocalHazeState
import app.lumen.reader.ui.glass.LumenSlider
import app.lumen.reader.ui.glass.PillButton
import app.lumen.reader.ui.theme.LText
import app.lumen.reader.ui.theme.Lumen
import dev.chrisbanes.haze.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

/**
 * Экран чтения. Построен по образцу Apple Books:
 *  • страница — на весь экран, интерфейс прячется;
 *  • тап в центре показывает/скрывает панели, тап у краёв листает;
 *  • внизу — ползунок прогресса, сверху — «Aa» с темами и шрифтами;
 *  • позиция и оформление запоминаются.
 * Движки (текст, PDF) подключаются через ReaderController — позже сюда же встанут EPUB, FB2 и др.
 */
@Composable
fun ReaderScreen(vm: LibraryViewModel, bookId: Long, onClose: () -> Unit) {
    val settings by vm.settings.state.collectAsState()
    val book by produceState<BookEntity?>(null, bookId) { value = vm.repo.get(bookId) }
    val hazeState = rememberHazeState()
    val controller = remember(bookId) { ReaderController() }
    var chrome by remember { mutableStateOf(true) }
    var showSettings by remember { mutableStateOf(false) }
    var showToc by remember { mutableStateOf(false) }

    BackHandler {
        when {
            showToc -> showToc = false
            showSettings -> showSettings = false
            else -> onClose()
        }
    }
    ImmersiveEffect(hidden = !chrome && !showSettings && !showToc)
    LaunchedEffect(bookId) { vm.markOpened(bookId) }

    // Позицию сохраняем, когда пользователь задержался на месте; и сразу — при выходе.
    LaunchedEffect(controller) {
        snapshotFlow { controller.position }.collectLatest { pos ->
            if (pos.isNotEmpty()) {
                delay(600)
                vm.saveProgress(bookId, controller.progress, pos)
            }
        }
    }
    DisposableEffect(controller) {
        onDispose {
            if (controller.position.isNotEmpty()) vm.saveProgress(bookId, controller.progress, controller.position)
        }
    }

    Box(Modifier.fillMaxSize().background(settings.theme.bg)) {
        val b = book
        if (b != null) {
            val engine = b.fmt().engine
            Box(Modifier.fillMaxSize().hazeSource(hazeState)) {
                when (engine) {
                    Engine.TEXT -> TextReader(b, settings, controller) { chrome = !chrome }
                    Engine.PDF -> PdfReader(b, settings, controller) { chrome = !chrome }
                    Engine.EPUB -> EpubReader(b, settings, controller) { chrome = !chrome }
                    Engine.NONE -> UnsupportedReader(b, settings.theme)
                }
            }

            val showChrome = chrome || engine == Engine.NONE
            CompositionLocalProvider(LocalHazeState provides hazeState) {
                AnimatedVisibility(
                    visible = showChrome,
                    modifier = Modifier.align(Alignment.TopCenter),
                    enter = fadeIn(tween(200)) + slideInVertically(tween(260)) { -it / 2 },
                    exit = fadeOut(tween(160)) + slideOutVertically(tween(200)) { -it / 2 },
                ) {
                    ReaderTopBar(
                        title = b.title,
                        hasSettings = engine != Engine.NONE,
                        hasToc = controller.toc.isNotEmpty(),
                        onBack = onClose,
                        onSettings = { showSettings = true },
                        onToc = { showToc = true },
                    )
                }
                AnimatedVisibility(
                    visible = showChrome && engine != Engine.NONE,
                    modifier = Modifier.align(Alignment.BottomCenter),
                    enter = fadeIn(tween(200)) + slideInVertically(tween(260)) { it / 2 },
                    exit = fadeOut(tween(160)) + slideOutVertically(tween(200)) { it / 2 },
                ) {
                    ReaderBottomBar(controller)
                }
                if (showSettings) {
                    ReaderSettingsSheet(
                        settings,
                        pagedSupported = controller.pagedSupported,
                        onChange = vm.settings::update,
                        onDismiss = { showSettings = false },
                    )
                }
                if (showToc) {
                    TocSheet(
                        entries = controller.toc,
                        onPick = { entry ->
                            entry.go()
                            showToc = false
                            chrome = false
                        },
                        onDismiss = { showToc = false },
                    )
                }
            }
        }
    }
}

@Composable
private fun ReaderTopBar(
    title: String,
    hasSettings: Boolean,
    hasToc: Boolean,
    onBack: () -> Unit,
    onSettings: () -> Unit,
    onToc: () -> Unit,
) {
    Box(Modifier.fillMaxWidth()) {
        Box(
            Modifier.matchParentSize().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.6f), Color.Transparent))),
        )
        Row(
            Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            GlassIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "Назад", onBack)
            GlassSurface(Modifier.weight(1f).height(46.dp), RoundedCornerShape(23.dp)) {
                LText(
                    title,
                    Modifier.align(Alignment.CenterStart).padding(horizontal = 18.dp),
                    size = 15.sp,
                    weight = FontWeight.Medium,
                    serif = true,
                    maxLines = 1,
                )
            }
            if (hasToc) GlassIconButton(Icons.Rounded.Menu, "Оглавление", onToc)
            if (hasSettings) GlassIconButton(Icons.Rounded.TextFields, "Оформление", onSettings)
        }
    }
}

@Composable
private fun ReaderBottomBar(controller: ReaderController) {
    var dragging by remember { mutableStateOf(false) }
    var dragValue by remember { mutableFloatStateOf(0f) }
    Box(Modifier.fillMaxWidth()) {
        Box(
            Modifier.matchParentSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.6f)))),
        )
        GlassSurface(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 14.dp, vertical = 12.dp),
            RoundedCornerShape(26.dp),
        ) {
            Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) {
                LText(controller.label, size = 12.sp, color = Lumen.TextDim)
                LumenSlider(
                    value = if (dragging) dragValue else controller.progress,
                    onValueChange = {
                        dragging = true
                        dragValue = it
                        controller.seekRequest = it
                    },
                    modifier = Modifier.fillMaxWidth(),
                    onFinished = { dragging = false },
                )
            }
        }
    }
}

@Composable
private fun ReaderSettingsSheet(
    settings: ReaderSettings,
    pagedSupported: Boolean,
    onChange: ((ReaderSettings) -> ReaderSettings) -> Unit,
    onDismiss: () -> Unit,
) {
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.35f))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss),
        )
        GlassSurface(
            Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(14.dp).fillMaxWidth(),
            RoundedCornerShape(30.dp),
        ) {
            Column(
                Modifier.padding(horizontal = 20.dp, vertical = 18.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    ReaderTheme.entries.forEach { t ->
                        ThemeSwatch(t, t == settings.theme) { onChange { it.copy(theme = t) } }
                    }
                }
                SliderRow("Размер", (settings.fontSize - 14f) / 18f) { v -> onChange { it.copy(fontSize = 14f + v * 18f) } }
                SliderRow("Интервал", (settings.lineHeight - 1.2f) / 0.8f) { v -> onChange { it.copy(lineHeight = 1.2f + v * 0.8f) } }
                SliderRow("Поля", (settings.margin - 8f) / 40f) { v -> onChange { it.copy(margin = 8f + v * 40f) } }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ReaderFont.entries.forEach { f ->
                        FontChip(f.label, f == settings.font) { onChange { it.copy(font = f) } }
                    }
                }
                if (pagedSupported) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FontChip("Страницы", settings.paged) { onChange { it.copy(paged = true) } }
                        FontChip("Прокрутка", !settings.paged) { onChange { it.copy(paged = false) } }
                    }
                }
            }
        }
    }
}

/** Оглавление книги: стеклянная панель снизу, вложенность — отступом. */
@Composable
private fun TocSheet(entries: List<TocEntry>, onPick: (TocEntry) -> Unit, onDismiss: () -> Unit) {
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.35f))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss),
        )
        GlassSurface(
            Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(14.dp)
                .fillMaxWidth()
                .heightIn(max = 520.dp),
            RoundedCornerShape(30.dp),
        ) {
            LazyColumn(contentPadding = PaddingValues(vertical = 12.dp)) {
                item {
                    LText(
                        "Оглавление",
                        Modifier.padding(horizontal = 22.dp, vertical = 8.dp),
                        size = 20.sp,
                        weight = FontWeight.SemiBold,
                        serif = true,
                    )
                }
                items(entries) { entry ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { onPick(entry) }
                            .padding(start = (22 + 16 * entry.depth.coerceAtMost(4)).dp, end = 22.dp, top = 11.dp, bottom = 11.dp),
                    ) {
                        LText(
                            entry.title,
                            size = 15.sp,
                            color = if (entry.depth == 0) Lumen.Text else Lumen.TextDim,
                            maxLines = 2,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ThemeSwatch(theme: ReaderTheme, active: Boolean, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier
                .size(56.dp)
                .clip(CircleShape)
                .background(theme.bg)
                .border(if (active) 2.dp else 1.dp, if (active) Lumen.Lamp else Color.White.copy(alpha = 0.25f), CircleShape)
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Text("Аа", color = theme.fg, fontSize = 18.sp, fontFamily = FontFamily.Serif, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.height(6.dp))
        LText(theme.label, size = 11.sp, color = if (active) Lumen.Text else Lumen.TextDim)
    }
}

@Composable
private fun SliderRow(label: String, value: Float, onChange: (Float) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        LText(label, Modifier.width(78.dp), size = 13.sp, color = Lumen.TextDim)
        LumenSlider(value.coerceIn(0f, 1f), onChange, Modifier.weight(1f))
    }
}

@Composable
private fun FontChip(label: String, active: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(CircleShape)
            .background(if (active) Lumen.Text else Color.White.copy(alpha = 0.08f))
            .border(1.dp, Color.White.copy(alpha = if (active) 0f else 0.14f), CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
    ) {
        LText(label, size = 13.sp, weight = FontWeight.Medium, color = if (active) Color.Black else Lumen.Text)
    }
}

/** Скрывает системные панели, пока скрыт интерфейс ридера (как в Apple Books). */
@Composable
private fun ImmersiveEffect(hidden: Boolean) {
    val view = LocalView.current
    DisposableEffect(hidden) {
        val window = view.context.findActivity()?.window
        if (window != null) {
            val controller = WindowCompat.getInsetsController(window, view)
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (hidden) controller.hide(WindowInsetsCompat.Type.systemBars()) else controller.show(WindowInsetsCompat.Type.systemBars())
        }
        onDispose { }
    }
    DisposableEffect(Unit) {
        onDispose {
            val window = view.context.findActivity()?.window
            if (window != null) WindowCompat.getInsetsController(window, view).show(WindowInsetsCompat.Type.systemBars())
        }
    }
}

@Composable
private fun UnsupportedReader(book: BookEntity, theme: ReaderTheme) {
    val context = LocalContext.current
    Column(
        Modifier.fillMaxSize().padding(horizontal = 36.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        BookCover(book, Modifier.width(120.dp))
        Spacer(Modifier.height(28.dp))
        LText(
            book.title,
            size = 22.sp,
            weight = FontWeight.SemiBold,
            serif = true,
            color = theme.fg,
            align = TextAlign.Center,
            maxLines = 3,
        )
        Spacer(Modifier.height(10.dp))
        LText(
            "Формат ${book.fmt().label} уже в библиотеке. Встроенное чтение для него появится на следующем этапе, " +
                "а пока файл можно открыть в другом приложении.",
            size = 14.sp,
            color = theme.dim,
            align = TextAlign.Center,
        )
        Spacer(Modifier.height(22.dp))
        PillButton("Открыть в другом приложении", onClick = { openExternally(context, book) }, primary = true)
    }
}

private fun openExternally(context: Context, book: BookEntity) {
    val intent = Intent(Intent.ACTION_VIEW)
        .setDataAndType(Uri.parse(book.uri), mimeFor(book.fmt()))
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    try {
        context.startActivity(Intent.createChooser(intent, "Открыть с помощью"))
    } catch (e: Exception) {
        Toast.makeText(context, "Не нашлось приложения для этого файла", Toast.LENGTH_LONG).show()
    }
}

private fun mimeFor(f: Format): String = when (f) {
    Format.EPUB -> "application/epub+zip"
    Format.FB2 -> "application/x-fictionbook+xml"
    Format.MOBI -> "application/x-mobipocket-ebook"
    Format.AZW3 -> "application/vnd.amazon.ebook"
    Format.DJVU -> "image/vnd.djvu"
    Format.CBZ -> "application/vnd.comicbook+zip"
    Format.CBR -> "application/vnd.comicbook-rar"
    Format.DOCX -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
    Format.RTF -> "application/rtf"
    Format.ODT -> "application/vnd.oasis.opendocument.text"
    else -> "*/*"
}
