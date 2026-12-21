package io.github.twinportgames.voidstranger

import android.content.Context

/** Minimal key-value backend, so settings can be tested without Android. */
interface KeyValueStore {
    fun getString(key: String): String?
    fun putString(key: String, value: String)
    fun getBoolean(key: String, default: Boolean): Boolean
    fun putBoolean(key: String, value: Boolean)
}

class SharedPrefsStore(context: Context) : KeyValueStore {
    private val sp = context.getSharedPreferences("voidstranger", Context.MODE_PRIVATE)
    override fun getString(key: String) = sp.getString(key, null)
    override fun putString(key: String, value: String) { sp.edit().putString(key, value).apply() }
    override fun getBoolean(key: String, default: Boolean) = sp.getBoolean(key, default)
    override fun putBoolean(key: String, value: Boolean) { sp.edit().putBoolean(key, value).apply() }
}

/** App settings: the FPS counter, switched in the launcher's SETTINGS and in the in-game menu. */
class Settings(private val store: KeyValueStore) {
    var fpsCounter: Boolean
        get() = store.getBoolean(KEY_FPS, false)
        set(v) = store.putBoolean(KEY_FPS, v)

    /** The import (its `importedAt`) whose version warning the player answered CONTINUE to. A new import asks again. */
    var versionWarningAcceptedFor: Long
        get() = store.getString(KEY_VERSION_OK)?.toLongOrNull() ?: 0L
        set(v) = store.putString(KEY_VERSION_OK, v.toString())

    /** The best round of the launcher's locust toy. App data only: not in the saves folder, so not in save export (ADR 0017). */
    var locustBest: Int
        get() = store.getString(KEY_LOCUST_BEST)?.toIntOrNull() ?: 0
        set(v) = store.putString(KEY_LOCUST_BEST, v.toString())

    /** The palette the game last ran with (packed [io.github.twinportgames.core.Shades]); the launcher and the toy use it. Null until the game has run. */
    var lastPalette: String?
        get() = store.getString(KEY_PALETTE)
        set(v) { if (v != null) store.putString(KEY_PALETTE, v) }

    private companion object {
        const val KEY_PALETTE = "last_palette"
        const val KEY_LOCUST_BEST = "locust_toy_best"
        const val KEY_VERSION_OK = "version_warning_accepted_for"
        const val KEY_FPS = "fps_counter"
    }
}
