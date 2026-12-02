import argparse
import json
import os
import shlex
import subprocess
import sys
import time
import urllib.parse

# 电脑上调用 SaveBlock U 命令通道的脚本，说明见 docs/saveblock/AGENT_CONTROL.md。
# 设备用环境变量 ANDROID_SERIAL 指定；adb 的路径用 ADB 指定，默认在 PATH 里找。

PACKAGE = os.environ.get("SAVEBLOCK_PACKAGE", "io.github.saveblockemu.u")
ADB = os.environ.get("ADB", "adb")
APP = PACKAGE + ".agent"
GAME = PACKAGE + ".agent.game"
LAUNCH_TIMEOUT_S = 120


def uri(authority, command, params):
    query = urllib.parse.urlencode({k: v for k, v in params.items() if v is not None})
    return f"content://{authority}/{command}" + (f"?{query}" if query else "")


def remote(*args):
    # adb 把参数拼成一行交给手机上的 shell：整行自己拼好、每个参数加引号，& 和 ? 才不会被 shell 拆开
    return " ".join(shlex.quote(a) for a in args)


def read(authority, command, **params):
    # exec-out 原样传回数据，PNG 和存档文件不会被终端改坏
    result = subprocess.run([ADB, "exec-out", remote("content", "read", "--uri", uri(authority, command, params))],
                            capture_output=True, check=True)
    return result.stdout


def call(authority, command, **params):
    out = read(authority, command, **params)
    try:
        return json.loads(out)
    except json.JSONDecodeError:
        # 应用里抛出的异常由 content 命令打印成文本，原样报告
        sys.exit(out.decode(errors="replace").strip())


def upload(path):
    # 把本地文件放进应用的外部文件目录，返回它在那里的名字，之后的命令用 upload=<名字> 引用。
    # 先 adb push 到 /data/local/tmp，再在手机上 cp 过去：adb push 写完要改文件的所有者，
    # 应用目录是用 adb 建的（没有 setgid）时这一步不被允许；cp 不改所有者。
    # 复制出的文件属于 shell，给所有人读的权限，应用才能读它
    name = f"{int(time.time() * 1000)}-{os.path.basename(path)}"
    name = "".join(c if c.isalnum() or c in "._-" else "_" for c in name)
    folder = f"/sdcard/Android/data/{PACKAGE}/files/agent-uploads"
    staged = f"/data/local/tmp/{name}"
    subprocess.run([ADB, "push", path, staged], check=True, stdout=subprocess.DEVNULL)
    steps = [remote("mkdir", "-p", folder), remote("cp", staged, f"{folder}/{name}"),
             remote("chmod", "644", f"{folder}/{name}"), remote("rm", staged)]
    subprocess.run([ADB, "shell", " && ".join(steps)], check=True)
    return name


def game_running():
    return call(APP, "status")["gameRunning"]


def call_game(command, **params):
    # 没有游戏在运行时不碰游戏那一半，免得凭空拉起游戏进程
    if not game_running():
        return {"ok": False, "error": "no game is running"}
    return call(GAME, command, **params)


def export_data(data, path):
    if data.startswith(b"{"):
        return json.loads(data)
    with open(path, "wb") as f:
        f.write(data)
    return {"ok": True, "file": path, "bytes": len(data)}


def screenshot(path):
    if not game_running():
        return {"ok": False, "error": "no game is running"}
    data = read(GAME, "screenshot")
    if not data.startswith(b"{") and not data.startswith(b"\x89PNG"):
        sys.exit(data.decode(errors="replace").strip())
    return export_data(data, path)


def slot_file(slot):
    states = call_game("states")
    if not states["ok"]:
        return states
    return next(s["file"] for s in states["slots"] if s["slot"] == slot)


def launch(path):
    # 应用从后台打开界面会被安卓拦住，所以由 adb 直接打开游戏界面
    subprocess.run([ADB, "shell", remote("am", "start", "-n", f"{PACKAGE}/dev.dfd.fractal.emulation.EmulationActivity",
                                         "--es", f"{PACKAGE}.LaunchPath", path)], check=True, capture_output=True)
    deadline = time.monotonic() + LAUNCH_TIMEOUT_S
    while time.monotonic() < deadline:
        if game_running():
            game = call(GAME, "game")
            # 帧率大于 0 说明游戏已经在画画面；在这之前模拟的 CPU 核心可能还没开始运行
            if game["ok"] and game["fps"] > 0:
                return game
        time.sleep(1)
    return {"ok": False, "error": f"the game did not start within {LAUNCH_TIMEOUT_S} s"}


