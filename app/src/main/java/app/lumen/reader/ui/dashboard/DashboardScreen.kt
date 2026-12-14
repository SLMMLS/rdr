package app.lumen.reader.ui.dashboard

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.lumen.reader.data.BookEntity
import app.lumen.reader.data.Format
import app.lumen.reader.ui.ImportActions
import app.lumen.reader.ui.LibraryViewModel
import app.lumen.reader.ui.glass.AuroraBackground
import app.lumen.reader.ui.glass.GlassIconButton
import app.lumen.reader.ui.glass.GlassSurface
import app.lumen.reader.ui.glass.LocalHazeState
import app.lumen.reader.ui.glass.PillButton
import app.lumen.reader.ui.theme.LText
import app.lumen.reader.ui.theme.Lumen
import dev.chrisbanes.haze.*
import kotlin.math.roundToInt

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DashboardScreen(
    vm: LibraryViewModel,
    gridState: LazyGridState,
    hazeState: HazeState,
    actions: ImportActions,
    onOpen: (Long) -> Unit,
) {
    val books by vm.books.collectAsState()
    val loaded by vm.loaded.collectAsState()
    val busy by vm.busy.collectAsState()

    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf<String?>(null) }
    var selected by remember { mutableStateOf(emptySet<Long>()) }

    val hero = remember(books) {
        books.filter { it.progress > 0f && it.progress < 0.995f }.maxByOrNull { it.lastOpenedAt }
    }
    val formats = remember(books) { books.map { it.format }.distinct().sortedBy { Format.of(it).ordinal } }
    val visible = remember(books, filter, query) {
        val q = query.trim()
        books.filter { b ->
            (filter == null || b.format == filter) &&
                (q.isEmpty() || b.title.contains(q, ignoreCase = true) || b.fileName.contains(q, ignoreCase = true))
        }
    }
    LaunchedEffect(formats) {
        if (filter != null && filter !in formats) filter = null
    }
    BackHandler(enabled = selected.isNotEmpty() || searching) {
        if (selected.isNotEmpty()) {
            selected = emptySet()
        } else {
            searching = false
            query = ""
        }
    }

    val topInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val bottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val fallbackGlow = hero?.let { coverPalette(it).first } ?: Color(0xFF3B4A9E)
    // Свечение фона — основной цвет настоящей обложки (или цвет заглушки, пока обложки нет).
    val glow by produceState(fallbackGlow, hero?.coverPath, fallbackGlow) {
        value = hero?.coverPath?.let { CoverCache.glow(it) } ?: fallbackGlow
    }
    val fullWidth: LazyGridItemSpanScope.() -> GridItemSpan = { GridItemSpan(maxLineSpan) }

    Box(Modifier.fillMaxSize()) {
        // Слой-источник: фон и прокручиваемое содержимое. Плавающие панели размывают именно его.
        Box(Modifier.fillMaxSize().hazeSource(hazeState)) {
            AuroraBackground(glow)
            LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Adaptive(minSize = 104.dp),
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = topInset + 72.dp, bottom = bottomInset + 128.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(22.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                item(key = "header", span = fullWidth) { Header(books.size, busy) }
                if (hero != null && !searching && filter == null && selected.isEmpty()) {
                    item(key = "hero", span = fullWidth) { HeroCard(hero, glow, onOpen) }
                }
                if (formats.size > 1) {
                    item(key = "chips", span = fullWidth) { FormatChips(formats, filter) { filter = it } }
                }
                items(visible, key = { it.id }) { book ->
                    BookTile(
                        book = book,
                        selected = book.id in selected,
                        onClick = {
                            if (selected.isNotEmpty()) selected = selected.toggled(book.id) else onOpen(book.id)
                        },
                        onLongClick = { selected = selected.toggled(book.id) },
                    )
                }
                if (loaded && visible.isEmpty()) {
                    item(key = "empty", span = fullWidth) { EmptyState(books.isNotEmpty(), actions) }
                }
            }
        }

        // Плавающая верхняя панель: поиск или выбор. Это «настоящее» стекло с размытием.
        CompositionLocalProvider(LocalHazeState provides hazeState) {
            when {
                selected.isNotEmpty() -> SelectionBar(
                    count = selected.size,
                    onDelete = {
                        vm.deleteBooks(selected)
                        selected = emptySet()
                    },
                    onClose = { selected = emptySet() },
                    modifier = Modifier.align(Alignment.TopCenter),
                )
                searching -> SearchBar(
                    query = query,
                    onQuery = { query = it },
                    onClose = {
                        searching = false
                        query = ""
                    },
                    modifier = Modifier.align(Alignment.TopCenter),
                )
                else -> GlassIconButton(
                    icon = Icons.Rounded.Search,
                    description = "Поиск",
                    onClick = { searching = true },
                    modifier = Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(horizontal = 20.dp, vertical = 10.dp),
                )
            }
        }
    }
}

private fun Set<Long>.toggled(id: Long): Set<Long> = if (id in this) this - id else this + id

private fun booksWord(n: Int): String {
    val last2 = n % 100
    val last = n % 10
    val word = when {
        last2 in 11..14 -> "книг"
        last == 1 -> "книга"
        last in 2..4 -> "книги"
        else -> "книг"
    }
    return "$n $word"
}

@Composable
private fun Header(count: Int, busy: Boolean) {
    Column(Modifier.padding(top = 4.dp)) {
        LText("Библиотека", size = 38.sp, weight = FontWeight.SemiBold, serif = true, spacing = (-0.8).sp)
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            LText(
                if (count == 0) "Пока ничего нет" else booksWord(count),
                size = 14.sp,
                color = Lumen.TextDim,
            )
            if (busy) {
                Spacer(Modifier.width(10.dp))
                CircularProgressIndicator(Modifier.size(12.dp), color = Lumen.Lamp, strokeWidth = 1.5.dp)
                Spacer(Modifier.width(6.dp))
                LText("Ищу книги", size = 12.sp, color = Lumen.TextFaint)
            }
        }
    }
}

