package com.corejbh.shadowcore

import android.app.Application
import com.corejbh.shadowcore.core.AppGraph

class ShadowCoreApplication : Application() {

    /**
     * The `:miner` process gets its own Application instance from the same
     * manifest. It must not build the graph: the graph opens the settings
     * DataStore, and a DataStore file is owned by one process. Opening it from
     * `:miner` as well would let two writers race on the same preferences file
     * while the mining session needs none of it. The service exchanges plain
     * intents with the UI, so it has nothing to look up here.
     */
    private val graphLazy = lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        check(!isMinerProcess()) { "the :miner process has no UI graph" }
        AppGraph(this)
    }

    val graph: AppGraph by graphLazy

    override fun onCreate() {
        super.onCreate()
        // Build the UI graph where it belongs; touching it here keeps the old
        // behaviour of failing fast if AppGraph cannot be constructed at all.
        if (!isMinerProcess()) graph
    }

    private fun isMinerProcess(): Boolean =
        (Application.getProcessName() ?: packageName) == "$packageName:miner"
}
