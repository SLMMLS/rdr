package app.lumen.reader.ui.reader

import android.content.Context
import android.net.Uri
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.core.text.HtmlCompat
import app.lumen.reader.data.BookEntity
import app.lumen.reader.data.Format
import app.lumen.reader.data.fmt
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction

sealed interface Block {
    data class Para(val text: AnnotatedString, val indent: Boolean) : Block
    data class Heading(val level: Int, val text: AnnotatedString) : Block
    data class Quote(val text: AnnotatedString) : Block
    data class Item(val marker: String, val text: AnnotatedString) : Block
    data class Code(val text: String) : Block
    data class Mono(val line: String) : Block
    data object Rule : Block
}

class TextDoc(val blocks: List<Block>, val truncated: Boolean)

private const val MAX_BYTES = 8 * 1024 * 1024

/** Читает текстовый файл (TXT, MD, HTML, JSON, XML, CSV, LOG, YAML, INI, исходники) и режет на блоки для показа. */
fun loadTextDoc(context: Context, book: BookEntity): TextDoc {
    val stream = context.contentResolver.openInputStream(Uri.parse(book.uri)) ?: error("Не удалось открыть файл")
    val raw = stream.use { readUpTo(it, MAX_BYTES + 1) }
    val truncated = raw.size > MAX_BYTES
    val bytes = if (truncated) trimUtf8Tail(raw.copyOf(MAX_BYTES)) else raw
    val text = decodeText(bytes).replace("\r\n", "\n").replace('\r', '\n').replace("\uFEFF", "")

    val blocks = when (book.fmt()) {
        Format.MD -> parseMarkdown(text)
        Format.TXT -> plainBlocks(text)
        Format.HTML -> plainBlocks(htmlToText(text))
        Format.JSON -> monoBlocks(prettyJson(text))
        else -> monoBlocks(text)
    }
    return TextDoc(blocks.ifEmpty { listOf(Block.Para(AnnotatedString("Файл пуст"), false)) }, truncated)
}

private fun readUpTo(input: InputStream, limit: Int): ByteArray {
    val out = ByteArrayOutputStream()
    val buf = ByteArray(64 * 1024)
    var total = 0
    while (total < limit) {
        val n = input.read(buf, 0, minOf(buf.size, limit - total))
        if (n < 0) break
        out.write(buf, 0, n)
        total += n
    }
    return out.toByteArray()
}

/** Обрезанный на границе файл мог оборвать UTF-8 символ посередине — убираем хвост. */
private fun trimUtf8Tail(b: ByteArray): ByteArray {
    var end = b.size
    var back = 0
    while (end > 0 && back < 4 && (b[end - 1].toInt() and 0xC0) == 0x80) {
        end--
        back++
    }
    if (end > 0 && (b[end - 1].toInt() and 0x80) != 0) end--
    return b.copyOf(end)
}

/** Кодировка: BOM → строгий UTF-8 → иначе windows-1251 (очень частый случай для русских .txt). */
private fun decodeText(b: ByteArray): String {
    if (b.size >= 3 && b[0] == 0xEF.toByte() && b[1] == 0xBB.toByte() && b[2] == 0xBF.toByte()) {
        return String(b, 3, b.size - 3, Charsets.UTF_8)
    }
    if (b.size >= 2 && b[0] == 0xFF.toByte() && b[1] == 0xFE.toByte()) return String(b, 2, b.size - 2, Charsets.UTF_16LE)
    if (b.size >= 2 && b[0] == 0xFE.toByte() && b[1] == 0xFF.toByte()) return String(b, 2, b.size - 2, Charsets.UTF_16BE)
    val decoder = Charsets.UTF_8.newDecoder()
        .onMalformedInput(CodingErrorAction.REPORT)
        .onUnmappableCharacter(CodingErrorAction.REPORT)
    return try {
        decoder.decode(ByteBuffer.wrap(b)).toString()
    } catch (e: CharacterCodingException) {
        String(b, Charset.forName("windows-1251"))
    }
}

