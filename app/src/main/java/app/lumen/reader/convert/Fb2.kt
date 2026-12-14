package app.lumen.reader.convert

import org.w3c.dom.Document
import org.w3c.dom.Element
import org.w3c.dom.Node
import org.xml.sax.InputSource
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.io.StringReader
import java.nio.charset.Charset
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.Instant
import java.util.Base64
import java.util.UUID
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.xml.parsers.DocumentBuilderFactory

/** Что известно о книге из блока description (до конвертации). */
class Fb2Meta(
    val title: String,
    val author: String?,
    val lang: String,
    val cover: ByteArray?,
)

/**
 * FB2 → EPUB 3. Чистый Kotlin без Android-зависимостей (поэтому проверяется обычным JVM-тестом).
 * Поддерживает: вложенные секции, эпиграфы, цитаты, стихи, таблицы, сноски, картинки (base64),
 * обложку, оглавление, FB2 в ZIP (.fb2.zip, .fbz), кодировки windows-1251/UTF-8 и «битый» XML.
 */
object Fb2 {
    private const val MAX_BYTES = 200 * 1024 * 1024

    // ───────────── публичный API ─────────────

    fun readMeta(input: InputStream): Fb2Meta = meta(parse(loadBytes(input)))

    /** Конвертирует FB2 в EPUB и пишет его в [output]. [idSeed] — любая строка, из неё строится стабильный UUID книги. */
    fun convert(input: InputStream, output: OutputStream, idSeed: String): Fb2Meta {
        val doc = parse(loadBytes(input))
        val meta = meta(doc)
        Builder(doc, meta, idSeed).write(output)
        return meta
    }

    // ───────────── загрузка и разбор ─────────────

    private fun loadBytes(input: InputStream): ByteArray {
        val raw = readLimited(input)
        if (raw.size > 4 && raw[0] == 'P'.code.toByte() && raw[1] == 'K'.code.toByte()) {
            ZipInputStream(ByteArrayInputStream(raw)).use { zip ->
                var entry = zip.nextEntry
                var fallback: ByteArray? = null
                while (entry != null) {
                    if (!entry.isDirectory) {
                        val bytes = readLimited(zip)
                        if (entry.name.lowercase().endsWith(".fb2")) return bytes
                        if (fallback == null) fallback = bytes
                    }
                    entry = zip.nextEntry
                }
                return fallback ?: throw IllegalArgumentException("В архиве нет файла FB2")
            }
        }
        return raw
    }

    private fun readLimited(input: InputStream): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(64 * 1024)
        var total = 0
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            total += n
            if (total > MAX_BYTES) throw IllegalArgumentException("Файл слишком большой")
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    private fun newBuilder() = DocumentBuilderFactory.newInstance().apply {
        isNamespaceAware = false
        isValidating = false
        isIgnoringComments = true
        runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", false) }
    }.newDocumentBuilder().apply {
        setEntityResolver { _, _ -> InputSource(StringReader("")) }
        setErrorHandler(object : org.xml.sax.ErrorHandler {
            override fun warning(e: org.xml.sax.SAXParseException) {}
            override fun error(e: org.xml.sax.SAXParseException) {}
            override fun fatalError(e: org.xml.sax.SAXParseException) { throw e }
        })
    }

    private fun parse(bytes: ByteArray): Document {
        try {
            return newBuilder().parse(ByteArrayInputStream(bytes))
        } catch (first: Exception) {
            // Часть FB2 «ломает» XML: голые амперсанды, управляющие символы, неверная кодировка в заголовке.
            val text = sanitize(decodeXml(bytes))
            try {
                return newBuilder().parse(InputSource(StringReader(text)))
            } catch (second: Exception) {
                throw IllegalArgumentException("Не удалось разобрать FB2: ${second.message ?: first.message}")
            }
        }
    }

