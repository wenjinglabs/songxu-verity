package cn.songxu.start

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.ResultReceiver

/** Foreground handoff to the separate starter. Only the old launcher can end itself. */
class ApplyUpdateActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private var owner: IBinder? = null
    private var resumed = false
    private var exited = false
    private var requested = false
    private val death = IBinder.DeathRecipient {
        handler.post {
            exited = true
            proceed()
        }
    }

    @Suppress("DEPRECATION")
    override fun onResume() {
        super.onResume()
        resumed = true
        if (requested) return proceed()
        requested = true
        val token: IBinder
        val ack: ResultReceiver
        try {
            token = intent.extras?.getBinder("owner") ?: return finish()
            ack = intent.getParcelableExtra<ResultReceiver>("ready") ?: return finish()
        } catch (_: android.os.BadParcelableException) {
            // Old engines may have passed a receiver subclass from their private loader.
            return finish()
        }
        owner = token
        try {
            token.linkToDeath(death, 0)
            ack.send(1, null)
        } catch (_: android.os.RemoteException) {
            exited = true
            proceed()
        }
        handler.postDelayed({
            if (!exited && !isFinishing) {
                if (!token.isBinderAlive) {
                    exited = true
                    proceed()
                } else finish()
            }
        }, 5000)
    }

    private fun proceed() {
        if (!resumed || !exited || isFinishing || isDestroyed) return
        startActivity(Intent(this, StartActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        finish()
    }

    override fun onPause() {
        resumed = false
        super.onPause()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        runCatching { owner?.unlinkToDeath(death, 0) }
        super.onDestroy()
    }
}
