package app.lumen.reader.data

import android.content.Context
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

const val KIND_TREE = "tree"
const val KIND_DEVICE = "device"
const val DEVICE_URI = "device://all"

@Entity(tableName = "books", indices = [Index(value = ["uri"], unique = true)])
data class BookEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val uri: String,
    val title: String,
    val fileName: String,
    val format: String,
    val sizeBytes: Long,
    val modified: Long,
    val sourceId: Long?,
    val addedAt: Long,
    val lastOpenedAt: Long = 0,
    val progress: Float = 0f,
    val position: String = "",
    val author: String? = null,
    val coverPath: String? = null,
    @ColumnInfo(defaultValue = "0") val metaChecked: Boolean = false,
)

fun BookEntity.fmt(): Format = Format.of(format)

@Entity(tableName = "sources", indices = [Index(value = ["uri"], unique = true)])
data class SourceEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val uri: String,
    val name: String,
    val kind: String,
    val lastScanAt: Long = 0,
    val lastCount: Int = 0,
)

data class IdUri(val id: Long, val uri: String)

@Dao
interface BookDao {
    @Query("SELECT * FROM books ORDER BY addedAt DESC, id DESC")
    fun observeAll(): Flow<List<BookEntity>>

    @Query("SELECT * FROM books WHERE id = :id")
    suspend fun get(id: Long): BookEntity?

    @Query("SELECT uri FROM books")
    suspend fun allUris(): List<String>

    @Query("SELECT id, uri FROM books WHERE sourceId = :sourceId")
    suspend fun idsBySource(sourceId: Long): List<IdUri>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(items: List<BookEntity>): List<Long>

    @Query("UPDATE books SET lastOpenedAt = :time WHERE id = :id")
    suspend fun touch(id: Long, time: Long)

    @Query("UPDATE books SET progress = :progress, position = :position, lastOpenedAt = :time WHERE id = :id")
    suspend fun saveProgress(id: Long, progress: Float, position: String, time: Long)

    @Query("SELECT * FROM books WHERE metaChecked = 0 AND format IN ('EPUB', 'FB2') ORDER BY id LIMIT :limit")
    suspend fun pendingMeta(limit: Int): List<BookEntity>

    @Query("UPDATE books SET title = :title, author = :author, coverPath = :coverPath, metaChecked = 1 WHERE id = :id")
    suspend fun saveMeta(id: Long, title: String, author: String?, coverPath: String?)

    @Query("DELETE FROM books WHERE id IN (:ids)")
    suspend fun delete(ids: List<Long>)

    @Query("DELETE FROM books WHERE sourceId = :sourceId")
    suspend fun deleteBySource(sourceId: Long)
}

@Dao
interface SourceDao {
    @Query("SELECT * FROM sources ORDER BY id")
    fun observeAll(): Flow<List<SourceEntity>>

    @Query("SELECT * FROM sources ORDER BY id")
    suspend fun all(): List<SourceEntity>

    @Query("SELECT * FROM sources WHERE uri = :uri LIMIT 1")
    suspend fun byUri(uri: String): SourceEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(source: SourceEntity): Long

    @Query("UPDATE sources SET lastScanAt = :time, lastCount = :count WHERE id = :id")
    suspend fun markScanned(id: Long, time: Long, count: Int)

    @Query("DELETE FROM sources WHERE id = :id")
    suspend fun delete(id: Long)
}

@Database(entities = [BookEntity::class, SourceEntity::class], version = 2, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun books(): BookDao
    abstract fun sources(): SourceDao

    companion object {
        fun create(context: Context): AppDatabase =
            Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, "lumen.db")
                .addMigrations(MIGRATION_1_2)
                .build()
    }
}

/** v1 → v2: автор, обложка и признак «метаданные считаны» (для EPUB и FB2). */
val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE books ADD COLUMN author TEXT")
        db.execSQL("ALTER TABLE books ADD COLUMN coverPath TEXT")
        db.execSQL("ALTER TABLE books ADD COLUMN metaChecked INTEGER NOT NULL DEFAULT 0")
    }
}