    private fun decodeXml(bytes: ByteArray): String {
        val head = String(bytes, 0, minOf(bytes.size, 300), Charsets.ISO_8859_1)
        val declared = Regex("encoding\\s*=\\s*[\"']([A-Za-z0-9_\\-]+)[\"']").find(head)?.groupValues?.get(1)
        val charset = runCatching { Charset.forName(declared ?: "UTF-8") }.getOrDefault(Charsets.UTF_8)
        return String(bytes, charset).removePrefix("\uFEFF")
    }

    private fun sanitize(s: String): String {
        val noCtl = s.replace(Regex("[\\x00-\\x08\\x0B\\x0C\\x0E-\\x1F]"), "")
        return noCtl.replace(Regex("&(?!(amp|lt|gt|quot|apos|#[0-9]+|#x[0-9a-fA-F]+);)"), "&amp;")
    }

    // ───────────── DOM-утилиты ─────────────

    private fun Element.kids(name: String): List<Element> {
        val out = ArrayList<Element>()
        var n: Node? = firstChild
        while (n != null) {
            if (n is Element && n.tagName == name) out.add(n)
            n = n.nextSibling
        }
        return out
    }

    private fun Element.kid(name: String): Element? = kids(name).firstOrNull()

    private fun Element.elements(): List<Element> {
        val out = ArrayList<Element>()
        var n: Node? = firstChild
        while (n != null) {
            if (n is Element) out.add(n)
            n = n.nextSibling
        }
        return out
    }

    private fun Element.href(): String? {
        for (name in listOf("l:href", "xlink:href", "xl:href", "href")) {
            if (hasAttribute(name)) return getAttribute(name)
        }
        for (i in 0 until attributes.length) {
            val a = attributes.item(i)
            if (a.nodeName.endsWith(":href")) return a.nodeValue
        }
        return null
    }

    private fun plainText(e: Element): String = e.textContent.replace(Regex("\\s+"), " ").trim()

    private fun personName(a: Element): String {
        val parts = listOf("first-name", "middle-name", "last-name").mapNotNull { a.kid(it)?.let(::plainText)?.takeIf { s -> s.isNotEmpty() } }
        return parts.joinToString(" ").ifEmpty { a.kid("nickname")?.let(::plainText).orEmpty() }
    }

    private fun meta(doc: Document): Fb2Meta {
        val root = doc.documentElement
        val info = root.kid("description")?.kid("title-info")
        val title = info?.kid("book-title")?.let(::plainText)?.takeIf { it.isNotEmpty() } ?: "Без названия"
        val author = info?.kids("author")?.map(::personName)?.filter { it.isNotEmpty() }?.joinToString(", ")?.ifEmpty { null }
        val lang = info?.kid("lang")?.let(::plainText)?.takeIf { it.isNotEmpty() } ?: "ru"
        val coverId = info?.kid("coverpage")?.kid("image")?.href()?.removePrefix("#")
        val cover = coverId?.let { id -> binaries(root)[id]?.second }
        return Fb2Meta(title, author, lang, cover)
    }

    /** id → (content-type, bytes) */
    private fun binaries(root: Element): Map<String, Pair<String, ByteArray>> {
        val map = LinkedHashMap<String, Pair<String, ByteArray>>()
        for (b in root.kids("binary")) {
            val id = b.getAttribute("id")
            if (id.isEmpty()) continue
            val data = runCatching { Base64.getMimeDecoder().decode(b.textContent.trim()) }.getOrNull() ?: continue
            map[id] = b.getAttribute("content-type") to data
        }
        return map
    }

    // ───────────── сборка EPUB ─────────────

    private class Chapter(val file: String, val title: String, val html: StringBuilder)
    private class TocItem(val title: String, val file: String, val id: String, val depth: Int)

    private class Builder(doc: Document, val meta: Fb2Meta, val idSeed: String) {
        val root: Element = doc.documentElement
        val bins = binaries(root)
        val idToFile = HashMap<String, String>()
        val usedImages = LinkedHashMap<String, Pair<String, String>>() // id → (файл, mime)
        val chapters = ArrayList<Chapter>()
        val toc = ArrayList<TocItem>()
        var autoId = 0
        var coverFile: Pair<String, String>? = null

        fun write(output: OutputStream) {
            renderBooks()
            val notes = renderNotes()
            resolveLinks()
            writeZip(output, notes)
        }

