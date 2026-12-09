package me.eternal.purrfect.core

import android.app.Application
import de.robv.android.xposed.IXposedHookLoadPackage
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.callbacks.XC_LoadPackage
import me.eternal.purrfect.common.BuildConfig
import me.eternal.purrfect.common.Constants
import me.eternal.purrfect.core.util.hook.HookStage
import me.eternal.purrfect.core.util.hook.hook

class XposedLoader : IXposedHookLoadPackage {
    override fun handleLoadPackage(param: XC_LoadPackage.LoadPackageParam) {
        if (param.packageName !in Constants.HOOK_TARGET_PACKAGES) return
        if (param.processName.contains(":")) return

        XposedBridge.log(
            "Loading Purrfect v${BuildConfig.VERSION_NAME}#${BuildConfig.GIT_HASH} (package: ${BuildConfig.APPLICATION_ID})"
        )
        Application::class.java.hook("attach", HookStage.BEFORE) { hookParam ->
            Purrfect().init(hookParam.arg(0))
        }
    }
}
