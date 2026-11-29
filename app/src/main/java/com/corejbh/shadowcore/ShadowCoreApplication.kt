package com.corejbh.shadowcore

import android.app.Application
import com.corejbh.shadowcore.core.AppGraph

class ShadowCoreApplication : Application() {
    lateinit var graph: AppGraph
        private set

    override fun onCreate() {
        super.onCreate()
        graph = AppGraph(this)
    }
}
