# SaveBlock U 命令通道

agent 不点屏幕也能完成应用里的一切操作：电脑通过 adb 给应用发命令，每条命令都返回明确的结果。应用界面里不为它加任何东西。

## 怎么调用

电脑上用 `tools/saveblock.py`（Python 脚本）：

```bash
python3 tools/saveblock.py status
python3 tools/saveblock.py save 1
python3 tools/saveblock.py screenshot shot.png
```

设备由环境变量 `ANDROID_SERIAL` 指定，和 adb 一样；adb 不在 PATH 里时用环境变量 `ADB` 指定它的路径。结果打印成 JSON，命令被拒绝时脚本的退出码是 1。

脚本底下是 adb 的 `content` 命令：

```bash
adb shell content read --uri 'content://io.github.saveblockemu.u.agent.game/save?slot=1'
```

- 每条命令是一个地址：`content://<应用包名>.agent/<命令>?<参数>`。`read` 把结果打印出来：JSON 文本，截图是 PNG 数据。
- 两个地址：`<包名>.agent` 管应用本身，在应用的主进程里处理；`<包名>.agent.game` 管正在运行的游戏，在游戏的进程（`:EmulationProcess`）里处理。脚本自己选地址。没有游戏在运行时，脚本不会去调用 `.agent.game`，免得凭空拉起一个游戏进程。
- 只接受 adb shell（用户编号 2000）和 root 的调用，手机上别的应用调用会被拒绝。
- 要传给应用的文件，先放进应用的外部文件目录 `/sdcard/Android/data/<包名>/files/agent-uploads/`，之后的命令用 `upload=<文件名>` 引用它；应用用完就删掉。adb 能写这个目录，应用能读它，传文件时不需要应用开着。放的方法：`adb push` 到 `/data/local/tmp/`，再在手机上 `cp` 过去，`chmod 644`。直接 `adb push` 进这个目录会在改文件所有者时失败（应用目录是用 adb 建的时候）。
- 结果：成功是 `{"ok": true, ...}`；命令照规则被拒绝（比如存档格是空的、存档版本不对）是 `{"ok": false, "error": "原因"}`。程序本身出错不包装，直接以异常结束，adb 会打印出来。

## 命令

### 应用

| 命令 | 参数 | 做什么 |
|---|---|---|
| `status` | | 应用版本；有没有游戏在运行 |
| `log` | `lines`（默认 200） | 模拟器日志 `log.txt` 的最后几行。这个文件归应用所有，adb 自己读不到 |
| `games` | | 游戏库里的游戏：名字、title id、文件路径、版本、玩了多久 |
| `games-path-add` / `games-path-remove` | `path` | 添加、去掉游戏目录，然后重新扫描游戏库 |
| `settings` | | 全部设置：`app` 是应用自己的设置（界面、屏幕按键布局、快捷键、性能信息），`emulator` 是模拟器的设置（settings.xml） |
| `set` | `scope=app`、`json` | 把 `json` 里的字段合并进应用设置，没写的字段不变；字段名写错会报错 |
| `set` | `scope=emulator`、`key`、`value` | 改一项模拟器设置，`key` 用 `settings` 里列出的名字 |
| `setup` | | 首次设置向导的状态：是否完成、语言、游戏目录、有没有 keys.txt，以及权限和授予它的 adb 命令 |
| `setup-done` | | 把首次设置向导标记为已完成 |
| `files` | `path`（默认数据目录本身） | 列出模拟器数据目录里的文件 |
| `file-export` | `path` | 原样输出数据目录里的一个文件 |
| `file-import` | `path`、`upload` | 把传进来的文件放到数据目录里的 `path`，比如 `keys.txt`、存档文件 |
| `packs` | | 全部图形包：编号、路径、是否打开、适用的游戏 |
| `pack` | `id` | 一个图形包的名字、说明、是否打开、各类预设 |
| `pack-set` | `id`、`active` | 打开、关闭一个图形包 |
| `pack-preset` | `id`、`category`（没有分类时为空）、`preset` | 选一个预设 |
| `packs-download` | | 下载或更新图形包，等下载完再返回 |
| `drivers` | | 已安装的显卡驱动和正在用的驱动 |
| `driver-install` | `upload` | 安装传进来的驱动包（zip） |
| `driver-select` | `path`（不带就是系统驱动） | 选用一个驱动 |

图形包和驱动的改动，正在运行的游戏要重启后才用上。

脚本还把几件事合成了一条命令：
- `launch <游戏文件路径>`：用 `am start` 打开游戏界面，再等游戏画面出现。应用从后台打开界面会被安卓拦住，所以这一步不经过命令通道。
- `layout-export <文件>` / `layout-import <文件>`：屏幕按键布局，就是应用设置里的 `inputOverlaySettings`。
- `state-export <格> <文件>` / `state-import <格> <文件>`：先用 `states` 查出存档文件的位置，再导出、导入。导入后用 `states` 看它能不能读。
- `file-import`、`driver-install`：先按上面的方法传文件，再引用。

### 游戏

| 命令 | 参数 | 做什么 |
|---|---|---|
| `game` | | 游戏名、title id、帧率、是否暂停 |
| `pause` / `resume` | | 暂停、继续 |
| `exit` | | 退出游戏，回到游戏库 |
| `states` | | 全部存档格：时间、能不能读、不能读的原因、存档文件在数据目录里的位置 |
| `save` | `slot`（0 是快速存档格） | 存档 |
| `load` | `slot` | 读档 |
| `undo` | | 撤销上一次读档 |
| `delete` | `slot` | 删除存档 |
| `screenshot` | | 只截游戏画面（TV 画面），PNG |
| `input` | `script` | 按帧输入，见下 |

游戏画出第一帧之前还在加载，`states`、`save`、`load`、`undo`、`delete` 被拒绝，原因是游戏还在启动。脚本的 `launch` 等游戏开始出画面才返回，之后就能用。

### 按帧输入

`input` 的脚本是一串用空格隔开的步骤，每一步写“按住什么*多少帧”：

```bash
python3 tools/saveblock.py input 'A*2 _*30 LRIGHT+B*60 TOUCH(0.5,0.5)*10'
```

- `_` 表示什么都不按。
- 按键：`A B X Y L R ZL ZR PLUS MINUS UP DOWN LEFT RIGHT`，摇杆推到底：`LUP LDOWN LLEFT LRIGHT RUP RDOWN RLEFT RRIGHT`（`LUP+LRIGHT` 是斜方向），摇杆任意位置：`LS(x,y)`、`RS(x,y)`（-1 到 1）。
- GamePad 触屏：`TOUCH(x,y)`，从屏幕左上角算，0 到 1。
- 多个同时按用 `+` 连起来。
- “一帧”是游戏读一次 GamePad：游戏每画一帧读一次，所以按帧数算的输入在快慢不同的设备上效果一样。
- 命令等脚本执行完才返回，返回执行了多少帧。游戏暂停时不读 GamePad，这时命令直接被拒绝。等待的时间按每秒 15 帧算再加 10 秒，到时没读完的部分丢掉，命令被拒绝并说明读了多少帧。
- 脚本执行时，屏幕按键和实体手柄的输入照常叠加。
