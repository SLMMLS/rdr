package app.lumen.reader.data

enum class Kind { BOOK, DOCUMENT, CODE, OTHER }

/** Чем открываем файл. EPUB — Readium (FB2 конвертируется в EPUB на лету). NONE — формат распознан, но движок появится позже. */
enum class Engine { TEXT, PDF, EPUB, NONE }

enum class Format(
    val label: String,
    val kind: Kind,
    val engine: Engine,
    val extensions: List<String>,
) {
    // ── Книги (топ-10) ──
    EPUB("EPUB", Kind.BOOK, Engine.EPUB, listOf("epub")),
    PDF("PDF", Kind.BOOK, Engine.PDF, listOf("pdf")),
    FB2("FB2", Kind.BOOK, Engine.EPUB, listOf("fb2", "fb2.zip", "fbz")),
    MOBI("MOBI", Kind.BOOK, Engine.NONE, listOf("mobi")),
    AZW3("AZW3", Kind.BOOK, Engine.NONE, listOf("azw3", "azw", "kf8")),
    DJVU("DJVU", Kind.BOOK, Engine.NONE, listOf("djvu", "djv")),
    CBZ("CBZ", Kind.BOOK, Engine.NONE, listOf("cbz")),
    CBR("CBR", Kind.BOOK, Engine.NONE, listOf("cbr")),
    DOCX("DOCX", Kind.BOOK, Engine.NONE, listOf("docx")),
    RTF("RTF", Kind.BOOK, Engine.NONE, listOf("rtf")),

    // ── Файлы ──
    TXT("TXT", Kind.DOCUMENT, Engine.TEXT, listOf("txt", "text")),
    MD("MD", Kind.DOCUMENT, Engine.TEXT, listOf("md", "markdown", "mdown")),
    HTML("HTML", Kind.DOCUMENT, Engine.TEXT, listOf("html", "htm", "xhtml")),
    XML("XML", Kind.DOCUMENT, Engine.TEXT, listOf("xml")),
    JSON("JSON", Kind.DOCUMENT, Engine.TEXT, listOf("json")),
    CSV("CSV", Kind.DOCUMENT, Engine.TEXT, listOf("csv", "tsv")),
    LOG("LOG", Kind.DOCUMENT, Engine.TEXT, listOf("log")),
    YAML("YAML", Kind.DOCUMENT, Engine.TEXT, listOf("yaml", "yml")),
    INI("INI", Kind.DOCUMENT, Engine.TEXT, listOf("ini", "cfg", "conf", "properties", "toml")),
    ODT("ODT", Kind.DOCUMENT, Engine.NONE, listOf("odt")),
    CODE(
        "CODE", Kind.CODE, Engine.TEXT,
        listOf("kt", "java", "py", "js", "ts", "c", "cpp", "h", "cs", "go", "rs", "sh", "sql", "css", "php", "rb", "swift", "lua"),
    ),

    // Любой другой файл, добавленный вручную
    OTHER("FILE", Kind.OTHER, Engine.NONE, emptyList());

    companion object {
        /** Определяет формат по имени файла; null — расширение нам незнакомо. */
        fun detect(fileName: String): Format? {
            val n = fileName.lowercase()
            return Format.entries.firstOrNull { f -> f.extensions.any { n.endsWith(".$it") } }
        }

        fun of(name: String): Format = Format.entries.firstOrNull { it.name == name } ?: OTHER
    }
}
