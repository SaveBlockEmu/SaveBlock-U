package dev.dfd.fractal.agent

import android.app.ActivityManager
import android.net.Uri
import dev.dfd.fractal.BuildConfig
import dev.dfd.fractal.emulation.AgentGameHost
import dev.dfd.fractal.nativeinterface.NativeActiveSettings
import java.io.File

/** 命令通道里管应用本身的那一半，在应用的主进程里运行。 */
class AgentAppProvider : AgentProvider() {
    override fun handle(command: String, uri: Uri): Reply = when (command) {
        "status" -> ok {
            put("version", BuildConfig.VERSION_NAME)
            put("gameRunning", isGameRunning())
        }

        "log" -> {
            val lines = uri.getQueryParameter("lines")?.toInt() ?: 200
            val log = File(NativeActiveSettings.getUserDataPath(), "log.txt")
            if (!log.isFile) refused("there is no log.txt yet")
            else ok { put("lines", log.readLines().takeLast(lines).joinToString("\n")) }
        }

        else -> refused("unknown command $command")
    }

    /**
     * 正式版的游戏在自己的进程（:EmulationProcess）里运行，调试版在主进程里，这时看 [AgentGameHost]。
     * 电脑上的脚本先问这里，有游戏在运行才调用游戏那一半，免得凭空拉起游戏进程。
     */
    private fun isGameRunning(): Boolean {
        val processes = requireNotNull(context).getSystemService(ActivityManager::class.java).runningAppProcesses.orEmpty()
        return processes.any { it.processName.endsWith(":EmulationProcess") } || AgentGameHost.current != null
    }
}
