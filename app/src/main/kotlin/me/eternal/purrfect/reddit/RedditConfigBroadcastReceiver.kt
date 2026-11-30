package me.eternal.purrfect.reddit

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import me.eternal.purrfect.SharedContextHolder
import me.eternal.purrfect.common.Constants

class RedditConfigBroadcastReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Constants.REDDIT_CONFIG_REQUEST_ACTION) return

        runCatching {
            me.eternal.purrfect.RemoteSideContext.markTargetHooked(context.applicationContext, me.eternal.purrfect.common.TargetApp.REDDIT)
            val remoteContext = SharedContextHolder.remote(context)
            remoteContext.mirrorRedditFeaturePrefs()
        }
    }
}
