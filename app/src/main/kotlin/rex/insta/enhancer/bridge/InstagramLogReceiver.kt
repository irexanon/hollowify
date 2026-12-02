package rex.insta.enhancer.bridge

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import rex.insta.enhancer.SharedContextHolder
import rex.insta.enhancer.common.logger.LogLevel

class InstagramLogReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_INSTAGRAM_LOG) return
        val tag = intent.getStringExtra("tag") ?: "PurrfectInsta"
        val level = LogLevel.fromLetter(intent.getStringExtra("level").orEmpty()) ?: LogLevel.INFO
        val message = intent.getStringExtra("message") ?: return
        runCatching {
            SharedContextHolder.remote(context).log.internalLog(tag, level, message)
        }
    }

    companion object {
        const val ACTION_INSTAGRAM_LOG = "${rex.insta.enhancer.common.Constants.MODULE_PACKAGE_NAME}.INSTAGRAM_LOG"
    }
}
