package dev.dfd.fractal.emulation

import android.view.SurfaceView

/**
 * 游戏画面交给命令通道（agent.AgentGameProvider）的操作。EmulationScreen 显示时登记到 [current]，离开时撤销，
 * 所以 [current] 为 null 就是这个进程里没有游戏在运行。除 [isPaused] 外都要在主线程调用。
 */
interface AgentGameHost {
    val isPaused: Boolean
    fun setPaused(paused: Boolean)

    /** TV 画面的 SurfaceView；画面还没建好时为 null。 */
    val mainSurface: SurfaceView?

    /** 退出游戏，和游戏菜单里的退出一样（结束游戏进程）。 */
    fun quit()

    companion object {
        @Volatile
        var current: AgentGameHost? = null
    }
}
