package com.xrwidgets.host.model

import android.content.Context
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class WidgetStore(context: Context) {
    private val file = File(context.filesDir, "widgets_state.json")

    data class StoredState(
        val widgets: List<WidgetItem>,
        val settings: AppSettings
    )

    fun load(): StoredState {
        if (!file.exists()) {
            return StoredState(emptyList(), AppSettings())
        }
        return try {
            val root = JSONObject(file.readText())
            val settingsJson = root.optJSONObject("settings")
            val settings = if (settingsJson != null) {
                AppSettings(
                    autoOpenOnLaunch = settingsJson.optBoolean("autoOpenOnLaunch", true),
                    autoHideManagerAfterRestore = settingsJson.optBoolean("autoHideManagerAfterRestore", false),
                    defaultBackdropLevel = settingsJson.optDouble("defaultBackdropLevel", 0.0)
                        .toFloat()
                        .coerceIn(0f, 1f)
                )
            } else {
                AppSettings()
            }

            val list = mutableListOf<WidgetItem>()
            val arr = root.optJSONArray("widgets") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                list += WidgetItem(
                    appWidgetId = obj.getInt("appWidgetId"),
                    providerPackage = obj.optString("providerPackage", ""),
                    providerClass = obj.optString("providerClass", ""),
                    label = obj.optString("label", "Widget"),
                    appName = obj.optString("appName", ""),
                    widthDp = obj.optInt("widthDp", 300).coerceIn(140, 1200),
                    heightDp = obj.optInt("heightDp", 220).coerceIn(96, 1000),
                    order = obj.optInt("order", i),
                    autoOpen = obj.optBoolean("autoOpen", true),
                    backdropLevel = obj.optDouble("backdropLevel", settings.defaultBackdropLevel.toDouble())
                        .toFloat()
                        .coerceIn(0f, 1f)
                )
            }
            StoredState(list.sortedBy { it.order }, settings)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to load widget state", e)
            StoredState(emptyList(), AppSettings())
        }
    }

    fun save(widgets: List<WidgetItem>, settings: AppSettings) {
        try {
            val root = JSONObject()
            root.put(
                "settings",
                JSONObject().apply {
                    put("autoOpenOnLaunch", settings.autoOpenOnLaunch)
                    put("autoHideManagerAfterRestore", settings.autoHideManagerAfterRestore)
                    put("defaultBackdropLevel", settings.defaultBackdropLevel.toDouble())
                }
            )
            val arr = JSONArray()
            widgets.forEachIndexed { index, item ->
                arr.put(
                    JSONObject().apply {
                        put("appWidgetId", item.appWidgetId)
                        put("providerPackage", item.providerPackage)
                        put("providerClass", item.providerClass)
                        put("label", item.label)
                        put("appName", item.appName)
                        put("widthDp", item.widthDp)
                        put("heightDp", item.heightDp)
                        put("order", index)
                        put("autoOpen", item.autoOpen)
                        put("backdropLevel", item.backdropLevel.toDouble())
                    }
                )
            }
            root.put("widgets", arr)
            val tmp = File(file.parentFile, "widgets_state.json.tmp")
            tmp.writeText(root.toString(2))
            tmp.renameTo(file)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to save widget state", e)
        }
    }

    companion object {
        private const val TAG = "WidgetStore"
    }
}
