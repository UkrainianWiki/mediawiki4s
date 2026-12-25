#!/usr/bin/env python3
"""Starts the popular bot's desktop app and checks that its window opens the bot's page and that the
bot ends with the app, closed or killed.

Usage: check-popular-app.py {the app's executable}

It needs a display (on Linux: xvfb-run -a) and, to close the window, xdotool on Linux and taskkill on
Windows; on macOS the app is only killed. It exits with 1 and says what failed.
"""

import ctypes
import json
import os
import re
import subprocess
import sys
import time
import urllib.error
import urllib.request

BOT = "mediawiki4s-popular-bot"
START_SECONDS = 60
END_SECONDS = 15
WINDOWS = sys.platform == "win32"
LINUX = sys.platform.startswith("linux")


class Failed(Exception):
    pass


def output(*command):
    """What the command prints; lsof and xdotool also fail when they find nothing."""
    done = subprocess.run(command, capture_output=True, text=True, errors="replace")
    return done.stdout


def powershell(query):
    return json.loads(output("powershell", "-NoProfile", "-Command", query) or "[]")


def processes():
    """Every process as (pid, parent's pid, command)."""
    known = list_processes()
    # An empty list would read as "the bot has ended"
    if not any(pid == os.getpid() for pid, _, _ in known):
        raise Failed("the processes cannot be listed")
    return known


def list_processes():
    if WINDOWS:
        query = "Get-CimInstance Win32_Process | Select-Object ProcessId,ParentProcessId,Name"
        rows = powershell(query + " | ConvertTo-Json -Compress")
        return [(p["ProcessId"], p["ParentProcessId"], p["Name"]) for p in rows]
    rows = (line.split(None, 3) for line in output("ps", "-axo", "pid=,ppid=,stat=,args=").splitlines())
    # A zombie has ended; only its parent has not asked yet.
    return [(int(r[0]), int(r[1]), r[3]) for r in rows if len(r) == 4 and not r[2].startswith("Z")]


def bots_under(app):
    """The bot's processes among the app's descendants."""
    known = processes()
    family = {app}
    while True:
        more = {pid for pid, parent, _ in known if parent in family} - family
        if not more:
            break
        family |= more
    return [pid for pid, _, command in known if pid in family and BOT in command and pid != app]


def alive(pid):
    return any(pid == other for other, _, _ in processes())


def connections():
    """Every TCP connection as (local port, remote port, listening, pid or None)."""
    if LINUX:
        inodes = {}
        for pid in filter(str.isdigit, os.listdir("/proc")):
            try:
                for fd in os.listdir(f"/proc/{pid}/fd"):
                    link = os.readlink(f"/proc/{pid}/fd/{fd}")
                    if link.startswith("socket:["):
                        inodes[link[8:-1]] = int(pid)
            except OSError:
                continue
        rows = []
        for table in ("/proc/net/tcp", "/proc/net/tcp6"):
            if not os.path.exists(table):
                continue
            with open(table) as lines:
                for f in (line.split() for line in list(lines)[1:]):
                    port, remote = (int(f[i].rsplit(":", 1)[1], 16) for i in (1, 2))
                    if f[3] in ("0A", "01"):
                        rows.append((port, remote, f[3] == "0A", inodes.get(f[9])))
        return rows
    if WINDOWS:
        pattern = re.compile(r"\s+TCP\s+\S+:(\d+)\s+\S+:(\d+)\s+(\S+)\s+(\d+)")
        found = map(pattern.match, output("netstat", "-ano", "-p", "TCP").splitlines())
        # A listening row's remote port is 0, whatever language the state is written in.
        return [(int(m[1]), int(m[2]), m[2] == "0", int(m[4])) for m in found if m]
    rows, pid, ports = [], None, []
    for line in output("lsof", "-nP", "-iTCP", "-FpnT").splitlines():
        if line[0] == "p":
            pid = int(line[1:])
        elif line[0] == "n":
            ports = [int(port) for port in re.findall(r":(\d+)(?=->|$)", line)]
        elif line == "TST=LISTEN" and ports:
            rows.append((ports[0], 0, True, pid))
        elif line == "TST=ESTABLISHED" and len(ports) == 2:
            rows.append((ports[0], ports[1], False, pid))
    return rows


def until(seconds, what, look):
    """What `look` gives once it gives something."""
    end = time.monotonic() + seconds
    while True:
        found = look()
        if found:
            return found
        if time.monotonic() > end:
            raise Failed(what)
        time.sleep(0.3)


def answers(port):
    """Whether it is the bot's server: it answers 404 to an address without its token."""
    try:
        urllib.request.urlopen(f"http://127.0.0.1:{port}/", timeout=10)
    except urllib.error.HTTPError as refused:
        return refused.code == 404
    except OSError:
        pass
    return False


