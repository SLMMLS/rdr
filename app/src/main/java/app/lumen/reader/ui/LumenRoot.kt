package app.lumen.reader.ui

import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Book
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import app.lumen.reader.ui.dashboard.DashboardScreen
import app.lumen.reader.ui.glass.GlassSurface
import app.lumen.reader.ui.glass.LocalHazeState
import app.lumen.reader.ui.reader.ReaderScreen
import app.lumen.reader.ui.sources.SourcesScreen
import app.lumen.reader.ui.theme.LText
import app.lumen.reader.ui.theme.Lumen
import dev.chrisbanes.haze.*

sealed interface Screen {
    data object Library : Screen
    data object Sources : Screen
    data class Reader(val bookId: Long) : Screen
}

/** Три способа наполнить библиотеку. */
@Stable
class ImportActions(
    val addFiles: () -> Unit,
    val addFolder: () -> Unit,
    val scanDevice: () -> Unit,
)

@Composable
fun LumenRoot(vm: LibraryViewModel) {
    val context = LocalContext.current
    var screen by remember { mutableStateOf<Screen>(Screen.Library) }
    var showAdd by remember { mutableStateOf(false) }
    var pendingDeviceScan by remember { mutableStateOf(false) }
    val gridState = rememberLazyGridState()
    val hazeState = rememberHazeState()

    // Несколько файлов сразу — системный выбор с мультивыбором.
    val pickFiles = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) vm.addFiles(uris)
    }
    // Папка — приложение запомнит доступ и будет само пересканировать её.
    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) vm.addFolder(uri)
    }

    val actions = remember {
        ImportActions(
            addFiles = {
                showAdd = false
                pickFiles.launch(arrayOf("*/*"))
            },
            addFolder = {
                showAdd = false
                pickFolder.launch(null)
            },
            scanDevice = {
                showAdd = false
                if (Environment.isExternalStorageManager()) {
                    vm.scanDevice()
                } else {
                    pendingDeviceScan = true
                    runCatching {
                        context.startActivity(
                            Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${context.packageName}")),
                        )
                    }.onFailure {
                        runCatching { context.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }
                    }
                }
            },
        )
    }

    // Вернулись из настроек с выданным доступом — сразу запускаем поиск.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        if (pendingDeviceScan && Environment.isExternalStorageManager()) {
            pendingDeviceScan = false
            vm.scanDevice()
        }
    }

    val toast by vm.toast.collectAsState()
    LaunchedEffect(toast) {
        toast?.let {
            Toast.makeText(context, it, Toast.LENGTH_LONG).show()
            vm.consumeToast()
        }
    }

    BackHandler(enabled = showAdd) { showAdd = false }
    BackHandler(enabled = screen is Screen.Sources && !showAdd) { screen = Screen.Library }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        // Экраны. Стекло внутри них — без размытия; размытие только у плавающих панелей.
        CompositionLocalProvider(LocalHazeState provides null) {
            AnimatedContent(
                targetState = screen,
                transitionSpec = {
                    when {
                        targetState is Screen.Reader ->
                            (fadeIn(tween(260)) + scaleIn(tween(320), initialScale = 0.94f)) togetherWith fadeOut(tween(180))
                        initialState is Screen.Reader ->
                            fadeIn(tween(220)) togetherWith (fadeOut(tween(220)) + scaleOut(tween(260), targetScale = 1.05f))
                        else -> fadeIn(tween(200)) togetherWith fadeOut(tween(160))
                    }
                },
                label = "screen",
            ) { s ->
                when (s) {
                    is Screen.Library -> DashboardScreen(vm, gridState, hazeState, actions) { id -> screen = Screen.Reader(id) }
                    is Screen.Sources -> SourcesScreen(vm, hazeState)
                    is Screen.Reader -> ReaderScreen(vm, s.bookId) { screen = Screen.Library }
                }
            }
        }

        // Плавающие панели над экранами.
        CompositionLocalProvider(LocalHazeState provides hazeState) {
            AnimatedVisibility(
                visible = screen !is Screen.Reader,
                modifier = Modifier.align(Alignment.BottomCenter),
                enter = fadeIn(tween(220)) + slideInVertically(tween(260)) { it },
                exit = fadeOut(tween(160)) + slideOutVertically(tween(200)) { it },
            ) {
                Dock(
                    current = screen,
                    onLibrary = { screen = Screen.Library },
                    onSources = { screen = Screen.Sources },
                    onAdd = { showAdd = true },
                )
            }
            AddMenu(visible = showAdd && screen !is Screen.Reader, actions = actions, onDismiss = { showAdd = false })
        }
    }
}

