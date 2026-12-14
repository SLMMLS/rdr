package app.lumen.reader

import android.graphics.Color
import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.fragment.app.FragmentActivity
import app.lumen.reader.ui.LibraryViewModel
import app.lumen.reader.ui.LumenRoot
import app.lumen.reader.ui.theme.LumenTheme

/** FragmentActivity — потому что навигатор EPUB (Readium) живёт во фрагменте. */
class MainActivity : FragmentActivity() {
    private val vm: LibraryViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        // null: после пересоздания процесса система не должна пытаться восстановить фрагмент ридера
        // (у него нет пустого конструктора). Позиция чтения хранится в БД, так что ничего не теряется.
        super.onCreate(null)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        setContent { LumenTheme { LumenRoot(vm) } }
    }
}
