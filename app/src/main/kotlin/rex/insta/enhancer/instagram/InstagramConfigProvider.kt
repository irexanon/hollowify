package rex.insta.enhancer.instagram

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import org.json.JSONObject
import rex.insta.enhancer.RemoteSideContext
import rex.insta.enhancer.common.Constants
import java.io.File

class InstagramConfigProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        if (method != METHOD_GET_FEATURES) return null
        val appContext = context?.applicationContext ?: return null
        RemoteSideContext.markInstagramHooked(appContext)

        val jsonFile = File(appContext.filesDir, RemoteSideContext.INSTAGRAM_FEATURE_CONFIG_FILE)
        val json = if (jsonFile.exists()) {
            runCatching { JSONObject(jsonFile.readText(Charsets.UTF_8)) }.getOrDefault(JSONObject())
        } else {
            readFromMainConfig(File(appContext.filesDir, "config.json"))
        }

        return Bundle().apply {
            // Dynamically copy EVERY key present in JSON (including all HushGram hush* keys!)
            val keys = json.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                when (val value = json.opt(key)) {
                    is Boolean -> putBoolean(key, value)
                    is Int -> putInt(key, value)
                    is Long -> putLong(key, value)
                    is Double -> putDouble(key, value)
                    is String -> putString(key, value)
                    null, JSONObject.NULL -> Unit
                    else -> putString(key, value.toString())
                }
            }
            putBoolean("json_file_exists", jsonFile.exists())
            putString("source", if (jsonFile.exists()) jsonFile.absolutePath else "config.json fallback")
            putString("json", json.toString())
        }
    }

    private fun readFromMainConfig(configFile: File): JSONObject {
        if (!configFile.exists()) return JSONObject()
        return runCatching {
            val root = JSONObject(configFile.readText(Charsets.UTF_8))
            val instagram = root.optJSONObject("instagram") ?: JSONObject()
            val flat = JSONObject()
            flattenProperties(instagram.optJSONObject("properties") ?: instagram, flat)
            flat
        }.getOrDefault(JSONObject())
    }

    private fun flattenProperties(node: JSONObject, out: JSONObject) {
        val keys = node.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val value = node.opt(key)
            if (value is JSONObject) {
                if (value.has("properties")) {
                    flattenProperties(value.optJSONObject("properties") ?: value, out)
                } else {
                    flattenProperties(value, out)
                }
            } else if (value != null && value != JSONObject.NULL) {
                out.put(key, value)
            }
        }
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?
    ): Cursor? = null

    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0

    companion object {
        val AUTHORITY get() = Constants.INSTAGRAM_CONFIG_PROVIDER_AUTHORITY
        const val METHOD_GET_FEATURES = "getInstagramFeatures"
    }
}
