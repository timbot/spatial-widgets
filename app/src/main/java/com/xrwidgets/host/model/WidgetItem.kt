package com.xrwidgets.host.model

import android.appwidget.AppWidgetProviderInfo
import android.graphics.drawable.Drawable

data class WidgetItem(
    val appWidgetId: Int,
    val providerPackage: String,
    val providerClass: String,
    val label: String,
    val appName: String,
    val widthDp: Int,
    val heightDp: Int,
    val order: Int,
    val autoOpen: Boolean = true,
    val backdropLevel: Float = 0f // 0f = pure black (optically transparent on Aura)
)

data class AppSettings(
    val autoOpenOnLaunch: Boolean = true,
    val autoHideManagerAfterRestore: Boolean = false,
    val defaultBackdropLevel: Float = 0f
)

data class ProviderEntry(
    val info: AppWidgetProviderInfo,
    val label: String,
    val description: String?,
    val defaultWidthDp: Int,
    val defaultHeightDp: Int,
    val cellLabel: String
)

data class AppWidgetGroup(
    val packageName: String,
    val appName: String,
    val appIcon: Drawable?,
    val providers: List<ProviderEntry>
)
