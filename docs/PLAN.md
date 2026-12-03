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
- 2026-12-02 存档能在别的编译版本里读。读不了时（缺少存档用到的模拟器函数、HLE 环境不同、存档格式太旧），读档被拒绝并说明原因，游戏内存不受影响。
- 2026-12-02 屏幕上的快速存档、读档按钮是可选的，在存档对话框里一键开关。
- 2026-12-02 图标用像素画风格，走"单一主体、几何形、少而纯的颜色、大面积留白、强对比"的路子，不要场景和角色。定稿是回转时钟方块：组织标志是橙色方块；SaveBlock U 是浅蓝方块，SaveBlock NX 是红色方块，右下角是一台带深色描边的像素主机小图，两台都是 14×8 格，尽量少压住方块；深色屏幕上写 4 像素高的白字，字的高度不小于宽度，不显得扁：Wii U 手柄是白色机身、屏幕四周一圈深色边框、左右各两个点，屏幕上写"U"；Switch 是左蓝右红两个手柄夹着黑屏幕，屏幕上写"NX"，字的四周都留 1 格黑屏幕。两个仓库的 README 最上面显示各自的图标（SaveBlock U 的 `docs/saveblock/saveblock-u.png`，SaveBlock NX 的 `docs/saveblock/saveblock-nx.png`）。图标上不写"Wii U""Switch"这些任天堂的商标。
- 2026-12-02 两个应用里凡是代表"这个应用是谁"的标志，都换成我们的图标：桌面图标、应用内的标志、启动动画、启动画面、通知栏图标、电视横幅。"关于"页面里写明基于 Fractal、Cemu、Eden 的文字和链接，以及许可证、版权声明，都保留。这些图都由 `docs/saveblock/make_app_icons.py` 从 `make_logo.py` 的像素图标生成，文件名和函数名沿用原项目的，以后合并上游时少起冲突。
- 2026-12-02 聊天记录不写轮数。
- 2026-12-02 agent 不点屏幕的操作方式覆盖应用里的一切操作，包括首次设置向导的每一步和授予权限。应用界面里不为它专门加任何东西。
- 2026-12-02 测试用常驻存档：《超级马力欧 3D 世界》1-1 的开头存在 SaveBlock U 的存档格 1。测试时启动游戏后直接读它，大约 35 秒就进到关卡，不用每次都看开场动画。所以存档要能在新编译的版本里继续读取，见“做到哪一步”第 12 条。
- 2026-12-02 两个应用的界面里，凡是称呼“这个应用”的地方都叫 SaveBlock U / SaveBlock NX，问题反馈地址是我们自己的仓库（崩溃提示里也是）。界面文字和翻译文件保持上游原样，显示时（SaveBlock U 在翻译函数 `tr` 里）或编译时（SaveBlock NX 生成一份覆盖原文的资源）把名字换掉，合并上游时不起冲突。指 Fractal、Eden 本身的地方保留原名：“关于”页面写明是哪个项目的非官方改版，Eden 主题、Eden 贡献者这类名字不换。截图文件夹和自选数据目录下的子文件夹也用我们的名字，和并排安装的官方版分开。
- 2026-12-02 SaveBlock U 测完就发 `v1`。SaveBlock NX 的 `v1` 等它的即时存档做好再发：没有即时存档的 SaveBlock NX 只是换了包名的 Eden。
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
9. ✅ 2026-12-02 电脑随时能用 adb 连上手机：小应用 ADB Wi-Fi Switch（私有仓库 [Crisply2404/adb-wifi-switch](https://github.com/Crisply2404/adb-wifi-switch)，提交 60b16b9）。
   - Wi-Fi 一断，安卓就关掉无线调试，恢复后不会自己打开；家里的路由器不稳定，这是无线调试常常断开的原因。
   - 小应用常驻一个前台服务监听 Wi-Fi，连上家里的网络就打开无线调试。家里的网络按网段认（192.168.68.0/22）：家里有两台设备分配地址，给的网关不一样（.1 和 .50），网段相同。实测：关掉再打开 Wi-Fi，6 秒后无线调试自动打开。
   - 2026-12-03 家里的 Wi-Fi 断开后 15 秒还没连上任何 Wi-Fi，小应用就让手机连回家里的网络，效果和在设置里点一下一样，之后每 30 秒试一次，30 分钟后不再试。原因：IP 续租（DHCP）失败后系统把家里的网络“暂时停用”，自动连接跳过它，手动点一下才连上。用的是 `WifiManager.enableNetwork(编号, true)`，只对 targetSdk 28 及以下的应用有效，所以小应用的 targetSdk 是 28；读网络编号要定位权限（精确、粗略、后台三项，adb 授予）。实测：用 `cmd wifi connect-network` 让手机去连一个不存在的网络，断开 15 秒后小应用发起连接，2 秒后连回、无线调试打开；系统记录里这次连接来自小应用（uid 10528）。当天真实断线时也连了回来（8:51:46 断开，8:52:06 连回）。
   - Mac 上运行仓库里的 `connect.sh`，打印 adb 设备名：已经连着直接返回；局域网里有手机的无线调试地址就按地址连（电脑上的 adb 有时不会自己连上去）；都没有就通过局域网 SSH 到 Termux，让小应用打开无线调试。实测：无线调试被关掉时 3 秒连上。
   - 手机上的设置：小应用有修改系统安全设置的权限（adb 授予）；“耗电管理”里打开了“允许唤醒前台”和“允许完全后台行为”。ColorOS 会冻结后台应用并清掉它登记的网络通知，所以必须用前台服务。
   - 还没试过：手机重启后服务能不能自己启动。
   - adb 设备名可能是服务名，也可能是 IP:端口，脚本里用 `connect.sh` 打印的名字。
10. ✅ 2026-12-02 一眼看出是安卓应用：两个 README 标题下面紧接一行“An Android app”和 Android 标记；仓库简介以“Android”开头（“Android Wii U emulator with save states (unofficial Fractal build)”，Switch 的同理）；主题标签 android、emulator、save-states，加上 wii-u、wiiu-emulator 或 nintendo-switch、switch-emulator。
11. ✅ 2026-12-02 SaveBlock U 的命令通道：agent 不点屏幕就能完成应用里的操作，合并进 `main`（793ae558）。
   - 命令说明 [saveblock/AGENT_CONTROL.md](saveblock/AGENT_CONTROL.md)，电脑端脚本 `tools/saveblock.py`，skill 是 `saveblock-control`（`~/.agents/skills/saveblock-control/`）。
   - 覆盖：状态、日志、游戏库和游戏目录、全部设置（应用设置按 JSON 合并，模拟器设置按名字）、首次设置向导和权限、数据目录里的文件导入导出、图形包、显卡驱动、屏幕按键布局；游戏的暂停、继续、退出、存档、读档、撤销、删除、存档文件导入导出、只截游戏画面、按帧输入（按住按键、摇杆、触屏若干帧，一帧是游戏读一次 GamePad）。
   - 在手机上跑完了整套测试脚本，全部按预期：读写设置（写错字段名会报错）、布局导出导入、启动游戏、截图、按帧输入、暂停时的输入和写错的输入被拒绝、存档、存档文件导出（160 MB）再导入另一格、读档、撤销、删除。还只用按帧输入从标题画面走进了 1-1。
   - 要传给应用的文件放进应用的外部文件目录（`Android/data/<包名>/files/agent-uploads/`），命令用文件名引用；传文件时不需要应用开着。脚本先 `adb push` 到 `/data/local/tmp/` 再在手机上复制过去，应用目录是用 adb 建的也能用。实测（dev-f786f4e3）：195 MB 的存档导出、导入到格 3、读档成功；小文件导入再导出，内容一致。
12. ✅ 2026-12-02 存档改成按函数符号记录游戏会回头调用的模拟器函数（`save-states` 提交 6f7f1932、09f1c5c3、f99f9c28），合并进 `main`。编译时从带符号的 `libCemuAndroid.so` 里列出参数带 `PPCInterpreter_t` 的函数（普通符号和弱符号），写成安装包里的 `callable_symbols.txt`，现在有 1959 个；存档时把位置换成符号，读档时按新版本的表换回位置。符号也记在存档的文件头里，新版本缺某个函数时，在改动游戏内存之前就拒绝读取并说明原因。存档格式升到 5。格式 4 的旧存档被拒绝并写明原因。
   - 实测：常驻存档用测试版 dev-df6d4360 做；另编一个只用于测试的版本（`wip/xbuild-test`，在重编译器代码里加了一段不执行的代码），1959 个函数的位置全部移动，照样读出了这个存档，游戏以 60 帧继续运行。
13. ✅ 2026-12-02 SaveBlock NX 的命令通道，合并进 SaveBlock NX 的 `master`（2d32ff03d）。命令说明在那个仓库的 `docs/saveblock/AGENT_CONTROL.md`，脚本是那个仓库的 `tools/saveblock.py`，命令名字和 SaveBlock U 一样。
   - 覆盖：状态、日志、游戏库和游戏目录、全部模拟器设置、首次设置（密钥、固件、权限、标记完成）、用户目录里的文件导入导出；游戏的暂停、继续、退出、只截游戏画面、按帧输入（一帧是游戏画完一帧，走屏幕按键用的虚拟手柄）。存档类命令被拒绝并说明还没有即时存档。
   - 实测：用命令通道装了密钥（prod.keys、title.keys）和固件 23.0.1，授予了“所有文件访问”，标记首次设置完成；按 `file://` 路径启动《Captain Toad Treasure Tracker》，截图、暂停、继续、退出正常；按住右摇杆 90 帧镜头转动、松开即停，确认输入按帧送到了游戏。
   - Eden 原来不认 `file://` 启动地址，已在 `GameHelper.getGame` 里补上。
14. ✅ 2026-12-03 装机测试 `wip/v1`，SaveBlock U `dev-6ce79ca5`、SaveBlock NX `dev-d4aff8705b`，测完推送主线。
   - 《超级马力欧 3D 世界》：常驻存档能读，60 帧；新存档、走开、读档回到原处；撤销读档回到读档前。
   - NES Remix：挑战关里暂停 8 秒，TIME 一直停在 22，继续后正常往下走。TIME 每秒约减 1.4，是马力欧系列一格约 0.7 秒的计时，不是时钟问题。
   - Nintendo Land：读档后 3D 场景正常。
   - Super Mario Maker：标题画面、编辑模式、关卡里玩时存档读档，画面都完整。原来读档后 3D 画面全黑：游戏开机时用显卡画一张 8×8×8 的 3D 贴图当调色表，存档跳过了 3D 贴图，读档后这张表从游戏内存重建成全 0，整个画面被调成黑色。现在 3D 贴图按深度一片一片读回、传回（`save-states` 提交 993887bf），存档格式不变。存档时被跳过的显卡贴图会逐张写进日志并说明原因；`perf/tuning.txt` 写 `log_state_textures=1` 时，读回和放回的每张贴图也写进日志。
   - 刚启动游戏时查存档格会给出错误的原因（“CPU 核心数不同”“系统函数不同”，或者显示成空的）：那时 CPU 核心还没开始运行、游戏还在加载系统库。现在游戏画出第一帧之前，存档格显示“游戏还在启动”（`save-states` 提交 9f3ce119），命令通道的存档类命令被拒绝并说明原因；`launch` 等游戏开始出画面才返回。
   - 扁平按键在游戏里显示正常；设置页的“导出布局文件”“导入布局文件”经系统文件对话框导出、导入成功（导入后透明度变成文件里的值），两个应用都测过。SaveBlock NX 的 `set`、`layout-import` 在游戏开着时马上重画屏幕按键（原来要重进游戏才看得到）。
   - 名字和地址：SaveBlock U 的菜单（“About SaveBlock U”“Open SaveBlock U folder”）和“关于”页面（非官方改版说明、两个仓库链接）正确；崩溃提示的两句都经过换名的 `tr`；截图存进 `Pictures/SaveBlock U`。SaveBlock NX 的标题栏、设置里的文字、“关于”页面正确，只剩一个打开本仓库的按钮；横屏和平板用的“关于”布局原来没有改版说明，已补上；说明改成“为加入即时存档而做的非官方改版”（即时存档还没做好）。
   - SaveBlock NX：在游戏库界面点《Captain Toad》，2 秒后游戏开始运行。
15. ✅ 2026-12-03 推送 SaveBlock U 的 `main`（6ce79ca5）和 SaveBlock NX 的 `master`（d4aff8705），发布 [SaveBlock U v1](https://github.com/SaveBlockEmu/SaveBlock-U/releases/tag/v1)：标签 `v1` 在 6ce79ca5，附件 `SaveBlock-U-v1.apk`，说明来自 `docs/saveblock/RELEASE_NOTES.md`。

## 还要做的

- **个人主页置顶两个仓库**：用户在组织里的成员身份已经公开（2026-12-02），个人主页的 Organizations 里会显示 SaveBlockEmu。个人主页的 Repositories 只列个人账号的仓库，要让两个项目显示在个人主页上，用户在 Overview 页点 Customize your pins，勾选两个仓库（只能在网页上点）。
- **快捷键存读档**：需要实体手柄才能测：adb 模拟的按键会被当成非手柄按键过滤掉。快捷键和屏幕按钮调用同一段存读档代码，只剩组合键识别没测。
- **Eden 加载速度测试**：比较同一个游戏 NSZ 和 NSP 的读取时间：在手机上把《Captain Toad》的 NSP 压一份块压缩 NSZ 放进临时文件夹，两种各用命令通道启动两次、交替进行、记到出画面的时间，测完删掉临时文件。卡在 Termux 写不了共享存储，见“要用户定的”。
- **读档后帧率框的文字变成白块**：旧测试版上 Super Mario Maker 读档后见过两次，左上角帧率框的字变成一个个白块；最终版 `dev-6ce79ca5` 上读档几次都没再出现。再出现时记下是哪个游戏、哪次读档。
- **SaveBlock NX 的即时存档**：Eden 模拟整个系统内核，内核对象、系统服务、显卡状态都在主机上，存档要把它们按内容写出来、读档时重新建出来。设计写在那个仓库的 [docs/saveblock/SAVE_STATES_DESIGN.md](https://github.com/SaveBlockEmu/SaveBlock-NX/blob/master/docs/saveblock/SAVE_STATES_DESIGN.md)：存档前让 CPU 核心、服务线程、显卡全部停在能用内核对象描述的位置；显卡改写过的内容先写回游戏内存再存；内核对象按编号互相引用，定时事件按名字记录；游戏打开过却还不支持存档的服务，存档会被拒绝并写明是哪个。还没开始写代码，分支 `save-states`。

## 要用户定的

- **给 Termux 重新授予存储权限**：Termux 的存储权限现在都是 `ignore`（大概被系统的“自动撤销未使用应用的权限”收回了），能读 `/sdcard` 但不能写，在手机上压缩、解压 ROM 和 NSZ 速度测试都做不了。
  - 建议：用 adb 授予 `READ_EXTERNAL_STORAGE`、`WRITE_EXTERNAL_STORAGE`（Termux 的 targetSdk 是 28，这两项就够），并关掉它的“未使用时移除权限”。
  - 等这一条的原因：这是改另一个应用的权限，要用户同意。

- **README 里写不写 agent 命令通道**：
  - 建议：写。应用界面里看不到这个通道，README 是别人发现它的唯一地方；用 AI agent 或测试脚本操作模拟器的人用得上，这也是这个项目和别的模拟器不一样的地方。命令通道做好以后，在两个 README 里加一小节，说明能做什么，并链接到命令说明。
  - 等这一条的原因：这是用户的取舍。

- **要不要大改界面**：用户提出界面要大重构。
  - 建议：现在不做。Fractal 的作者这两周 305 个提交里有 108 个改安卓界面，大改会和每次上游合并大面积冲突；而且关卡里的即时存档还没测通。用户不满意的地方列出来，在功能分支里逐处改。
  - 等这一条的原因：这是用户的取舍。


- **手机只用流量时也能连上**：在 Termux 里以"用户态"模式运行 Tailscale。它不占安卓的 VPN 位置，不会和 Clash 冲突。这一步还没在手机上验证过。
  - 等这一条的原因：要用户注册 Tailscale 账号，并在 Mac 上装 Tailscale。
