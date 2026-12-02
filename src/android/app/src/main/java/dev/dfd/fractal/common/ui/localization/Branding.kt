package dev.dfd.fractal.common.ui.localization

/**
 * SaveBlock U 在界面上的名字和问题反馈地址。
 *
 * 界面文字沿用 Fractal 的原文（翻译文件按原文查找），显示前由 [apply] 把称呼本应用的 "Fractal" 换成
 * [APP_NAME]、把 Fractal 仓库的地址换成本仓库的。这样合并上游时文字和翻译文件不起冲突，上游新加的文字也会跟着换。
 * 要原样写出 Fractal 的地方（“关于”页面里说明基于 Fractal），把名字作为 tr 的参数传进去，参数不会被换掉。
 */
object Branding {
    const val APP_NAME = "SaveBlock U"
    const val REPOSITORY = "github.com/SaveBlockEmu/SaveBlock-U"
    const val REPOSITORY_URL = "https://$REPOSITORY"
    const val ISSUES_URL = "$REPOSITORY_URL/issues"

    const val UPSTREAM_NAME = "Fractal"
    const val UPSTREAM_URL = "https://github.com/dfdx047/Fractal"

    private val UpstreamRepository = Regex("""github\.com/dfdx047/Fractal(?![A-Za-z0-9_])""")

    // 中文里 Fractal 前后可能紧挨着汉字，用 \b 判断会漏掉，所以只排除前后紧挨的字母、数字和下划线
    private val UpstreamName = Regex("""(?<![A-Za-z0-9_])Fractal(?![A-Za-z0-9_])""")

    fun apply(text: String): String {
        if (!text.contains(UPSTREAM_NAME)) return text
        return UpstreamName.replace(UpstreamRepository.replace(text, REPOSITORY), APP_NAME)
    }
}
