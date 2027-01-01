package com.arybishal.filespace

import android.content.Context
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONArray
import org.json.JSONObject

data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val amoled: Boolean = false,
    val dynamicColor: Boolean = false,
    val compactRows: Boolean = false,
    val showHidden: Boolean = false,
    val thumbnails: Boolean = true,
    val defaultView: ViewMode = ViewMode.LIST,
    val defaultSort: SortKey = SortKey.NAME,
    val sortAscending: Boolean = true,
    val foldersFirst: Boolean = true,
    val onboardingDone: Boolean = false,
    // One-time file-access setup shown (granted or skipped): never re-nag.
    val accessSetupDone: Boolean = false,
    val skippedUpdateVersion: String = "",
    // iPhone Liquid Glass (2026-12-26): on/off + intensity 0.4x-1.6x.
    val glassEnabled: Boolean = true,
    val glassIntensity: Float = 1f,
    val lastUpdateCheck: Long = 0,
    // v0.4.0: UI language "EN"/"NE" (see L10n), recycle-bin retention
    // in days (0 = keep until manually emptied), app-lock PIN gate,
    // dual-pane browsing on wide screens.
    val language: String = "EN",
    val binRetentionDays: Int = 7,
    val appLockEnabled: Boolean = false,
    val dualPane: Boolean = false,
    // v0.4.3 skills: reduced motion / transparency (accessibility).
    val reduceMotion: Boolean = false,
    val reduceTransparency: Boolean = false,
)

/**
 * Settings + small lists persistence. SharedPreferences-backed (the
 * DataStore artifact was not available in this build environment; the
 * interface here is the same one DATABASE.md specifies, so swapping the
 * engine later touches only this file).
 */
class Store(context: Context) {
    private val prefs = context.getSharedPreferences("filespace_settings", Context.MODE_PRIVATE)

    private fun readSettings(): AppSettings = AppSettings(
        themeMode = runCatching { ThemeMode.valueOf(prefs.getString("theme", "SYSTEM")!!) }
            .getOrDefault(ThemeMode.SYSTEM),
        amoled = prefs.getBoolean("amoled", false),
        dynamicColor = prefs.getBoolean("dynamic", false),
        compactRows = prefs.getBoolean("compact", false),
        showHidden = prefs.getBoolean("hidden", false),
        thumbnails = prefs.getBoolean("thumbs", true),
        defaultView = runCatching { ViewMode.valueOf(prefs.getString("view", "LIST")!!) }
            .getOrDefault(ViewMode.LIST),
        defaultSort = runCatching { SortKey.valueOf(prefs.getString("sort", "NAME")!!) }
            .getOrDefault(SortKey.NAME),
        sortAscending = prefs.getBoolean("asc", true),
        foldersFirst = prefs.getBoolean("foldersFirst", true),
        onboardingDone = prefs.getBoolean("onboarded", false),
        accessSetupDone = prefs.getBoolean("accessSetupDone", false),
        skippedUpdateVersion = prefs.getString("skippedUpdate", "") ?: "",
        glassEnabled = prefs.getBoolean("glassEnabled", true),
        glassIntensity = clampGlassIntensity(prefs.getFloat("glassIntensity", 1f)),
        lastUpdateCheck = prefs.getLong("lastCheck", 0),
        language = normalizeLanguage(prefs.getString("language", "EN")),
        binRetentionDays = prefs.getInt("binRetentionDays", 7).coerceIn(0, 365),
        appLockEnabled = prefs.getBoolean("appLockEnabled", false),
        dualPane = prefs.getBoolean("dualPane", false),
        reduceMotion = prefs.getBoolean("reduceMotion", false),
        reduceTransparency = prefs.getBoolean("reduceTransparency", false),
    )

    private fun normalizeLanguage(raw: String?): String =
        if (raw?.trim()?.uppercase() == "NE") "NE" else "EN"

    fun initialSettings(): AppSettings = readSettings()

    private val settingsFlow = MutableStateFlow(readSettings())
    val settings: Flow<AppSettings> = settingsFlow

    suspend fun update(transform: (AppSettings) -> AppSettings, current: AppSettings) {
        val transformed = transform(current)
        val s = transformed.copy(
            language = normalizeLanguage(transformed.language),
            binRetentionDays = transformed.binRetentionDays.coerceIn(0, 365),
        )
        prefs.edit()
            .putString("theme", s.themeMode.name).putBoolean("amoled", s.amoled)
            .putBoolean("dynamic", s.dynamicColor).putBoolean("compact", s.compactRows)
            .putBoolean("hidden", s.showHidden).putBoolean("thumbs", s.thumbnails)
            .putString("view", s.defaultView.name).putString("sort", s.defaultSort.name)
            .putBoolean("asc", s.sortAscending).putBoolean("foldersFirst", s.foldersFirst)
            .putBoolean("onboarded", s.onboardingDone)
            .putBoolean("accessSetupDone", s.accessSetupDone)
            .putString("skippedUpdate", s.skippedUpdateVersion)
            .putBoolean("glassEnabled", s.glassEnabled)
            .putFloat("glassIntensity", clampGlassIntensity(s.glassIntensity))
            .putLong("lastCheck", s.lastUpdateCheck)
            .putString("language", s.language)
            .putInt("binRetentionDays", s.binRetentionDays)
            .putBoolean("appLockEnabled", s.appLockEnabled)
            .putBoolean("dualPane", s.dualPane)
            .putBoolean("reduceMotion", s.reduceMotion)
            .putBoolean("reduceTransparency", s.reduceTransparency)
            .apply()
        settingsFlow.value = s
    }

