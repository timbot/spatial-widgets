package com.xrwidgets.host

import android.app.Application
import com.xrwidgets.host.host.WidgetHostController

class XRWidgetApp : Application() {
    lateinit var widgetController: WidgetHostController
        private set

    override fun onCreate() {
        super.onCreate()
        widgetController = WidgetHostController(this)
    }
}
