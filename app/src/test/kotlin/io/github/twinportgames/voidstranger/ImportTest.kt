package io.github.twinportgames.voidstranger

import io.github.twinportgames.voidstranger.data.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FilterInputStream
import java.io.InputStream

/** In-memory source: path to bytes. [corruptOnCopy] simulates a link that silently drops the end of a file while copying. */
private class MapSource(private val data: Map<String, ByteArray>, private val declaredSizes: Map<String, Long> = emptyMap()) : ImportSource {
    override val label = "test"
    override fun list() = data.map { (p, b) -> SourceFile(p, declaredSizes[p] ?: b.size.toLong()) }
    override fun open(file: SourceFile): InputStream = ByteArrayInputStream(data.getValue(file.path))
}

class GameFilesTest {
    private fun listed(vararg names: String) = names.map { SourceFile(it, 10) }

    @Test fun completeInstallIsPlannedAndWindowsBinariesAreSkipped() {
        val plan = GameFiles.plan(listed("data.win", "audiogroup1.dat", "audiogroup2.dat", "voidstranger_data.csv", "options.ini", "VoidStranger.exe", "steam_api64.dll", "readme_vs.txt"))
        assertTrue(plan.ok)
        val names = plan.files.map { it.name }
        assertFalse("VoidStranger.exe" in names)
        assertFalse("steam_api64.dll" in names)
        assertTrue("readme_vs.txt" in names) // other runtime-side files come along
    }

    @Test fun findsTheFolderHoldingDataWinInsideAZipAndIgnoresDeeperCopies() {
        val plan = GameFiles.plan(listed(
            "Void Stranger/data.win", "Void Stranger/audiogroup1.dat", "Void Stranger/audiogroup2.dat",
            "Void Stranger/voidstranger_data.csv", "Void Stranger/options.ini",
            "Void Stranger/steamapps/common/data.win", "Void Stranger/steamapps/common/other.dat", "elsewhere/notes.txt",
        ))
        assertTrue(plan.ok)
        assertEquals(5, plan.files.size)
        assertTrue(plan.files.all { it.parent == "Void Stranger" })
    }

    @Test fun reportsEveryMissingRequiredFile() {
        val plan = GameFiles.plan(listed("data.win", "options.ini"))
        assertFalse(plan.ok)
        assertEquals(listOf("audiogroup1.dat", "audiogroup2.dat", "voidstranger_data.csv"), plan.missing)
    }

    @Test fun noDataWinMeansEverythingIsMissing() {
        assertEquals(GameFiles.REQUIRED, GameFiles.plan(listed("notes.txt")).missing)
    }

    @Test fun requiredNamesMatchCaseInsensitivelyAndAreStoredCanonically() {
        val plan = GameFiles.plan(listed("DATA.WIN", "AudioGroup1.dat", "audiogroup2.dat", "VoidStranger_Data.csv", "Options.ini"))
        assertTrue(plan.ok)
        assertEquals(GameFiles.REQUIRED.sorted(), plan.files.map { GameFiles.storedName(it) }.sorted())
    }
}

class ImporterTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun install(): Map<String, ByteArray> = mapOf(
        "data.win" to ByteArray(300_000) { (it * 7).toByte() },
        "audiogroup1.dat" to ByteArray(700_000) { (it * 13).toByte() },
        "audiogroup2.dat" to ByteArray(500_000) { (it * 31).toByte() },
        "voidstranger_data.csv" to "a,b\n1,2\n".toByteArray(),
        "options.ini" to "[x]\n".toByteArray(),
    )

    private val plenty: (File) -> Long = { Long.MAX_VALUE / 2 }

    @Test fun copiesEveryFileAndRecordsSizeAndMd5() {
        val data = install()
        val src = MapSource(data)
        val dest = tmp.newFolder("game")
        val manifest = Importer(dest, plenty).import(src, GameFiles.plan(src.list()), onSd = false)
        assertEquals(5, manifest.files.size)
        for ((name, bytes) in data) {
            assertArrayEquals(bytes, File(dest, name).readBytes())
            val m = manifest.files.single { it.name == name }
            assertEquals(bytes.size.toLong(), m.size)
            val md = java.security.MessageDigest.getInstance("MD5").digest(bytes).joinToString("") { "%02x".format(it) }
            assertEquals(md, m.md5)
            val sha = java.security.MessageDigest.getInstance("SHA-1").digest(bytes).joinToString("") { "%02x".format(it) }
            assertEquals(sha, m.sha1)
        }
        assertTrue(dest.listFiles()!!.none { it.name.endsWith(".part") })
        assertTrue(InstallVerifier.quickCheck(manifest).isEmpty())
        assertTrue(InstallVerifier.fullCheck(manifest).isEmpty())
    }

    @Test fun aSourceThatEndsEarlyIsRejectedAndNothingIsKept() {
        // The V1 incident: the listing says 700000 bytes, the stream stops at 21348 and says nothing.
        val data = install()
        val src = object : ImportSource {
            override val label = "truncating"
            override fun list() = data.map { (p, b) -> SourceFile(p, b.size.toLong()) }
            override fun open(file: SourceFile): InputStream =
                if (file.name == "audiogroup1.dat") ByteArrayInputStream(data.getValue(file.path), 0, 21_348) else ByteArrayInputStream(data.getValue(file.path))
        }
        val dest = tmp.newFolder("game2")
        val e = assertThrows(TruncatedSourceException::class.java) { Importer(dest, plenty).import(src, GameFiles.plan(src.list()), false) }
        assertTrue(e.message!!.contains("audiogroup1.dat"))
        assertTrue(e.message!!.contains("21348"))
        assertTrue("no partial files left", dest.listFiles()!!.none { it.name == "audiogroup1.dat" || it.name.endsWith(".part") })
    }

    @Test fun aCopyThatIsTruncatedOnDiskFailsVerification() {
        // A destination that loses data after the write is caught by reading the file back, not by trusting the write.
        val data = install()
        val src = MapSource(data)
        val dest = tmp.newFolder("game3")
        val flaky = object : ImportSource by src {
            override fun open(file: SourceFile): InputStream = object : FilterInputStream(src.open(file)) {
                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    val n = super.read(b, off, len)
                    if (n < 0 && file.name == "data.win") {
                        // End of stream reached: now damage what was already written, as a failing card would.
                        File(dest, "data.win.part").takeIf { it.exists() }?.let { java.io.RandomAccessFile(it, "rw").use { r -> r.setLength(r.length() / 2) } }
                    }
                    return n
                }
            }
        }
        val e = assertThrows(VerificationException::class.java) { Importer(dest, plenty).import(flaky, GameFiles.plan(src.list()), false) }
        assertTrue(e.message!!.contains("COPY CORRUPT"))
        assertTrue(e.message!!.contains("data.win"))
        assertFalse(File(dest, "data.win").exists())
    }

    @Test fun missingFilesAreRefusedBeforeAnythingIsCopied() {
        val src = MapSource(mapOf("data.win" to ByteArray(10)))
        val dest = tmp.newFolder("game4")
        assertThrows(MissingFilesException::class.java) { Importer(dest, plenty).import(src, GameFiles.plan(src.list()), false) }
        assertEquals(0, dest.listFiles()!!.size)
    }

    @Test fun notEnoughFreeSpaceIsRefused() {
        val src = MapSource(install())
        val dest = tmp.newFolder("game5")
        val e = assertThrows(NotEnoughSpaceException::class.java) { Importer(dest) { 1_000_000L }.import(src, GameFiles.plan(src.list()), false) }
        assertTrue(e.message!!.contains("Not enough free space"))
    }

    @Test fun quickCheckCatchesATruncatedOrMissingFileAndFullCheckCatchesFlippedBytes() {
        val src = MapSource(install())
        val dest = tmp.newFolder("game6")
        val manifest = Importer(dest, plenty).import(src, GameFiles.plan(src.list()), false)
        // flip a byte, same size: only the md5 pass sees it
        val f = File(dest, "audiogroup2.dat")
        val bytes = f.readBytes(); bytes[100] = (bytes[100] + 1).toByte(); f.writeBytes(bytes)
        assertTrue(InstallVerifier.quickCheck(manifest).isEmpty())
        assertTrue(InstallVerifier.fullCheck(manifest).single().contains("audiogroup2.dat md5"))
        java.io.RandomAccessFile(f, "rw").use { it.setLength(1000) }
        assertTrue(InstallVerifier.quickCheck(manifest).single().contains("truncated"))
        File(dest, "options.ini").delete()
        assertEquals(2, InstallVerifier.quickCheck(manifest).size)
    }

    @Test fun manifestRoundTripsThroughJson() {
        val m = InstallManifest("/x/y", true, listOf(ManifestFile("data.win", 5, "ab"), ManifestFile("options.ini", 1, "cd")), 42L)
        assertEquals(m, InstallManifest.fromJson(m.toJson()))
        val withSha = m.copy(files = m.files.map { it.copy(sha1 = "0123456789abcdef0123456789abcdef01234567") })
        assertEquals(withSha, InstallManifest.fromJson(withSha.toJson()))
        // a manifest written before the version check has no sha1 field
        val legacy = """{"version":1,"dir":"/x","onSd":false,"importedAt":1,"files":[{"name":"data.win","size":5,"md5":"ab"}]}"""
        assertEquals("", InstallManifest.fromJson(legacy)!!.files.single().sha1)
        assertNull(InstallManifest.fromJson("not json"))
    }

    @Test fun folderSourceIgnoresSubfoldersLikeSteamapps() {
        val root = tmp.newFolder("install")
        install().forEach { (n, b) -> File(root, n).writeBytes(b) }
        File(root, "steamapps/common").mkdirs(); File(root, "steamapps/common/data.win").writeBytes(ByteArray(3))
        File(root, "VoidStranger.exe").writeBytes(ByteArray(3))
        val src = DirSource(root)
        val plan = GameFiles.plan(src.list())
        assertTrue(plan.ok)
        assertFalse(plan.files.any { it.name == "VoidStranger.exe" })
        val dest = tmp.newFolder("game7")
        val manifest = Importer(dest, plenty).import(src, plan, false)
        assertEquals(GameFiles.REQUIRED.sorted(), manifest.files.map { it.name }.sorted())
    }
}

