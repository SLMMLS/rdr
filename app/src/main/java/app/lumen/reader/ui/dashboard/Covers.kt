package app.lumen.reader.ui.dashboard

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.lumen.reader.data.BookEntity
import app.lumen.reader.data.fmt
import app.lumen.reader.ui.theme.LText
import app.lumen.reader.ui.theme.Lumen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

// Восемь «красителей» для обложек-заглушек: у каждой книги свой, но всё живёт в одной гамме.
private val Dyes = listOf(
    Color(0xFF237E89) to Color(0xFF082A30),
    Color(0xFF9A3F52) to Color(0xFF30101A),
    Color(0xFF5257B8) to Color(0xFF14163F),
    Color(0xFF3F8A60) to Color(0xFF0D2A1B),
    Color(0xFFB07430) to Color(0xFF301C08),
    Color(0xFF86489F) to Color(0xFF25102F),
    Color(0xFF3F74A0) to Color(0xFF0C2136),
    Color(0xFF8A8638) to Color(0xFF26240B),
)

fun coverPalette(book: BookEntity): Pair<Color, Color> =
    Dyes[(book.title.hashCode() and Int.MAX_VALUE) % Dyes.size]

/** Кэш настоящих обложек (файлы лежат в filesDir/covers) и их «основных цветов» для свечения фона. */
object CoverCache {
    private val bitmaps = object : LruCache<String, ImageBitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ImageBitmap): Int = value.asAndroidBitmap().byteCount
    }
    private val glows = ConcurrentHashMap<String, Color>()

    suspend fun load(path: String): ImageBitmap? {
        bitmaps.get(path)?.let { return it }
        return withContext(Dispatchers.IO) {
            BitmapFactory.decodeFile(path)?.asImageBitmap()?.also { bitmaps.put(path, it) }
        }
    }

    /** Цвет, которым светится фон дашборда, пока вы читаете эту книгу. */
    suspend fun glow(path: String): Color? {
        glows[path]?.let { return it }
        return withContext(Dispatchers.IO) {
            val options = BitmapFactory.Options().apply { inSampleSize = 8 }
            val sample = BitmapFactory.decodeFile(path, options) ?: return@withContext null
            val pixel = Bitmap.createScaledBitmap(sample, 1, 1, true).getPixel(0, 0)
            val hsv = FloatArray(3)
            android.graphics.Color.colorToHSV(pixel, hsv)
            val color = if (hsv[1] < 0.12f) {
                Color(0xFF3B4A9E) // серая обложка — нейтральный холодный тон
            } else {
                Color.hsv(hsv[0], (hsv[1] * 1.2f).coerceIn(0.35f, 0.9f), hsv[2].coerceIn(0.55f, 0.95f))
            }
            glows[path] = color
            color
        }
    }
}

@Composable
fun rememberCover(path: String?): State<ImageBitmap?> =
    produceState<ImageBitmap?>(null, path) { value = if (path == null) null else CoverCache.load(path) }

/** Обложка: настоящая, если её удалось достать из книги, иначе — заглушка с названием. */
@Composable
fun BookCover(
    book: BookEntity,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    titleSize: TextUnit = 13.sp,
) {
    val (top, bottom) = coverPalette(book)
    val cover by rememberCover(book.coverPath)
    val image = cover
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier
            .aspectRatio(2f / 3f)
            .shadow(16.dp, shape, ambientColor = top, spotColor = top)
            .clip(shape)
            .background(Brush.verticalGradient(listOf(top, bottom))),
    ) {
        if (image != null) {
            Image(
                bitmap = image,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        // блик, как на стекле
        Box(
            Modifier.fillMaxSize().background(
                Brush.linearGradient(
                    listOf(Color.White.copy(alpha = if (image != null) 0.14f else 0.22f), Color.Transparent),
                    start = Offset.Zero,
                    end = Offset(260f, 420f),
                ),
            ),
        )
        // корешок
        Box(
            Modifier.fillMaxHeight().width(7.dp).background(
                Brush.horizontalGradient(listOf(Color.Black.copy(alpha = 0.40f), Color.Transparent)),
            ),
        )
        if (image == null) {
            LText(
                book.title,
                Modifier.align(Alignment.BottomStart).padding(start = 12.dp, end = 10.dp, bottom = 14.dp),
                size = titleSize,
                color = Color.White.copy(alpha = 0.94f),
                weight = FontWeight.SemiBold,
                serif = true,
                maxLines = 4,
            )
        }
        Box(
            Modifier
                .align(Alignment.TopEnd)
                .padding(7.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(Color.Black.copy(alpha = 0.45f))
                .padding(horizontal = 6.dp, vertical = 2.dp),
        ) {
            LText(book.fmt().label, size = 9.sp, weight = FontWeight.SemiBold, color = Color.White.copy(alpha = 0.9f))
        }
        if (book.progress > 0f) {
            Box(
                Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth(book.progress.coerceIn(0f, 1f))
                    .height(3.dp)
                    .background(Lumen.Lamp),
            )
        }
        if (selected) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)))
            Box(
                Modifier
                    .align(Alignment.TopStart)
                    .padding(8.dp)
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(Lumen.Lamp),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Check, null, tint = Color.Black, modifier = Modifier.size(16.dp))
            }
        }
    }
}
