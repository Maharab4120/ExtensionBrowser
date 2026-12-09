package com.extbrowser

import android.content.Context

data class Shortcut(val name: String, val url: String)

object ShortcutStore {
    private const val PREFS_NAME = "extbrowser_shortcuts"
    private const val KEY = "items"
    private const val SEP = '\u001f'

    private val defaults = listOf(
        Shortcut("DuckDuckGo", "https://duckduckgo.com/"),
        Shortcut("Google", "https://www.google.com/"),
        Shortcut("YouTube", "https://m.youtube.com/"),
        Shortcut("GitHub", "https://github.com/")
    )

    fun load(context: Context): MutableList<Shortcut> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val stored = prefs.getStringSet(KEY, null) ?: return defaults.toMutableList()
        return stored.mapNotNull { raw ->
            val parts = raw.split(SEP, limit = 2)
            if (parts.size != 2) return@mapNotNull null
            val name = parts[0].trim()
            val url = parts[1].trim()
            if (name.isEmpty() || url.isEmpty()) null else Shortcut(name, url)
        }.toMutableList()
    }

    fun save(context: Context, items: List<Shortcut>) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putStringSet(KEY, items.map { "${sanitize(it.name)}$SEP${sanitize(it.url)}" }.toSet()).apply()
    }

    fun add(context: Context, shortcut: Shortcut) {
        val items = load(context)
        val idx = items.indexOfFirst { it.url.equals(shortcut.url, ignoreCase = true) }
        if (idx >= 0) items[idx] = shortcut else items.add(0, shortcut)
        save(context, items)
    }

    fun remove(context: Context, url: String) {
        val items = load(context)
        items.removeAll { it.url.equals(url, ignoreCase = true) }
        save(context, items)
    }

    private fun sanitize(v: String): String = v.replace(SEP, ' ').replace('\n', ' ').replace('\r', ' ').trim()
}
