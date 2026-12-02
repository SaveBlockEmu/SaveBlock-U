import argparse
import json
import os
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


def read(authority, command, **params):
    # exec-out 原样传回数据，截图的 PNG 不会被终端改坏
    query = urllib.parse.urlencode({k: v for k, v in params.items() if v is not None})
    uri = f"content://{authority}/{command}" + (f"?{query}" if query else "")
    result = subprocess.run([ADB, "exec-out", "content", "read", "--uri", f"'{uri}'"], capture_output=True, check=True)
    return result.stdout


def call(authority, command, **params):
    out = read(authority, command, **params)
    try:
        return json.loads(out)
    except json.JSONDecodeError:
        # 应用里抛出的异常由 content 命令打印成文本，原样报告
        sys.exit(out.decode(errors="replace").strip())


def game_running():
    return call(APP, "status")["gameRunning"]


def call_game(command, **params):
    # 没有游戏在运行时不碰游戏那一半，免得凭空拉起游戏进程
    if not game_running():
        return {"ok": False, "error": "no game is running"}
    return call(GAME, command, **params)


def screenshot(path):
    if not game_running():
        return {"ok": False, "error": "no game is running"}
    data = read(GAME, "screenshot")
    if data.startswith(b"{"):
        return json.loads(data)
    if not data.startswith(b"\x89PNG"):
        sys.exit(data.decode(errors="replace").strip())
    with open(path, "wb") as f:
        f.write(data)
    return {"ok": True, "file": path, "bytes": len(data)}


def launch(path):
    # 应用从后台打开界面会被安卓拦住，所以由 adb 直接打开游戏界面
    subprocess.run([ADB, "shell", "am", "start", "-n", f"{PACKAGE}/dev.dfd.fractal.emulation.EmulationActivity",
                    "--es", f"{PACKAGE}.LaunchPath", f"'{path}'"], check=True, capture_output=True)
    deadline = time.monotonic() + LAUNCH_TIMEOUT_S
    while time.monotonic() < deadline:
        if game_running():
            game = call(GAME, "game")
            if game["ok"]:
                return game
        time.sleep(1)
    return {"ok": False, "error": f"the game did not start within {LAUNCH_TIMEOUT_S} s"}


def main():
    parser = argparse.ArgumentParser(description="SaveBlock U agent channel")
    sub = parser.add_subparsers(dest="command", required=True)
    sub.add_parser("status")
    sub.add_parser("log").add_argument("lines", nargs="?", type=int)
    sub.add_parser("launch").add_argument("path")
    for name in ("game", "pause", "resume", "exit", "states", "undo"):
        sub.add_parser(name)
    for name in ("save", "load", "delete"):
        sub.add_parser(name).add_argument("slot", type=int)
    sub.add_parser("screenshot").add_argument("file")
    sub.add_parser("input").add_argument("script")
    args = parser.parse_args()

    if args.command == "status":
        result = call(APP, "status")
    elif args.command == "log":
        result = call(APP, "log", lines=args.lines)
    elif args.command == "launch":
        result = launch(args.path)
    elif args.command == "screenshot":
        result = screenshot(args.file)
    elif args.command in ("save", "load", "delete"):
        result = call_game(args.command, slot=args.slot)
    elif args.command == "input":
        result = call_game("input", script=args.script)
    else:
        result = call_game(args.command)

    print(json.dumps(result, ensure_ascii=False, indent=2))
    sys.exit(0 if result["ok"] else 1)


if __name__ == "__main__":
    main()
