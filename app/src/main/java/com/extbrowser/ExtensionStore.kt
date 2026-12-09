package com.extbrowser

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Small local record of extensions the user installed.
 * GeckoView also keeps its own runtime state, but we keep names/locations
 * so we can show a list and reinstall missing ones on startup.
 */
data class InstalledExtension(
    val id: String,
    val name: String,
    val location: String,
    val enabled: Boolean = true,
    val version: String = ""
)

object ExtensionStore {
    private const val PREF = "extensions"
    private const val KEY = "items"

    fun list(context: Context): MutableList<InstalledExtension> {
        val raw = prefs(context).getString(KEY, "[]") ?: "[]"
        val arr = JSONArray(raw)
        val out = mutableListOf<InstalledExtension>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            out.add(
                InstalledExtension(
                    id = o.optString("id"),
                    name = o.optString("name"),
                    location = o.optString("location"),
                    enabled = o.optBoolean("enabled", true),
                    version = o.optString("version")
                )
            )
        }
        return out
    }

    fun save(context: Context, items: List<InstalledExtension>) {
        val arr = JSONArray()
        for (e in items) {
            arr.put(JSONObject().apply {
                put("id", e.id)
                put("name", e.name)
                put("location", e.location)
                put("enabled", e.enabled)
                put("version", e.version)
            })
        }
        prefs(context).edit().putString(KEY, arr.toString()).apply()
    }

    fun upsert(context: Context, ext: InstalledExtension) {
        val items = list(context)
        val idx = items.indexOfFirst { it.id == ext.id || (it.id.isBlank() && it.location == ext.location) }
        if (idx >= 0) items[idx] = ext else items.add(ext)
        save(context, items)
    }

    fun remove(context: Context, id: String) {
        val items = list(context)
        items.removeAll { it.id == id }
        save(context, items)
    }

    fun setEnabled(context: Context, id: String, enabled: Boolean) {
        val items = list(context)
        val idx = items.indexOfFirst { it.id == id }
        if (idx >= 0) {
            items[idx] = items[idx].copy(enabled = enabled)
            save(context, items)
        }
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE)
}
