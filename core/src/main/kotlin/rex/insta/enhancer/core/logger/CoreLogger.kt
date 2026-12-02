package rex.insta.enhancer.core.logger

import android.util.Log

object CoreLogger {
    private const val TAG = "InstaEnhancerCore"

    fun xposedLog(message: Any?, tag: String = TAG) {
        Log.println(Log.INFO, tag, message.toString())
    }

    fun xposedLog(message: Any?, throwable: Throwable, tag: String = TAG) {
        Log.println(Log.INFO, tag, "$message\n${throwable.stackTraceToString()}")
    }
}
