package com.xrwidgets.host.host

import android.app.Activity
import android.app.ActivityOptions
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.util.SizeF
import com.xrwidgets.host.model.AppSettings
import com.xrwidgets.host.model.AppWidgetGroup
import com.xrwidgets.host.model.ProviderEntry
import com.xrwidgets.host.model.WidgetItem
import com.xrwidgets.host.model.WidgetStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.roundToInt

class XRAppWidgetHost(context: Context, hostId: Int) : AppWidgetHost(context, hostId) {
    override fun onCreateView(
        context: Context,
        appWidgetId: Int,
        appWidget: AppWidgetProviderInfo?
    ): AppWidgetHostView {
        return XRAppWidgetHostView(context)
    }
}

class XRAppWidgetHostView(context: Context) : AppWidgetHostView(context) {
    init {
        setPadding(0, 0, 0, 0)
    }

    override fun getDescendantFocusability(): Int {
        return FOCUS_AFTER_DESCENDANTS
    }
}

sealed class BindAttemptResult {
    data class Bound(
        val appWidgetId: Int,
        val providerInfo: AppWidgetProviderInfo,
        val requiresConfiguration: Boolean
    ) : BindAttemptResult()

    data class NeedsPermission(
        val appWidgetId: Int,
        val providerInfo: AppWidgetProviderInfo,
        val bindIntent: Intent
    ) : BindAttemptResult()
}

class WidgetHostController(private val appContext: Context) {
    val appWidgetManager: AppWidgetManager = AppWidgetManager.getInstance(appContext)
    val appWidgetHost: XRAppWidgetHost = XRAppWidgetHost(appContext, HOST_ID)
    private val store = WidgetStore(appContext)

    private val _widgets = MutableStateFlow<List<WidgetItem>>(emptyList())
    val widgets: StateFlow<List<WidgetItem>> = _widgets.asStateFlow()

    private val _settings = MutableStateFlow(AppSettings())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    private val _floatingWindowIds = MutableStateFlow<Set<Int>>(emptySet())
    val floatingWindowIds: StateFlow<Set<Int>> = _floatingWindowIds.asStateFlow()

    private val _refreshEpochs = MutableStateFlow<Map<Int, Int>>(emptyMap())
    val refreshEpochs: StateFlow<Map<Int, Int>> = _refreshEpochs.asStateFlow()

    private val _forceRefreshingIds = MutableStateFlow<Set<Int>>(emptySet())
    val forceRefreshingIds: StateFlow<Set<Int>> = _forceRefreshingIds.asStateFlow()

    private val controllerScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private data class FloatingWindowHandle(
        val documentUri: android.net.Uri,
        val close: () -> Unit,
        val onWidgetIdChanged: (Int) -> Unit
    )

    private val floatingHandles = ConcurrentHashMap<Int, FloatingWindowHandle>()
    private val appIconCache = ConcurrentHashMap<String, Drawable>()
    private val nudgedWidgetIds = ConcurrentHashMap.newKeySet<Int>()
    private val refreshNonce = java.util.concurrent.atomic.AtomicInteger(1)

    private var listenerRefCount = 0
    private var isListening = false

    @Volatile
    var hasAutoRestoredThisSession: Boolean = false

    init {
        val loaded = store.load()
        _settings.value = loaded.settings
        _widgets.value = reconcileStoredWidgets(loaded.widgets)
        persist()
        ensureListening()
        Log.i(
            TAG,
            "Initialized WidgetHostController: stored=${_widgets.value.size}, " +
                "installedProviders=${safeGetProviders().size}"
        )
    }

