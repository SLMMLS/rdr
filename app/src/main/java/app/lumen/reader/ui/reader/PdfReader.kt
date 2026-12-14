package app.lumen.reader.ui.reader

import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsIgnoringVisibility
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.lumen.reader.data.BookEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** Обёртка над системным PdfRenderer: страницы рисуются по одной, готовые держим в кэше (≈32 МБ). */
private class PdfDoc(private val pfd: ParcelFileDescriptor, private val renderer: PdfRenderer) {
    val pageCount: Int = renderer.pageCount
    private val lock = Mutex()
    private val cache = object : LruCache<Int, Bitmap>(32 * 1024 * 1024) {
        override fun sizeOf(key: Int, value: Bitmap): Int = value.byteCount
    }

    suspend fun render(index: Int, widthPx: Int): Bitmap {
        val cached = cache.get(index)
        if (cached != null && cached.width == widthPx) return cached
        return lock.withLock {
            withContext(Dispatchers.Default) {
                renderer.openPage(index).use { page ->
                    val h = (widthPx * page.height.toFloat() / page.width).roundToInt().coerceAtLeast(1)
                    val bmp = Bitmap.createBitmap(widthPx, h, Bitmap.Config.ARGB_8888)
                    bmp.eraseColor(android.graphics.Color.WHITE)
                    page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    bmp
                }
            }.also { cache.put(index, it) }
        }
    }

    fun close() {
        runCatching { renderer.close() }
        runCatching { pfd.close() }
    }
}

// Тёмная тема: инвертируем белую страницу в мягкий «чёрный с бумажным текстом».
private val InvertFilter = ColorFilter.colorMatrix(
    ColorMatrix(
        floatArrayOf(
            -0.86f, 0f, 0f, 0f, 232f,
            0f, -0.86f, 0f, 0f, 232f,
            0f, 0f, -0.86f, 0f, 232f,
            0f, 0f, 0f, 1f, 0f,
        ),
    ),
)

@Composable
fun PdfReader(book: BookEntity, settings: ReaderSettings, controller: ReaderController, onTap: () -> Unit) {
    val context = LocalContext.current
    val opened by produceState<Result<PdfDoc>?>(null, book.id) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val pfd = context.contentResolver.openFileDescriptor(Uri.parse(book.uri), "r")
                    ?: error("Не удалось открыть файл")
                try {
                    PdfDoc(pfd, PdfRenderer(pfd))
                } catch (e: Throwable) {
                    pfd.close()
                    throw e
                }
            }
        }
    }
    val result = opened
    DisposableEffect(result) {
        onDispose { result?.getOrNull()?.close() }
    }
    when {
        result == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(Modifier.size(28.dp), color = settings.theme.dim, strokeWidth = 2.dp)
        }
        result.isFailure -> ReaderMessage(
            settings.theme,
            "Не удалось открыть PDF",
            "Возможно, файл защищён паролем или повреждён.",
        )
        else -> PdfContent(result.getOrThrow(), book, settings, controller, onTap)
    }
}

@Composable
private fun PdfContent(doc: PdfDoc, book: BookEntity, st: ReaderSettings, controller: ReaderController, onTap: () -> Unit) {
    val count = doc.pageCount
    val startPage = remember(book.id) { book.position.removePrefix("page:").toIntOrNull() ?: 0 }
    val pager = rememberPagerState(initialPage = startPage.coerceIn(0, (count - 1).coerceAtLeast(0))) { count }
    val scope = rememberCoroutineScope()
    val currentOnTap by rememberUpdatedState(onTap)
    val invert = st.theme.bg.luminance() < 0.2f
    val bars = WindowInsets.systemBarsIgnoringVisibility.asPaddingValues()

    LaunchedEffect(pager, doc) {
        snapshotFlow { pager.currentPage }.collect { p ->
            controller.progress = if (count > 1) p / (count - 1f) else 1f
            controller.label = "Стр. ${p + 1} из $count"
            controller.position = "page:$p"
        }
    }
    LaunchedEffect(controller.seekRequest) {
        val f = controller.seekRequest ?: return@LaunchedEffect
        pager.scrollToPage((f * (count - 1)).roundToInt().coerceIn(0, (count - 1).coerceAtLeast(0)))
        controller.seekRequest = null
    }

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectTapGestures { pos ->
                    when {
                        pos.x < size.width * 0.2f -> scope.launch {
                            if (pager.currentPage > 0) pager.animateScrollToPage(pager.currentPage - 1)
                        }
                        pos.x > size.width * 0.8f -> scope.launch {
                            if (pager.currentPage < count - 1) pager.animateScrollToPage(pager.currentPage + 1)
                        }
                        else -> currentOnTap()
                    }
                }
            },
    ) {
        val widthPx = constraints.maxWidth
        HorizontalPager(state = pager, modifier = Modifier.fillMaxSize(), beyondViewportPageCount = 1) { index ->
            PdfPage(doc, index, widthPx, invert, bars.calculateTopPadding(), bars.calculateBottomPadding())
        }
    }
}

@Composable
private fun PdfPage(doc: PdfDoc, index: Int, widthPx: Int, invert: Boolean, topPad: Dp, bottomPad: Dp) {
    val bitmap by produceState<ImageBitmap?>(null, doc, index, widthPx) {
        value = runCatching { doc.render(index, widthPx).asImageBitmap() }.getOrNull()
    }
    Box(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        contentAlignment = Alignment.TopCenter,
    ) {
        val image = bitmap
        if (image != null) {
            Image(
                bitmap = image,
                contentDescription = null,
                modifier = Modifier.fillMaxWidth().padding(top = topPad, bottom = bottomPad),
                contentScale = ContentScale.FillWidth,
                colorFilter = if (invert) InvertFilter else null,
            )
        } else {
            Box(Modifier.fillMaxWidth().height(420.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
            }
        }
    }
}
