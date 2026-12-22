package io.github.twinportgames.updater

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** Pure parsing and selection. Strict: anything malformed throws [ParseException]. */
object ReleaseParser {
    fun parseRelease(json: String): ReleaseInfo = try {
        releaseFrom(JSONObject(json))
    } catch (e: JSONException) {
        throw ParseException("bad release JSON: ${e.message}", e)
    }

    fun parseReleaseList(json: String): List<ReleaseInfo> = try {
        val arr = JSONArray(json)
        (0 until arr.length()).map { releaseFrom(arr.getJSONObject(it)) }
    } catch (e: JSONException) {
        throw ParseException("bad release list JSON: ${e.message}", e)
    }

    private fun releaseFrom(o: JSONObject): ReleaseInfo {
        val assets = o.optJSONArray("assets") ?: JSONArray()
        return ReleaseInfo(
            tag = o.getString("tag_name"),
            name = o.optString("name", ""),
            notes = o.optString("body", ""),
            prerelease = o.optBoolean("prerelease", false),
            draft = o.optBoolean("draft", false),
            pageUrl = o.optString("html_url", ""),
            assets = (0 until assets.length()).map {
                val a = assets.getJSONObject(it)
                ReleaseAsset(a.getString("name"), a.getString("browser_download_url"), a.optLong("size", -1))
            },
        )
    }

    fun parseUpdateJson(json: String): UpdateManifest = try {
        val o = JSONObject(json)
        val code = o.getLong("versionCode")
        if (code <= 0) throw ParseException("versionCode must be positive")
        val minUpd = o.optInt("minUpdaterVersion", 1)
        if (minUpd < 1) throw ParseException("minUpdaterVersion must be >= 1")
        UpdateManifest(
            versionCode = code,
            minUpdaterVersion = minUpd,
            needsReimport = o.optBoolean("needsReimport", false),
            minAndroid = if (o.has("minAndroid") && !o.isNull("minAndroid")) o.getInt("minAndroid") else null,
        )
    } catch (e: JSONException) {
        throw ParseException("bad update.json: ${e.message}", e)
    }

    private val HEX64 = Regex("^[0-9a-fA-F]{64}$")

    /** `sha256sum` format: `<64 hex>  <name>` (a `*` before the name marks binary mode). Returns name -> lowercase hex. */
    fun parseSha256Sums(text: String): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("#")) continue
            val m = Regex("^(\\S+)\\s+\\*?(.+)$").matchEntire(line) ?: throw ParseException("bad SHA256SUMS line: $line")
            if (!HEX64.matches(m.groupValues[1])) throw ParseException("bad SHA-256 in line: $line")
            out[m.groupValues[2]] = m.groupValues[1].lowercase()
        }
        if (out.isEmpty()) throw ParseException("SHA256SUMS has no entries")
        return out
    }

    /** Newest eligible release: no drafts, and no pre-releases unless [includeTests]. Newest by tag version. */
    fun pick(releases: List<ReleaseInfo>, includeTests: Boolean): ReleaseInfo? =
        releases.filter { !it.draft && (includeTests || !it.prerelease) }
            .maxWithOrNull { a, b -> Versions.compare(a.tag, b.tag) }
}

object Versions {
    /** Compares version names such as `v0.10.0`, `0.9.2`, `1.0.0-rc.1`. A pre-release sorts before its release. */
    fun compare(a: String, b: String): Int {
        val (coreA, preA) = split(a)
        val (coreB, preB) = split(b)
        for (i in 0 until maxOf(coreA.size, coreB.size)) {
            val c = (coreA.getOrElse(i) { 0 }).compareTo(coreB.getOrElse(i) { 0 })
            if (c != 0) return c
        }
        if (preA == null && preB == null) return 0
        if (preA == null) return 1
        if (preB == null) return -1
        val pa = preA.split('.')
        val pb = preB.split('.')
        for (i in 0 until maxOf(pa.size, pb.size)) {
            val x = pa.getOrNull(i) ?: return -1
            val y = pb.getOrNull(i) ?: return 1
            val nx = x.toLongOrNull()
            val ny = y.toLongOrNull()
            val c = when {
                nx != null && ny != null -> nx.compareTo(ny)
                nx != null -> -1
                ny != null -> 1
                else -> x.compareTo(y)
            }
            if (c != 0) return c
        }
        return 0
    }

    private fun split(v: String): Pair<List<Long>, String?> {
        val s = v.trim().removePrefix("v").removePrefix("V")
        val dash = s.indexOf('-')
        val core = if (dash >= 0) s.substring(0, dash) else s
        val pre = if (dash >= 0) s.substring(dash + 1).ifEmpty { null } else null
        return core.split('.').map { it.takeWhile(Char::isDigit).toLongOrNull() ?: 0L } to pre
    }
}
