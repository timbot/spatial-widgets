package com.xrwidgets.host

import android.app.ActivityOptions
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Intent
import android.graphics.Rect
import android.net.Uri
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.lifecycleScope
import com.xrwidgets.host.host.BindAttemptResult
import com.xrwidgets.host.host.WidgetHostController
import com.xrwidgets.host.model.WidgetItem
import com.xrwidgets.host.ui.FloatingManagerScreen
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {
    private val controller: WidgetHostController
        get() = (application as XRWidgetApp).widgetController

    private var pendingWidgetId: Int = AppWidgetManager.INVALID_APPWIDGET_ID
    private var pendingProviderInfo: AppWidgetProviderInfo? = null
    private val statusBanner = mutableStateOf<String?>(null)

    private val bindWidgetLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val widgetId = pendingWidgetId
        val providerInfo = pendingProviderInfo
        if (result.resultCode == RESULT_OK && widgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
            Log.i(TAG, "ACTION_APPWIDGET_BIND approved for id=$widgetId")
            val resolvedInfo = providerInfo ?: controller.appWidgetManager.getAppWidgetInfo(widgetId)
            if (resolvedInfo != null && controller.requiresInitialConfiguration(resolvedInfo)) {
                launchConfigOrCommitAndFloat(widgetId, resolvedInfo)
            } else {
                commitAndFloat(widgetId, resolvedInfo)
                clearPending()
            }
        } else {
            Log.w(TAG, "ACTION_APPWIDGET_BIND cancelled/denied (resultCode=${result.resultCode}) for id=$widgetId")
            controller.cancelPendingWidgetId(widgetId)
            clearPending()
            statusBanner.value = "Widget bind permission was declined."
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        handleAutomationIntent(intent)
        maybeAutoRestoreFloatingWidgets()

        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                FloatingManagerScreen(
                    controller = controller,
                    onAddWidgetProvider = { info -> beginAddWidget(info) },
                    onOpenWidget = { item -> openFloatingWidgetWindow(item) },
                    onOpenAllClosed = { openAllClosedWidgets() },
                    onCloseWidget = { item -> controller.closeFloatingWindow(item.appWidgetId) },
                    onCloseAllOpen = { controller.closeAllFloatingWindows() },
                    onConfigureWidget = { widgetId -> launchReconfigure(widgetId) },
                    statusBanner = statusBanner.value,
                    onDismissStatus = { statusBanner.value = null }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleAutomationIntent(intent)
    }

    override fun onStart() {
        super.onStart()
        controller.acquireListening()
    }

    override fun onStop() {
        super.onStop()
        controller.releaseListening()
    }

    private fun maybeAutoRestoreFloatingWidgets() {
        if (controller.hasAutoRestoredThisSession) return
        controller.hasAutoRestoredThisSession = true
        if (!controller.settings.value.autoOpenOnLaunch) return

        val toOpen = controller.widgets.value.filter {
            it.autoOpen && it.appWidgetId !in controller.floatingWindowIds.value
        }
        if (toOpen.isEmpty()) return

        Log.i(TAG, "Auto-restoring ${toOpen.size} floating widget(s) on launch")
        launchWidgetsStaggered(toOpen)
    }

    private fun openAllClosedWidgets() {
        val toOpen = controller.widgets.value.filter {
            it.appWidgetId !in controller.floatingWindowIds.value
        }
        if (toOpen.isEmpty()) return
        Log.i(TAG, "Opening ${toOpen.size} closed floating widget(s)")
        launchWidgetsStaggered(toOpen)
    }

    private fun launchWidgetsStaggered(items: List<WidgetItem>) {
        lifecycleScope.launch {
            items.forEachIndexed { idx, item ->
                if (idx > 0) delay(200L)
                openFloatingWidgetWindow(item)
            }
        }
    }

    private fun handleAutomationIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(EXTRA_OPEN_ALL, false) == true) {
            openAllClosedWidgets()
        }
        val popOutId = intent?.getIntExtra(EXTRA_POP_OUT_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
            ?: AppWidgetManager.INVALID_APPWIDGET_ID
        if (popOutId != AppWidgetManager.INVALID_APPWIDGET_ID) {
            controller.getWidget(popOutId)?.let { item ->
                Log.i(TAG, "Opening floating widget id=$popOutId from intent extra")
                openFloatingWidgetWindow(item)
            }
        }
        val component = intent?.getStringExtra(EXTRA_ADD_COMPONENT) ?: return
        val provider = controller.findProviderByComponent(component)
        if (provider != null) {
            Log.i(TAG, "Auto-adding floating widget from intent extra: $component")
            beginAddWidget(provider)
        } else {
            Log.w(TAG, "Requested widget provider not found: $component")
            statusBanner.value = "Widget provider not found: $component"
        }
    }

    private fun beginAddWidget(info: AppWidgetProviderInfo) {
        clearPending()
        when (val result = controller.allocateAndTryBind(info)) {
            is BindAttemptResult.Bound -> {
                if (result.requiresConfiguration) {
                    pendingWidgetId = result.appWidgetId
                    pendingProviderInfo = result.providerInfo
                    launchConfigOrCommitAndFloat(result.appWidgetId, result.providerInfo)
                } else {
                    commitAndFloat(result.appWidgetId, result.providerInfo)
                }
            }
            is BindAttemptResult.NeedsPermission -> {
                pendingWidgetId = result.appWidgetId
                pendingProviderInfo = result.providerInfo
                try {
                    bindWidgetLauncher.launch(result.bindIntent)
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to launch ACTION_APPWIDGET_BIND", e)
                    controller.cancelPendingWidgetId(result.appWidgetId)
                    clearPending()
                    statusBanner.value = "Could not open widget bind dialog: ${e.message}"
                }
            }
        }
    }

    private fun launchConfigOrCommitAndFloat(widgetId: Int, info: AppWidgetProviderInfo) {
        val launched = controller.launchConfigurationActivity(this, widgetId, REQ_CONFIGURE_NEW)
        if (!launched) {
            commitAndFloat(widgetId, info)
            clearPending()
        }
    }

    private fun commitAndFloat(widgetId: Int, info: AppWidgetProviderInfo?) {
        val item = controller.commitAddedWidget(widgetId, info)
        if (item != null) {
            openFloatingWidgetWindow(item)
        }
    }

    private fun launchReconfigure(widgetId: Int) {
        val launched = controller.launchConfigurationActivity(this, widgetId, REQ_RECONFIGURE)
        if (!launched) {
            statusBanner.value = "This widget does not expose a configuration screen."
        }
    }

    @Suppress("DEPRECATION")
    @Deprecated("Required for AppWidgetHost.startAppWidgetConfigureActivityForResult")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_CONFIGURE_NEW) {
            val widgetId = data?.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, pendingWidgetId)
                ?: pendingWidgetId
            if (resultCode == RESULT_OK && widgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
                commitAndFloat(widgetId, pendingProviderInfo)
            } else {
                Log.i(TAG, "Widget configuration cancelled for id=$widgetId")
                controller.cancelPendingWidgetId(widgetId)
            }
            clearPending()
        }
    }

    private fun openFloatingWidgetWindow(item: WidgetItem) {
        val intent = Intent(this, WidgetWindowActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            data = Uri.parse("xrwidget://widget/${item.appWidgetId}")
            putExtra(WidgetWindowActivity.EXTRA_APPWIDGET_ID, item.appWidgetId)
            putExtra(WidgetWindowActivity.EXTRA_WIDGET_LABEL, item.label)
            addFlags(Intent.FLAG_ACTIVITY_NEW_DOCUMENT)
        }
        val density = resources.displayMetrics.density
        val widthPx = ((item.widthDp + 24) * density).roundToInt().coerceIn(320, 1500)
        val heightPx = ((item.heightDp + 24) * density).roundToInt().coerceIn(240, 1200)
        val options = ActivityOptions.makeBasic()
            .setLaunchBounds(Rect(0, 0, widthPx, heightPx))
            .toBundle()
        try {
            startActivity(intent, options)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to launch floating widget window", e)
            statusBanner.value = "Could not open floating window: ${e.message}"
        }
    }

    private fun clearPending() {
        pendingWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID
        pendingProviderInfo = null
    }

    companion object {
        private const val TAG = "MainActivity"
        private const val REQ_CONFIGURE_NEW = 2001
        private const val REQ_RECONFIGURE = 2002
        const val EXTRA_ADD_COMPONENT = "com.xrwidgets.host.EXTRA_ADD_COMPONENT"
        const val EXTRA_POP_OUT_ID = "com.xrwidgets.host.EXTRA_POP_OUT_ID"
        const val EXTRA_OPEN_ALL = "com.xrwidgets.host.EXTRA_OPEN_ALL"
    }
}
