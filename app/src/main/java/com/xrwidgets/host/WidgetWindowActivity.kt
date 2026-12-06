package com.xrwidgets.host

import android.app.ActivityManager
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Widgets
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.xrwidgets.host.host.WidgetHostController
import com.xrwidgets.host.ui.WidgetHostViewBox
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlin.math.roundToInt

class WidgetWindowActivity : ComponentActivity() {
    private val controller: WidgetHostController
        get() = (application as XRWidgetApp).widgetController

    private var appWidgetId: Int = AppWidgetManager.INVALID_APPWIDGET_ID

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        appWidgetId = intent.getIntExtra(EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            appWidgetId = intent.data?.lastPathSegment?.toIntOrNull()
                ?: AppWidgetManager.INVALID_APPWIDGET_ID
        }
        val label = intent.getStringExtra(EXTRA_WIDGET_LABEL)
            ?: controller.getWidget(appWidgetId)?.label
            ?: "Spatial Widget"

        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID ||
            controller.appWidgetManager.getAppWidgetInfo(appWidgetId) == null
        ) {
            finish()
            return
        }

        // Ensure AppWidgetHost is actively listening BEFORE composing the AppWidgetHostView.
        controller.acquireListening()
        controller.registerFloatingWindow(appWidgetId) { finish() }
        controller.nudgeWidgetOncePerSession(appWidgetId)
        setTaskDescription(ActivityManager.TaskDescription.Builder().setLabel(label).build())

        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                val defaultBackdrop = controller.settings.value.defaultBackdropLevel
                val backdropFlow = remember(appWidgetId) {
                    controller.widgets
                        .map { list ->
                            list.firstOrNull { it.appWidgetId == appWidgetId }?.backdropLevel
                                ?: defaultBackdrop
                        }
                        .distinctUntilChanged()
                }
                val refreshEpochFlow = remember(appWidgetId) {
                    controller.refreshEpochs
                        .map { it[appWidgetId] ?: 0 }
                        .distinctUntilChanged()
                }

                val backdropLevel by backdropFlow.collectAsState(initial = defaultBackdrop)
                val refreshEpoch by refreshEpochFlow.collectAsState(initial = 0)
                var showControls by remember { mutableStateOf(false) }

                // On optical see-through micro-OLED glasses (XReal Aura), pure #000000 emits zero light
                // (optically transparent), while 0.5 / 1.0 add a subtle dark glass / slate backdrop.
                val bgColor = Color(
                    red = (0x12 / 255f) * backdropLevel,
                    green = (0x19 / 255f) * backdropLevel,
                    blue = (0x26 / 255f) * backdropLevel,
                    alpha = 1f
                )

                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(bgColor)
                        .padding(6.dp)
                ) {
                    val widthDp = maxWidth.value.roundToInt()
                    val heightDp = maxHeight.value.roundToInt()

                    // Persist the user's preferred XR window size whenever they resize this panel
                    LaunchedEffect(widthDp, heightDp) {
                        delay(600L)
                        controller.updateSavedWindowSize(appWidgetId, widthDp, heightDp)
                    }

                    WidgetHostViewBox(
                        controller = controller,
                        appWidgetId = appWidgetId,
                        refreshEpoch = refreshEpoch,
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(RoundedCornerShape(18.dp))
                    )

                    Row(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (showControls) {
                            FilledTonalIconButton(
                                onClick = {
                                    controller.refreshWidget(appWidgetId)
                                    showControls = false
                                },
                                modifier = Modifier.size(34.dp),
                                colors = IconButtonDefaults.filledTonalIconButtonColors(
                                    containerColor = Color(0xDD1E293B),
                                    contentColor = Color.White
                                )
                            ) {
                                Icon(
                                    Icons.Default.Refresh,
                                    contentDescription = "Refresh Widget",
                                    modifier = Modifier.size(16.dp)
                                )
                            }

                            if (controller.isReconfigurable(appWidgetId)) {
                                FilledTonalIconButton(
                                    onClick = {
                                        controller.launchConfigurationActivity(
                                            this@WidgetWindowActivity,
                                            appWidgetId,
                                            REQ_RECONFIGURE
                                        )
                                    },
                                    modifier = Modifier.size(34.dp),
                                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                                        containerColor = Color(0xDD1E293B),
                                        contentColor = Color.White
                                    )
                                ) {
                                    Icon(
                                        Icons.Default.Settings,
                                        contentDescription = "Configure Widget",
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }

                            FilledTonalIconButton(
                                onClick = {
                                    val nextLevel = when {
                                        backdropLevel < 0.25f -> 0.5f
                                        backdropLevel < 0.75f -> 1.0f
                                        else -> 0.0f
                                    }
                                    controller.setWidgetBackdrop(appWidgetId, nextLevel)
                                },
                                modifier = Modifier.size(34.dp),
                                colors = IconButtonDefaults.filledTonalIconButtonColors(
                                    containerColor = Color(0xDD1E293B),
                                    contentColor = Color.White
                                )
                            ) {
                                Icon(
                                    imageVector = if (backdropLevel < 0.05f) {
                                        Icons.Default.VisibilityOff
                                    } else {
                                        Icons.Default.Visibility
                                    },
                                    contentDescription = "Cycle Backdrop Tint",
                                    modifier = Modifier.size(16.dp)
                                )
                            }

                            FilledTonalIconButton(
                                onClick = {
                                    val managerIntent = Intent(
                                        this@WidgetWindowActivity,
                                        MainActivity::class.java
                                    ).apply {
                                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
                                    }
                                    startActivity(managerIntent)
                                    showControls = false
                                },
                                modifier = Modifier.size(34.dp),
                                colors = IconButtonDefaults.filledTonalIconButtonColors(
                                    containerColor = Color(0xDD1E293B),
                                    contentColor = Color(0xFF93C5FD)
                                )
                            ) {
                                Icon(
                                    Icons.Default.Widgets,
                                    contentDescription = "Manage Floating Widgets",
                                    modifier = Modifier.size(16.dp)
                                )
                            }

                            FilledTonalIconButton(
                                onClick = { finish() },
                                modifier = Modifier.size(34.dp),
                                colors = IconButtonDefaults.filledTonalIconButtonColors(
                                    containerColor = Color(0xDD1E293B),
                                    contentColor = Color(0xFFF87171)
                                )
                            ) {
                                Icon(
                                    Icons.Default.Close,
                                    contentDescription = "Close Window",
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }

                        FilledTonalIconButton(
                            onClick = { showControls = !showControls },
                            modifier = Modifier.size(28.dp),
                            colors = IconButtonDefaults.filledTonalIconButtonColors(
                                containerColor = if (showControls) Color(0xDD3B82F6) else Color(0x551E293B),
                                contentColor = Color(0xCCFFFFFF)
                            )
                        ) {
                            Icon(
                                imageVector = if (showControls) Icons.Default.Close else Icons.Default.MoreHoriz,
                                contentDescription = "Toggle Controls",
                                modifier = Modifier.size(15.dp)
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        controller.ensureListening()
    }

    override fun onDestroy() {
        if (appWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
            controller.unregisterFloatingWindow(appWidgetId)
            controller.releaseListening()
        }
        super.onDestroy()
    }

    companion object {
        const val EXTRA_APPWIDGET_ID = "extra_appwidget_id"
        const val EXTRA_WIDGET_LABEL = "extra_widget_label"
        private const val REQ_RECONFIGURE = 3001
    }
}