        // ── разметка ──

        private fun esc(s: String): String {
            val sb = StringBuilder(s.length + 16)
            for (ch in s) {
                when {
                    ch == '&' -> sb.append("&amp;")
                    ch == '<' -> sb.append("&lt;")
                    ch == '>' -> sb.append("&gt;")
                    ch == '"' -> sb.append("&quot;")
                    ch.code < 32 && ch != '\n' && ch != '\t' && ch != '\r' -> {}
                    else -> sb.append(ch)
                }
            }
            return sb.toString()
        }

        private fun xmlId(raw: String): String {
            val clean = raw.replace(Regex("[^A-Za-z0-9_.\\-]"), "_")
            return if (clean.isEmpty() || !(clean[0].isLetter() || clean[0] == '_')) "i_$clean" else clean
        }

        private fun mimeToExt(mime: String, data: ByteArray): String? = when {
            mime.contains("jpeg") || mime.contains("jpg") -> "jpg"
            mime.contains("png") -> "png"
            mime.contains("gif") -> "gif"
            mime.contains("webp") -> "webp"
            mime.contains("svg") -> "svg"
            data.size > 3 && data[0] == 0xFF.toByte() && data[1] == 0xD8.toByte() -> "jpg"
            data.size > 4 && data[0] == 0x89.toByte() && data[1] == 'P'.code.toByte() -> "png"
            else -> null
        }

        private fun imageFile(id: String): String? {
            usedImages[id]?.let { return it.first }
            val (mime, data) = bins[id] ?: return null
            val ext = mimeToExt(mime, data) ?: return null
            val mediaType = when (ext) {
                "jpg" -> "image/jpeg"; "png" -> "image/png"; "gif" -> "image/gif"
                "webp" -> "image/webp"; else -> "image/svg+xml"
            }
            val file = "img${usedImages.size + 1}.$ext"
            usedImages[id] = file to mediaType
            return file
        }

        private fun inline(e: Element, sb: StringBuilder) {
            var n: Node? = e.firstChild
            while (n != null) {
                when (n) {
                    is Element -> inlineElement(n, sb)
                    else -> if (n.nodeType == Node.TEXT_NODE || n.nodeType == Node.CDATA_SECTION_NODE) sb.append(esc(n.nodeValue ?: ""))
                }
                n = n.nextSibling
            }
        }

        private fun wrap(tag: String, e: Element, sb: StringBuilder, cls: String? = null) {
            sb.append('<').append(tag)
            if (cls != null) sb.append(" class=\"").append(cls).append('"')
            sb.append('>')
            inline(e, sb)
            sb.append("</").append(tag).append('>')
        }

        private fun inlineElement(e: Element, sb: StringBuilder) {
            when (e.tagName) {
                "strong" -> wrap("strong", e, sb)
                "emphasis" -> wrap("em", e, sb)
                "strikethrough" -> wrap("s", e, sb)
                "sub" -> wrap("sub", e, sb)
                "sup" -> wrap("sup", e, sb)
                "code" -> wrap("code", e, sb)
                "style" -> wrap("span", e, sb, xmlId(e.getAttribute("name").ifEmpty { "style" }))
                "a" -> {
                    val href = e.href().orEmpty()
                    val isNote = e.getAttribute("type") == "note"
                    if (href.startsWith("#")) {
                        sb.append("<a href=\"@@").append(xmlId(href.drop(1))).append("@@\"")
                        if (isNote) sb.append(" epub:type=\"noteref\" class=\"noteref\"")
                        sb.append('>')
                    } else {
                        sb.append("<a href=\"").append(esc(href)).append("\">")
                    }
                    inline(e, sb)
                    sb.append("</a>")
                }
                "image" -> imageTag(e, sb, block = false)
                else -> inline(e, sb)
            }
        }

