package com.olbyine.music.data

import android.content.Context

internal class SearchHistory(context: Context, scope: String = "default") {
    private val preferences = context.applicationContext.getSharedPreferences("olbyine-search-history-$scope", Context.MODE_PRIVATE)

    fun load(): List<String> = preferences.getString(KEY, null)
        ?.split(SEPARATOR)
        ?.filter(String::isNotBlank)
        .orEmpty()

    fun record(keyword: String): List<String> {
        val query = keyword.trim()
        if (query.isEmpty()) return load()
        val next = (listOf(query) + load().filterNot { it.equals(query, ignoreCase = true) }).take(LIMIT)
        preferences.edit().putString(KEY, next.joinToString(SEPARATOR)).apply()
        return next
    }

    fun clear() {
        preferences.edit().remove(KEY).apply()
    }

    private companion object {
        const val KEY = "queries"
        const val SEPARATOR = "\u0001"
        const val LIMIT = 12
    }
}
