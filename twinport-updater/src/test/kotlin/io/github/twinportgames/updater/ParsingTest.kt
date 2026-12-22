package io.github.twinportgames.updater

import org.junit.Assert.*
import org.junit.Test

class ParsingTest {
    private val sha = "a".repeat(64)

    @Test fun versionsCompareNumerically() {
        assertTrue(Versions.compare("v0.10.0", "0.9.0") > 0)
        assertEquals(0, Versions.compare("v1.2", "1.2.0"))
        assertTrue(Versions.compare("1.0.0", "1.0.0-rc.1") > 0)
        assertTrue(Versions.compare("1.0.0-rc.2", "1.0.0-rc.10") < 0)
        assertTrue(Versions.compare("1.0.0-alpha", "1.0.0-beta") < 0)
        assertTrue(Versions.compare("1.0.1-rc.1", "1.0.0") > 0)
    }

    @Test fun updateJsonFull() {
        val m = ReleaseParser.parseUpdateJson("""{"versionCode":7,"minUpdaterVersion":1,"needsReimport":true,"minAndroid":31}""")
        assertEquals(UpdateManifest(7, 1, true, 31), m)
    }

    @Test fun updateJsonDefaults() {
        val m = ReleaseParser.parseUpdateJson("""{"versionCode":3}""")
        assertEquals(UpdateManifest(3, 1, false, null), m)
    }

    @Test fun updateJsonMalformed() {
        for (bad in listOf("", "not json", "{}", """{"versionCode":"x"}""", """{"versionCode":0}""", """{"versionCode":2,"minUpdaterVersion":0}""", "[1]")) {
            assertThrows(bad, ParseException::class.java) { ReleaseParser.parseUpdateJson(bad) }
        }
    }

    @Test fun sumsParse() {
        val m = ReleaseParser.parseSha256Sums("# c\n${sha.uppercase()}  app-1.0.apk\n${"b".repeat(64)} *other.bin\n\n")
        assertEquals(mapOf("app-1.0.apk" to sha, "other.bin" to "b".repeat(64)), m)
    }

    @Test fun sumsMalformed() {
        for (bad in listOf("", "\n\n", "abc  app.apk", "${"z".repeat(64)}  app.apk", sha, "$sha  a.apk\ngarbage")) {
            assertThrows(bad, ParseException::class.java) { ReleaseParser.parseSha256Sums(bad) }
        }
    }

    private fun rel(tag: String, pre: Boolean = false, draft: Boolean = false) =
        """{"tag_name":"$tag","name":"n","body":"notes","prerelease":$pre,"draft":$draft,"html_url":"https://github.com/o/r/releases/tag/$tag",
            "assets":[{"name":"r-1.0.apk","browser_download_url":"https://github.com/o/r/releases/download/$tag/r-1.0.apk","size":10}]}"""

    @Test fun releaseParse() {
        val r = ReleaseParser.parseRelease(rel("v1.0"))
        assertEquals("v1.0", r.tag)
        assertEquals("notes", r.notes)
        assertEquals("r-1.0.apk", r.apkAsset("r")?.name)
        assertNull(r.apkAsset("other"))
        assertNull(r.asset("update.json"))
    }

    @Test fun releaseMalformed() {
        assertThrows(ParseException::class.java) { ReleaseParser.parseRelease("{}") }
        assertThrows(ParseException::class.java) { ReleaseParser.parseRelease("<html>") }
        assertThrows(ParseException::class.java) { ReleaseParser.parseReleaseList("{}") }
    }

    @Test fun apkNamePatternIsStrict() {
        val re = apkNameRegex("twinport-sisyphus")
        assertTrue(re.matches("twinport-sisyphus-0.2.0.apk"))
        assertFalse(re.matches("twinport-sisyphus-debug.apk"))
        assertFalse(re.matches("twinport-sisyphus-0.2.0.apk.sig"))
        assertFalse(re.matches("evil-twinport-sisyphus-0.2.0.apk"))
    }

    @Test fun preReleaseFiltering() {
        val list = ReleaseParser.parseReleaseList("[${rel("v1.1.0-rc.1", pre = true)},${rel("v1.0.0")},${rel("v2.0.0", draft = true)},${rel("v0.9.0")}]")
        assertEquals("v1.0.0", ReleaseParser.pick(list, includeTests = false)?.tag)
        assertEquals("v1.1.0-rc.1", ReleaseParser.pick(list, includeTests = true)?.tag)
        assertNull(ReleaseParser.pick(listOf(list[0]), includeTests = false))
    }
}