        private fun imageTag(e: Element, sb: StringBuilder, block: Boolean) {
            val id = e.href()?.removePrefix("#") ?: return
            val file = imageFile(id) ?: return
            val alt = esc(e.getAttribute("alt"))
            if (block) sb.append("<div class=\"img\">")
            sb.append("<img src=\"images/").append(file).append("\" alt=\"").append(alt).append("\"/>")
            if (block) sb.append("</div>")
        }

        private fun registerId(e: Element, file: String): String {
            val raw = e.getAttribute("id")
            val id = if (raw.isNotEmpty()) xmlId(raw) else "s${++autoId}"
            idToFile[id] = file
            return id
        }

        private fun titleText(t: Element): String =
            t.elements().filter { it.tagName == "p" }.joinToString(" ") { plainText(it) }.ifEmpty { plainText(t) }

        private fun titleHtml(t: Element, level: Int, sb: StringBuilder) {
            val lvl = level.coerceIn(1, 6)
            sb.append("<h").append(lvl).append('>')
            val lines = t.elements().filter { it.tagName == "p" }
            if (lines.isEmpty()) inline(t, sb) else lines.forEachIndexed { i, p ->
                if (i > 0) sb.append("<br/>")
                inline(p, sb)
            }
            sb.append("</h").append(lvl).append('>')
        }

        private fun block(e: Element, sb: StringBuilder, depth: Int, file: String) {
            when (e.tagName) {
                "p" -> wrap("p", e, sb)
                "empty-line" -> sb.append("<p class=\"empty\">&#160;</p>")
                "subtitle" -> wrap("p", e, sb, "subtitle")
                "text-author" -> wrap("p", e, sb, "text-author")
                "date" -> wrap("p", e, sb, "date")
                "v" -> wrap("p", e, sb, "v")
                "image" -> imageTag(e, sb, block = true)
                "epigraph" -> container("blockquote", "epigraph", e, sb, depth, file)
                "cite" -> container("blockquote", "cite", e, sb, depth, file)
                "annotation" -> container("div", "annotation", e, sb, depth, file)
                "poem" -> {
                    sb.append("<div class=\"poem\">")
                    for (c in e.elements()) {
                        if (c.tagName == "title") sb.append("<p class=\"poem-title\">").append(esc(titleText(c))).append("</p>") else block(c, sb, depth, file)
                    }
                    sb.append("</div>")
                }
                "stanza" -> container("div", "stanza", e, sb, depth, file)
                "table" -> {
                    sb.append("<table>")
                    for (tr in e.kids("tr")) {
                        sb.append("<tr>")
                        for (c in tr.elements()) {
                            val tag = if (c.tagName == "th") "th" else "td"
                            sb.append('<').append(tag)
                            c.getAttribute("colspan").toIntOrNull()?.let { sb.append(" colspan=\"").append(it).append('"') }
                            c.getAttribute("rowspan").toIntOrNull()?.let { sb.append(" rowspan=\"").append(it).append('"') }
                            sb.append('>')
                            inline(c, sb)
                            sb.append("</").append(tag).append('>')
                        }
                        sb.append("</tr>")
                    }
                    sb.append("</table>")
                }
                "section" -> section(e, sb, depth, file)
                "title" -> titleHtml(e, depth + 1, sb)
                else -> {}
            }
        }

        private fun container(tag: String, cls: String, e: Element, sb: StringBuilder, depth: Int, file: String) {
            sb.append('<').append(tag).append(" class=\"").append(cls).append("\">")
            for (c in e.elements()) block(c, sb, depth, file)
            sb.append("</").append(tag).append('>')
        }

        private fun section(e: Element, sb: StringBuilder, depth: Int, file: String) {
            val id = registerId(e, file)
            val title = e.kid("title")
            if (title != null && depth <= 3) toc.add(TocItem(titleText(title).ifEmpty { "…" }, file, id, depth))
            sb.append("<section id=\"").append(id).append("\">")
            for (c in e.elements()) {
                if (c.tagName == "title") titleHtml(c, depth + 1, sb) else block(c, sb, depth + 1, file)
            }
            sb.append("</section>")
        }

        // ── структура книги ──

        private fun mainBodies(): List<Element> =
            root.kids("body").filter { it.getAttribute("name").lowercase().let { n -> n != "notes" && n != "comments" } }

