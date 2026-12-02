package dev.dfd.fractal.agent

import dev.dfd.fractal.nativeinterface.NativeAgent

/**
 * 按帧输入脚本（docs/saveblock/AGENT_CONTROL.md 的 input 命令）：用空格隔开的步骤，每一步是
 * “用 + 连起来的输入*帧数”，比如 `A*2 _*30 LRIGHT+B*60 TOUCH(0.5,0.5)*10`。
 * 解析结果按 NativeAgent.queueInput 的排法放在几个数组里。
 */
class AgentInputScript private constructor(
    val buttons: IntArray,
    val sticks: FloatArray,
    val touches: FloatArray,
    val frames: IntArray,
) {
    val totalFrames: Long get() = frames.sumOf { it.toLong() }

    /** 解析的结果：[script] 和 [error] 恰好有一个不是 null。 */
    class Parsed(val script: AgentInputScript?, val error: String?)

    private class Step {
        var buttons = 0
        var lx: Float? = null
        var ly: Float? = null
        var rx: Float? = null
        var ry: Float? = null
        var touch: Pair<Float, Float>? = null
        var frames = 0
    }

    companion object {
        private val STEP = Regex("""^(.+)\*([1-9][0-9]{0,5})$""")
        private val POINT = Regex("""^(LS|RS|TOUCH)\((-?[0-9]*\.?[0-9]+),(-?[0-9]*\.?[0-9]+)\)$""")

        fun parse(text: String): Parsed {
            val parts = text.trim().split(Regex("""\s+""")).filter { it.isNotEmpty() }
            if (parts.isEmpty()) return Parsed(null, "the script is empty")
            val steps = parts.map { part ->
                val match = STEP.matchEntire(part) ?: return Parsed(null, "step \"$part\" is not <inputs>*<frames>")
                val step = Step()
                step.frames = match.groupValues[2].toInt()
                for (input in match.groupValues[1].split('+')) {
                    applyInput(step, input)?.let { return Parsed(null, "step \"$part\": $it") }
                }
                step
            }
            fun stick(value: Float?, other: Float?) = value ?: if (other != null) 0f else Float.NaN
            return Parsed(
                AgentInputScript(
                    buttons = IntArray(steps.size) { steps[it].buttons },
                    sticks = FloatArray(steps.size * 4) { i ->
                        val s = steps[i / 4]
                        when (i % 4) {
                            0 -> stick(s.lx, s.ly)
                            1 -> stick(s.ly, s.lx)
                            2 -> stick(s.rx, s.ry)
                            else -> stick(s.ry, s.rx)
                        }
                    },
                    touches = FloatArray(steps.size * 2) { i ->
                        val touch = steps[i / 2].touch
                        if (touch == null) Float.NaN else if (i % 2 == 0) touch.first else touch.second
                    },
                    frames = IntArray(steps.size) { steps[it].frames },
                ),
                null,
            )
        }

        /** 把一个输入加到这一步上；不认识时返回原因。 */
        private fun applyInput(step: Step, input: String): String? {
            when (input) {
                "_" -> return null
                "LUP" -> step.ly = 1f
                "LDOWN" -> step.ly = -1f
                "LLEFT" -> step.lx = -1f
                "LRIGHT" -> step.lx = 1f
                "RUP" -> step.ry = 1f
                "RDOWN" -> step.ry = -1f
                "RLEFT" -> step.rx = -1f
                "RRIGHT" -> step.rx = 1f
                else -> {
                    val point = POINT.matchEntire(input)
                    if (point == null) {
                        val bit = NativeAgent.buttonBit(input)
                        if (bit == 0) return "unknown input \"$input\""
                        step.buttons = step.buttons or bit
                        return null
                    }
                    val x = point.groupValues[2].toFloat()
                    val y = point.groupValues[3].toFloat()
                    when (point.groupValues[1]) {
                        "TOUCH" -> {
                            if (x !in 0f..1f || y !in 0f..1f) return "TOUCH takes 0 to 1"
                            step.touch = x to y
                        }

                        else -> {
                            if (x !in -1f..1f || y !in -1f..1f) return "${point.groupValues[1]} takes -1 to 1"
                            if (point.groupValues[1] == "LS") {
                                step.lx = x
                                step.ly = y
                            } else {
                                step.rx = x
                                step.ry = y
                            }
                        }
                    }
                }
            }
            return null
        }
    }
}
