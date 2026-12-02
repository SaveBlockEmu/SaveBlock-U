package dev.dfd.fractal.agent

import android.graphics.Bitmap
import android.net.Uri
import android.os.Handler
import android.os.Looper
import dev.dfd.fractal.emulation.AgentGameHost
import dev.dfd.fractal.emulation.captureSurface
import dev.dfd.fractal.emulation.savestates.SaveStateActions
import dev.dfd.fractal.emulation.savestates.SaveStateOutcome
import dev.dfd.fractal.nativeinterface.NativeEmulation
import dev.dfd.fractal.nativeinterface.NativeSaveStates
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream

/**
 * 命令通道里管正在运行的游戏的那一半。正式版里它和游戏在同一个进程（:EmulationProcess），
 * 通过 [AgentGameHost] 操作游戏画面。命令在 binder 线程上执行，存读档这类命令等做完才返回。
 */
class AgentGameProvider : AgentProvider() {
    override fun handle(command: String, uri: Uri): Reply {
        val host = AgentGameHost.current ?: return refused("no game is running")
        return when (command) {
            "game" -> ok {
                put("titleId", "%016x".format(NativeEmulation.getForegroundTitleId()))
                put("name", NativeEmulation.getForegroundTitleName())
                put("fps", NativeEmulation.getFps())
                put("paused", host.isPaused)
            }

            "pause" -> onMain { host.setPaused(true) }.let { ok { put("paused", true) } }
            "resume" -> onMain { host.setPaused(false) }.let { ok { put("paused", false) } }

            "exit" -> {
                // 先把结果交给 adb，再结束游戏进程
                Handler(Looper.getMainLooper()).postDelayed({ host.quit() }, EXIT_DELAY_MS)
                ok()
            }

            "states" -> ok { put("slots", slots()) }
            "save" -> outcome(runBlocking { SaveStateActions.save(uri.intParam("slot"), host.mainSurface) })
            "load" -> outcome(runBlocking { SaveStateActions.load(uri.intParam("slot")) })
            "undo" -> outcome(runBlocking { SaveStateActions.undoLoad() })
            "delete" -> outcome(runBlocking { SaveStateActions.delete(uri.intParam("slot")) })

            "screenshot" -> {
                val surface = host.mainSurface ?: return refused("the game screen is not shown yet")
                val bitmap = runBlocking { captureSurface(surface) } ?: return refused("the game screen has no picture yet")
                val png = ByteArrayOutputStream()
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, png)
                Reply.Data(png.toByteArray())
            }

            else -> refused("unknown command $command")
        }
    }

    private fun outcome(outcome: SaveStateOutcome): Reply =
        outcome.failure?.let(::refused) ?: ok { put("message", outcome.message) }

    private fun slots(): JSONArray = JSONArray().apply {
        for (slot in runBlocking { SaveStateActions.readSlots() }) {
            put(JSONObject().apply {
                put("slot", slot.slot)
                put("quick", slot.slot == NativeSaveStates.QUICK_SLOT)
                put("empty", slot.isEmpty)
                slot.timestamp?.let { put("time", it) }
                put("canLoad", slot.canLoad)
                slot.incompatibility?.let { put("incompatibility", it) }
            })
        }
    }

    private fun onMain(block: () -> Unit) = runBlocking(Dispatchers.Main) { block() }

    private companion object {
        const val EXIT_DELAY_MS = 300L
    }
}