        private fun newChapter(title: String): Chapter {
            val ch = Chapter("ch%03d.xhtml".format(chapters.size + 1), title, StringBuilder())
            chapters.add(ch)
            return ch
        }

        private fun renderBooks() {
            // Титульный лист: название, автор, аннотация.
            val info = root.kid("description")?.kid("title-info")
            val front = newChapter(meta.title)
            front.html.append("<section class=\"titlepage\"><h1>").append(esc(meta.title)).append("</h1>")
            meta.author?.let { front.html.append("<p class=\"author\">").append(esc(it)).append("</p>") }
            info?.kid("annotation")?.let { container("div", "annotation", it, front.html, 1, front.file) }
            front.html.append("</section>")
            toc.add(TocItem(meta.title, front.file, "", 1))

            for (body in mainBodies()) {
                val sections = body.kids("section")
                // Название тела (редко) и вступительные эпиграфы.
                val intro = body.elements().filter { it.tagName != "section" }
                if (intro.isNotEmpty()) {
                    val ch = newChapter(body.kid("title")?.let(::titleText) ?: "")
                    for (c in intro) if (c.tagName == "title") titleHtml(c, 1, ch.html) else block(c, ch.html, 1, ch.file)
                }
                // Если вся книга — одна секция, делим по вложенным.
                var units = sections
                while (units.size == 1 && units[0].kids("section").isNotEmpty()) {
                    val only = units[0]
                    val pre = only.elements().filter { it.tagName != "section" }
                    if (pre.isNotEmpty()) {
                        val ch = newChapter(only.kid("title")?.let(::titleText) ?: "")
                        for (c in pre) if (c.tagName == "title") titleHtml(c, 1, ch.html) else block(c, ch.html, 1, ch.file)
                    }
                    units = only.kids("section")
                }
                for (s in units) {
                    val ch = newChapter(s.kid("title")?.let(::titleText) ?: "")
                    section(s, ch.html, 1, ch.file)
                }
            }
            if (chapters.size == 1) {
                val ch = chapters[0]
                if (ch.html.length < 200) ch.html.append("<p>(Пустая книга)</p>")
            }
        }

        private fun renderNotes(): Chapter? {
            val bodies = root.kids("body").filter { it.getAttribute("name").lowercase().let { n -> n == "notes" || n == "comments" } }
            if (bodies.isEmpty()) return null
            val ch = Chapter("notes.xhtml", "Примечания", StringBuilder())
            for (body in bodies) {
                ch.html.append("<section class=\"notes\">")
                for (c in body.elements()) {
                    if (c.tagName == "title") titleHtml(c, 1, ch.html) else if (c.tagName == "section") {
                        val id = registerId(c, ch.file)
                        ch.html.append("<aside id=\"").append(id).append("\" epub:type=\"footnote\">")
                        for (x in c.elements()) if (x.tagName == "title") ch.html.append("<p class=\"note-title\">").append(esc(titleText(x))).append("</p>") else block(x, ch.html, 2, ch.file)
                        ch.html.append("</aside>")
                    } else block(c, ch.html, 1, ch.file)
                }
                ch.html.append("</section>")
            }
            return ch
        }

        private fun resolveLinks() {
            val re = Regex("@@([^@]+)@@")
            val fix = { text: String ->
                re.replace(text) { m ->
                    val id = m.groupValues[1]
                    val f = idToFile[id]
                    if (f != null) "$f#$id" else "#"
                }
            }
            for (ch in chapters) {
                val fixed = fix(ch.html.toString())
                ch.html.setLength(0)
                ch.html.append(fixed)
            }
        }

        // ── запись архива ──

        private fun page(title: String, body: String): String =
            "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<!DOCTYPE html>\n" +
                "<html xmlns=\"http://www.w3.org/1999/xhtml\" xmlns:epub=\"http://www.idpf.org/2007/ops\" xml:lang=\"${esc(meta.lang)}\" lang=\"${esc(meta.lang)}\">\n" +
                "<head><meta charset=\"utf-8\"/><title>${esc(title)}</title><link rel=\"stylesheet\" type=\"text/css\" href=\"style.css\"/></head>\n" +
                "<body>$body</body>\n</html>\n"