    private fun reconcileStoredWidgets(stored: List<WidgetItem>): List<WidgetItem> {
        val pm = appContext.packageManager
        val valid = stored.mapNotNull { item ->
            val info = appWidgetManager.getAppWidgetInfo(item.appWidgetId)
            if (info == null) {
                Log.w(TAG, "Pruning stale widget id=${item.appWidgetId} (${item.label})")
                try {
                    appWidgetHost.deleteAppWidgetId(item.appWidgetId)
                } catch (_: Exception) {
                }
                null
            } else {
                val resolvedAppName = item.appName.ifBlank { resolveAppName(pm, info.provider.packageName) }
                item.copy(appName = resolvedAppName)
            }
        }
        val validIds = valid.map { it.appWidgetId }.toSet()
        try {
            appWidgetHost.appWidgetIds.forEach { hostWidgetId ->
                if (hostWidgetId !in validIds) {
                    Log.w(TAG, "Cleaning up orphaned widget id=$hostWidgetId")
                    appWidgetHost.deleteAppWidgetId(hostWidgetId)
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to sweep orphaned widget IDs", e)
        }
        return valid.mapIndexed { idx, item -> item.copy(order = idx) }
    }

    private fun resolveAppName(pm: android.content.pm.PackageManager, packageName: String): String {
        return try {
            pm.getApplicationLabel(pm.getApplicationInfo(packageName, 0)).toString()
        } catch (_: Exception) {
            packageName
        }
    }

    fun getAppIcon(packageName: String): Drawable? {
        if (packageName.isBlank()) return null
        return appIconCache[packageName] ?: try {
            appContext.packageManager.getApplicationIcon(packageName).also {
                appIconCache[packageName] = it
            }
        } catch (_: Exception) {
            null
        }
    }

    @Synchronized
    fun ensureListening() {
        if (!isListening) {
            try {
                appWidgetHost.startListening()
                isListening = true
                Log.i(TAG, "AppWidgetHost.startListening() succeeded")
            } catch (e: Exception) {
                Log.e(TAG, "AppWidgetHost.startListening() failed", e)
            }
        }
    }

    @Synchronized
    fun acquireListening() {
        listenerRefCount++
        ensureListening()
    }

    @Synchronized
    fun releaseListening() {
        listenerRefCount = (listenerRefCount - 1).coerceAtLeast(0)
        // Keep listening while any floating widget window remains registered so provider updates
        // and RemoteViewsAdapter data-change callbacks are never dropped during focus transitions.
        if (listenerRefCount == 0 && _floatingWindowIds.value.isEmpty() && isListening) {
            try {
                appWidgetHost.stopListening()
            } catch (e: Exception) {
                Log.w(TAG, "AppWidgetHost.stopListening() failed", e)
            } finally {
                isListening = false
            }
        }
    }

    fun registerFloatingWindow(
        appWidgetId: Int,
        documentUri: android.net.Uri,
        closeAction: () -> Unit,
        onWidgetIdChanged: (Int) -> Unit = {}
    ) {
        floatingHandles[appWidgetId] = FloatingWindowHandle(documentUri, closeAction, onWidgetIdChanged)
        _floatingWindowIds.update { it + appWidgetId }
    }

    fun getActiveDocumentUri(appWidgetId: Int): android.net.Uri? {
        return floatingHandles[appWidgetId]?.documentUri
    }

    fun unregisterFloatingWindow(appWidgetId: Int) {
        floatingHandles.remove(appWidgetId)
        _floatingWindowIds.update { it - appWidgetId }
    }

    fun closeFloatingWindow(appWidgetId: Int) {
        floatingHandles.remove(appWidgetId)?.close?.invoke()
        _floatingWindowIds.update { it - appWidgetId }
    }

    fun closeAllFloatingWindows() {
        val closers = floatingHandles.values.map { it.close }
        floatingHandles.clear()
        _floatingWindowIds.value = emptySet()
        closers.forEach { it.invoke() }
    }

    fun safeGetProviders(): List<AppWidgetProviderInfo> {
        return try {
            appWidgetManager.installedProviders
        } catch (e: Exception) {
            Log.e(TAG, "Failed to query installed widget providers", e)
            emptyList()
        }
    }

    fun loadProviderGroups(): List<AppWidgetGroup> {
        val pm = appContext.packageManager
        val density = appContext.resources.displayMetrics.density
        val grouped = safeGetProviders()
            .filter { it.provider != null }
            .groupBy { it.provider.packageName }

        return grouped.mapNotNull { (pkg, providers) ->
            val appName = resolveAppName(pm, pkg)
            val appIcon = getAppIcon(pkg)

            val entries = providers.map { info ->
                val rawLabel = try {
                    info.loadLabel(pm)
                } catch (_: Exception) {
                    null
                }
                val label = rawLabel?.takeIf { it.isNotBlank() }
                    ?: info.provider.shortClassName.substringAfterLast('.')
                val desc = try {
                    info.loadDescription(appContext)?.toString()?.takeIf { it.isNotBlank() }
                } catch (_: Exception) {
                    null
                }
                val (wDp, hDp, cellLabel) = computeDefaultSize(info, density)
                ProviderEntry(
                    info = info,
                    label = label,
                    description = desc,
                    defaultWidthDp = wDp,
                    defaultHeightDp = hDp,
                    cellLabel = cellLabel
                )
            }.sortedBy { it.label.lowercase() }

            if (entries.isEmpty()) null else AppWidgetGroup(pkg, appName, appIcon, entries)
        }.sortedBy { it.appName.lowercase() }
    }

    fun computeDefaultSize(info: AppWidgetProviderInfo, density: Float): Triple<Int, Int, String> {
        val cellW = info.targetCellWidth
        val cellH = info.targetCellHeight
        if (cellW > 0 && cellH > 0) {
            val wDp = (cellW * 96).coerceIn(220, 560)
            val hDp = (cellH * 96).coerceIn(180, 480)
            return Triple(wDp, hDp, "${cellW}×${cellH}")
        }
        val minWDp = (info.minWidth / density).roundToInt()
        val minHDp = (info.minHeight / density).roundToInt()
        val wDp = (if (minWDp > 0) minWDp else 320).coerceIn(220, 560)
        val hDp = (if (minHDp > 0) minHDp else 220).coerceIn(180, 480)
        val approxCols = ((wDp + 30) / 80).coerceAtLeast(1)
        val approxRows = ((hDp + 30) / 80).coerceAtLeast(1)
        return Triple(wDp, hDp, "${approxCols}×${approxRows}")
    }

    fun allocateAndTryBind(info: AppWidgetProviderInfo): BindAttemptResult {
        ensureListening()
        val appWidgetId = appWidgetHost.allocateAppWidgetId()
        val allowed = try {
            appWidgetManager.bindAppWidgetIdIfAllowed(
                appWidgetId,
                info.profile,
                info.provider,
                null
            )
        } catch (e: Exception) {
            Log.e(TAG, "bindAppWidgetIdIfAllowed threw", e)
            false
        }

        return if (allowed) {
            Log.i(TAG, "Bound widget id=$appWidgetId immediately for ${info.provider.flattenToShortString()}")
            BindAttemptResult.Bound(
                appWidgetId = appWidgetId,
                providerInfo = info,
                requiresConfiguration = requiresInitialConfiguration(info)
            )
        } else {
            Log.i(TAG, "Requesting ACTION_APPWIDGET_BIND for id=$appWidgetId (${info.provider.flattenToShortString()})")
            val intent = Intent(AppWidgetManager.ACTION_APPWIDGET_BIND).apply {
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, info.provider)
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER_PROFILE, info.profile)
            }
            BindAttemptResult.NeedsPermission(appWidgetId, info, intent)
        }
    }

