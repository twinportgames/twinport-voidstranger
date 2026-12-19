package io.github.twinportgames.voidstranger.data

/**
 * The Void Stranger build this app was tested with (Steam depot 2121981, manifest 6229122826867526209, version 1.1.3), by
 * size and SHA-1 of the five required files. These are the same hashes as release/recompa.json (ADR 0005).
 *
 * A mismatch only warns. The app never refuses to run a different build: the player is told once per import and chooses.
 */
object PinnedBuild {
    const val VERSION = "1.1.3"
    const val WARNING = "These files don't match Void Stranger $VERSION, the version this app was tested with. It may not work correctly."

    data class Pin(val name: String, val size: Long, val sha1: String)

    val FILES = listOf(
        Pin("data.win", 13992492, "3c36c5c2fc6c8a80478df2b66f54deb57535866e"),
        Pin("audiogroup1.dat", 166683081, "23d119909bed0837954c8ed306a38605fde29989"),
        Pin("audiogroup2.dat", 127471036, "bd2d23a739d0f2583e24d391eef252a896f45c2a"),
        Pin("voidstranger_data.csv", 365745, "4d4e09a21508cf9ad2f1cf5a81158ab3f2432464"),
        Pin("options.ini", 66, "95bbea5149c3fc2dd287aec499f1af4a5bb139d3"),
    )

    sealed class Result {
        /** All five files have the pinned size and SHA-1. */
        object Match : Result()
        /** At least one file differs or is missing; [files] names them. */
        data class Mismatch(val files: List<String>) : Result()
        /** Some file has no SHA-1 recorded (an install from before the check). VERIFY FILES records it. */
        object Unknown : Result()
    }

    fun check(files: List<ManifestFile>, pins: List<Pin> = FILES): Result {
        val byName = files.associateBy { it.name }
        val bad = ArrayList<String>()
        var unknown = false
        for (pin in pins) {
            val f = byName[pin.name]
            when {
                f == null -> bad += pin.name
                f.size != pin.size -> bad += pin.name // the size alone settles it, with or without a SHA-1
                f.sha1.isEmpty() -> unknown = true
                !f.sha1.equals(pin.sha1, ignoreCase = true) -> bad += pin.name
            }
        }
        return when {
            bad.isNotEmpty() -> Result.Mismatch(bad)
            unknown -> Result.Unknown
            else -> Result.Match
        }
    }

    /** True when the player should be asked: the files mismatch and they have not already chosen CONTINUE for this import. */
    fun needsWarning(result: Result, importedAt: Long, acceptedFor: Long): Boolean =
        result is Result.Mismatch && !(importedAt != 0L && acceptedFor == importedAt)
}