        private fun writeZip(output: OutputStream, notes: Chapter?) {
            // Ссылки на сноски из других файлов уже разрешены; файл заметок тоже нужно «починить».
            notes?.let { n ->
                val fixed = Regex("@@([^@]+)@@").replace(n.html.toString()) { m ->
                    val id = m.groupValues[1]
                    idToFile[id]?.let { "$it#$id" } ?: "#"
                }
                n.html.setLength(0); n.html.append(fixed)
            }
            val zip = ZipOutputStream(output)
            // mimetype — первым и без сжатия, как требует спецификация.
            val mt = "application/epub+zip".toByteArray(Charsets.US_ASCII)
            val crc = CRC32().apply { update(mt) }
            zip.putNextEntry(ZipEntry("mimetype").apply { method = ZipEntry.STORED; size = mt.size.toLong(); compressedSize = mt.size.toLong(); this.crc = crc.value })
            zip.write(mt); zip.closeEntry()

            fun put(name: String, data: ByteArray) { zip.putNextEntry(ZipEntry(name)); zip.write(data); zip.closeEntry() }
            fun put(name: String, text: String) = put(name, text.toByteArray(Charsets.UTF_8))

            put("META-INF/container.xml",
                "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<container version=\"1.0\" xmlns=\"urn:oasis:names:tc:opendocument:xmlns:container\">" +
                    "<rootfiles><rootfile full-path=\"OEBPS/content.opf\" media-type=\"application/oebps-package+xml\"/></rootfiles></container>")
            put("OEBPS/style.css", CSS)

            // Обложка
            var coverImg: Pair<String, String>? = null
            meta.cover?.let { data ->
                val coverId = root.kid("description")?.kid("title-info")?.kid("coverpage")?.kid("image")?.href()?.removePrefix("#")
                coverId?.let { id -> imageFile(id)?.let { f -> coverImg = f to usedImages[id]!!.second } }
            }
            val cover = coverImg
            if (cover != null) {
                put("OEBPS/cover.xhtml", page(meta.title, "<div class=\"cover\"><img src=\"images/${cover.first}\" alt=\"\"/></div>"))
            }
            for (ch in chapters) put("OEBPS/${ch.file}", page(ch.title.ifEmpty { meta.title }, ch.html.toString()))
            if (notes != null) put("OEBPS/${notes.file}", page(notes.title, notes.html.toString()))
            for ((id, f) in usedImages) put("OEBPS/images/${f.first}", bins[id]!!.second)

            // Оглавление
            val nav = StringBuilder("<nav epub:type=\"toc\" id=\"toc\"><h1>Оглавление</h1><ol>")
            var prevDepth = 1
            var first = true
            for (t in toc) {
                val href = if (t.id.isEmpty()) t.file else "${t.file}#${t.id}"
                val depth = t.depth.coerceAtLeast(1)
                if (!first) {
                    if (depth > prevDepth) nav.append("<ol>")
                    else { repeat(prevDepth - depth) { nav.append("</li></ol>") }; nav.append("</li>") }
                }
                nav.append("<li><a href=\"").append(href).append("\">").append(esc(t.title)).append("</a>")
                prevDepth = depth; first = false
            }
            if (!first) { repeat(prevDepth - 1) { nav.append("</li></ol>") }; nav.append("</li>") }
            if (notes != null) nav.append("<li><a href=\"${notes.file}\">Примечания</a></li>")
            nav.append("</ol></nav>")
            put("OEBPS/nav.xhtml", page("Оглавление", nav.toString()))

            // OPF
            val uuid = UUID.nameUUIDFromBytes(idSeed.toByteArray(Charsets.UTF_8))
            val modified = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss'Z'").withZone(ZoneOffset.UTC).format(Instant.now())
            val opf = StringBuilder()
            opf.append("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<package xmlns=\"http://www.idpf.org/2007/opf\" version=\"3.0\" unique-identifier=\"bookid\" xml:lang=\"${esc(meta.lang)}\">\n")
            opf.append("<metadata xmlns:dc=\"http://purl.org/dc/elements/1.1/\">")
            opf.append("<dc:identifier id=\"bookid\">urn:uuid:$uuid</dc:identifier>")
            opf.append("<dc:title>${esc(meta.title)}</dc:title>")
            meta.author?.split(", ")?.forEach { opf.append("<dc:creator>${esc(it)}</dc:creator>") }
            opf.append("<dc:language>${esc(meta.lang)}</dc:language>")
            opf.append("<meta property=\"dcterms:modified\">$modified</meta>")
            if (cover != null) opf.append("<meta name=\"cover\" content=\"cover-image\"/>")
            opf.append("</metadata>\n<manifest>")
            opf.append("<item id=\"nav\" href=\"nav.xhtml\" media-type=\"application/xhtml+xml\" properties=\"nav\"/>")
            opf.append("<item id=\"css\" href=\"style.css\" media-type=\"text/css\"/>")
            if (cover != null) {
                opf.append("<item id=\"cover\" href=\"cover.xhtml\" media-type=\"application/xhtml+xml\"/>")
                opf.append("<item id=\"cover-image\" href=\"images/${cover.first}\" media-type=\"${cover.second}\" properties=\"cover-image\"/>")
            }
            chapters.forEachIndexed { i, ch -> opf.append("<item id=\"c$i\" href=\"${ch.file}\" media-type=\"application/xhtml+xml\"/>") }
            if (notes != null) opf.append("<item id=\"notes\" href=\"${notes.file}\" media-type=\"application/xhtml+xml\"/>")
            var k = 0
            for ((_, f) in usedImages) {
                if (cover != null && f.first == cover.first) continue
                opf.append("<item id=\"im${k++}\" href=\"images/${f.first}\" media-type=\"${f.second}\"/>")
            }
            opf.append("</manifest>\n<spine>")
            if (cover != null) opf.append("<itemref idref=\"cover\"/>")
            chapters.indices.forEach { opf.append("<itemref idref=\"c$it\"/>") }
            if (notes != null) opf.append("<itemref idref=\"notes\"/>")
            opf.append("</spine>\n</package>\n")
            put("OEBPS/content.opf", opf.toString())
            zip.finish()
        }
    }

