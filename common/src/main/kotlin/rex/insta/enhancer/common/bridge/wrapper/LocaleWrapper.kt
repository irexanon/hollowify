package rex.insta.enhancer.common.bridge.wrapper

import android.content.Context
import android.content.Intent
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import rex.insta.enhancer.common.Constants
import rex.insta.enhancer.common.logger.AbstractLogger
import java.util.Locale

class LocaleWrapper(
    private val context: Context,
    private val prefix: String = "",
    private val parent: LocaleWrapper? = null
) {
    companion object {
        const val DEFAULT_LOCALE = "en_US"

        fun fetchAvailableLocales(context: Context): List<String> {
            return context.resources.assets.list("lang")?.map { it.substringBefore(".") }?.sorted()
                ?: listOf(DEFAULT_LOCALE)
        }
    }

    var userLocale = DEFAULT_LOCALE
    private val translationMap = linkedMapOf<String, String>()
    var loadedLocale: Locale = Locale.US

    private fun loadFromAssets(locale: String) {
        loadedLocale = when (locale) {
            "zh_SIMPLIFIED" -> Locale.SIMPLIFIED_CHINESE
            else -> {
                if (locale.contains("_")) {
                    val split = locale.split("_", limit = 2)
                    val language = split[0]
                    val region = split.getOrNull(1)
                    runCatching {
                        val builder = Locale.Builder().setLanguage(language)
                        if (!region.isNullOrBlank() && region.length in 2..3) {
                            builder.setRegion(region)
                        }
                        builder.build()
                    }.getOrElse {
                        Locale.forLanguageTag(locale.replace('_', '-'))
                    }
                } else {
                    Locale.forLanguageTag(locale)
                }
            }
        }

        val translations = runCatching {
            context.assets.open("lang/$locale.json").bufferedReader(Charsets.UTF_8).use {
                JsonParser.parseReader(it).asJsonObject
            }
        }.onFailure {
            AbstractLogger.directError("Failed to parse locale file $locale.json: ${it.message}", it)
        }.getOrNull() ?: return

        fun scanObject(jsonObject: JsonObject, currentPrefix: String = "") {
            jsonObject.entrySet().forEach { (key, value) ->
                if (value.isJsonPrimitive) {
                    translationMap["$currentPrefix$key"] = value.asString
                } else if (value.isJsonObject) {
                    scanObject(value.asJsonObject, "$currentPrefix$key.")
                }
            }
        }
        scanObject(translations)
    }

    fun load() {
        loadFromAssets(DEFAULT_LOCALE)
        if (userLocale != DEFAULT_LOCALE) {
            loadFromAssets(userLocale)
        }
    }

    fun reload(locale: String, isSetup: Boolean = false) {
        userLocale = locale
        translationMap.clear()
        load()
        if (isSetup) return
        context.sendBroadcast(Intent("${Constants.MODULE_PACKAGE_NAME}.RESTART"))
    }

    operator fun get(key: String): String =
        getOrNull(key) ?: key.also { AbstractLogger.directDebug("Missing translation for $key") }

    fun getOrNull(key: String): String? {
        val prefixedKey = if (prefix.isNotEmpty()) "$prefix.$key" else key
        return translationMap[prefixedKey] ?: parent?.getOrNull(key)
    }

    fun format(key: String, vararg args: Pair<String, String>): String {
        return args.fold(get(key)) { acc, pair ->
            acc.replace("{${pair.first}}", pair.second)
        }
    }

    fun getCategory(key: String): LocaleWrapper {
        return LocaleWrapper(context, key, this).also {
            it.translationMap.putAll(this.translationMap)
        }
    }
}
