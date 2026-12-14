package app.lumen.reader.data

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import app.lumen.reader.convert.Fb2
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.readium.r2.shared.publication.services.cover
import java.io.File

/**
 * Вся работа с библиотекой: добавление файлов, сканирование папок, прогресс чтения.
 *
 * Как находим книги:
 *  1. Файлы — системный выбор документов (можно отметить сразу несколько).
 *  2. Папки — системный выбор папки (SAF). Приложение запоминает доступ и само пересканирует папку.
 *  3. Всё устройство — по желанию, через «Доступ ко всем файлам» (Android 11+).
 */
class LibraryRepository(private val context: Context, db: AppDatabase, private val opener: BookOpener) {
    private val resolver: ContentResolver get() = context.contentResolver
    private val bookDao = db.books()
    private val sourceDao = db.sources()

    val books: Flow<List<BookEntity>> = bookDao.observeAll()
    val sources: Flow<List<SourceEntity>> = sourceDao.observeAll()

    suspend fun get(id: Long): BookEntity? = bookDao.get(id)

    // ───────────── отдельные файлы ─────────────

    suspend fun addFiles(uris: List<Uri>): Int = withContext(Dispatchers.IO) {
        val known = bookDao.allUris().toHashSet()
        val now = System.currentTimeMillis()
        val fresh = ArrayList<BookEntity>()
        for (uri in uris) {
            if (uri.toString() in known) continue
            runCatching { resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            val meta = readMeta(uri) ?: continue
            val format = Format.detect(meta.name) ?: Format.OTHER
            fresh.add(newBook(uri.toString(), meta.name, meta.size, meta.modified, format, null, now))
        }
        bookDao.insertAll(fresh).count { it != -1L }
    }

    // ───────────── папки ─────────────

    suspend fun addFolder(tree: Uri): Int = withContext(Dispatchers.IO) {
        runCatching { resolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        val key = tree.toString()
        var source = sourceDao.byUri(key)
        if (source == null) {
            sourceDao.insert(SourceEntity(uri = key, name = treeName(tree), kind = KIND_TREE))
            source = sourceDao.byUri(key)
        }
        if (source == null) 0 else scan(source)
    }

    /** Поиск по всей памяти. Работает только если пользователь выдал «Доступ ко всем файлам». */
    suspend fun scanDevice(): Int = withContext(Dispatchers.IO) {
        if (!Environment.isExternalStorageManager()) return@withContext 0
        var source = sourceDao.byUri(DEVICE_URI)
        if (source == null) {
            sourceDao.insert(SourceEntity(uri = DEVICE_URI, name = "Вся память устройства", kind = KIND_DEVICE))
            source = sourceDao.byUri(DEVICE_URI)
        }
        if (source == null) 0 else scan(source)
    }

    /** Сканирует источник: добавляет новые файлы, убирает исчезнувшие. Возвращает число новых книг. */
    suspend fun scan(source: SourceEntity): Int = withContext(Dispatchers.IO) {
        val known = bookDao.allUris().toHashSet()
        val found = HashSet<String>()
        val fresh = ArrayList<BookEntity>()
        val now = System.currentTimeMillis()

        val visit: (String, String, Long, Long) -> Unit = { uri, name, size, modified ->
            val format = Format.detect(name)
            if (format != null) {
                found.add(uri)
                if (uri !in known) fresh.add(newBook(uri, name, size, modified, format, source.id, now))
            }
        }
        val completed = if (source.kind == KIND_TREE) walkTree(Uri.parse(source.uri), visit) else walkDevice(visit)

        if (completed) {
            // Удаляем только если обход прошёл целиком — иначе потеря доступа стёрла бы библиотеку.
            val gone = bookDao.idsBySource(source.id).filter { it.uri !in found }.map { it.id }
            if (gone.isNotEmpty()) bookDao.delete(gone)
        }
        bookDao.insertAll(fresh)
        sourceDao.markScanned(source.id, now, found.size)
        fresh.size
    }

    suspend fun rescanAll(): Int {
        var added = 0
        for (source in sourceDao.all()) {
            if (source.kind == KIND_DEVICE && !Environment.isExternalStorageManager()) continue
            added += runCatching { scan(source) }.getOrDefault(0)
        }
        return added
    }

    suspend fun removeSource(source: SourceEntity) {
        withContext(Dispatchers.IO) {
            bookDao.deleteBySource(source.id)
            sourceDao.delete(source.id)
            if (source.kind == KIND_TREE) {
                runCatching {
                    resolver.releasePersistableUriPermission(Uri.parse(source.uri), Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
            }
        }
    }

    // ───────────── книги ─────────────

    suspend fun deleteBooks(ids: List<Long>) {
        if (ids.isNotEmpty()) bookDao.delete(ids)
    }

    suspend fun markOpened(id: Long) = bookDao.touch(id, System.currentTimeMillis())

    suspend fun saveProgress(id: Long, progress: Float, position: String) =
        bookDao.saveProgress(id, progress.coerceIn(0f, 1f), position, System.currentTimeMillis())

    // ───────────── метаданные и обложки ─────────────

    private val metaLock = Mutex()

    /** Достаёт из EPUB и FB2 настоящее название, автора и обложку. Работает в фоне, по одной книге. */
    suspend fun enrichPending(): Int = metaLock.withLock {
        withContext(Dispatchers.IO) {
            var done = 0
            while (true) {
                val batch = bookDao.pendingMeta(25)
                if (batch.isEmpty()) break
                for (book in batch) {
                    val meta = try {
                        readMeta(book)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        null
                    }
                    bookDao.saveMeta(
                        book.id,
                        meta?.title?.takeIf { it.isNotBlank() } ?: book.title,
                        meta?.author,
                        meta?.coverPath,
                    )
                    done++
                }
            }
            done
        }
    }

    private class BookMeta(val title: String?, val author: String?, val coverPath: String?)

    private suspend fun readMeta(book: BookEntity): BookMeta? {
        when (book.fmt()) {
            Format.EPUB -> {
                val publication = opener.open(book)
                try {
                    val cover = publication.cover()
                    return BookMeta(
                        title = publication.metadata.title,
                        author = publication.metadata.authors.joinToString(", ") { it.name }.ifEmpty { null },
                        coverPath = cover?.let { saveCover(book.id, it) },
                    )
                } finally {
                    publication.close()
                }
            }
            Format.FB2 -> {
                val input = resolver.openInputStream(Uri.parse(book.uri)) ?: return null
                val meta = input.use { Fb2.readMeta(it) }
                val cover = meta.cover?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
                return BookMeta(meta.title, meta.author, cover?.let { saveCover(book.id, it) })
            }
            else -> return null
        }
    }

    /** Сохраняет обложку уменьшенной (до 480 px по ширине) — сетка библиотеки остаётся лёгкой. */
    private fun saveCover(id: Long, source: Bitmap): String? = try {
        val dir = File(context.filesDir, "covers").apply { mkdirs() }
        val width = minOf(480, source.width)
        val height = (source.height * (width.toFloat() / source.width)).toInt().coerceAtLeast(1)
        val scaled = if (width < source.width) Bitmap.createScaledBitmap(source, width, height, true) else source
        val file = File(dir, "$id.jpg")
        file.outputStream().use { scaled.compress(Bitmap.CompressFormat.JPEG, 86, it) }
        file.absolutePath
    } catch (e: Exception) {
        null
    }

    // ───────────── внутренности ─────────────

    private fun newBook(
        uri: String, name: String, size: Long, modified: Long, format: Format, sourceId: Long?, now: Long,
    ) = BookEntity(
        uri = uri,
        title = titleFromName(name),
        fileName = name,
        format = format.name,
        sizeBytes = size,
        modified = modified,
        sourceId = sourceId,
        addedAt = now,
    )

    /** Быстрый обход дерева через DocumentsContract (в разы быстрее, чем DocumentFile). */
    private fun walkTree(tree: Uri, visit: (String, String, Long, Long) -> Unit): Boolean {
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
        )
        val pending = ArrayList<String>()
        pending.add(DocumentsContract.getTreeDocumentId(tree))
        var isRoot = true
        while (pending.isNotEmpty()) {
            val parentId = pending.removeAt(pending.lastIndex)
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parentId)
            val cursor = try {
                resolver.query(children, projection, null, null, null)
            } catch (e: Exception) {
                null
            }
            if (cursor == null) {
                if (isRoot) return false else continue
            }
            isRoot = false
            cursor.use { c ->
                while (c.moveToNext()) {
                    val id = c.getString(0) ?: continue
                    val name = c.getString(1) ?: continue
                    if (c.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR) {
                        if (!name.startsWith(".")) pending.add(id)
                    } else {
                        val size = if (c.isNull(3)) 0L else c.getLong(3)
                        val modified = if (c.isNull(4)) 0L else c.getLong(4)
                        visit(DocumentsContract.buildDocumentUriUsingTree(tree, id).toString(), name, size, modified)
                    }
                }
            }
        }
        return true
    }

    private fun walkDevice(visit: (String, String, Long, Long) -> Unit): Boolean {
        if (!Environment.isExternalStorageManager()) return false
        val root = Environment.getExternalStorageDirectory()
        root.walkTopDown()
            .onEnter { dir -> !dir.name.startsWith(".") && !(dir.parentFile == root && dir.name == "Android") }
            .forEach { f ->
                if (f.isFile) visit(Uri.fromFile(f).toString(), f.name, f.length(), f.lastModified())
            }
        return true
    }

    private class Meta(val name: String, val size: Long, val modified: Long)

    private fun readMeta(uri: Uri): Meta? = try {
        resolver.query(uri, null, null, null, null)?.use { c ->
            if (!c.moveToFirst()) return@use null
            val iName = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            val iSize = c.getColumnIndex(OpenableColumns.SIZE)
            val iMod = c.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
            val name = (if (iName >= 0) c.getString(iName) else null) ?: uri.lastPathSegment ?: "file"
            val size = if (iSize >= 0 && !c.isNull(iSize)) c.getLong(iSize) else 0L
            val modified = if (iMod >= 0 && !c.isNull(iMod)) c.getLong(iMod) else 0L
            Meta(name, size, modified)
        }
    } catch (e: Exception) {
        null
    }

    private fun treeName(tree: Uri): String = try {
        val doc = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        resolver.query(doc, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        } ?: "Папка"
    } catch (e: Exception) {
        "Папка"
    }
}

internal fun titleFromName(name: String): String {
    val base = if (name.lowercase().endsWith(".fb2.zip")) name.dropLast(8) else name.substringBeforeLast('.', name)
    return base.replace('_', ' ').replace(Regex("\\s+"), " ").trim().ifEmpty { name }
}
