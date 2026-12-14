package app.lumen.reader

import android.app.Application
import app.lumen.reader.data.AppDatabase
import app.lumen.reader.data.BookOpener
import app.lumen.reader.data.LibraryRepository
import app.lumen.reader.data.ReadiumKit
import app.lumen.reader.ui.reader.SettingsStore

class LumenApp : Application() {
    val database: AppDatabase by lazy { AppDatabase.create(this) }
    val readium: ReadiumKit by lazy { ReadiumKit(this) }
    val opener: BookOpener by lazy { BookOpener(this, readium) }
    val repository: LibraryRepository by lazy { LibraryRepository(this, database, opener) }
    val settings: SettingsStore by lazy { SettingsStore(this) }
}
