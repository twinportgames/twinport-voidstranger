package io.github.twinportgames.updater

/** Minimal key-value store so the logic is testable on the JVM. */
interface KeyValueStore {
    fun getBoolean(key: String, default: Boolean): Boolean
    fun putBoolean(key: String, value: Boolean)
    fun getLong(key: String, default: Long): Long
    fun putLong(key: String, value: Long)
}

class MemoryStore : KeyValueStore {
    private val m = HashMap<String, Any>()
    override fun getBoolean(key: String, default: Boolean) = m[key] as? Boolean ?: default
    override fun putBoolean(key: String, value: Boolean) { m[key] = value }
    override fun getLong(key: String, default: Long) = m[key] as? Long ?: default
    override fun putLong(key: String, value: Long) { m[key] = value }
}

/** The updater's persisted settings. Plain booleans and longs, so an app's own settings rows can bind to them. */
class UpdatePrefs(private val store: KeyValueStore, private val autoCheckDefault: Boolean = false) {
    /** Switch for the automatic check. Off by default (P7, provisional: docs/provisional-picks.md), so no request is made until the user turns it on or taps the manual check. */
    var autoCheck: Boolean
        get() = store.getBoolean(AUTO_CHECK, autoCheckDefault)
        set(v) = store.putBoolean(AUTO_CHECK, v)

    /** "Include test builds": consider pre-releases. Off by default. */
    var includeTestBuilds: Boolean
        get() = store.getBoolean(INCLUDE_TEST, false)
        set(v) = store.putBoolean(INCLUDE_TEST, v)

    /** versionCode the user chose to skip, or 0. */
    var skippedVersionCode: Long
        get() = store.getLong(SKIPPED, 0)
        set(v) = store.putLong(SKIPPED, v)

    var lastCheckMillis: Long
        get() = store.getLong(LAST_CHECK, 0)
        set(v) = store.putLong(LAST_CHECK, v)

    /** versionCode of an installed-on-request update that needs a re-import, or 0. */
    var pendingReimportCode: Long
        get() = store.getLong(PENDING_REIMPORT, 0)
        set(v) = store.putLong(PENDING_REIMPORT, v)

    companion object {
        const val FILE = "twinport_updater"
        const val AUTO_CHECK = "auto_check"
        const val INCLUDE_TEST = "include_test_builds"
        const val SKIPPED = "skipped_version_code"
        const val LAST_CHECK = "last_check_millis"
        const val PENDING_REIMPORT = "pending_reimport_code"
    }
}
