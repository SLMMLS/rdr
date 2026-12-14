package app.lumen.reader.ui.reader

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsIgnoringVisibility
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextIndent
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.lumen.reader.data.BookEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

@Composable
fun TextReader(book: BookEntity, settings: ReaderSettings, controller: ReaderController, onTap: () -> Unit) {
    val context = LocalContext.current
    val loaded by produceState<Result<TextDoc>?>(null, book.id) {
        value = withContext(Dispatchers.IO) { runCatching { loadTextDoc(context, book) } }
    }
    val result = loaded
    when {
        result == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(Modifier.size(28.dp), color = settings.theme.dim, strokeWidth = 2.dp)
        }
        result.isFailure -> ReaderMessage(settings.theme, "Не удалось открыть файл", result.exceptionOrNull()?.message.orEmpty())
        else -> TextContent(result.getOrThrow(), book, settings, controller, onTap)
    }
}

@Composable
private fun TextContent(doc: TextDoc, book: BookEntity, st: ReaderSettings, controller: ReaderController, onTap: () -> Unit) {
    val blocks = doc.blocks
    val (startIndex, startOffset) = remember(book.id) { parsePosition(book.position) }
    val listState = rememberLazyListState(startIndex.coerceIn(0, blocks.lastIndex), startOffset)
    val scope = rememberCoroutineScope()
    val currentOnTap by rememberUpdatedState(onTap)
    val bars = WindowInsets.systemBarsIgnoringVisibility.asPaddingValues()

    // Прогресс и позиция — наружу, в общий интерфейс ридера.
    LaunchedEffect(listState, blocks) {
        snapshotFlow { listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset }
            .collect { (index, offset) ->
                val first = listState.layoutInfo.visibleItemsInfo.firstOrNull()
                val fraction = if (first != null && first.size > 0) (-first.offset).toFloat() / first.size else 0f
                val p = if (!listState.canScrollForward) 1f else ((index + fraction.coerceIn(0f, 1f)) / blocks.size).coerceIn(0f, 1f)
                controller.progress = p
                controller.label = "${(p * 100).roundToInt()}%"
                controller.position = "$index:$offset"
            }
    }

    // Перемотка ползунком.
    LaunchedEffect(controller.seekRequest) {
        val f = controller.seekRequest ?: return@LaunchedEffect
        listState.scrollToItem((f * blocks.size).toInt().coerceIn(0, blocks.lastIndex))
        controller.seekRequest = null
    }

    Box(
        Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                // Как в iBooks: края — перелистнуть, центр — показать/скрыть панели.
                detectTapGestures { pos ->
                    val step = listState.layoutInfo.viewportSize.height * 0.88f
                    when {
                        pos.x < size.width * 0.22f -> scope.launch {
                            listState.animateScrollBy(-step, tween(360, easing = FastOutSlowInEasing))
                        }
                        pos.x > size.width * 0.78f -> scope.launch {
                            listState.animateScrollBy(step, tween(360, easing = FastOutSlowInEasing))
                        }
                        else -> currentOnTap()
                    }
                }
            },
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = st.margin.dp,
                end = st.margin.dp,
                top = bars.calculateTopPadding() + 72.dp,
                bottom = bars.calculateBottomPadding() + 120.dp,
            ),
        ) {
            items(blocks) { block -> BlockView(block, st) }
            if (doc.truncated) {
                item {
                    Text(
                        "Файл большой — показаны первые 8 МБ.",
                        color = st.theme.dim,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(vertical = 16.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun BlockView(block: Block, st: ReaderSettings) {
    val theme = st.theme
    val family = when (st.font) {
        ReaderFont.SERIF -> FontFamily.Serif
        ReaderFont.SANS -> FontFamily.SansSerif
        ReaderFont.MONO -> FontFamily.Monospace
    }
    val size = st.fontSize
    val body = TextStyle(
        fontFamily = family,
        fontSize = size.sp,
        lineHeight = (size * st.lineHeight).sp,
        color = theme.fg,
        textAlign = if (st.font == ReaderFont.MONO) TextAlign.Start else TextAlign.Justify,
        hyphens = Hyphens.Auto,
        lineBreak = LineBreak.Paragraph,
    )
    val mono = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontSize = (size * 0.8f).sp,
        lineHeight = (size * 1.25f).sp,
        color = theme.fg,
    )

    when (block) {
        is Block.Para -> Text(
            block.text,
            style = if (block.indent) body.copy(textIndent = TextIndent(firstLine = (size * 1.3f).sp)) else body,
            modifier = Modifier.fillMaxWidth().padding(bottom = (size * 0.5f).dp),
        )
        is Block.Heading -> Text(
            block.text,
            style = body.copy(
                fontSize = (size * (1.8f - 0.12f * (block.level - 1))).sp,
                lineHeight = (size * (1.8f - 0.12f * (block.level - 1)) * 1.2f).sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Start,
            ),
            modifier = Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 10.dp),
        )
        is Block.Quote -> Row(Modifier.fillMaxWidth().padding(bottom = 10.dp).height(IntrinsicSize.Min)) {
            Box(Modifier.fillMaxHeight().width(3.dp).background(theme.dim.copy(alpha = 0.6f)))
            Spacer(Modifier.width(12.dp))
            Text(block.text, style = body.copy(fontStyle = FontStyle.Italic, textAlign = TextAlign.Start))
        }
        is Block.Item -> Row(Modifier.fillMaxWidth().padding(start = 4.dp, bottom = 6.dp)) {
            Text(block.marker, style = body.copy(color = theme.dim), modifier = Modifier.width((size * 1.6f).dp))
            Text(block.text, style = body.copy(textAlign = TextAlign.Start), modifier = Modifier.weight(1f))
        }
        is Block.Code -> Box(
            Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(theme.fg.copy(alpha = 0.07f))
                .padding(12.dp),
        ) {
            Text(block.text, style = mono)
        }
        is Block.Mono -> Text(block.line.ifEmpty { " " }, style = mono, modifier = Modifier.fillMaxWidth())
        Block.Rule -> Box(
            Modifier.fillMaxWidth().padding(vertical = 14.dp).height(1.dp).background(theme.dim.copy(alpha = 0.4f)),
        )
    }
}

private fun parsePosition(s: String): Pair<Int, Int> {
    val parts = s.split(':')
    return (parts.getOrNull(0)?.toIntOrNull() ?: 0) to (parts.getOrNull(1)?.toIntOrNull() ?: 0)
}

@Composable
fun ReaderMessage(theme: ReaderTheme, title: String, details: String) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(title, color = theme.fg, fontSize = 20.sp, fontFamily = FontFamily.Serif, fontWeight = FontWeight.SemiBold)
        if (details.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text(details, color = theme.dim, fontSize = 14.sp, textAlign = TextAlign.Center)
        }
    }
}
