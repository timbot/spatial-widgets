package com.xrwidgets.host

import android.app.ActivityManager
import android.app.ActivityOptions
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.net.Uri
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.alpha
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Widgets
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.xrwidgets.host.host.WidgetHostController
import com.xrwidgets.host.model.WidgetItem
import com.xrwidgets.host.ui.WidgetHostViewBox
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

class WidgetWindowActivity : ComponentActivity() {
    private val controller: WidgetHostController
        get() = (application as XRWidgetApp).widgetController

    private var activeWidgetId by mutableIntStateOf(AppWidgetManager.INVALID_APPWIDGET_ID)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        var initialId = intent.getIntExtra(EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        if (initialId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            initialId = intent.data?.lastPathSegment?.toIntOrNull()
                ?: AppWidgetManager.INVALID_APPWIDGET_ID
        }
        val label = intent.getStringExtra(EXTRA_WIDGET_LABEL)
            ?: controller.getWidget(initialId)?.label
            ?: "Spatial Widget"

        if (initialId == AppWidgetManager.INVALID_APPWIDGET_ID ||
            controller.appWidgetManager.getAppWidgetInfo(initialId) == null
        ) {
            finish()
            return
        }

        // Ensure AppWidgetHost is actively listening BEFORE composing the AppWidgetHostView,
        // and wake up / rebind non-configurable widgets once on cold restore.
        val docUri = intent.data ?: Uri.parse("xrwidget://widget/$initialId")
        controller.acquireListening()
        activeWidgetId = initialId
        controller.registerFloatingWindow(
            appWidgetId = initialId,
            documentUri = docUri,
            closeAction = { finish() },
            onWidgetIdChanged = { newId ->
                runOnUiThread { activeWidgetId = newId }
            }
        )
        controller.prepareWidgetForSession(initialId)
        setTaskDescription(ActivityManager.TaskDescription.Builder().setLabel(label).build())

        scheduleNextChainedLaunch(intent)

        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                val currentWidgetId = activeWidgetId
                val defaultBackdrop = controller.settings.value.defaultBackdropLevel
                val backdropFlow = remember(currentWidgetId) {
                    controller.widgets
                        .map { list ->
                            list.firstOrNull { it.appWidgetId == currentWidgetId }?.backdropLevel
                                ?: defaultBackdrop
                        }
                        .distinctUntilChanged()
                }
                val refreshEpochFlow = remember(currentWidgetId) {
                    controller.refreshEpochs
                        .map { it[currentWidgetId] ?: 0 }
                        .distinctUntilChanged()
                }
                val isForceRefreshingFlow = remember(currentWidgetId) {
                    controller.forceRefreshingIds
                        .map { currentWidgetId in it }
                        .distinctUntilChanged()
                }

                val backdropLevel by backdropFlow.collectAsState(initial = defaultBackdrop)
                val refreshEpoch by refreshEpochFlow.collectAsState(initial = 0)
                val isForceRefreshing by isForceRefreshingFlow.collectAsState(initial = false)
                var showControls by remember { mutableStateOf(false) }
                var pillDimmed by remember { mutableStateOf(false) }

                // Fade the corner ••• pill down to near-invisible after 3 seconds of idle so it
                // stays out of the way on optical see-through displays until tapped.
                LaunchedEffect(showControls) {
                    if (showControls) {
                        pillDimmed = false
                    } else {
                        pillDimmed = false
                        delay(3000L)
                        pillDimmed = true
                    }
                }
                val pillAlpha by animateFloatAsState(
                    targetValue = if (showControls || !pillDimmed) 1f else 0.14f,
                    animationSpec = tween(durationMillis = 600),
                    label = "cornerPillAlpha"
                )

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
                    LaunchedEffect(currentWidgetId, widthDp, heightDp) {
                        delay(600L)
                        controller.updateSavedWindowSize(currentWidgetId, widthDp, heightDp)
                    }

                    WidgetHostViewBox(
                        controller = controller,
                        appWidgetId = currentWidgetId,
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
                                    controller.refreshWidget(currentWidgetId)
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

                            if (controller.canForceRefresh(currentWidgetId)) {
                                FilledTonalIconButton(
                                    onClick = {
                                        showControls = false
                                        controller.forceRefreshWidget(currentWidgetId) { updatedId ->
                                            controller.getWidget(updatedId)?.let { item ->
                                                launchWidget(
                                                    context = applicationContext,
                                                    item = item,
                                                    overrideDocumentUri = controller.getActiveDocumentUri(updatedId)
                                                )
                                            }
                                        }
                                    },
                                    enabled = !isForceRefreshing,
                                    modifier = Modifier.size(34.dp),
                                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                                        containerColor = Color(0xDD1E293B),
                                        contentColor = Color(0xFFFBBF24)
                                    )
                                ) {
                                    if (isForceRefreshing) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(14.dp),
                                            strokeWidth = 2.dp,
                                            color = Color(0xFFFBBF24)
                                        )
                                    } else {
                                        Icon(
                                            Icons.Default.Bolt,
                                            contentDescription = "Force Refresh (Wake App & Rebind)",
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                            }

                            if (controller.isReconfigurable(currentWidgetId)) {
                                FilledTonalIconButton(
                                    onClick = {
                                        controller.launchConfigurationActivity(
                                            this@WidgetWindowActivity,
                                            currentWidgetId,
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
                                    controller.setWidgetBackdrop(currentWidgetId, nextLevel)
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
                            modifier = Modifier
                                .size(28.dp)
                                .alpha(pillAlpha),
                            colors = IconButtonDefaults.filledTonalIconButtonColors(
                                containerColor = if (showControls) Color(0xDD3B82F6) else Color(0x881E293B),
                                contentColor = Color(0xEEFFFFFF)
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

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        scheduleNextChainedLaunch(intent)
    }

    private fun scheduleNextChainedLaunch(sourceIntent: Intent?) {
        val queuedIds = sourceIntent?.getIntArrayExtra(EXTRA_NEXT_WIDGET_IDS) ?: return
        sourceIntent.removeExtra(EXTRA_NEXT_WIDGET_IDS)
        if (queuedIds.isEmpty()) return

        val nextId = queuedIds.first()
        val remaining = if (queuedIds.size > 1) queuedIds.drop(1) else emptyList()

        lifecycleScope.launch {
            // Wait until this window is resumed and has settled into Home Space before spawning
            // the next adjacent window so Android XR's DesktopManager can place them side-by-side.
            var launched = false
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                if (launched) return@repeatOnLifecycle
                launched = true
                delay(450L)
                val nextItem = controller.getWidget(nextId)
                if (nextItem != null) {
                    launchWidget(this@WidgetWindowActivity, nextItem, remaining)
                }
            }
        }
    }

    override fun onDestroy() {
        val id = activeWidgetId
        if (id != AppWidgetManager.INVALID_APPWIDGET_ID) {
            controller.unregisterFloatingWindow(id)
            controller.releaseListening()
        }
        super.onDestroy()
    }

    companion object {
        private const val TAG = "WidgetWindowActivity"
        const val EXTRA_APPWIDGET_ID = "extra_appwidget_id"
        const val EXTRA_WIDGET_LABEL = "extra_widget_label"
        const val EXTRA_NEXT_WIDGET_IDS = "extra_next_widget_ids"
        private const val REQ_RECONFIGURE = 3001

        fun launchWidget(
            context: Context,
            item: WidgetItem,
            remainingQueue: List<Int> = emptyList(),
            overrideDocumentUri: Uri? = null
        ) {
            val intent = Intent(context, WidgetWindowActivity::class.java).apply {
                action = Intent.ACTION_VIEW
                data = overrideDocumentUri ?: Uri.parse("xrwidget://widget/${item.appWidgetId}")
                putExtra(EXTRA_APPWIDGET_ID, item.appWidgetId)
                putExtra(EXTRA_WIDGET_LABEL, item.label)
                if (remainingQueue.isNotEmpty()) {
                    putExtra(EXTRA_NEXT_WIDGET_IDS, remainingQueue.toIntArray())
                }
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_DOCUMENT or
                        Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT
                )
            }
            val density = context.resources.displayMetrics.density
            val widthPx = ((item.widthDp + 24) * density).roundToInt().coerceIn(320, 1500)
            val heightPx = ((item.heightDp + 24) * density).roundToInt().coerceIn(240, 1200)
            val options = ActivityOptions.makeBasic()
                .setLaunchBounds(Rect(0, 0, widthPx, heightPx))
                .toBundle()
            try {
                context.startActivity(intent, options)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to launch floating widget id=${item.appWidgetId}", e)
            }
        }
    }
}