@Composable
private fun Dock(current: Screen, onLibrary: () -> Unit, onSources: () -> Unit, onAdd: () -> Unit) {
    Row(
        Modifier.padding(horizontal = 20.dp).navigationBarsPadding().padding(bottom = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        GlassSurface(Modifier.weight(1f).height(60.dp), RoundedCornerShape(30.dp)) {
            Row(Modifier.fillMaxSize().padding(6.dp)) {
                DockTab("Библиотека", Icons.Rounded.Book, current is Screen.Library, onLibrary, Modifier.weight(1f))
                DockTab("Источники", Icons.Rounded.FolderOpen, current is Screen.Sources, onSources, Modifier.weight(1f))
            }
        }
        Box(
            Modifier
                .size(60.dp)
                .shadow(18.dp, CircleShape, ambientColor = Lumen.Lamp, spotColor = Lumen.Lamp)
                .clip(CircleShape)
                .background(Lumen.Lamp)
                .clickable(onClick = onAdd),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.Add, "Добавить", tint = Color.Black, modifier = Modifier.size(28.dp))
        }
    }
}

@Composable
private fun DockTab(label: String, icon: ImageVector, active: Boolean, onClick: () -> Unit, modifier: Modifier) {
    Box(
        modifier
            .fillMaxHeight()
            .clip(CircleShape)
            .background(if (active) Color.White.copy(alpha = 0.14f) else Color.Transparent)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(icon, null, tint = if (active) Lumen.Text else Lumen.TextDim, modifier = Modifier.size(20.dp))
            LText(label, size = 13.sp, weight = FontWeight.Medium, color = if (active) Lumen.Text else Lumen.TextDim)
        }
    }
}

@Composable
private fun AddMenu(visible: Boolean, actions: ImportActions, onDismiss: () -> Unit) {
    AnimatedVisibility(visible, enter = fadeIn(tween(180)), exit = fadeOut(tween(140))) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.55f))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss),
        )
    }
    AnimatedVisibility(
        visible = visible,
        modifier = Modifier.fillMaxSize(),
        enter = fadeIn(tween(200)) + slideInVertically(tween(260)) { it / 4 },
        exit = fadeOut(tween(120)) + slideOutVertically(tween(180)) { it / 4 },
    ) {
        Box(Modifier.fillMaxSize().navigationBarsPadding(), contentAlignment = Alignment.BottomCenter) {
            GlassSurface(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 96.dp).fillMaxWidth(), RoundedCornerShape(28.dp)) {
                Column {
                    MenuRow(Icons.Rounded.Description, "Добавить файлы", "Можно отметить сразу несколько", actions.addFiles)
                    MenuDivider()
                    MenuRow(Icons.Rounded.FolderOpen, "Добавить папку", "Найдём все книги внутри и будем следить за новыми", actions.addFolder)
                    MenuDivider()
                    MenuRow(Icons.Rounded.Storage, "Сканировать устройство", "Поиск по всей памяти, нужен доступ ко всем файлам", actions.scanDevice)
                }
            }
        }
    }
}

@Composable
private fun MenuDivider() {
    Box(Modifier.fillMaxWidth().padding(horizontal = 18.dp).height(1.dp).background(Color.White.copy(alpha = 0.08f)))
}

@Composable
private fun MenuRow(icon: ImageVector, title: String, subtitle: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 18.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(42.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.10f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, null, tint = Lumen.Lamp, modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            LText(title, size = 16.sp, weight = FontWeight.Medium)
            LText(subtitle, size = 12.5.sp, color = Lumen.TextDim)
        }
    }
}
