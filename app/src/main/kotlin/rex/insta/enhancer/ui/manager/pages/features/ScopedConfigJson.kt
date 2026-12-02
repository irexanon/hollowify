package rex.insta.enhancer.ui.manager.pages.features

import com.google.gson.GsonBuilder
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import rex.insta.enhancer.RemoteSideContext
import rex.insta.enhancer.common.config.impl.RootConfig

internal object ScopedConfigJson {
    private val prettyGson = GsonBuilder().setPrettyPrinting().create()

    fun exportInstagramConfig(context: RemoteSideContext, exportSensitiveData: Boolean): String {
        val root = JsonObject().apply {
            add("instagram", context.config.root.instagram.toJson(exportSensitiveData, false))
            addProperty("_locale", context.config.locale)
        }
        return prettyGson.toJson(root)
    }

    fun importInstagramConfig(context: RemoteSideContext, rawJson: String) {
        val obj = JsonParser.parseString(rawJson).asJsonObject
        val igNode = obj.getAsJsonObject("instagram") ?: obj
        val fresh = RootConfig().apply { lateInit(context.androidContext) }
        fresh.instagram.fromJson(igNode)
        context.config.root.instagram.fromJson(fresh.instagram.toJson())
        obj.get("_locale")?.asString?.takeIf { it.isNotBlank() }?.let {
            context.config.locale = it
        }
        context.config.writeConfig()
        context.mirrorInstagramFeaturePrefs()
    }
}
