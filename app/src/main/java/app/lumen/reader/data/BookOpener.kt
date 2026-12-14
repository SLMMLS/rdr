@file:OptIn(ExperimentalReadiumApi::class)

package app.lumen.reader.data

import android.content.Context
import android.net.Uri
import app.lumen.reader.convert.Fb2
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.shared.publication.Publication
import java.io.File
import java.io.IOException

/**
 * Превращает запись библиотеки в открытую «публикацию» Readium.
 * EPUB открывается как есть; FB2 сначала конвертируется в EPUB (результат кэшируется).
 */
class BookOpener(private val context: Context, private val readium: ReadiumKit) {

    suspend fun open(book: BookEntity): Publication = withContext(Dispatchers.IO) {
        val url = when (book.fmt()) {
            Format.EPUB -> readium.urlOf(book.uri)
            Format.FB2 -> readium.urlOf(convertedFb2(book))
            else -> throw IOException("Этот формат пока не читается встроенным движком")
        }
        readium.open(url)
    }

    private fun convertedFb2(book: BookEntity): File {
        val dir = File(context.cacheDir, "epub").apply { mkdirs() }
        val target = File(dir, "${book.id}_${book.sizeBytes}_${book.modified}.epub")
        if (target.exists() && target.length() > 0) return target

        // Убираем устаревшие версии этой же книги.
        dir.listFiles()?.filter { it.name.startsWith("${book.id}_") }?.forEach { it.delete() }

        val tmp = File(dir, target.name + ".tmp")
        val input = context.contentResolver.openInputStream(Uri.parse(book.uri))
            ?: throw IOException("Не удалось открыть файл")
        input.use { src ->
            tmp.outputStream().use { out -> Fb2.convert(src, out, book.uri + book.sizeBytes) }
        }
        if (!tmp.renameTo(target)) throw IOException("Не удалось сохранить преобразованную книгу")
        return target
    }
}
