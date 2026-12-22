package io.github.twinportgames.updater

import android.content.Context

class SharedPrefsStore(context: Context) : KeyValueStore {
    private val sp = context.applicationContext.getSharedPreferences(UpdatePrefs.FILE, Context.MODE_PRIVATE)
    override fun getBoolean(key: String, default: Boolean) = sp.getBoolean(key, default)
    override fun putBoolean(key: String, value: Boolean) = sp.edit().putBoolean(key, value).apply()
    override fun getLong(key: String, default: Long) = sp.getLong(key, default)
    override fun putLong(key: String, value: Long) = sp.edit().putLong(key, value).apply()
}
