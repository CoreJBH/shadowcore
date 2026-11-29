package com.corejbh.shadowcore

import android.app.Application
import android.os.Build
import com.corejbh.shadowcore.core.AppGraph
import java.io.File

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

    private fun isMinerProcess(): Boolean = processName() == "$packageName:miner"

    /**
     * `Application.getProcessName()` is API 28; minSdk is 26, so API 26/27 read
     * the same value from `/proc/self/cmdline` (world-readable for a process's
     * own id). A failure to read it means "not the :miner process": the UI
     * process builds its graph, and the worst case for the miner process is a
     * DataStore opened twice, which the process separation already prevents.
     */
    private fun processName(): String? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            Application.getProcessName()
        } else {
            cmdlineProcessName()
        }

    private fun cmdlineProcessName(): String? = runCatching {
        val bytes = File("/proc/self/cmdline").readBytes()
        val end = bytes.indexOf(0.toByte()).let { if (it < 0) bytes.size else it }
        String(bytes, 0, end, Charsets.UTF_8).trim().takeIf { it.isNotEmpty() }
    }.getOrNull()
}
