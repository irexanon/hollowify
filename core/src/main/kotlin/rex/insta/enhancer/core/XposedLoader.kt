package rex.insta.enhancer.core

import android.app.Application
import android.content.Context
import de.robv.android.xposed.IXposedHookLoadPackage
import de.robv.android.xposed.IXposedHookZygoteInit
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.callbacks.XC_LoadPackage
import rex.insta.enhancer.common.BuildConfig
import rex.insta.enhancer.common.Constants
import rex.insta.enhancer.core.instagram.InstagramRuntime
import java.util.concurrent.atomic.AtomicBoolean

class XposedLoader : IXposedHookLoadPackage, IXposedHookZygoteInit {
    companion object {
        @Volatile
        private var moduleSourcePath: String? = null
    }

    override fun initZygote(startupParam: IXposedHookZygoteInit.StartupParam) {
        moduleSourcePath = startupParam.modulePath
    }

    override fun handleLoadPackage(param: XC_LoadPackage.LoadPackageParam) {
        if (param.packageName !in Constants.INSTAGRAM_PACKAGE_NAMES) return
        if (param.processName.contains(":")) return

        XposedBridge.log(
            "Loading InstaEnhancer v${BuildConfig.VERSION_NAME}#${BuildConfig.GIT_HASH} into ${param.packageName} (module: ${BuildConfig.APPLICATION_ID})"
        )

        val initialized = AtomicBoolean(false)

        fun initFromContext(source: String, context: Context) {
            if (!initialized.compareAndSet(false, true)) {
                XposedBridge.log("InstaEnhancer already initialized for ${param.packageName}; ignored $source")
                return
            }
            runCatching {
                XposedBridge.log("InstaEnhancer $source for ${param.packageName}")
                InstagramRuntime(param.appInfo.sourceDir, moduleSourcePath).init(context, param.classLoader)
            }.onFailure { throwable ->
                initialized.set(false)
                XposedBridge.log("InstaEnhancer failed during $source for ${param.packageName}: ${throwable.stackTraceToString()}")
            }
        }

        XposedBridge.hookAllMethods(
            Application::class.java,
            "attach",
            object : XC_MethodHook() {
                override fun beforeHookedMethod(hookParam: MethodHookParam<*>) {
                    val context = hookParam.args.getOrNull(0) as? Context ?: return
                    initFromContext("Application.attach", context)
                }
            }
        )

        XposedBridge.hookAllMethods(
            Application::class.java,
            "onCreate",
            object : XC_MethodHook() {
                override fun beforeHookedMethod(hookParam: MethodHookParam<*>) {
                    val application = hookParam.thisObject as? Application ?: return
                    initFromContext("Application.onCreate", application)
                }
            }
        )
    }
}