@Composable
private fun HeroCard(book: BookEntity, tint: Color, onOpen: (Long) -> Unit) {
    val shape = RoundedCornerShape(28.dp)
    Box(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Brush.linearGradient(listOf(tint.copy(alpha = 0.42f), Color.White.copy(alpha = 0.05f))))
            .border(1.dp, Brush.linearGradient(listOf(Lumen.EdgeHi, Lumen.EdgeLo)), shape)
            .clickable { onOpen(book.id) }
            .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BookCover(book, Modifier.width(92.dp), titleSize = 11.sp)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                LText(
                    book.title,
                    size = 22.sp,
                    weight = FontWeight.SemiBold,
                    serif = true,
                    maxLines = 3,
                    lineHeight = 26.sp,
                )
                book.author?.let {
                    Spacer(Modifier.height(4.dp))
                    LText(it, size = 13.sp, color = Lumen.TextDim, maxLines = 1)
                }
                Spacer(Modifier.height(14.dp))
                Box(Modifier.fillMaxWidth().height(3.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.14f))) {
                    Box(
                        Modifier
                            .fillMaxWidth(book.progress.coerceIn(0f, 1f))
                            .height(3.dp)
                            .background(Lumen.Lamp),
                    )
                }
                Spacer(Modifier.height(8.dp))
                LText("${(book.progress * 100).roundToInt()}% прочитано", size = 12.sp, color = Lumen.TextDim)
                Spacer(Modifier.height(14.dp))
                PillButton("Читать дальше", onClick = { onOpen(book.id) }, primary = true)
            }
        }
    }
}

@Composable
private fun FormatChips(formats: List<String>, selected: String?, onSelect: (String?) -> Unit) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(vertical = 2.dp)) {
        item { Chip("Все", selected == null) { onSelect(null) } }
        items(formats) { f -> Chip(Format.of(f).label, selected == f) { onSelect(f) } }
    }
}

@Composable
private fun Chip(label: String, active: Boolean, onClick: () -> Unit) {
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

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BookTile(book: BookEntity, selected: Boolean, onClick: () -> Unit, onLongClick: () -> Unit) {
    Column(Modifier.combinedClickable(onClick = onClick, onLongClick = onLongClick)) {
        BookCover(book, selected = selected)
        Spacer(Modifier.height(8.dp))
        LText(
            if (book.progress > 0f) "${(book.progress * 100).roundToInt()}%" else formatSize(book.sizeBytes),
            size = 11.5.sp,
            color = Lumen.TextFaint,
        )
    }
}

private fun formatSize(bytes: Long): String = when {
    bytes <= 0L -> ""
    bytes < 1024L * 1024L -> "${(bytes / 1024L).coerceAtLeast(1L)} КБ"
    else -> String.format(java.util.Locale.getDefault(), "%.1f МБ", bytes / 1048576.0)
}

@Composable
private fun EmptyState(hasBooks: Boolean, actions: ImportActions) {
    Column(
        Modifier.fillMaxWidth().padding(top = 56.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        LText(
            if (hasBooks) "Ничего не нашлось" else "Библиотека пуста",
            size = 22.sp,
            weight = FontWeight.SemiBold,
            serif = true,
        )
        Spacer(Modifier.height(8.dp))
        LText(
            if (hasBooks) "Попробуйте другой запрос или сбросьте фильтр." else "Добавьте файлы или папку с книгами — остальное Lumen сделает сам.",
            size = 14.sp,
            color = Lumen.TextDim,
            align = TextAlign.Center,
        )
        if (!hasBooks) {
            Spacer(Modifier.height(20.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PillButton("Файлы", actions.addFiles, primary = true)
                PillButton("Папка", actions.addFolder)
            }
        }
    }
}

@Composable
private fun SearchBar(query: String, onQuery: (String) -> Unit, onClose: () -> Unit, modifier: Modifier) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Row(
        modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 20.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        GlassSurface(Modifier.weight(1f).height(46.dp), RoundedCornerShape(23.dp)) {
            Row(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Search, null, tint = Lumen.TextDim, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
                BasicTextField(
                    value = query,
                    onValueChange = onQuery,
                    singleLine = true,
                    textStyle = TextStyle(color = Lumen.Text, fontSize = 16.sp),
                    cursorBrush = SolidColor(Lumen.Lamp),
                    modifier = Modifier.weight(1f).focusRequester(focus),
                    decorationBox = { inner ->
                        Box(contentAlignment = Alignment.CenterStart) {
                            if (query.isEmpty()) LText("Название или имя файла", size = 16.sp, color = Lumen.TextFaint)
                            inner()
                        }
                    },
                )
            }
        }
        GlassIconButton(Icons.Rounded.Close, "Закрыть поиск", onClose)
    }
}

@Composable
private fun SelectionBar(count: Int, onDelete: () -> Unit, onClose: () -> Unit, modifier: Modifier) {
    Row(
        modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 20.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        GlassSurface(Modifier.weight(1f).height(46.dp), RoundedCornerShape(23.dp)) {
            LText(
                "Выбрано: $count",
                Modifier.align(Alignment.CenterStart).padding(horizontal = 18.dp),
                size = 15.sp,
                weight = FontWeight.Medium,
            )
        }
        GlassIconButton(Icons.Rounded.Delete, "Убрать из библиотеки", onDelete)
        GlassIconButton(Icons.Rounded.Close, "Отмена", onClose)
    }
}
