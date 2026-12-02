package dev.dfd.fractal.emulation.savestates

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.view.SurfaceView
import dev.dfd.fractal.common.ui.localization.tr
import dev.dfd.fractal.emulation.captureSurface
import dev.dfd.fractal.nativeinterface.NativeSaveStates
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import java.io.File

/** What a save state slot of the running game holds. */
data class SaveStateSlot(
    val slot: Int,
    /** Seconds since 1970; null when the slot is empty. */
    val timestamp: Long?,
    /** Why it cannot be loaded into the running game; null when it can. */
    val incompatibility: String?,
    val thumbnail: Bitmap?,
) {
    val isEmpty get() = timestamp == null
    val canLoad get() = timestamp != null && incompatibility == null
}

fun saveStateSlotName(slot: Int): String =
    if (slot == NativeSaveStates.QUICK_SLOT) tr("Quick slot") else tr("Slot {0}", slot)

/**
 * Saving, loading and undoing save states, shared by the save states dialog and the hotkeys. One
 * operation runs at a time: the emulator stops the game for each, and a second request while one is
 * running is refused instead of queued.
 */
object SaveStateActions {
    private val busy = Mutex()

    private const val THUMBNAIL_WIDTH = 320

    private fun thumbnailFile(slot: Int): File? =
        NativeSaveStates.getSlotPath(slot).takeIf { it.isNotEmpty() }?.let { File("$it.jpg") }

    /** Reads every slot of the running game. */
    suspend fun readSlots(): List<SaveStateSlot> = withContext(Dispatchers.IO) {
        (0 until NativeSaveStates.getSlotCount()).map { slot ->
            val timestamp = NativeSaveStates.getSlotTimestamp(slot).takeIf { it >= 0 }
            val incompatibility = NativeSaveStates.getSlotIncompatibility(slot).takeIf { it.isNotEmpty() }
            val thumbnail = if (timestamp == null) null else thumbnailFile(slot)
                ?.takeIf { it.isFile }
                ?.let { BitmapFactory.decodeFile(it.path) }
            SaveStateSlot(slot, timestamp, incompatibility, thumbnail)
        }
    }

    private suspend fun exclusive(block: suspend () -> SaveStateOutcome): SaveStateOutcome {
        if (!busy.tryLock()) return SaveStateOutcome.failed(tr("A save state is still being written or loaded"))
        try {
            return block()
        } finally {
            busy.unlock()
        }
    }

    /** Saves the running game to [slot], with a picture of what [surface] shows. */
    suspend fun save(slot: Int, surface: SurfaceView?): SaveStateOutcome = exclusive {
        // the picture first: it should show the moment the state captures, not a frame after it
        val picture = surface?.let { captureSurface(it) }
        val error = withContext(Dispatchers.IO) { NativeSaveStates.saveState(slot) }
        if (error != null) return@exclusive SaveStateOutcome(tr("Could not save the state: {0}", error), error)
        withContext(Dispatchers.IO) {
            val file = thumbnailFile(slot) ?: return@withContext
            if (picture == null) {
                file.delete()
                return@withContext
            }
            val height = (picture.height.toLong() * THUMBNAIL_WIDTH / picture.width).toInt().coerceAtLeast(1)
            val scaled = Bitmap.createScaledBitmap(picture, THUMBNAIL_WIDTH, height, true)
            file.outputStream().use { scaled.compress(Bitmap.CompressFormat.JPEG, 85, it) }
        }
        SaveStateOutcome.done(tr("State saved to {0}", saveStateSlotName(slot)))
    }

    /** Loads [slot] into the running game. */
    suspend fun load(slot: Int): SaveStateOutcome = exclusive {
        if (NativeSaveStates.getSlotTimestamp(slot) < 0) return@exclusive SaveStateOutcome.failed(tr("{0} is empty", saveStateSlotName(slot)))
        val error = withContext(Dispatchers.IO) { NativeSaveStates.loadState(slot) }
        if (error != null) SaveStateOutcome(tr("Could not load the state: {0}", error), error)
        else SaveStateOutcome.done(tr("State loaded from {0}", saveStateSlotName(slot)))
    }

    /** Returns to the game as it was before the last load. */
    suspend fun undoLoad(): SaveStateOutcome = exclusive {
        val error = withContext(Dispatchers.IO) { NativeSaveStates.undoLoadState() }
        if (error != null) SaveStateOutcome(tr("Could not undo the load: {0}", error), error)
        else SaveStateOutcome.done(tr("Load undone"))
    }

    /** Deletes the state in [slot] and its picture. */
    suspend fun delete(slot: Int): SaveStateOutcome = exclusive {
        withContext(Dispatchers.IO) {
            val path = NativeSaveStates.getSlotPath(slot)
            if (path.isNotEmpty()) {
                File(path).delete()
                File("$path.jpg").delete()
            }
        }
        SaveStateOutcome.done(tr("{0} deleted", saveStateSlotName(slot)))
    }
}

/**
 * What a save state operation came to: [message] is shown to the user, [failure] is why it did not happen and is
 * null when it did. The save states dialog and the hotkeys show the message; the agent channel reports the failure.
 */
class SaveStateOutcome(val message: String, val failure: String?) {
    companion object {
        fun done(message: String) = SaveStateOutcome(message, null)
        fun failed(reason: String) = SaveStateOutcome(reason, reason)
    }
}
