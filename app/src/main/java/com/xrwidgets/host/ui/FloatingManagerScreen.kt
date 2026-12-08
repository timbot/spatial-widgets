package com.xrwidgets.host.ui

import android.appwidget.AppWidgetProviderInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Widgets
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.xrwidgets.host.host.WidgetHostController
import com.xrwidgets.host.model.AppSettings
import com.xrwidgets.host.model.WidgetItem

@Composable
fun FloatingManagerScreen(
    controller: WidgetHostController,
    onAddWidgetProvider: (AppWidgetProviderInfo) -> Unit,
    onOpenWidget: (WidgetItem) -> Unit,
    onOpenAllClosed: () -> Unit,
    onCloseWidget: (WidgetItem) -> Unit,
    onCloseAllOpen: () -> Unit,
    onForceRefreshWidget: (WidgetItem) -> Unit,
    onConfigureWidget: (Int) -> Unit,
    statusBanner: String?,
    onDismissStatus: () -> Unit
) {
    val widgets by controller.widgets.collectAsState()
    val settings by controller.settings.collectAsState()
    val floatingIds by controller.floatingWindowIds.collectAsState()
    val forceRefreshingIds by controller.forceRefreshingIds.collectAsState()

    var showPicker by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }

    val openCount = widgets.count { it.appWidgetId in floatingIds }
    val closedCount = widgets.size - openCount

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0E141F))
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp, vertical = 16.dp)
        ) {
            ManagerHeaderBar(
                totalCount = widgets.size,
                openCount = openCount,
                closedCount = closedCount,
                showSettings = showSettings,
                onAddClick = { showPicker = true },
                onOpenAll = onOpenAllClosed,
                onCloseAll = onCloseAllOpen,
                onToggleSettings = { showSettings = !showSettings }
            )

            Spacer(Modifier.height(14.dp))

            if (showSettings) {
                SettingsPanel(
                    settings = settings,
                    onUpdate = { controller.updateSettings(it) },
                    onClose = { showSettings = false }
                )
                Spacer(Modifier.height(14.dp))
            }

            if (statusBanner != null) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = Color(0xCC1E3A5F)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = statusBanner,
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = onDismissStatus, modifier = Modifier.size(28.dp)) {
                            Icon(Icons.Default.Close, contentDescription = "Dismiss", tint = Color.White)
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
            }

            if (widgets.isEmpty()) {
                EmptyFloatingState(onAddClick = { showPicker = true })
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 24.dp)
                ) {
                    items(widgets, key = { it.appWidgetId }) { item ->
                        val isFloating = item.appWidgetId in floatingIds
                        val isForceRefreshing = item.appWidgetId in forceRefreshingIds
                        FloatingWidgetRow(
                            controller = controller,
                            item = item,
                            isFloating = isFloating,
                            isForceRefreshing = isForceRefreshing,
                            onOpenOrFocus = { onOpenWidget(item) },
                            onClose = { onCloseWidget(item) },
                            onToggleAutoOpen = {
                                controller.setWidgetAutoOpen(item.appWidgetId, !item.autoOpen)
                            },
                            onRefresh = { controller.refreshWidget(item.appWidgetId) },
                            onForceRefresh = { onForceRefreshWidget(item) },
                            onConfigure = { onConfigureWidget(item.appWidgetId) },
                            onRemove = { controller.removeWidget(item.appWidgetId) }
                        )
                    }
                }
            }
        }
    }

    if (showPicker) {
        WidgetPickerDialog(
            controller = controller,
            onDismiss = { showPicker = false },
            onSelectProvider = { info ->
                showPicker = false
                onAddWidgetProvider(info)
            }
        )
    }
}

@Composable
private fun ManagerHeaderBar(
    totalCount: Int,
    openCount: Int,
    closedCount: Int,
    showSettings: Boolean,
    onAddClick: () -> Unit,
    onOpenAll: () -> Unit,
    onCloseAll: () -> Unit,
    onToggleSettings: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Default.Widgets,
                contentDescription = null,
                tint = Color(0xFF60A5FA),
                modifier = Modifier.size(28.dp)
            )
            Spacer(Modifier.width(12.dp))
            Column {
                Text(
                    text = "Spatial Widgets",
                    style = MaterialTheme.typography.titleLarge,
                    color = Color.White,
                    fontWeight = FontWeight.SemiBold
                )
                val subtitle = when {
                    totalCount == 0 -> "Floating Home Space widgets"
                    openCount == totalCount -> "All $totalCount floating"
                    openCount == 0 -> "$totalCount saved • none open"
                    else -> "$openCount of $totalCount floating"
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelMedium,
                    color = Color(0xFF94A3B8)
                )
            }
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (closedCount > 0) {
                FilledTonalButton(
                    onClick = onOpenAll,
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = Color(0xFF1E3A5F),
                        contentColor = Color(0xFFBFDBFE)
                    )
                ) {
                    Icon(
                        imageVector = Icons.Default.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(if (closedCount == totalCount) "Open All" else "Open ($closedCount)")
                }
            }

            if (openCount > 0) {
                OutlinedButton(
                    onClick = onCloseAll,
                    border = BorderStroke(1.dp, Color(0x44FFFFFF))
                ) {
                    Text("Close All", color = Color(0xFFCBD5E1))
                }
            }

            FilledTonalIconButton(
                onClick = onToggleSettings,
                colors = IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = if (showSettings) Color(0xFF3B82F6) else Color(0xFF1E293B),
                    contentColor = Color.White
                )
            ) {
                Icon(Icons.Default.Tune, contentDescription = "Settings")
            }

            Button(
                onClick = onAddClick,
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFF3B82F6),
                    contentColor = Color.White
                )
            ) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Add Widget")
            }
        }
    }
}