class StorageChooserTest {
    private val internal = File("/data/internal")
    private val primary = File("/storage/emulated/0/Android/data/app/files")
    private val sd = File("/storage/ABCD-1234/Android/data/app/files")
    private val gb = 1024L * 1024 * 1024

    private fun choose(ext: List<File?>, needed: Long = gb, free: (File) -> Long = { 6 * gb }, removable: (File) -> Boolean = { it == sd }) =
        StorageChooser.choose(ext, internal, needed, free, removable)

    @Test fun usesTheSecondEntryWhenItIsARemovableCardWithRoom() {
        val c = choose(listOf(primary, sd))
        assertEquals(sd, c.dir); assertTrue(c.onSd)
    }

    @Test fun fallsBackToInternalWhenThereIsNoCard() {
        assertFalse(choose(listOf(primary)).onSd)
        assertFalse(choose(listOf(primary, null)).onSd)
        assertEquals(internal, choose(emptyList()).dir)
    }

    @Test fun neverPicksTheFirstEntryEvenIfItLooksRemovable() {
        assertFalse(choose(listOf(sd), removable = { true }).onSd)
    }

    @Test fun skipsACardThatIsNotRemovableOrTooFull() {
        assertFalse(choose(listOf(primary, sd), removable = { false }).onSd)
        assertFalse(choose(listOf(primary, sd), needed = 5 * gb, free = { 5 * gb }).onSd) // margin makes 5 GB of 5 GB not enough
        assertTrue(choose(listOf(primary, sd), needed = 5 * gb, free = { 6 * gb }).onSd)
    }

    @Test fun picksTheFirstSuitableCardAmongSeveral() {
        val sd2 = File("/storage/WXYZ/files")
        val c = choose(listOf(primary, null, sd2, sd), removable = { true }, free = { if (it == sd2) 0 else 6 * gb })
        assertEquals(sd, c.dir)
    }
}

class SaveArchiveTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun exportThenImportRestoresTheTree() {
        val saves = tmp.newFolder("saves")
        File(saves, "slot1").mkdirs()
        File(saves, "slot1/save.vs").writeText("[Save1]\nroom=\"-1\"\n")
        File(saves, "slot1/save_backup_1.vs").writeText("backup")
        val zip = java.io.ByteArrayOutputStream()
        assertEquals(2, SaveArchive.export(saves, zip))
        saves.deleteRecursively(); File(tmp.root, "saves").mkdirs(); File(tmp.root, "saves/stale.vs").writeText("old")
        assertEquals(2, SaveArchive.import(ByteArrayInputStream(zip.toByteArray()), File(tmp.root, "saves")))
        assertEquals("backup", File(tmp.root, "saves/slot1/save_backup_1.vs").readText())
        assertFalse(File(tmp.root, "saves/stale.vs").exists())
        assertEquals("old", File(tmp.root, "saves.previous/stale.vs").readText())
    }

    @Test fun rejectsFilesThatAreNotOurExportAndUnsafePaths() {
        val saves = File(tmp.root, "saves2").also { it.mkdirs(); File(it, "keep.vs").writeText("keep") }
        val plain = java.io.ByteArrayOutputStream().also { o -> java.util.zip.ZipOutputStream(o).use { z -> z.putNextEntry(java.util.zip.ZipEntry("a.vs")); z.write(1); z.closeEntry() } }
        assertThrows(SaveArchive.BadArchiveException::class.java) { SaveArchive.import(ByteArrayInputStream(plain.toByteArray()), saves) }
        val evil = java.io.ByteArrayOutputStream().also { o -> java.util.zip.ZipOutputStream(o).use { z ->
            z.putNextEntry(java.util.zip.ZipEntry(SaveArchive.MARKER)); z.closeEntry()
            z.putNextEntry(java.util.zip.ZipEntry("../escape.vs")); z.write(1); z.closeEntry() } }
        assertThrows(SaveArchive.BadArchiveException::class.java) { SaveArchive.import(ByteArrayInputStream(evil.toByteArray()), saves) }
        assertEquals("keep", File(saves, "keep.vs").readText()) // a rejected import leaves the saves alone
        assertFalse(File(tmp.root, "escape.vs").exists())
    }
}

class SettingsTest {
    private class MapStore : KeyValueStore {
        val m = HashMap<String, Any>()
        override fun getString(key: String) = m[key] as String?
        override fun putString(key: String, value: String) { m[key] = value }
        override fun getBoolean(key: String, default: Boolean) = m[key] as Boolean? ?: default
        override fun putBoolean(key: String, value: Boolean) { m[key] = value }
    }

    @Test fun defaultsAreAutoAndFpsOff() {
        val s = Settings(MapStore())
        assertEquals(io.github.twinportgames.core.TouchControlsMode.AUTO, s.touchControls)
        assertFalse(s.fpsCounter)
    }

    @Test fun valuesPersistInTheStoreAndJunkFallsBackToAuto() {
        val store = MapStore()
        Settings(store).apply { touchControls = io.github.twinportgames.core.TouchControlsMode.OFF; fpsCounter = true }
        val again = Settings(store)
        assertEquals(io.github.twinportgames.core.TouchControlsMode.OFF, again.touchControls)
        assertTrue(again.fpsCounter)
        store.putString("touch_controls", "junk")
        assertEquals(io.github.twinportgames.core.TouchControlsMode.AUTO, Settings(store).touchControls)
    }
}

class VsProbesTest {
    private val nan = Double.NaN
    @Test fun locustsShowOnlyWhileTheHudFlagIsSetAndAreTwoDigitsCappedAt99() {
        assertNull(VsProbes.locustText(doubleArrayOf(3.0, 0.0, 5.0)))
        assertNull(VsProbes.locustText(doubleArrayOf(3.0, nan, 5.0)))
        assertNull(VsProbes.locustText(doubleArrayOf(3.0, 1.0, nan)))
        assertEquals("05", VsProbes.locustText(doubleArrayOf(3.0, 1.0, 5.0)))
        assertEquals("99", VsProbes.locustText(doubleArrayOf(3.0, 1.0, 150.0)))
        assertEquals("00", VsProbes.locustText(doubleArrayOf(3.0, 1.0, -2.0)))
    }
}

class HudVisibilityTest {
    @Test fun hudIsVisibleOnlyWhileAHudObjectExists() {
        assertFalse(VsProbes.hudVisible(intArrayOf(0, 0, 0, 0)))
        assertFalse(VsProbes.hudVisible(IntArray(0)))
        assertTrue(VsProbes.hudVisible(intArrayOf(0, 1, 0, 0)))
    }
}

class PinnedBuildTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun pinned() = PinnedBuild.FILES.map { ManifestFile(it.name, it.size, "md5", it.sha1) }

    @Test fun theFivePinnedFilesAreTheRequiredFiles() {
        assertEquals(GameFiles.REQUIRED.sorted(), PinnedBuild.FILES.map { it.name }.sorted())
    }

    @Test fun exactSizesAndSha1sMatch() {
        assertEquals(PinnedBuild.Result.Match, PinnedBuild.check(pinned()))
        assertEquals(PinnedBuild.Result.Match, PinnedBuild.check(pinned().map { it.copy(sha1 = it.sha1.uppercase()) }))
    }

    @Test fun aDifferentSha1NamesTheFile() {
        val files = pinned().map { if (it.name == "data.win") it.copy(sha1 = "0".repeat(40)) else it }
        assertEquals(PinnedBuild.Result.Mismatch(listOf("data.win")), PinnedBuild.check(files))
    }

    @Test fun aDifferentSizeIsAMismatchEvenWithoutASha1() {
        val files = pinned().map { if (it.name == "options.ini") it.copy(size = 67, sha1 = "") else it }
        assertEquals(PinnedBuild.Result.Mismatch(listOf("options.ini")), PinnedBuild.check(files))
    }

    @Test fun anOldInstallWithoutSha1sIsUnknownNotAMismatch() {
        assertEquals(PinnedBuild.Result.Unknown, PinnedBuild.check(pinned().map { it.copy(sha1 = "") }))
    }

    @Test fun aMissingFileIsAMismatch() {
        assertEquals(PinnedBuild.Result.Mismatch(listOf("audiogroup1.dat")), PinnedBuild.check(pinned().filter { it.name != "audiogroup1.dat" }))
    }

    @Test fun theWarningAsksOncePerImportAndNeverForAMatch() {
        val mismatch = PinnedBuild.Result.Mismatch(listOf("data.win"))
        assertTrue(PinnedBuild.needsWarning(mismatch, importedAt = 100, acceptedFor = 0))
        assertTrue(PinnedBuild.needsWarning(mismatch, importedAt = 100, acceptedFor = 99)) // a newer import asks again
        assertFalse(PinnedBuild.needsWarning(mismatch, importedAt = 100, acceptedFor = 100)) // CONTINUE is remembered
        assertTrue(PinnedBuild.needsWarning(mismatch, importedAt = 0, acceptedFor = 0)) // 0 is "never answered", not an answer
        assertFalse(PinnedBuild.needsWarning(PinnedBuild.Result.Match, 100, 0))
        assertFalse(PinnedBuild.needsWarning(PinnedBuild.Result.Unknown, 100, 0))
    }

    @Test fun anImportOfOtherFilesIsAcceptedAndFlaggedAfterwards() {
        // The importer never refuses a different build: it copies, then the version check says "mismatch".
        val data = mapOf(
            "data.win" to ByteArray(1000) { it.toByte() }, "audiogroup1.dat" to ByteArray(2000) { 1 }, "audiogroup2.dat" to ByteArray(3000) { 2 },
            "voidstranger_data.csv" to "a\n".toByteArray(), "options.ini" to "b\n".toByteArray(),
        )
        val src = MapSource(data)
        val manifest = Importer(tmp.newFolder("g"), { Long.MAX_VALUE / 2 }).import(src, GameFiles.plan(src.list()), false)
        assertTrue(PinnedBuild.check(manifest.files) is PinnedBuild.Result.Mismatch)
        assertEquals(5, (PinnedBuild.check(manifest.files) as PinnedBuild.Result.Mismatch).files.size)
    }

    @Test fun fullCheckFillsInSha1sForAnOldManifest() {
        val src = MapSource(mapOf(
            "data.win" to ByteArray(100) { 3 }, "audiogroup1.dat" to ByteArray(100) { 4 }, "audiogroup2.dat" to ByteArray(100) { 5 },
            "voidstranger_data.csv" to ByteArray(10) { 6 }, "options.ini" to ByteArray(10) { 7 },
        ))
        val dest = tmp.newFolder("old")
        val fresh = Importer(dest, { Long.MAX_VALUE / 2 }).import(src, GameFiles.plan(src.list()), false)
        val old = fresh.copy(files = fresh.files.map { it.copy(sha1 = "") })
        val result = InstallVerifier.fullCheckHashes(old)
        assertTrue(result.problems.isEmpty())
        assertEquals(fresh.files, result.measured.files)
    }
}
