package com.xrwidgets.host.ui

import android.appwidget.AppWidgetHostView
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import com.xrwidgets.host.host.WidgetHostController
import kotlin.math.roundToInt

@Composable
fun WidgetHostViewBox(
    controller: WidgetHostController,
    appWidgetId: Int,
    refreshEpoch: Int = 0,
    modifier: Modifier = Modifier
) {
    BoxWithConstraints(modifier = modifier) {
        val widthDp = maxWidth.value.roundToInt().coerceAtLeast(100)
        val heightDp = maxHeight.value.roundToInt().coerceAtLeast(80)

        key(appWidgetId, refreshEpoch) {
            val hostViewRef = remember { mutableStateOf<AppWidgetHostView?>(null) }
            val lastSentSize = remember { mutableStateOf<Pair<Int, Int>?>(null) }

            LaunchedEffect(widthDp, heightDp, hostViewRef.value) {
                val view = hostViewRef.value ?: return@LaunchedEffect
                val targetSize = widthDp to heightDp
                if (lastSentSize.value != targetSize) {
                    lastSentSize.value = targetSize
                    controller.updateHostViewSize(view, widthDp, heightDp)
                }
            }

            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { activityContext ->
                    val container = FrameLayout(activityContext).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                        clipChildren = false
                        clipToPadding = false
                    }
                    val hostView = controller.createHostView(activityContext, appWidgetId)
                    if (hostView != null) {
                        hostViewRef.value = hostView
                        lastSentSize.value = widthDp to heightDp
                        container.addView(
                            hostView,
                            FrameLayout.LayoutParams(
                                FrameLayout.LayoutParams.MATCH_PARENT,
                                FrameLayout.LayoutParams.MATCH_PARENT
                            )
                        )
                        controller.updateHostViewSize(hostView, widthDp, heightDp)
                    }
                    container
                },
                onRelease = { container ->
                    hostViewRef.value = null
                    lastSentSize.value = null
                    container.removeAllViews()
                }
            )
        }
    }
}