@Composable
private fun SettingsPanel(
    settings: AppSettings,
    onUpdate: ((AppSettings) -> AppSettings) -> Unit,
    onClose: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = Color(0xFF161F2E),
        border = BorderStroke(1.dp, Color(0x33FFFFFF))
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Floating Widget Settings",
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White,
                    fontWeight = FontWeight.SemiBold
                )
                IconButton(onClick = onClose, modifier = Modifier.size(30.dp)) {
                    Icon(Icons.Default.Close, contentDescription = "Close", tint = Color(0xFFCBD5E1))
                }
            }

            Spacer(Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Auto-open pinned widgets on launch",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White
                    )
                    Text(
                        text = "Restores your pinned floating widgets automatically when you open Spatial Widgets",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFF94A3B8)
                    )
                }
                Spacer(Modifier.width(12.dp))
                Switch(
                    checked = settings.autoOpenOnLaunch,
                    onCheckedChange = { checked -> onUpdate { it.copy(autoOpenOnLaunch = checked) } }
                )
            }

            if (settings.autoOpenOnLaunch) {
                Spacer(Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Hide manager after auto-restore",
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White
                        )
                        Text(
                            text = "Closes this window once widgets start opening. Reopen anytime from the app launcher or any widget's ••• menu.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFF94A3B8)
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Switch(
                        checked = settings.autoHideManagerAfterRestore,
                        onCheckedChange = { checked ->
                            onUpdate { it.copy(autoHideManagerAfterRestore = checked) }
                        }
                    )
                }
            }

            Spacer(Modifier.height(12.dp))

            Text(
                text = "Default floating window backdrop",
                style = MaterialTheme.typography.bodyMedium,
                color = Color.White
            )
            Text(
                text = "Pure black emits zero light on XReal Aura optics so only the widget floats",
                style = MaterialTheme.typography.bodySmall,
                color = Color(0xFF94A3B8)
            )
            Spacer(Modifier.height(8.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val options = listOf(
                    0f to "See-Through (Black)",
                    0.5f to "Subtle Glass",
                    1.0f to "Dark Slate"
                )
                options.forEach { (level, title) ->
                    val selected = kotlin.math.abs(settings.defaultBackdropLevel - level) < 0.1f
                    FilterChip(
                        selected = selected,
                        onClick = { onUpdate { it.copy(defaultBackdropLevel = level) } },
                        label = { Text(title) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = Color(0xFF2563EB),
                            selectedLabelColor = Color.White,
                            labelColor = Color(0xFFCBD5E1)
                        )
                    )
                }
            }
        }
    }
}

