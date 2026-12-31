package com.tungsten.fcl.activity

import android.os.SystemClock
import cn.songxu.download.Support
import org.json.JSONObject

/** Surface presentation rate. Never drain FCL's own native FPS counter. */
class GameSample {
    init {
        kotlin.concurrent.thread(name="GL info",isDaemon=true) {
            runCatching { com.mio.util.isAdrenoGPU() }
        }
    }
    private val created=SystemClock.elapsedRealtime()
    private var start=0L
    private var frames=0
    private var samples=0
    fun frame(focused:Boolean) {
        if (samples>=5) return
        if(!focused){start=0;frames=0;return}
        val now=SystemClock.elapsedRealtime()
        if(start==0L) {
            start=now
            if(samples==0) {
                Support.event("performance","first_frame",extra=JSONObject().put("elapsedMs",now-created))
                samples++
            }
            return
        }
        frames++
        val interval=now-start
        if(interval>=30000) {
            val data=JSONObject().put("fps",frames*1000L/interval)
            Support.performance(data)
            samples++;frames=0;start=now
        }
    }
}
