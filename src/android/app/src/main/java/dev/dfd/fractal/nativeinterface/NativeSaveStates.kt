package dev.dfd.fractal.nativeinterface

/**
 * Save states of the running game. Every call blocks until the emulator is done (saving stops the game
 * for a moment, loading replaces it), so call them off the main thread.
 */
object NativeSaveStates {
    /** Slot used by the quick save and quick load hotkeys. */
    const val QUICK_SLOT = 0

    @JvmStatic
    external fun getSlotCount(): Int

    /** False while the game is still starting (before its first frame); slots cannot be compared with it yet. */
    @JvmStatic
    external fun isTitleRunning(): Boolean

    /** Null when saved, otherwise why it failed. */
    @JvmStatic
    external fun saveState(slot: Int): String?

    /** Null when loaded, otherwise why it failed. */
    @JvmStatic
    external fun loadState(slot: Int): String?

    /** Goes back to the game as it was right before the last load. Null when done, otherwise why it failed. */
    @JvmStatic
    external fun undoLoadState(): String?

    @JvmStatic
    external fun hasUndoState(): Boolean

    /** File of a slot of the running game; empty when no game runs. */
    @JvmStatic
    external fun getSlotPath(slot: Int): String

    /** Seconds since 1970 the slot's state was taken; -1 when the slot is empty. */
    @JvmStatic
    external fun getSlotTimestamp(slot: Int): Long

    /** Why the slot's state cannot be loaded into the running game; empty when it can. */
    @JvmStatic
    external fun getSlotIncompatibility(slot: Int): String

    /** 存档用的模拟器函数符号表（资源 callable_symbols.txt 的内容），每个进程启动时交一次。 */
    @JvmStatic
    external fun loadCallableSymbols(table: String)
}
