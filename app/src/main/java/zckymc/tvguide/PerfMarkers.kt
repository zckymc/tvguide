package zckymc.tvguide

import android.os.SystemClock
import android.util.Log
import zckymc.tvguide.BuildConfig

object PerfMarkers {
    private const val TAG = "TvGuidePerf"
    private var sessionId = 0L
    private var startMs = 0L
    private val enabled = BuildConfig.DEBUG

    @Synchronized
    fun resetSession(reason: String) {
        if (!enabled) return
        sessionId += 1
        startMs = SystemClock.elapsedRealtime()
        Log.i(TAG, "session=$sessionId t=0ms reset reason=$reason")
    }

    @Synchronized
    fun mark(name: String, detail: String? = null) {
        if (!enabled) return
        if (startMs == 0L) startMs = SystemClock.elapsedRealtime()
        val elapsed = SystemClock.elapsedRealtime() - startMs
        val detailSuffix = detail?.takeIf { it.isNotBlank() }?.let { " $it" }.orEmpty()
        Log.i(TAG, "session=$sessionId t=${elapsed}ms event=$name$detailSuffix")
    }
}