private fun htmlToText(html: String): String {
    val cleaned = html.replace(Regex("<(script|style|head)[^>]*>.*?</\\1>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), "")
    return HtmlCompat.fromHtml(cleaned, HtmlCompat.FROM_HTML_MODE_LEGACY).toString().replace('\uFFFC', ' ')
}

private fun prettyJson(text: String): String = try {
    val t = text.trim()
    val pretty = if (t.startsWith("[")) JSONArray(t).toString(2) else JSONObject(t).toString(2)
    pretty.replace("\\/", "/")
} catch (e: Exception) {
    text
}

private fun monoBlocks(text: String): List<Block> = text.split('\n').map { Block.Mono(it) }

/**
 * Обычный текст. Если файл «сломан» жёсткими переносами строк (по 70–80 символов),
 * склеиваем строки в абзацы; если каждый абзац — одна строка, оставляем как есть.
 */
private fun plainBlocks(text: String): List<Block> {
    val groups = ArrayList<List<String>>()
    var current = ArrayList<String>()
    for (line in text.lineSequence()) {
        if (line.isBlank()) {
            if (current.isNotEmpty()) {
                groups.add(current)
                current = ArrayList()
            }
        } else {
            current.add(line.trim())
        }
    }
    if (current.isNotEmpty()) groups.add(current)

    val hardWrapped = groups.isNotEmpty() && groups.count { it.size > 1 } * 2 > groups.size
    val paragraphs = if (hardWrapped) groups.map { it.joinToString(" ") } else groups.flatten()
    return paragraphs.map { Block.Para(AnnotatedString(it), indent = true) }
}

// ───────────── Markdown (основное: заголовки, списки, цитаты, код, **жирный**, *курсив*, `код`, ссылки) ─────────────

private val RuleRegex = Regex("^([-*_])\\1{2,}$")
private val BulletRegex = Regex("^[-*+] +.+")
private val NumberRegex = Regex("^\\d+[.)] +.+")

private fun parseMarkdown(src: String): List<Block> {
    val out = ArrayList<Block>()
    val lines = src.split('\n')
    val para = StringBuilder()

    fun flush() {
        if (para.isNotBlank()) out.add(Block.Para(inlineMd(para.toString().trim()), indent = false))
        para.setLength(0)
    }

    var i = 0
    while (i < lines.size) {
        val raw = lines[i]
        val t = raw.trim()
        if (t.startsWith("```") || t.startsWith("~~~")) {
            flush()
            val fence = t.take(3)
            val code = StringBuilder()
            i++
            while (i < lines.size && !lines[i].trim().startsWith(fence)) {
                code.append(lines[i]).append('\n')
                i++
            }
            out.add(Block.Code(code.toString().trimEnd()))
        } else if (t.isEmpty()) {
            flush()
        } else if (t.startsWith("#") && headingLevel(t) > 0) {
            flush()
            val level = headingLevel(t)
            out.add(Block.Heading(level, inlineMd(t.drop(level).trim().trimEnd('#').trim())))
        } else if (RuleRegex.matches(t)) {
            flush()
            out.add(Block.Rule)
        } else if (t.startsWith(">")) {
            flush()
            out.add(Block.Quote(inlineMd(t.removePrefix(">").trim())))
        } else if (BulletRegex.matches(t)) {
            flush()
            out.add(Block.Item("•", inlineMd(t.drop(2).trim())))
        } else if (NumberRegex.matches(t)) {
            flush()
            val marker = t.takeWhile { it.isDigit() } + "."
            out.add(Block.Item(marker, inlineMd(t.substringAfter(' ').trim())))
        } else if (t.startsWith("|")) {
            flush()
            out.add(Block.Mono(raw)) // таблицы показываем моноширинно, чтобы колонки не поплыли
        } else {
            para.append(t).append(' ')
        }
        i++
    }
    flush()
    return out
}

private fun headingLevel(t: String): Int {
    val level = t.takeWhile { it == '#' }.length
    return if (level in 1..6 && t.length > level && t[level] == ' ') level else 0
}

private fun inlineMd(s: String): AnnotatedString = buildAnnotatedString {
    var i = 0
    while (i < s.length) {
        val c = s[i]
        if ((c == '*' || c == '_') && s.startsWith("$c$c", i) && s.indexOf("$c$c", i + 2) > 0) {
            val end = s.indexOf("$c$c", i + 2)
            withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(s.substring(i + 2, end)) }
            i = end + 2
        } else if (c == '*' && s.indexOf('*', i + 1) > i + 1) {
            val end = s.indexOf('*', i + 1)
            withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(s.substring(i + 1, end)) }
            i = end + 1
        } else if (c == '_' && (i == 0 || !s[i - 1].isLetterOrDigit()) && s.indexOf('_', i + 1) > i + 1) {
            val end = s.indexOf('_', i + 1)
            withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(s.substring(i + 1, end)) }
            i = end + 1
        } else if (c == '`' && s.indexOf('`', i + 1) > i) {
            val end = s.indexOf('`', i + 1)
            withStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = Color(0x22FFFFFF))) {
                append(s.substring(i + 1, end))
            }
            i = end + 1
        } else if (c == '~' && s.startsWith("~~", i) && s.indexOf("~~", i + 2) > 0) {
            val end = s.indexOf("~~", i + 2)
            withStyle(SpanStyle(textDecoration = TextDecoration.LineThrough)) { append(s.substring(i + 2, end)) }
            i = end + 2
        } else if (c == '[') {
            val close = s.indexOf(']', i)
            val paren = if (close > i && close + 1 < s.length && s[close + 1] == '(') s.indexOf(')', close + 2) else -1
            if (paren > 0) {
                withStyle(SpanStyle(textDecoration = TextDecoration.Underline)) { append(s.substring(i + 1, close)) }
                i = paren + 1
            } else {
                append(c)
                i++
            }
        } else {
            append(c)
            i++
        }
    }
}