def check_runtime(bot, folder):
    """The Visual C++ runtime is no part of Windows, but a build machine has it: the bot must take the
    one beside it."""
    modules = powershell(f"ConvertTo-Json -Compress @((Get-Process -Id {bot}).Modules.FileName)")
    # Its files carry their version; msvcp_win.dll is Windows' own
    versioned = re.compile(r"(vcruntime|msvcp|concrt)\d", re.I)
    runtime = [m for m in modules if versioned.match(os.path.basename(m))]
    if not modules:
        raise Failed("the bot's libraries cannot be listed")
    folder = os.path.normcase(os.path.abspath(folder))
    foreign = [m for m in runtime if os.path.normcase(os.path.dirname(m)) != folder]
    if foreign:
        raise Failed("the bot needs libraries that a clean Windows lacks: " + ", ".join(foreign))


def close(app):
    """Asks the window to close, as its close button does."""
    if WINDOWS:
        subprocess.run(["taskkill", "/PID", str(app.pid)], check=True, capture_output=True)
        return
    search = ["xdotool", "search", "--onlyvisible", "--name", "^Popular articles$"]
    windows = output(*search).split()
    if len(windows) != 1:
        raise Failed(f"{len(windows)} windows of the app's name")
    ask_to_close(int(windows[0]))


def ask_to_close(window):
    """Sends WM_DELETE_WINDOW, which the xdotool of Ubuntu 22.04 cannot."""

    class ClientMessage(ctypes.Structure):
        _fields_ = [
            ("type", ctypes.c_int),
            ("serial", ctypes.c_ulong),
            ("send_event", ctypes.c_int),
            ("display", ctypes.c_void_p),
            ("window", ctypes.c_ulong),
            ("message_type", ctypes.c_ulong),
            ("format", ctypes.c_int),
            ("data", ctypes.c_long * 5),
            # The rest of the XEvent union, which is 24 longs
            ("rest", ctypes.c_long * 12),
        ]

    x11 = ctypes.CDLL("libX11.so.6")
    x11.XOpenDisplay.restype = ctypes.c_void_p
    x11.XInternAtom.restype = ctypes.c_ulong
    x11.XInternAtom.argtypes = [ctypes.c_void_p, ctypes.c_char_p, ctypes.c_int]
    message = ctypes.POINTER(ClientMessage)
    x11.XSendEvent.argtypes = [ctypes.c_void_p, ctypes.c_ulong, ctypes.c_int, ctypes.c_long, message]
    x11.XCloseDisplay.argtypes = [ctypes.c_void_p]
    display = x11.XOpenDisplay(None)
    if not display:
        raise Failed("no display")
    protocols, delete = (
        x11.XInternAtom(display, name, 0) for name in (b"WM_PROTOCOLS", b"WM_DELETE_WINDOW")
    )
    client_message = 33
    event = ClientMessage(
        type=client_message, window=window, message_type=protocols, format=32, data=(delete, 0)
    )
    x11.XSendEvent(display, window, 0, 0, ctypes.byref(event))
    x11.XCloseDisplay(display)


def check(program, end):
    app = subprocess.Popen([program])
    bot = None
    try:

        def started():
            if app.poll() is not None:
                raise Failed(f"the app ended by itself with {app.returncode}")
            return bots_under(app.pid)

        bot = until(START_SECONDS, "the app started no bot", started)[0]
        port = until(
            START_SECONDS,
            "the bot serves nothing",
            lambda: [c[0] for c in connections() if c[2] and c[3] == bot],
        )[0]
        # Before this script asks anything itself, so the connection is the window's.
        until(
            START_SECONDS,
            "the window did not open the bot's page",
            lambda: [c for c in connections() if c[1] == port and not c[2]],
        )
        if not answers(port):
            raise Failed("the bot's server does not answer")
        if WINDOWS:
            check_runtime(bot, os.path.dirname(program))
        end(app)
        until(END_SECONDS, "the bot is still running after the app's end", lambda: not alive(bot))
        until(END_SECONDS, "the app is still running", lambda: app.poll() is not None)
    finally:
        if app.poll() is None:
            app.kill()
            app.wait()
        if bot is not None and alive(bot):
            os.kill(bot, 9)


def main():
    if len(sys.argv) != 2:
        sys.exit(__doc__)
    ways = {"killed": lambda app: app.kill()}
    if WINDOWS or LINUX:
        ways["closed"] = close
    for way, end in ways.items():
        try:
            check(os.path.abspath(sys.argv[1]), end)
        except Failed as failed:
            sys.exit(f"{way}: {failed}")
        print(f"{way}: the window opened the bot's page, and the bot ended with the app")


if __name__ == "__main__":
    main()
