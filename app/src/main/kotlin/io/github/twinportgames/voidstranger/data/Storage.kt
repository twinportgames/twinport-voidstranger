package io.github.twinportgames.voidstranger.data

import java.io.File

/** Where the bulky game data goes. */
data class StorageChoice(val dir: File, val onSd: Boolean)

object StorageChooser {
    /** Space kept free on top of the game data, so a full volume does not corrupt the copy or the app's own files. */
    const val MARGIN_BYTES = 64L * 1024 * 1024

    /**
     * Bulky data goes to the app-specific folder on the SD card when there is one: an entry after the first of
     * getExternalFilesDirs(null) that exists, is removable and has [needed] bytes (plus a margin). Otherwise it goes to
     * [internal]. The first entry is shared "external" storage on the internal flash, so it is not the SD card.
     * Saves and logs always stay internal; that is the caller's business.
     */
    fun choose(
        externalDirs: List<File?>,
        internal: File,
        needed: Long,
        freeSpace: (File) -> Long,
        isRemovable: (File) -> Boolean,
    ): StorageChoice {
        for (dir in externalDirs.drop(1)) {
            if (dir == null) continue
            if (!isRemovable(dir)) continue
            if (freeSpace(dir) >= needed + MARGIN_BYTES) return StorageChoice(dir, true)
        }
        return StorageChoice(internal, false)
    }
}
