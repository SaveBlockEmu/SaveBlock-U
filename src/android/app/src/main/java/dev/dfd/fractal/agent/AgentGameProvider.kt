package dev.dfd.fractal.agent

import android.graphics.Bitmap
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import dev.dfd.fractal.emulation.AgentGameHost
import dev.dfd.fractal.emulation.captureSurface
import dev.dfd.fractal.emulation.savestates.SaveStateActions
import dev.dfd.fractal.emulation.savestates.SaveStateOutcome
import dev.dfd.fractal.nativeinterface.NativeAgent
import dev.dfd.fractal.nativeinterface.NativeEmulation
import dev.dfd.fractal.nativeinterface.NativeSaveStates
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import dev.dfd.fractal.nativeinterface.NativeActiveSettings
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * 命令通道里管正在运行的游戏的那一半。正式版里它和游戏在同一个进程（:EmulationProcess），
 * 通过 [AgentGameHost] 操作游戏画面。命令在 binder 线程上执行，存读档这类命令等做完才返回。
 */
class AgentGameProvider : AgentProvider() {
    override fun handle(command: String, uri: Uri): Reply {
        val host = AgentGameHost.current ?: return refused("no game is running")
        // 游戏画出第一帧之前还在加载，不知道它是哪个游戏、也没法和存档比较，存档格会显示成空的
        if (command in STATE_COMMANDS && !NativeSaveStates.isTitleRunning())
            return refused("the game is still starting; try again once it shows its first frame")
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

            "input" -> input(host, requireNotNull(uri.getQueryParameter("script")) { "parameter script is missing" })

            else -> refused("unknown command $command")
        }
    }

    /** 排进按帧输入，等游戏把它读完再返回。 */
    private fun input(host: AgentGameHost, text: String): Reply {
        if (host.isPaused) return refused("the game is paused and does not read the GamePad")
        val parsed = AgentInputScript.parse(text)
        val script = parsed.script ?: return refused(requireNotNull(parsed.error))
        NativeAgent.queueInput(script.buttons, script.sticks, script.touches, script.frames)
        val total = script.totalFrames
        // 游戏最慢按每秒 MIN_FPS 帧读 GamePad 算，再加上读档、过场这类停顿
        val deadline = SystemClock.uptimeMillis() + total * 1000 / MIN_FPS + INPUT_SLACK_MS
        while (NativeAgent.pendingInputFrames() > 0 && SystemClock.uptimeMillis() < deadline) SystemClock.sleep(POLL_MS)
        val pending = NativeAgent.pendingInputFrames()
        if (pending > 0) {
            NativeAgent.clearInput()
            return refused("the game read the GamePad for ${total - pending} of $total frames before the time ran out; the rest was dropped")
        }
        return ok { put("frames", total) }
    }

    private fun outcome(outcome: SaveStateOutcome): Reply =
        outcome.failure?.let(::refused) ?: ok { put("message", outcome.message) }

    private fun slots(): JSONArray = JSONArray().apply {
        val userData = File(NativeActiveSettings.getUserDataPath()).canonicalFile
        for (slot in runBlocking { SaveStateActions.readSlots() }) {
            put(JSONObject().apply {
                put("slot", slot.slot)
                // 相对模拟器数据目录的路径，用 file-export / file-import 导出、导入存档文件
                put("file", File(NativeSaveStates.getSlotPath(slot.slot)).canonicalFile.relativeTo(userData).path)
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
        const val MIN_FPS = 15
        const val INPUT_SLACK_MS = 10_000L
        const val POLL_MS = 16L
        val STATE_COMMANDS = setOf("states", "save", "load", "undo", "delete")
    }
}
