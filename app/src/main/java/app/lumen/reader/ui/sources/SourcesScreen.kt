package app.lumen.reader.ui.sources

import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.lumen.reader.data.KIND_DEVICE
import app.lumen.reader.data.SourceEntity
import app.lumen.reader.ui.LibraryViewModel
import app.lumen.reader.ui.glass.AuroraBackground
import app.lumen.reader.ui.glass.GlassIconButton
import app.lumen.reader.ui.glass.GlassSurface
import app.lumen.reader.ui.theme.LText
import app.lumen.reader.ui.theme.Lumen
import dev.chrisbanes.haze.*

@Composable
fun SourcesScreen(vm: LibraryViewModel, hazeState: HazeState) {
    val sources by vm.sources.collectAsState()
    val topInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val bottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    Box(Modifier.fillMaxSize().hazeSource(hazeState)) {
        AuroraBackground(Color(0xFF3B4A9E))
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = topInset + 24.dp, bottom = bottomInset + 128.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Column(Modifier.padding(bottom = 8.dp)) {
                    LText("Источники", size = 38.sp, weight = FontWeight.SemiBold, serif = true, spacing = (-0.8).sp)
                    Spacer(Modifier.height(6.dp))
                    LText(
                        "Папки, за которыми следит Lumen. Новые книги в них появляются сами.",
                        size = 14.sp,
                        color = Lumen.TextDim,
                    )
                }
            }
            if (sources.isEmpty()) {
                item {
                    GlassSurface(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(20.dp)) {
                            LText("Пока ни одной папки", size = 17.sp, weight = FontWeight.Medium)
                            Spacer(Modifier.height(6.dp))
                            LText("Нажмите «+» и выберите «Добавить папку» — Lumen найдёт все книги внутри.", size = 13.sp, color = Lumen.TextDim)
                        }
                    }
                }
            }
            items(sources, key = { it.id }) { source ->
                SourceCard(source, onRescan = { vm.rescan(source) }, onRemove = { vm.removeSource(source) })
            }
            item {
                LText(
                    "Android 11 и новее не даёт выбрать корень памяти и саму папку «Загрузки». " +
                        "Если книги лежат там — выберите «Сканировать устройство» в меню «+».",
                    Modifier.padding(top = 8.dp, start = 4.dp, end = 4.dp),
                    size = 12.sp,
                    color = Lumen.TextFaint,
                )
            }
        }
    }
}

@Composable
private fun SourceCard(source: SourceEntity, onRescan: () -> Unit, onRemove: () -> Unit) {
    val checked = if (source.lastScanAt == 0L) {
        "ещё не проверялась"
    } else {
        "проверено " + DateUtils.getRelativeTimeSpanString(
            source.lastScanAt, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS,
        )
    }
    GlassSurface(Modifier.fillMaxWidth(), RoundedCornerShape(24.dp)) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(44.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.10f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (source.kind == KIND_DEVICE) Icons.Rounded.Storage else Icons.Rounded.FolderOpen,
                    null,
                    tint = Lumen.Lamp,
                    modifier = Modifier.size(22.dp),
                )
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                LText(source.name, size = 16.sp, weight = FontWeight.Medium, maxLines = 1)
                LText("Найдено: ${source.lastCount}, $checked", size = 12.5.sp, color = Lumen.TextDim, maxLines = 2)
            }
            Spacer(Modifier.width(8.dp))
            GlassIconButton(Icons.Rounded.Refresh, "Проверить заново", onRescan, size = 40.dp)
            Spacer(Modifier.width(8.dp))
            GlassIconButton(Icons.Rounded.Delete, "Убрать источник", onRemove, size = 40.dp)
        }
    }
}
