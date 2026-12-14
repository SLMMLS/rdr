package app.lumen.reader.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.lumen.reader.LumenApp
import app.lumen.reader.data.BookEntity
import app.lumen.reader.data.LibraryRepository
import app.lumen.reader.data.SourceEntity
import app.lumen.reader.ui.reader.SettingsStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class LibraryViewModel(app: Application) : AndroidViewModel(app) {
    val repo: LibraryRepository = (app as LumenApp).repository
    val settings: SettingsStore = (app as LumenApp).settings

    private val _loaded = MutableStateFlow(false)
    val loaded: StateFlow<Boolean> = _loaded.asStateFlow()

    val books: StateFlow<List<BookEntity>> = repo.books
        .onEach { _loaded.value = true }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val sources: StateFlow<List<SourceEntity>> = repo.sources
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val busyCount = MutableStateFlow(0)
    val busy: StateFlow<Boolean> = busyCount
        .map { it > 0 }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    private val _toast = MutableStateFlow<String?>(null)
    val toast: StateFlow<String?> = _toast.asStateFlow()
    fun consumeToast() {
        _toast.value = null
    }

    init {
        // При каждом запуске тихо проверяем все подключённые папки: новые книги появятся сами.
        viewModelScope.launch {
            busyCount.update { it + 1 }
            try {
                repo.rescanAll()
            } finally {
                busyCount.update { it - 1 }
            }
            enrichSoon()
        }
    }

    private var enrichJob: Job? = null

    /** Тихо, в фоне: названия, авторы и обложки EPUB/FB2. Повторные вызовы не запускают второй проход. */
    private fun enrichSoon() {
        if (enrichJob?.isActive == true) return
        enrichJob = viewModelScope.launch {
            try {
                repo.enrichPending()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // обложки — приятное дополнение, их отсутствие не должно ничего ломать
            }
        }
    }

    fun addFiles(uris: List<Uri>) = work {
        val n = repo.addFiles(uris)
        say(if (n > 0) "Добавлено: $n" else "Новых файлов нет")
    }

    fun addFolder(uri: Uri) = work {
        val n = repo.addFolder(uri)
        say(if (n > 0) "Из папки добавлено: $n" else "В этой папке нет новых книг")
    }

    fun scanDevice() = work {
        val n = repo.scanDevice()
        say(if (n > 0) "Найдено на устройстве: $n" else "Новых файлов не нашлось")
    }

    fun rescan(source: SourceEntity) = work {
        val n = repo.scan(source)
        say(if (n > 0) "Новых книг: $n" else "Всё актуально")
    }

    fun removeSource(source: SourceEntity) = work {
        repo.removeSource(source)
        say("Источник убран. Файлы на устройстве не тронуты.")
    }

    fun deleteBooks(ids: Collection<Long>) = work {
        repo.deleteBooks(ids.toList())
        say("Убрано из библиотеки: ${ids.size}. Файлы на устройстве не тронуты.")
    }

    fun markOpened(id: Long) {
        viewModelScope.launch { repo.markOpened(id) }
    }

    fun saveProgress(id: Long, progress: Float, position: String) {
        viewModelScope.launch { repo.saveProgress(id, progress, position) }
    }

    private fun say(text: String) {
        _toast.value = text
    }

    private fun work(block: suspend () -> Unit) {
        viewModelScope.launch {
            busyCount.update { it + 1 }
            try {
                block()
                enrichSoon()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                say("Ошибка: ${e.message ?: e.javaClass.simpleName}")
            } finally {
                busyCount.update { it - 1 }
            }
        }
    }
}
