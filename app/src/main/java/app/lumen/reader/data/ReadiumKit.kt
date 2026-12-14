@file:OptIn(ExperimentalReadiumApi::class)

package app.lumen.reader.data

import android.content.Context
import android.net.Uri
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.util.AbsoluteUrl
import org.readium.r2.shared.util.asset.AssetRetriever
import org.readium.r2.shared.util.getOrElse
import org.readium.r2.shared.util.http.DefaultHttpClient
import org.readium.r2.shared.util.toUrl
import org.readium.r2.streamer.PublicationOpener
import org.readium.r2.streamer.parser.DefaultPublicationParser
import java.io.File
import java.io.IOException

/**
 * Обёртка над Readium Kotlin Toolkit 3.4: открывает EPUB по ссылке (content://, file://).
 * PDF Readium не обрабатывает — для него у нас свой движок (PdfRenderer), поэтому pdfFactory = null.
 */
class ReadiumKit(context: Context) {
    private val httpClient = DefaultHttpClient()
    private val assetRetriever = AssetRetriever(context.contentResolver, httpClient)
    private val publicationOpener = PublicationOpener(
        publicationParser = DefaultPublicationParser(
            context = context,
            httpClient = httpClient,
            assetRetriever = assetRetriever,
            pdfFactory = null,
        ),
    )

    suspend fun open(url: AbsoluteUrl): Publication {
        val asset = assetRetriever.retrieve(url)
            .getOrElse { throw IOException("Не удалось открыть файл: ${it.message}") }
        return publicationOpener.open(asset, allowUserInteraction = false)
            .getOrElse { throw IOException("Не удалось прочитать книгу: ${it.message}") }
    }

    fun urlOf(uri: String): AbsoluteUrl =
        Uri.parse(uri).toUrl() as? AbsoluteUrl ?: throw IOException("Неподдерживаемый адрес файла")

    fun urlOf(file: File): AbsoluteUrl = file.toUrl(isDirectory = false)
}
