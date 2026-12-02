package dev.dfd.fractal.common.ui.fractal

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate

/** 标志旁边和启动动画里的应用名字。 */
const val SaveBlockWordmark = "SAVEBLOCK U"

/** 标志里的一格像素：第 [x] 列、第 [y] 行，颜色是 [color]，[ink] 表示它属于单色剪影。 */
class SaveBlockMarkCell(val x: Int, val y: Int, val color: Color, val ink: Boolean)

/**
 * SaveBlock U 的方块标志：24×24 格的像素画，浅蓝方块带厚度和深色轮廓，正面是回转箭头和时钟指针。
 * 像素行由 `docs/saveblock/make_app_icons.py rows u` 打印出来，和桌面图标是同一张图（不带主机小图）。
 */
object SaveBlockMark {
    private val rows = listOf(
        "..aaaaaaaaaaaaaaaaaa....",
        ".abbbbbbbbbbbbbbbbbba...",
        "abbccccccccccccccccbba..",
        "abcddddddddddddddddbbea.",
        "abcddddddddddddddddbbeea",
        "abcddddddffffddddddbbeea",
        "abcddddffffffffddddbbeea",
        "abcdddfffddddfffdddbbeea",
        "abcdddffddffddffdddbbeea",
        "abcdfffffdffdddffddbbeea",
        "abcddfffddffdddffddbbeea",
        "abcdddfdddfffddffddbbeea",
        "abcdddddddddffdffddbbeea",
        "abcdddffddddddffdddbbeea",
        "abcdddfffddddfffdddbbeea",
        "abcddddffffffffddddbbeea",
        "abcddddddffffddddddbbeea",
        "abcddddddddddddddddbbeea",
        "abcddddddddddddddddbbeea",
        "abbbbbbbbbbbbbbbbbbbbeea",
        ".abbbbbbbbbbbbbbbbbbeeea",
        "..aeeeeeeeeeeeeeeeeeeeea",
        "...aeeeeeeeeeeeeeeeeeea.",
        "....aaaaaaaaaaaaaaaaaa..",
    )

    // 轮廓 a 和正面图案 f 是深色，在单色剪影里镂空；其余是方块本身
    private val palette = mapOf(
        'a' to (Color(0xFF16123A) to false),
        'b' to (Color(0xFF1FA6C9) to true),
        'c' to (Color(0xFFC2F0F8) to true),
        'd' to (Color(0xFF7FD9EC) to true),
        'e' to (Color(0xFF0E6F8C) to true),
        'f' to (Color(0xFF24215A) to false),
    )

    /** 宽和高都是这么多格。 */
    val size = rows.size

    val cells: List<SaveBlockMarkCell> = rows.flatMapIndexed { y, row ->
        row.mapIndexedNotNull { x, ch ->
            palette[ch]?.let { (color, ink) -> SaveBlockMarkCell(x, y, color, ink) }
        }
    }

    // 每格边长 1 的路径：每种颜色一条，单色剪影一条。同一行相邻的格子并成一个长方形，格子之间没有缝
    private fun pathOf(selected: List<SaveBlockMarkCell>) = Path().apply {
        selected.groupBy { it.y }.forEach { (y, row) ->
            var start = -1
            var end = -1
            for (cell in row.sortedBy { it.x }) {
                if (cell.x != end) {
                    if (start >= 0) addRun(start, end, y)
                    start = cell.x
                }
                end = cell.x + 1
            }
            if (start >= 0) addRun(start, end, y)
        }
    }

    private fun Path.addRun(start: Int, end: Int, y: Int) {
        moveTo(start.toFloat(), y.toFloat())
        lineTo(end.toFloat(), y.toFloat())
        lineTo(end.toFloat(), y + 1f)
        lineTo(start.toFloat(), y + 1f)
        close()
    }

    private val colorPaths by lazy { cells.groupBy { it.color }.map { (color, group) -> color to pathOf(group) } }
    private val inkPath by lazy { pathOf(cells.filter { it.ink }) }

    /** 以 [topLeft] 为左上角、每格 [cell] 像素画出标志；[tint] 不为 null 时画成这个颜色的单色剪影。 */
    fun DrawScope.drawMark(topLeft: Offset, cell: Float, tint: Color?) {
        translate(topLeft.x, topLeft.y) {
            scale(cell, cell, pivot = Offset.Zero) {
                if (tint == null) colorPaths.forEach { (color, path) -> drawPath(path, color) }
                else drawPath(inkPath, tint)
            }
        }
    }
}
