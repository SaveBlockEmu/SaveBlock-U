# SaveBlock 方案

SaveBlock 有两个应用，这份方案管两个：SaveBlock U 在本仓库，SaveBlock NX 在 [saveblockemu/SaveBlock-NX](https://github.com/saveblockemu/SaveBlock-NX)。项目的完整经过在 [CHAT_HISTORY.md](CHAT_HISTORY.md)。

## 做什么

给自己的 OnePlus Nord 4 手机用的两个模拟器改版。它们和官方版并排安装，都公开发布在 GitHub：

- **SaveBlock U**：基于 Wii U 模拟器 [Fractal](https://github.com/dfdx047/Fractal)。
- **SaveBlock NX**：基于 Switch 模拟器 [Eden](https://git.eden-emu.dev/eden-emu/eden)。

两个应用要做到这些：

- 能在游戏任意时刻即时存档、读档。
- 屏幕按键是现代扁平样式，可以自定义，布局能导入导出成文件。
- agent 不点屏幕也能完成所有操作：应用提供命令，通过 adb 调用，每条命令都返回明确结果。

## 定下的规则

- 2026-12-02 名字：SaveBlock U 和 SaveBlock NX。发布标签是 `v1`、`v2`……
- 2026-12-02 两个仓库放在 GitHub 组织 `SaveBlockEmu` 下。包名用这个组织的网址 saveblockemu.github.io 倒过来写：`io.github.saveblockemu.u` 和 `io.github.saveblockemu.nx`。这样包名不会和别人重复，也不带用户自己的名字。
- 2026-12-02 和官方版并排安装，各用各的包名和数据目录。
- 2026-12-02 两个应用分成两个公开仓库。SaveBlock NX 有被任天堂投诉下架的可能，但仍然公开，让别人也能用；它离开 Eden 镜像的分支网络，做独立仓库，免得 Eden 镜像被投诉时一起被删。SaveBlock U 也离开 Fractal 的分支网络做独立仓库，这样 GitHub 搜索才搜得到它。
- 2026-12-02 只在 GitHub Actions 上编译，Mac 上只放源码。APK 用 `~/.android-signing/crisply2404/` 里的密钥签名，以后自己编译的安卓应用都用它。
- 2026-12-02 仓库结构：
  - 主线分支是默认分支（SaveBlock U 是 `main`，SaveBlock NX 是 `master`）。
  - 每个功能一个分支，从上游开出来：`save-states`、`flat-overlay`、`agent-control`。
  - 功能分支合并进主线。
  - `wip/*` 分支只用来在云端试编译。
  - 上游有更新时，先合并进各功能分支，再合并进主线。
- 2026-12-02 README 只写 SaveBlock 自己的内容，不附原项目的 README，用链接指向 Fractal、Eden 的 README。以后合并上游时 README 起冲突，保留我们自己的。
- 2026-12-02 发布时要做到：
  - 保留原项目的许可证和版权声明。
  - 写明这是非官方改版，有问题来这里反馈。
  - 换掉原项目的图标。
- 2026-12-02 给上游只提 issue，不提 PR。issue 由用户自己写。
- 2026-12-02 聊天记录和提交按 conversation-and-commits skill 处理。公开仓库里隐去隐私，比如 adb 端口号。
- 2026-12-02 一个存档只能在制作它的那个编译版本里读取。版本不同时，读档会被拒绝并说明原因。
- 2026-12-02 屏幕上的快速存档、读档按钮是可选的，在存档对话框里一键开关。
- 2026-12-02 图标用像素画风格，走"单一主体、几何形、少而纯的颜色、大面积留白、强对比"的路子，不要场景和角色。定稿是回转时钟方块：组织标志是橙色方块；SaveBlock U 是浅蓝方块，SaveBlock NX 是红色方块，右下角是一台带深色描边的像素主机小图，两台都是 14×8 格，尽量少压住方块；深色屏幕上写 4 像素高的白字，字的高度不小于宽度，不显得扁：Wii U 手柄是白色机身、屏幕四周一圈深色边框、左右各两个点，屏幕上写"U"；Switch 是左蓝右红两个手柄夹着黑屏幕，屏幕上写"NX"，字的四周都留 1 格黑屏幕。两个仓库的 README 最上面显示各自的图标（SaveBlock U 的 `docs/saveblock/saveblock-u.png`，SaveBlock NX 的 `docs/saveblock/saveblock-nx.png`）。图标上不写"Wii U""Switch"这些任天堂的商标。
- 2026-12-02 两个应用里凡是代表"这个应用是谁"的标志，都换成我们的图标：桌面图标、应用内的标志、启动动画、启动画面、通知栏图标、电视横幅。"关于"页面里写明基于 Fractal、Cemu、Eden 的文字和链接，以及许可证、版权声明，都保留。这些图都由 `docs/saveblock/make_app_icons.py` 从 `make_logo.py` 的像素图标生成，文件名和函数名沿用原项目的，以后合并上游时少起冲突。
- 2026-12-02 聊天记录不写轮数。
- 2026-12-02 agent 不点屏幕的操作方式覆盖应用里的一切操作，包括首次设置向导的每一步和授予权限。应用界面里不为它专门加任何东西。
- 2026-12-02 测试用常驻存档：《超级马力欧 3D 世界》1-1 的开头存在 SaveBlock U 的存档格 1。测试时启动游戏后直接读它，大约 35 秒就进到关卡，不用每次都看开场动画。所以存档要能在新编译的版本里继续读取，见“还要做的”里的“存档跨版本读取”。
## 做到哪一步

1. ✅ 2026-12-02 SaveBlock U 合并了 Matt-Wood-23/Cemu 的即时存档，并移植到 Fractal 的安卓版：
   - 有 10 个存档格加一个快速格，每格带缩略图。
   - 可以撤销上一次读档。
   - 快速存读档可以绑定快捷键。
2. ✅ 2026-12-02 两个仓库改名为 SaveBlock，云端编译能产出签好名的 APK：SaveBlock U 提交 40c82aa9，SaveBlock NX 提交 cd7165832。
3. ✅ 2026-12-02 SaveBlock U 装到手机上，原版 Fractal 的设置、游戏目录和驱动都复制了过去。《超级马力欧 3D 世界》里测过这些，都正常：
   - 在地图上存档（663 MiB，画面冻结不到 1 秒）。
   - 存档后继续玩，再读档。
   - 重启应用后读档。
4. ✅ 2026-12-02 修复测试中发现的问题，整理成 7 个提交放进 `save-states`（0b392aa6），合并进 `main`（9f49dc85）：
   - 关卡里存档失败：判断线程是否在回调里时出现误判。已改成准确记录每个线程的回调层数。
   - 读档时现在最多再等 0.5 秒，尽量留下撤销快照。
   - 用新版本读旧版本的存档时，进程会退出。已改成存档记录编译版本，版本不同就拒绝读取。
   - 存档对话框里显示操作结果。
   - 存档对话框里加了屏幕存读档按钮的开关。
   - 读档后显卡线程在 `LatteCP_processCommandBuffer` 里访问无效地址：GX2 每个核心的命令写入位置（主机指针）没有存进存档，读档后和恢复的游戏内存对不上。提交 789882f1 把这些写入位置和其他 GX2 主机状态（主核心编号、当前上下文状态地址、分配函数地址）存进存档，存档格式升到 4。
   - 在测试版 dev-53b60eda 上用《超级马力欧 3D 世界》1-1 测过，这些都正常：
     - 屏幕上的 Save 按钮存档（687 MiB）。
     - 游戏画面运行时用屏幕上的 Load 按钮连续读档 5 次，每次都回到存档位置，没有崩溃。
     - 撤销读档。
     - 关掉屏幕存读档按钮的开关后，按钮从画面上消失，重启应用后仍然关着。
     - 重启应用后读档。
     - 读格式 3 的旧存档时拒绝读取，并说明版本不同。
5. ✅ 2026-12-02 两个仓库转到组织 `saveblockemu` 下，签名密钥跟着仓库一起转了过来。新包名推送到主线：SaveBlock U 提交 ea594a0a，SaveBlock NX 提交 3a5af3938。
6. ✅ 2026-12-02 图标定稿：[saveblock/saveblock-logo.png](saveblock/saveblock-logo.png)，32×32 格的像素画，深靛蓝底上一块带厚度的橙色方块，正面是回转箭头和时钟指针。由 [saveblock/make_logo.py](saveblock/make_logo.py) 画出来，已经是组织的头像。组织名改成了 `SaveBlockEmu`，两个仓库都离开了分支网络，成为独立仓库。两个应用的新包名都编译成功（SaveBlock U 这次从头编译第三方库，用了 38 分钟）。
7. ✅ 2026-12-02 简体中文：
   - SaveBlock U：Fractal 安卓界面的 1,204 句和即时存档界面的 30 句全部翻成简体中文（[translations/zh/fractal.po](../src/android/app/src/main/assets/translations/zh/fractal.po)，提交 77750405）。设置里能选“简体中文”，手机语言是中文时第一次打开就用中文。Cemu 核心部分的文字用上游自带的中文。云端编译通过，APK（dev-5f0f4620）里有 `assets/translations/zh/` 下的 `fractal.po` 和 `cemu.po`。
   - SaveBlock NX：Eden 的简体中文本来就是全的，需要翻译的 1,133 句都有；另外 142 句是应用名、网址这类不需要翻译的文字。Eden 跟随手机的系统语言显示中文。
8. ✅ 2026-12-02 两个应用里的全部标志换成我们的图标：SaveBlock U 提交 d54f9326，SaveBlock NX 提交 fc5336d8d。装到手机上看过，这些都正常：两个桌面图标（缩在安全区域里，右下角的主机小图完整）；系统启动画面；SaveBlock U 的启动动画（像素格拼成方块，再出现“SAVEBLOCK U”），游戏库和游戏菜单左上角的标志。SaveBlock NX 的关于页面和通知栏图标还没在手机上看（应用停在首次设置），安装包里的这几张图都核对过。

## 还要做的

- **个人主页置顶两个仓库**：用户在组织里的成员身份已经公开（2026-12-02），个人主页的 Organizations 里会显示 SaveBlockEmu。个人主页的 Repositories 只列个人账号的仓库，要让两个项目显示在个人主页上，用户在 Overview 页点 Customize your pins，勾选两个仓库（只能在网页上点）。
- **存档跨版本读取**：存档里记着游戏会回头调用的模拟器函数，记的是函数在模拟器程序文件里的位置。每编译一次，位置都会变，所以现在存档只能在制作它的编译版本里读取，常驻存档也就每个新版都要重做。改成按函数的名字记录。做完是这样：只改界面、图标、屏幕按键、命令通道的新版本，都能读旧版本的存档；改了模拟器核心的版本（HLE 函数表、模块布局、存档格式变了）仍然拒绝读取并说明原因。然后在格 1 做常驻存档，之后的新版直接读它。

- **快捷键存读档**：需要实体手柄才能测：adb 模拟的按键会被当成非手柄按键过滤掉。快捷键和屏幕按钮调用同一段存读档代码，只剩组合键识别没测。
- **一眼看出是安卓应用**：两个仓库的 README 标题下面紧接一行写明是安卓应用，加 Android 标记；仓库简介以“Android”开头；加主题标签 android、emulator、save-states，以及 wii-u 或 nintendo-switch。
- **另外三个 Wii U 游戏**：NES Remix、Nintendo Land、Super Mario Maker 都能在玩的过程中存档、读档。
- **v1 发布**：写 `docs/saveblock/RELEASE_NOTES.md`，打 `v1` 标签，Releases 里出现 APK。
- **agent-control**：两个应用都提供 adb 命令通道（只接受 adb 调用的 ContentProvider），覆盖应用里的一切操作。电脑端有 `saveblock` 命令行脚本、命令说明和 skill。存档测试写成脚本，在真手机上运行。Eden 加载速度测试（比较 NSZ 和 NSP）也用这套命令完成。命令包括：
  - 查询状态。
  - 首次设置向导的每一步，包括授予权限：命令告诉 agent 还缺哪些权限，agent 用 adb 授予。
  - 启动、暂停、退出游戏。
  - 存档、读档、撤销读档、删除存档。
  - 导出、导入存档文件（存档目录归应用所有，adb 读不到），用来把常驻存档备份到电脑。
  - 按帧写入虚拟手柄的按键。
  - 只截游戏画面。
  - 读写设置。
  - 读日志。
  - 导入导出按键布局。
- **flat-overlay**：屏幕按键改成 Lemuroid 那样的扁平样式。颜色和透明度可以自定义，布局能导入导出成文件，像 RetroArch 那样。两个应用都做。
- **SaveBlock NX 的即时存档**：Eden 是完整的系统内核模拟，没有现成的参考代码，从设计开始做。

## 要用户定的

- **README 里写不写 agent 命令通道**：
  - 建议：写。应用界面里看不到这个通道，README 是别人发现它的唯一地方；用 AI agent 或测试脚本操作模拟器的人用得上，这也是这个项目和别的模拟器不一样的地方。命令通道做好以后，在两个 README 里加一小节，说明能做什么，并链接到命令说明。
  - 等这一条的原因：这是用户的取舍。

- **要不要大改界面**：用户提出界面要大重构。
  - 建议：现在不做。Fractal 的作者这两周 305 个提交里有 108 个改安卓界面，大改会和每次上游合并大面积冲突；而且关卡里的即时存档还没测通。用户不满意的地方列出来，在功能分支里逐处改。
  - 等这一条的原因：这是用户的取舍。


- **连接手机的方法**：手机锁屏时会关掉无线调试，Wi-Fi 也不稳定。建议：
  - Mac 通过局域网 SSH 连到手机的 Termux（已经能连），在 Termux 里执行 `settings put global adb_wifi_enabled 1` 打开无线调试，再找出端口用 adb 连上。Termux 的安装包里申请了修改系统安全设置的权限（WRITE_SECURE_SETTINGS），现在没有授予；用 adb 执行一次 `pm grant com.termux android.permission.WRITE_SECURE_SETTINGS` 就授予了，手机重启后仍然有效。这一步还没在手机上试过。
  - 在 Termux 里以"用户态"模式运行 Tailscale，这样手机只有流量时 Mac 也能连上。它不占安卓的 VPN 位置，不会和 Clash 冲突。这一步还没在手机上验证过。
  - 等这一条的原因：授予这个权限是修改手机的安全设置，授予后，Termux 和在 Termux 里运行的任何程序都能改系统的安全设置，要用户同意。Tailscale 要用户注册账号，并在 Mac 上装 Tailscale。
