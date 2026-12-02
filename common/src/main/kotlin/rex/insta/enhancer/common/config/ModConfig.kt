package rex.insta.enhancer.common.config

import android.content.Context
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.JsonObject
import rex.insta.enhancer.common.bridge.wrapper.LocaleWrapper
import rex.insta.enhancer.common.config.impl.RootConfig
import java.io.File

class ModConfig(
    private val context: Context
) {
    private val configFile: File get() = File(context.filesDir, "config.json")
    var locale: String = LocaleWrapper.DEFAULT_LOCALE

    private val gson: Gson = GsonBuilder().setPrettyPrinting().create()
    var wasPresent: Boolean = false
        private set

    var onConfigWritten: (() -> Unit)? = null
    lateinit var root: RootConfig
        private set

    fun isInitialized() = ::root.isInitialized

    private fun createRootConfig() = RootConfig().apply { lateInit(context) }

    fun load() {
        wasPresent = configFile.exists()
        val targetRoot = if (::root.isInitialized) {
            root
        } else {
            createRootConfig().also { root = it }
        }
        if (!wasPresent) {
            writeConfigObject(targetRoot)
            return
        }
        runCatching {
            val configObject = gson.fromJson(configFile.readText(Charsets.UTF_8), JsonObject::class.java)
            locale = configObject.get("_locale")?.asString ?: LocaleWrapper.DEFAULT_LOCALE
            targetRoot.fromJson(configObject)
        }.onFailure {
            writeConfigObject(targetRoot)
        }
    }

    fun exportToString(
        exportSensitiveData: Boolean = true,
        config: RootConfig = root
    ): String {
        return gson.toJson(config.toJson(exportSensitiveData, false).apply {
            addProperty("_locale", locale)
        })
    }

    fun reset() {
        root = createRootConfig()
        writeConfigObject(root)
    }

    fun writeConfig() {
        writeConfigObject(root)
    }

    private fun writeConfigObject(config: RootConfig) {
        configFile.parentFile?.mkdirs()
        configFile.writeText(exportToString(config = config), Charsets.UTF_8)
        onConfigWritten?.invoke()
    }

    fun loadFromString(string: String) {
        val configObject = gson.fromJson(string, JsonObject::class.java)
        locale = configObject.get("_locale")?.asString ?: LocaleWrapper.DEFAULT_LOCALE
        if (!::root.isInitialized) root = createRootConfig()
        root.fromJson(configObject)
        writeConfig()
    }
}