@Composable
private fun FloatingWidgetRow(
    controller: WidgetHostController,
    item: WidgetItem,
    isFloating: Boolean,
    isForceRefreshing: Boolean,
    onOpenOrFocus: () -> Unit,
    onClose: () -> Unit,
    onToggleAutoOpen: () -> Unit,
    onRefresh: () -> Unit,
    onForceRefresh: () -> Unit,
    onConfigure: () -> Unit,
    onRemove: () -> Unit
) {
    val iconBitmap = remember(item.providerPackage) {
        controller.getAppIcon(item.providerPackage)?.toRowBitmap(96)
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = if (isFloating) Color(0xFF172233) else Color(0xFF131A26),
        border = BorderStroke(
            width = 1.dp,
            color = if (isFloating) Color(0x5560A5FA) else Color(0x22FFFFFF)
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (iconBitmap != null) {
                Image(
                    bitmap = iconBitmap.asImageBitmap(),
                    contentDescription = null,
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(12.dp))
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF263348)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.Widgets, contentDescription = null, tint = Color(0xFF60A5FA))
                }
            }

            Spacer(Modifier.width(14.dp))

            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = item.label,
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Spacer(Modifier.width(8.dp))
                    StatusPill(isFloating = isFloating)
                }

                Spacer(Modifier.height(2.dp))

                Text(
                    text = "${item.appName.ifBlank { item.providerPackage }} • ${item.widthDp}×${item.heightDp}dp",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFF94A3B8),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(Modifier.width(12.dp))

            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onToggleAutoOpen,
                    modifier = Modifier.size(38.dp)
                ) {
                    Icon(
                        imageVector = if (item.autoOpen) Icons.Filled.PushPin else Icons.Outlined.PushPin,
                        contentDescription = if (item.autoOpen) "Auto-open enabled" else "Auto-open disabled",
                        tint = if (item.autoOpen) Color(0xFF60A5FA) else Color(0xFF64748B),
                        modifier = Modifier.size(20.dp)
                    )
                }

                if (controller.isReconfigurable(item.appWidgetId)) {
                    IconButton(
                        onClick = onConfigure,
                        modifier = Modifier.size(38.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Settings,
                            contentDescription = "Configure widget",
                            tint = Color(0xFFCBD5E1),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                if (isFloating) {
                    IconButton(
                        onClick = onRefresh,
                        modifier = Modifier.size(38.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = "Refresh widget",
                            tint = Color(0xFFCBD5E1),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    if (controller.canForceRefresh(item.appWidgetId)) {
                        IconButton(
                            onClick = onForceRefresh,
                            enabled = !isForceRefreshing,
                            modifier = Modifier.size(38.dp)
                        ) {
                            if (isForceRefreshing) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = Color(0xFFFBBF24)
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Default.Bolt,
                                    contentDescription = "Force refresh (wake app & rebind)",
                                    tint = Color(0xFFFBBF24),
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                    FilledTonalButton(
                        onClick = onOpenOrFocus,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = Color(0xFF1E3A5F),
                            contentColor = Color(0xFFBFDBFE)
                        )
                    ) {
                        Text("Focus")
                    }
                    OutlinedButton(
                        onClick = onClose,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        border = BorderStroke(1.dp, Color(0x44FFFFFF))
                    ) {
                        Text("Close", color = Color(0xFFE2E8F0))
                    }
                } else {
                    Button(
                        onClick = onOpenOrFocus,
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFF3B82F6),
                            contentColor = Color.White
                        )
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Float")
                    }
                }

                IconButton(
                    onClick = onRemove,
                    modifier = Modifier.size(38.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.DeleteOutline,
                        contentDescription = "Remove widget",
                        tint = Color(0xFFF87171),
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun StatusPill(isFloating: Boolean) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(if (isFloating) Color(0x2A22C55E) else Color(0x2294A3B8))
            .padding(horizontal = 8.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(if (isFloating) Color(0xFF4ADE80) else Color(0xFF94A3B8))
        )
        Spacer(Modifier.width(5.dp))
        Text(
            text = if (isFloating) "Floating" else "Closed",
            style = MaterialTheme.typography.labelSmall,
            color = if (isFloating) Color(0xFF86EFAC) else Color(0xFF94A3B8)
        )
    }
}

@Composable
private fun EmptyFloatingState(onAddClick: () -> Unit) {
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = Color(0xFF151D2B),
            border = BorderStroke(1.dp, Color(0x33FFFFFF))
        ) {
            Column(
                modifier = Modifier.padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(CircleShape)
                        .background(Color(0x3360A5FA)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Widgets,
                        contentDescription = null,
                        tint = Color(0xFF60A5FA),
                        modifier = Modifier.size(34.dp)
                    )
                }
                Spacer(Modifier.height(16.dp))
                Text(
                    text = "Float Android Widgets Around Your Room",
                    style = MaterialTheme.typography.titleLarge,
                    color = Color.White,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "Every widget you add opens in its own independent Android XR Home Space window. Place, resize, and restore them anytime from this list.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color(0xFFB0BCD0)
                )
                Spacer(Modifier.height(20.dp))
                Button(
                    onClick = onAddClick,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFF3B82F6),
                        contentColor = Color.White
                    )
                ) {
                    Icon(Icons.Default.Add, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Add Floating Widget")
                }
            }
        }
    }
}

private fun Drawable.toRowBitmap(maxSizePx: Int): Bitmap? {
    return try {
        if (this is BitmapDrawable && bitmap != null && !bitmap.isRecycled) {
            return bitmap
        }
        val origW = intrinsicWidth.takeIf { it > 0 } ?: maxSizePx
        val origH = intrinsicHeight.takeIf { it > 0 } ?: maxSizePx
        val scale = minOf(1f, maxSizePx.toFloat() / maxOf(origW, origH).toFloat())
        val w = (origW * scale).toInt().coerceAtLeast(1)
        val h = (origH * scale).toInt().coerceAtLeast(1)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        setBounds(0, 0, w, h)
        draw(canvas)
        bmp
    } catch (_: Exception) {
        null
    }
}
