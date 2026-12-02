package dev.dfd.fractal.nativeinterface

/** 命令通道的按帧输入（src/input/AgentInput.h）。参数的排法见 NativeAgent.cpp。 */
object NativeAgent {
    @JvmStatic
    external fun queueInput(buttons: IntArray, sticks: FloatArray, touches: FloatArray, frames: IntArray)

    /** 按键名对应的 VPAD 按键位，不认识的名字是 0。 */
    @JvmStatic
    external fun buttonBit(name: String): Int

    /** 队列里还没执行的帧数。 */
    @JvmStatic
    external fun pendingInputFrames(): Long

    @JvmStatic
    external fun clearInput()
}