    private fun <T> listFlow(key: String, parse: (JSONObject) -> T): MutableStateFlow<List<T>> =
        MutableStateFlow(parseArray(prefs.getString(key, null), parse))

    private val bookmarksFlow = listFlow("bookmarks") { o ->
        Bookmark(o.optString("place"), o.optString("item"), o.optString("label"),
            o.optBoolean("folder"), o.optLong("at"))
    }
    val bookmarks: Flow<List<Bookmark>> = bookmarksFlow

    suspend fun saveBookmarks(list: List<Bookmark>) {
        val arr = JSONArray()
        list.forEach { b -> arr.put(JSONObject().put("place", b.placeId).put("item", b.itemId)
            .put("label", b.label).put("folder", b.isFolder).put("at", b.addedAt)) }
        prefs.edit().putString("bookmarks", arr.toString()).apply()
        bookmarksFlow.value = list
    }

    private val recentsFlow = listFlow("recents") { o ->
        RecentItem(o.optString("place"), o.optString("item"), o.optString("name"),
            o.optBoolean("folder"), o.optLong("at"))
    }
    val recents: Flow<List<RecentItem>> = recentsFlow

    suspend fun saveRecents(list: List<RecentItem>) {
        val arr = JSONArray()
        list.take(200).forEach { r -> arr.put(JSONObject().put("place", r.placeId).put("item", r.itemId)
            .put("name", r.name).put("folder", r.isFolder).put("at", r.openedAt)) }
        prefs.edit().putString("recents", arr.toString()).apply()
        recentsFlow.value = list.take(200)
    }

    private val safFlow = listFlow("safPlaces") { o -> o.optString("uri") to o.optString("label") }
    val safPlaces: Flow<List<Pair<String, String>>> = safFlow

    suspend fun saveSafPlaces(list: List<Pair<String, String>>) {
        val arr = JSONArray()
        list.forEach { (uri, label) -> arr.put(JSONObject().put("uri", uri).put("label", label)) }
        prefs.edit().putString("safPlaces", arr.toString()).apply()
        safFlow.value = list
    }

    private fun readFolderPrefs(): Map<String, FolderPrefs> {
        val raw = prefs.getString("folderPrefs", null) ?: return emptyMap()
        return runCatching {
            val obj = JSONObject(raw); val out = mutableMapOf<String, FolderPrefs>()
            obj.keys().forEach { key ->
                val o = obj.getJSONObject(key)
                out[key] = FolderPrefs(
                    sortKey = runCatching { SortKey.valueOf(o.optString("sort", "NAME")) }
                        .getOrDefault(SortKey.NAME),
                    ascending = o.optBoolean("asc", true),
                    foldersFirst = o.optBoolean("ff", true),
                    viewMode = runCatching { ViewMode.valueOf(o.optString("view", "LIST")) }
                        .getOrDefault(ViewMode.LIST),
                    showHidden = if (o.has("hidden")) o.optBoolean("hidden") else null,
                )
            }
            out
        }.getOrDefault(emptyMap())
    }

    private val folderPrefsFlow = MutableStateFlow(readFolderPrefs())
    val folderPrefs: Flow<Map<String, FolderPrefs>> = folderPrefsFlow

    suspend fun saveFolderPrefs(map: Map<String, FolderPrefs>) {
        val obj = JSONObject()
        map.forEach { (k, v) ->
            val o = JSONObject().put("sort", v.sortKey.name).put("asc", v.ascending)
                .put("ff", v.foldersFirst).put("view", v.viewMode.name)
            v.showHidden?.let { o.put("hidden", it) }
            obj.put(k, o)
        }
        prefs.edit().putString("folderPrefs", obj.toString()).apply()
        folderPrefsFlow.value = map
    }

    private val searchesFlow = listFlow("recentSearches") { o -> o.optString("q") }
    val recentSearches: Flow<List<String>> = searchesFlow

    suspend fun saveRecentSearches(list: List<String>) {
        val arr = JSONArray()
        list.take(20).forEach { arr.put(JSONObject().put("q", it)) }
        prefs.edit().putString("recentSearches", arr.toString()).apply()
        searchesFlow.value = list.take(20)
    }

    private fun <T> parseArray(raw: String?, parse: (JSONObject) -> T): List<T> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw); List(arr.length()) { parse(arr.getJSONObject(it)) }
        }.getOrDefault(emptyList())
    }
}
