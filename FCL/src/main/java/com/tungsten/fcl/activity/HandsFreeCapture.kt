package com.tungsten.fcl.activity

import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.NoiseSuppressor
import android.annotation.SuppressLint
import android.os.SystemClock
import kotlin.math.sqrt

/** Wait with a short rolling buffer. Run the neural recognizer only on complete utterances. */
internal object HandsFreeCapture {
    private const val RATE=16000
    private const val FRAME=320 // 20 ms
    private const val PRE=12*FRAME
    private const val MAX=12*RATE

    @SuppressLint("MissingPermission")
    fun capture(active:()->Boolean, listening:()->Unit, decoding:()->Unit,
                idle:()->Unit, pressure:()->Boolean, yieldToSpeech:()->Boolean,
                recognize:(ShortArray,Int)->String?):String? {
        val channel=AudioFormat.CHANNEL_IN_MONO
        val format=AudioFormat.ENCODING_PCM_16BIT
        val mic=AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION,RATE,channel,format,
            maxOf(8192,AudioRecord.getMinBufferSize(RATE,channel,format)))
        var filter:NoiseSuppressor?=null
        val pcm=ShortArray(MAX)
        val ring=ShortArray(PRE)
        val frame=ShortArray(FRAME)
        var size=0
        var pos=0
        var streak=0
        var quiet=0
        var voiced=0
        var silence=0
        var floor=75.0
        val releaseAt=SystemClock.elapsedRealtime()+15000
        var released=false
        try {
            if(!active()) return null
            filter=runCatching { if(NoiseSuppressor.isAvailable()) NoiseSuppressor.create(mic.audioSessionId) else null }.getOrNull()
            runCatching { filter?.enabled=true }
            if(!active()) return null
            mic.startRecording()
            check(mic.recordingState==AudioRecord.RECORDSTATE_RECORDING)
            listening()
            while(active() && size<MAX) {
                var got=0
                while(got<FRAME && active()) {
                    val len=mic.read(frame,got,FRAME-got)
                    check(len>0)
                    got+=len
                }
                if(!active() || got!=FRAME) return null
                var energy=0L
                for(sample in frame) energy+=sample*sample
                val rms=sqrt(energy.toDouble()/FRAME)
                if(size==0) {
                    if(pressure() || (!released && SystemClock.elapsedRealtime()>=releaseAt)) {
                        released=true
                        idle()
                    }
                    frame.copyInto(ring,pos)
                    pos=(pos+FRAME)%PRE
                    if(rms>maxOf(225.0,floor*2.7)) streak++ else {
                        floor+=0.055*(rms-floor)
                        streak=0
                    }
                    // Yield the mic only between utterances. An empty result goes back through
                    // the normal turn scheduler, after the recorder is released in finally.
                    quiet=if(streak==0) minOf(12,quiet+1) else 0
                    if(quiet>=12 && yieldToSpeech()) return ""
                    if(streak<4) continue
                    ring.copyInto(pcm,0,pos,PRE)
                    ring.copyInto(pcm,PRE-pos,0,pos)
                    size=PRE
                    voiced=streak
                } else {
                    frame.copyInto(pcm,size)
                    size+=FRAME
                    if(rms>maxOf(155.0,floor*1.75)) {
                        voiced++
                        silence=0
                    } else silence++
                    if(silence>=37) {
                        if(voiced>=8) break
                        // Brief click or footstep. Discard without loading the recognition model.
                        size=0
                        pos=0
                        streak=0
                        silence=0
                        ring.fill(0)
                    }
                }
            }
        } finally {
            runCatching { mic.stop() }
            runCatching { filter?.release() }
            mic.release()
            frame.fill(0)
            ring.fill(0)
        }
        if(!active() || size==0) return null
        if(size==MAX && voiced>565) return ""
        decoding()
        // The native decoder already appends a tail of silence.
        return try { recognize(pcm,size-maxOf(0,silence-6)*FRAME) }
        finally { pcm.fill(0) }
    }
}