def run(args):
    c = args.command
    if c in ("status", "games", "settings", "setup", "setup-done", "packs", "packs-download", "drivers"):
        return call(APP, c)
    if c == "log":
        return call(APP, "log", lines=args.lines)
    if c in ("games-path-add", "games-path-remove"):
        return call(APP, c, path=args.path)
    if c == "set-app":
        return call(APP, "set", scope="app", json=args.json)
    if c == "set-emulator":
        return call(APP, "set", scope="emulator", key=args.key, value=args.value)
    if c == "files":
        return call(APP, "files", path=args.path)
    if c == "file-export":
        return export_data(read(APP, "file-export", path=args.path), args.file)
    if c == "file-import":
        return call(APP, "file-import", path=args.path, upload=upload(args.file))
    if c == "pack":
        return call(APP, "pack", id=args.id)
    if c == "pack-set":
        return call(APP, "pack-set", id=args.id, active=args.active)
    if c == "pack-preset":
        return call(APP, "pack-preset", id=args.id, category=args.category, preset=args.preset)
    if c == "driver-install":
        return call(APP, "driver-install", upload=upload(args.file))
    if c == "driver-select":
        return call(APP, "driver-select", path=args.path)
    if c == "layout-export":
        settings = call(APP, "settings")
        with open(args.file, "w") as f:
            json.dump(settings["app"]["inputOverlaySettings"], f, ensure_ascii=False, indent=2)
        return {"ok": True, "file": args.file}
    if c == "layout-import":
        with open(args.file) as f:
            layout = json.load(f)
        return call(APP, "set", scope="app", json=json.dumps({"inputOverlaySettings": layout}))
    if c == "launch":
        return launch(args.path)
    if c == "screenshot":
        return screenshot(args.file)
    if c in ("save", "load", "delete"):
        return call_game(c, slot=args.slot)
    if c == "input":
        return call_game("input", script=args.script)
    if c == "state-export":
        path = slot_file(args.slot)
        return path if isinstance(path, dict) else export_data(read(APP, "file-export", path=path), args.file)
    if c == "state-import":
        path = slot_file(args.slot)
        return path if isinstance(path, dict) else call(APP, "file-import", path=path, upload=upload(args.file))
    return call_game(c)


def main():
    parser = argparse.ArgumentParser(description="SaveBlock U agent channel, see docs/saveblock/AGENT_CONTROL.md")
    sub = parser.add_subparsers(dest="command", required=True)
    for name in ("status", "games", "settings", "setup", "setup-done", "packs", "packs-download", "drivers",
                 "game", "pause", "resume", "exit", "states", "undo"):
        sub.add_parser(name)
    sub.add_parser("log").add_argument("lines", nargs="?", type=int)
    for name in ("games-path-add", "games-path-remove", "launch"):
        sub.add_parser(name).add_argument("path")
    sub.add_parser("set-app").add_argument("json")
    p = sub.add_parser("set-emulator")
    p.add_argument("key")
    p.add_argument("value")
    sub.add_parser("files").add_argument("path", nargs="?", default="")
    for name in ("file-export", "file-import"):
        p = sub.add_parser(name)
        p.add_argument("path")
        p.add_argument("file")
    sub.add_parser("pack").add_argument("id")
    p = sub.add_parser("pack-set")
    p.add_argument("id")
    p.add_argument("active", choices=["true", "false"])
    p = sub.add_parser("pack-preset")
    p.add_argument("id")
    p.add_argument("category")
    p.add_argument("preset")
    sub.add_parser("driver-install").add_argument("file")
    sub.add_parser("driver-select").add_argument("path", nargs="?")
    for name in ("layout-export", "layout-import", "screenshot"):
        sub.add_parser(name).add_argument("file")
    for name in ("save", "load", "delete"):
        sub.add_parser(name).add_argument("slot", type=int)
    for name in ("state-export", "state-import"):
        p = sub.add_parser(name)
        p.add_argument("slot", type=int)
        p.add_argument("file")
    sub.add_parser("input").add_argument("script")

    result = run(parser.parse_args())
    print(json.dumps(result, ensure_ascii=False, indent=2))
    sys.exit(0 if result["ok"] else 1)


if __name__ == "__main__":
    main()