    private const val CSS = """
body { margin: 0; padding: 0; }
h1, h2, h3, h4, h5, h6 { text-align: center; font-weight: bold; margin: 1.6em 0 0.8em; page-break-after: avoid; }
p { margin: 0 0 0.4em; text-indent: 1.3em; text-align: justify; }
p.empty { text-indent: 0; }
p.subtitle { text-indent: 0; text-align: center; font-weight: bold; margin: 1em 0; }
p.text-author { text-indent: 0; text-align: right; font-style: italic; }
p.date { text-indent: 0; text-align: right; }
p.author { text-indent: 0; text-align: center; font-style: italic; }
p.noteref, a.noteref { vertical-align: super; font-size: 0.75em; text-decoration: none; }
blockquote.epigraph { margin: 1em 0 1em 20%; font-style: italic; }
blockquote.epigraph p { text-indent: 0; }
blockquote.cite { margin: 1em 1.5em; }
div.annotation { margin: 1em 0; font-style: italic; }
div.annotation p { text-indent: 0; }
div.poem { margin: 1em 0 1em 8%; }
div.stanza { margin: 0 0 1em; }
p.v { text-indent: 0; text-align: left; margin: 0; }
p.poem-title { text-indent: 0; text-align: center; font-weight: bold; margin: 1em 0; }
div.img { text-align: center; margin: 1em 0; }
div.img img, p img { max-width: 100%; }
div.cover { text-align: center; }
div.cover img { max-width: 100%; max-height: 100%; }
table { border-collapse: collapse; margin: 1em auto; }
td, th { border: 1px solid #888; padding: 0.3em 0.5em; }
section.titlepage { text-align: center; margin-top: 20%; }
"""
}
