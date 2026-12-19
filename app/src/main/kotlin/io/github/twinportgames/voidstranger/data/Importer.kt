package io.github.twinportgames.voidstranger.data

import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.security.MessageDigest

/** A place the user's game install can be read from: a folder, a zip, or (in the app) a SAF tree. */
interface ImportSource {
    val label: String
    fun list(): List<SourceFile>
    fun open(file: SourceFile): InputStream
}

/** The import must not leave the user with a half-copied game. Messages are shown to the user as they are. */
open class ImportException(message: String) : Exception(message)
class MissingFilesException(val missing: List<String>) : ImportException("This is not a complete Void Stranger install. Missing: ${missing.joinToString(", ")}.")
class NotEnoughSpaceException(val needed: Long, val free: Long) : ImportException("Not enough free space: ${mb(needed)} MB needed, ${mb(free)} MB free.")
class TruncatedSourceException(name: String, expected: Long, got: Long) : ImportException("$name is incomplete in the source: expected $expected bytes, read $got.")
class VerificationException(name: String, expected: Long, expectedMd5: String, gotSize: Long, gotMd5: String) :
    ImportException("COPY CORRUPT: $name was copied but does not match the source (expected $expected bytes, md5 $expectedMd5; on disk $gotSize bytes, md5 $gotMd5). Nothing was kept.")

private fun mb(bytes: Long) = bytes / (1024 * 1024)

data class ImportProgress(val fileIndex: Int, val fileCount: Int, val name: String, val bytesDone: Long, val bytesTotal: Long)

/**
 * Copies a plan into [destDir] and proves every file arrived whole: the source is hashed while it is read, the copy is
 * flushed, renamed, then read back from disk and hashed again. The V1 spike lost most of a 160 MB file silently over adb;
 * this makes that impossible to miss. The manifest is returned last: callers must only write it after this returns.
 */
class Importer(private val destDir: File, private val freeSpace: (File) -> Long = { it.usableSpace }) {
    fun import(source: ImportSource, plan: ImportPlan, onSd: Boolean, progress: (ImportProgress) -> Unit = {}, now: () -> Long = System::currentTimeMillis): InstallManifest {
        if (!plan.ok) throw MissingFilesException(plan.missing)
        destDir.mkdirs()
        val needed = plan.totalBytes
        // A previous import's files are overwritten, so only the growth counts against free space; keep it simple and conservative.
        val free = freeSpace(destDir)
        if (needed > 0 && free < needed + StorageChooser.MARGIN_BYTES) throw NotEnoughSpaceException(needed, free)

        val total = plan.files.sumOf { it.size.coerceAtLeast(0) }
        var done = 0L
        val manifestFiles = ArrayList<ManifestFile>()
        plan.files.forEachIndexed { i, file ->
            val stored = GameFiles.storedName(file)
            val part = File(destDir, "$stored.part")
            val finalFile = File(destDir, stored)
            val digest = MessageDigest.getInstance("MD5")
            val sha1 = MessageDigest.getInstance("SHA-1")
            var copied = 0L
            try {
                source.open(file).use { input ->
                    FileOutputStream(part).use { out ->
                        val buf = ByteArray(256 * 1024)
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            digest.update(buf, 0, n)
                            sha1.update(buf, 0, n)
                            copied += n
                            progress(ImportProgress(i, plan.files.size, stored, done + copied, total))
                        }
                        out.flush()
                        out.fd.sync()
                    }
                }
                if (file.size >= 0 && copied != file.size) throw TruncatedSourceException(stored, file.size, copied)
                val srcMd5 = hex(digest.digest())
                finalFile.delete()
                if (!part.renameTo(finalFile)) throw ImportException("Could not move $stored into place.")
                val back = Md5.of(finalFile)
                if (finalFile.length() != copied || back != srcMd5) {
                    finalFile.delete()
                    throw VerificationException(stored, copied, srcMd5, finalFile.length(), back)
                }
                manifestFiles += ManifestFile(stored, copied, srcMd5, hex(sha1.digest()))
            } catch (e: Exception) {
                part.delete()
                // A failed import must not leave a plausible-looking partial game behind.
                destDir.listFiles()?.forEach { if (it.name.endsWith(".part")) it.delete() }
                throw e
            }
            done += copied
        }
        return InstallManifest(destDir.absolutePath, onSd, manifestFiles, now())
    }

    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
}

object Md5 {
    fun of(file: File, onProgress: (Long) -> Unit = {}): String = Hashes.of(file, onProgress).md5
}

/** MD5 and SHA-1 of a file, from one read. */
data class FileHashes(val size: Long, val md5: String, val sha1: String)

object Hashes {
    fun of(file: File, onProgress: (Long) -> Unit = {}): FileHashes {
        val md5 = MessageDigest.getInstance("MD5")
        val sha1 = MessageDigest.getInstance("SHA-1")
        var total = 0L
        FileInputStream(file).use { input ->
            val buf = ByteArray(256 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                md5.update(buf, 0, n); sha1.update(buf, 0, n)
                total += n
                onProgress(total)
            }
        }
        fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
        return FileHashes(total, hex(md5.digest()), hex(sha1.digest()))
    }
}

/** Checks an existing install against its manifest. */
object InstallVerifier {
    /** Cheap, run before every launch: every file exists with the recorded size. Returns the problems found. */
    fun quickCheck(manifest: InstallManifest): List<String> = manifest.files.mapNotNull { f ->
        val file = File(manifest.dir, f.name)
        when {
            !file.isFile -> "${f.name} is missing"
            file.length() != f.size -> "${f.name} is ${file.length()} bytes, expected ${f.size} (truncated?)"
            else -> null
        }
    }

    /** Slow (reads everything): re-hashes every file. */
    fun fullCheck(manifest: InstallManifest, progress: (String) -> Unit = {}): List<String> = fullCheckHashes(manifest, progress).problems

    /** What [fullCheckHashes] found: the problems, and the manifest with every file's SHA-1 filled in from what is on disk. */
    class FullCheck(val problems: List<String>, val measured: InstallManifest)

    fun fullCheckHashes(manifest: InstallManifest, progress: (String) -> Unit = {}): FullCheck {
        val problems = quickCheck(manifest).toMutableList()
        if (problems.isNotEmpty()) return FullCheck(problems, manifest)
        val files = manifest.files.map { f ->
            progress(f.name)
            val h = Hashes.of(File(manifest.dir, f.name))
            if (h.md5 != f.md5) problems += "${f.name} md5 is ${h.md5}, expected ${f.md5}"
            f.copy(sha1 = h.sha1)
        }
        return FullCheck(problems, manifest.copy(files = files))
    }
}