    fun requiresInitialConfiguration(info: AppWidgetProviderInfo): Boolean {
        if (info.configure == null) return false
        val optional = (info.widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_CONFIGURATION_OPTIONAL) != 0
        return !optional
    }

    fun isReconfigurable(appWidgetId: Int): Boolean {
        val info = appWidgetManager.getAppWidgetInfo(appWidgetId) ?: return false
        if (info.configure == null) return false
        return (info.widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_RECONFIGURABLE) != 0 ||
            (info.widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_CONFIGURATION_OPTIONAL) != 0
    }

    fun launchConfigurationActivity(activity: Activity, appWidgetId: Int, requestCode: Int): Boolean {
        return try {
            val options = ActivityOptions.makeBasic()
                .setPendingIntentBackgroundActivityStartMode(
                    ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
                )
                .toBundle()
            appWidgetHost.startAppWidgetConfigureActivityForResult(
                activity,
                appWidgetId,
                0,
                requestCode,
                options
            )
            true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to launch widget configure activity for id=$appWidgetId", e)
            false
        }
    }

    fun cancelPendingWidgetId(appWidgetId: Int) {
        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) return
        try {
            appWidgetHost.deleteAppWidgetId(appWidgetId)
        } catch (_: Exception) {
        }
    }

    fun commitAddedWidget(appWidgetId: Int, info: AppWidgetProviderInfo? = null): WidgetItem? {
        val resolvedInfo = info ?: appWidgetManager.getAppWidgetInfo(appWidgetId) ?: return null
        val existing = _widgets.value.find { it.appWidgetId == appWidgetId }
        if (existing != null) return existing

        val pm = appContext.packageManager
        val density = appContext.resources.displayMetrics.density
        val (wDp, hDp, _) = computeDefaultSize(resolvedInfo, density)
        val label = try {
            resolvedInfo.loadLabel(pm)?.takeIf { it.isNotBlank() }
        } catch (_: Exception) {
            null
        } ?: resolvedInfo.provider.shortClassName.substringAfterLast('.')
        val appName = resolveAppName(pm, resolvedInfo.provider.packageName)

        val newItem = WidgetItem(
            appWidgetId = appWidgetId,
            providerPackage = resolvedInfo.provider.packageName,
            providerClass = resolvedInfo.provider.className,
            label = label,
            appName = appName,
            widthDp = wDp,
            heightDp = hDp,
            order = _widgets.value.size,
            autoOpen = true,
            backdropLevel = _settings.value.defaultBackdropLevel
        )
        _widgets.update { it + newItem }
        // Newly bound widgets just received ACTION_APPWIDGET_UPDATE from AppWidgetService.
        nudgedWidgetIds.add(appWidgetId)
        persist()
        Log.i(TAG, "Added floating widget id=$appWidgetId label=$label app=$appName size=${wDp}x${hDp}dp")
        return newItem
    }

    /**
     * Always creates a fresh AppWidgetHostView bound to the given Activity context so
     * collection widgets (ListView / RemoteViewsAdapter) cleanly bind their RemoteViewsService
     * every time a floating window opens or refreshes.
     */
    fun createHostView(activityContext: Context, appWidgetId: Int): AppWidgetHostView? {
        ensureListening()
        val info = appWidgetManager.getAppWidgetInfo(appWidgetId) ?: return null
        return appWidgetHost.createView(activityContext, appWidgetId, info).apply {
            setAppWidget(appWidgetId, info)
        }
    }

    fun updateHostViewSize(view: AppWidgetHostView, widthDp: Int, heightDp: Int) {
        val w = widthDp.coerceAtLeast(80).toFloat()
        val h = heightDp.coerceAtLeast(64).toFloat()
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                view.updateAppWidgetSize(Bundle(), listOf(SizeF(w, h)))
            } else {
                @Suppress("DEPRECATION")
                view.updateAppWidgetSize(null, w.roundToInt(), h.roundToInt(), w.roundToInt(), h.roundToInt())
            }
        } catch (e: Exception) {
            Log.w(TAG, "updateAppWidgetSize failed for id=${view.appWidgetId}", e)
        }
    }

    /**
     * Nudges the widget provider through AppWidgetService (ACTION_APPWIDGET_OPTIONS_CHANGED)
     * by updating the widget's options bundle with its current bounds and a fresh refresh nonce.
     * This is the sanctioned host API (ACTION_APPWIDGET_UPDATE is a protected system broadcast).
     */
    fun requestProviderUpdate(appWidgetId: Int) {
        val info = appWidgetManager.getAppWidgetInfo(appWidgetId) ?: return
        val provider = info.provider ?: return
        val siblingIds = _widgets.value
            .filter { it.providerPackage == provider.packageName && it.providerClass == provider.className }
            .map { it.appWidgetId }
            .ifEmpty { listOf(appWidgetId) }

        val seq = refreshNonce.incrementAndGet()
        siblingIds.forEach { id ->
            try {
                val existing = appWidgetManager.getAppWidgetOptions(id)
                val updated = Bundle(existing).apply {
                    putInt(OPTION_REFRESH_SEQ, seq)
                }
                appWidgetManager.updateAppWidgetOptions(id, updated)
            } catch (e: Exception) {
                Log.w(TAG, "updateAppWidgetOptions refresh failed for id=$id: ${e.message}")
            }
        }
        Log.i(TAG, "Requested options refresh (seq=$seq) for ${provider.flattenToShortString()} ids=$siblingIds")
    }

    /**
     * For non-configurable widgets (info.configure == null), some 3P providers (e.g., Wyze
     * EventListWidget) only fetch fresh RemoteViews data on ACTION_APPWIDGET_UPDATE—a protected
     * broadcast that only AppWidgetService can send on bind/boot/periodic timer.
     *
     * When silent bind permission is available (e.g. via grantbind), this deletes the old widget
     * ID, waits briefly so any provider onDeleted() cleanup completes cleanly, then binds a fresh
     * widget ID so AppWidgetService delivers a genuine ACTION_APPWIDGET_UPDATE—preserving saved
     * size, backdrop, order, and live 3D window placement.
     */
    suspend fun rebindIfNonConfigurable(oldWidgetId: Int): Int {
        ensureListening()
        val info = appWidgetManager.getAppWidgetInfo(oldWidgetId) ?: return oldWidgetId
        if (info.configure != null) return oldWidgetId

        // Verify silent bind is permitted BEFORE deleting oldWidgetId.
        val probeId = appWidgetHost.allocateAppWidgetId()
        val probeBound = try {
            appWidgetManager.bindAppWidgetIdIfAllowed(probeId, info.profile, info.provider, null)
        } catch (e: Exception) {
            Log.w(TAG, "Silent rebind probe failed for id=$oldWidgetId: ${e.message}")
            false
        }
        if (!probeBound) {
            cancelPendingWidgetId(probeId)
            return oldWidgetId
        }

        // Delete BOTH oldWidgetId and probeId first, then wait briefly so asynchronous
        // ACTION_APPWIDGET_DELETED / provider cleanup finishes BEFORE onUpdate([freshId]) fires.
        cancelPendingWidgetId(oldWidgetId)
        cancelPendingWidgetId(probeId)
        delay(450L)

        val freshId = appWidgetHost.allocateAppWidgetId()
        val freshBound = try {
            appWidgetManager.bindAppWidgetIdIfAllowed(freshId, info.profile, info.provider, null)
        } catch (e: Exception) {
            Log.e(TAG, "Fresh bind failed during rebind for ${info.provider.flattenToShortString()}", e)
            false
        }
        if (!freshBound) {
            cancelPendingWidgetId(freshId)
            return oldWidgetId
        }

        _widgets.update { list ->
            list.map { item ->
                if (item.appWidgetId == oldWidgetId) item.copy(appWidgetId = freshId) else item
            }
        }
        val handle = floatingHandles.remove(oldWidgetId)
        if (handle != null) {
            floatingHandles[freshId] = handle
            _floatingWindowIds.update { (it - oldWidgetId) + freshId }
            handle.onWidgetIdChanged(freshId)
        }
        nudgedWidgetIds.remove(oldWidgetId)
        nudgedWidgetIds.add(freshId)
        _refreshEpochs.update { it - oldWidgetId }
        persist()

        Log.i(
            TAG,
            "Rebound non-configurable widget $oldWidgetId -> $freshId (${info.provider.flattenToShortString()})"
        )
        return freshId
    }

    /**
     * Prepares a restored widget once per process launch so frozen or cache-cleared 3P providers
     * wake up with fresh RemoteViews automatically.
     */
    fun prepareWidgetForSession(appWidgetId: Int) {
        if (!nudgedWidgetIds.add(appWidgetId)) return
        controllerScope.launch {
            val resolvedId = rebindIfNonConfigurable(appWidgetId)
            if (resolvedId == appWidgetId) {
                requestProviderUpdate(appWidgetId)
            }
        }
    }

    /**
     * Manually refreshes a widget. Non-configurable widgets silently rebind to trigger a genuine
     * system ACTION_APPWIDGET_UPDATE; configurable widgets send an options refresh and recreate
     * their AppWidgetHostView so RemoteViewsService/RemoteViewsAdapter rebinds cleanly.
     */
    fun refreshWidget(appWidgetId: Int) {
        controllerScope.launch {
            refreshWidgetInternal(appWidgetId)
        }
    }

    private suspend fun refreshWidgetInternal(appWidgetId: Int): Int {
        ensureListening()
        val reboundId = rebindIfNonConfigurable(appWidgetId)
        if (reboundId == appWidgetId) {
            requestProviderUpdate(appWidgetId)
            _refreshEpochs.update { map ->
                map + (appWidgetId to ((map[appWidgetId] ?: 0) + 1))
            }
        }
        return reboundId
    }

    fun canForceRefresh(appWidgetId: Int): Boolean {
        val pkg = appWidgetManager.getAppWidgetInfo(appWidgetId)?.provider?.packageName
            ?: getWidget(appWidgetId)?.providerPackage
            ?: return false
        return appContext.packageManager.getLaunchIntentForPackage(pkg) != null
    }

    /**
     * One-click recovery for 3P widgets whose provider app (e.g., Wyze) fails to initialize its
     * session/cache in the background after a fresh boot:
     * 1. Launches the provider app in an adjacent Home Space window so it initializes in foreground.
     * 2. Waits ~4.5s for app startup/session initialization.
     * 3. Refreshes/silently rebinds the widget (triggering a system ACTION_APPWIDGET_UPDATE) and
     *    brings the floating widget window back to focus.
     */
    fun forceRefreshWidget(
        appWidgetId: Int,
        onRefocusWidget: (Int) -> Unit = {}
    ) {
        if (appWidgetId in _forceRefreshingIds.value) return
        val pkg = appWidgetManager.getAppWidgetInfo(appWidgetId)?.provider?.packageName
            ?: getWidget(appWidgetId)?.providerPackage
            ?: return
        val launchIntent = appContext.packageManager.getLaunchIntentForPackage(pkg)
        if (launchIntent == null) {
            refreshWidget(appWidgetId)
            return
        }

        _forceRefreshingIds.update { it + appWidgetId }
        controllerScope.launch {
            var trackedId = appWidgetId
            try {
                Log.i(TAG, "Force-refreshing widget id=$appWidgetId: launching provider app $pkg")
                launchIntent.addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT
                )
                appContext.startActivity(launchIntent)
                delay(4500L)

                val updatedId = refreshWidgetInternal(trackedId)
                if (updatedId != trackedId) {
                    _forceRefreshingIds.update { (it - trackedId) + updatedId }
                    trackedId = updatedId
                }
                delay(250L)
                onRefocusWidget(trackedId)
            } catch (e: Exception) {
                Log.e(TAG, "Force refresh failed for id=$trackedId ($pkg)", e)
            } finally {
                _forceRefreshingIds.update { it - trackedId }
            }
        }
    }

    fun updateSavedWindowSize(appWidgetId: Int, widthDp: Int, heightDp: Int) {
        val clampedW = widthDp.coerceIn(180, 1200)
        val clampedH = heightDp.coerceIn(140, 1000)
        val current = _widgets.value.firstOrNull { it.appWidgetId == appWidgetId } ?: return
        if (abs(current.widthDp - clampedW) < 8 && abs(current.heightDp - clampedH) < 8) {
            return
        }
        _widgets.update { list ->
            list.map {
                if (it.appWidgetId == appWidgetId) it.copy(widthDp = clampedW, heightDp = clampedH) else it
            }
        }
        persist()
    }

    fun setWidgetBackdrop(appWidgetId: Int, backdropLevel: Float) {
        val clamped = backdropLevel.coerceIn(0f, 1f)
        _widgets.update { list ->
            list.map {
                if (it.appWidgetId == appWidgetId) it.copy(backdropLevel = clamped) else it
            }
        }
        persist()
    }

    fun setWidgetAutoOpen(appWidgetId: Int, autoOpen: Boolean) {
        _widgets.update { list ->
            list.map {
                if (it.appWidgetId == appWidgetId) it.copy(autoOpen = autoOpen) else it
            }
        }
        persist()
    }

    fun getWidget(appWidgetId: Int): WidgetItem? {
        return _widgets.value.firstOrNull { it.appWidgetId == appWidgetId }
    }

    fun removeWidget(appWidgetId: Int) {
        val removed = _widgets.value.firstOrNull { it.appWidgetId == appWidgetId }
        closeFloatingWindow(appWidgetId)
        nudgedWidgetIds.remove(appWidgetId)
        _refreshEpochs.update { it - appWidgetId }
        try {
            appWidgetHost.deleteAppWidgetId(appWidgetId)
        } catch (e: Exception) {
            Log.w(TAG, "deleteAppWidgetId failed for id=$appWidgetId", e)
        }
        _widgets.update { list ->
            list.filterNot { it.appWidgetId == appWidgetId }
                .mapIndexed { i, item -> item.copy(order = i) }
        }
        persist()

        // Some 3P providers clear shared widget state in onDeleted() even when sibling widgets
        // of the same provider remain active; refresh remaining siblings so they recover immediately.
        if (removed != null) {
            val remainingSiblings = _widgets.value.filter {
                it.providerPackage == removed.providerPackage && it.providerClass == removed.providerClass
            }
            remainingSiblings.forEach { sibling ->
                refreshWidget(sibling.appWidgetId)
            }
        }
    }

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        _settings.update(transform)
        persist()
    }

    fun findProviderByComponent(componentFlattened: String): AppWidgetProviderInfo? {
        val target = ComponentName.unflattenFromString(componentFlattened) ?: return null
        return safeGetProviders().firstOrNull { it.provider == target }
    }

    private fun persist() {
        store.save(_widgets.value, _settings.value)
    }

    companion object {
        private const val TAG = "XRWidgetHost"
        const val HOST_ID = 0x5852 // "XR"
        private const val OPTION_REFRESH_SEQ = "spatial_widgets_refresh_seq"
    }
}
