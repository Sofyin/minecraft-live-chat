"""Sumber Twitch lewat IRC WebSocket anonim (hanya baca, tanpa akun atau API key).

Yang tersedia: komentar, status subscriber, Bits (sebagai gift), dan sub/resub/gift sub (USERNOTICE).
Follow tidak tersedia lewat IRC; itu butuh EventSub dengan OAuth.
"""
import asyncio
import logging
import random
import re

import websockets

log = logging.getLogger("bridge.twitch")
PLATFORM = "twitch"
URL = "wss://irc-ws.chat.twitch.tv:443"

_ESC = {"s": " ", ":": ";", "\\": "\\", "r": "\r", "n": "\n"}


def _unescape(v: str) -> str:
    return re.sub(r"\\(.)", lambda m: _ESC.get(m.group(1), m.group(1)), v)


def parse_irc(line: str):
    """Mengembalikan (tags, prefix, command, params, trailing)."""
    tags = {}
    if line.startswith("@"):
        raw, _, line = line.partition(" ")
        for kv in raw[1:].split(";"):
            k, _, v = kv.partition("=")
            tags[k] = _unescape(v)
    prefix = ""
    if line.startswith(":"):
        prefix, _, line = line[1:].partition(" ")
    trailing = None
    if " :" in line:
        line, _, trailing = line.partition(" :")
    parts = line.split()
    command = parts[0] if parts else ""
    return tags, prefix, command, parts[1:], trailing


def channel_name(s: str) -> str:
    s = (s or "").strip().lower()
    if "twitch.tv/" in s:
        s = s.split("twitch.tv/")[-1]
    return s.strip("/#@ ")


async def handle_line(line: str, ws, handler) -> bool:
    """Memproses satu baris IRC. Mengembalikan True jika server meminta reconnect."""
    tags, prefix, command, params, trailing = parse_irc(line)
    if command == "PING":
        await ws.send("PONG :" + (trailing or "tmi.twitch.tv"))
    elif command == "RECONNECT":
        return True
    elif command == "001":
        await handler.on_status(PLATFORM, "connected", "")
    elif command == "PRIVMSG":
        nick = prefix.split("!")[0]
        display = tags.get("display-name") or nick
        text = trailing or ""
        if text.startswith("\x01ACTION "):
            text = text[8:].rstrip("\x01")
        badges = tags.get("badges", "")
        member = "subscriber/" in badges or "founder/" in badges or tags.get("subscriber") == "1"
        try:
            bits = int(tags.get("bits", "0") or 0)
        except ValueError:
            bits = 0
        if bits > 0:
            await handler.on_gift(PLATFORM, nick, display, "Bits", 1, bits)
        await handler.on_comment(PLATFORM, nick, display, text, member)
    elif command == "USERNOTICE":
        kind = tags.get("msg-id", "")
        login = tags.get("login") or prefix.split("!")[0] or "anonymous"
        display = tags.get("display-name") or login
        if kind in ("sub", "resub", "subgift", "anonsubgift", "submysterygift", "giftpaidupgrade"):
            await handler.on_subscribe(PLATFORM, login, display, tags.get("system-msg") or "menjadi member")
    return False


async def run(cfg: dict, handler):
    channel = channel_name(cfg.get("channel", ""))
    rc = handler.cfg.get("reconnect", {})
    delay_min, delay_max = rc.get("min_delay_seconds", 3), rc.get("max_delay_seconds", 60)
    delay = delay_min
    while True:
        try:
            await handler.on_status(PLATFORM, "connecting", channel)
            async with websockets.connect(URL) as ws:
                await ws.send("CAP REQ :twitch.tv/tags twitch.tv/commands")
                await ws.send("PASS SCHMOOPIIE")
                await ws.send(f"NICK justinfan{random.randint(10000, 99999)}")
                await ws.send(f"JOIN #{channel}")
                delay = delay_min
                async for raw in ws:
                    reconnect = False
                    for line in str(raw).split("\r\n"):
                        if line and await handle_line(line, ws, handler):
                            reconnect = True
                    if reconnect:
                        break
        except asyncio.CancelledError:
            raise
        except Exception as e:
            log.warning("Twitch gagal/terputus: %s", e)
        await handler.on_status(PLATFORM, "disconnected", f"mencoba lagi dalam {delay}s")
        await asyncio.sleep(delay)
        delay = min(delay * 2, delay_max)
