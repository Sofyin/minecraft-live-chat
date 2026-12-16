"""Entry point Python Bridge.

Pakai:
  python main.py              # sambung ke semua sumber yang aktif (config.json / pengaturan mod)
  python main.py --simulate   # kirim komentar, gift, like, lagu palsu (untuk tes mod tanpa LIVE)
  python main.py --print-only # sama seperti biasa, tetapi cetak juga setiap pesan ke terminal
Set LIVECHAT_DEBUG=1 untuk log rinci (termasuk pesan mentah Saweria).
"""
import argparse
import asyncio
import json
import logging
import os
import random
import sys
from pathlib import Path

import paths
from event_handler import EventHandler
from source_manager import SourceManager
from websocket_server import BridgeServer

logging.basicConfig(level=logging.DEBUG if os.environ.get("LIVECHAT_DEBUG") else logging.INFO,
                    format="%(asctime)s %(name)s: %(message)s")
log = logging.getLogger("bridge")


async def simulate(handler):
    """Meniru beberapa platform sekaligus."""
    comments = [
        ("tiktok", "budi", "Budi", "Halo bang!", False),
        ("youtube", "rian", "Rian", "Semangat terus!", False),
        ("twitch", "sofyan", "Sofyan", "Ada zombie di kanan!", False),
        ("tiktok", "yanzzx", "Yanzzx", "BANG AWASSS! ada BAHAYA di belakang", False),
        ("twitch", "dika", "Dika", "Coba masuk gua!", False),
        ("youtube", "member1", "Member Satu", "Main apa hari ini?", True),
        ("tiktok", "stopper", "Stopper", "bus stoppers lewat", False),  # tidak boleh memicu 'STOP'
    ]
    songs = [("Lagu Contoh", "Artis Contoh"), ("Judul Lagu Yang Sangat Panjang Sekali", "Band Fiktif"),
             ("Another Song", "Some Artist")]
    for p in ("tiktok", "youtube", "twitch", "saweria", "spotify"):
        await handler.on_status(p, "connected", "SIMULASI")
    i, song, played = 0, 0, 0
    await handler.on_nowplaying({"playing": True, "title": songs[0][0], "artist": songs[0][1],
                                 "album": "", "progress_ms": 0, "duration_ms": 180000})
    while True:
        await asyncio.sleep(random.uniform(0.5, 2.0))
        plat, uid, nick, text, member = comments[i % len(comments)]
        i += 1
        await handler.on_comment(plat, uid, nick, f"{text} #{i}", member)
        await handler.on_like("tiktok", random.randint(1, 15), i * 20)
        if i % 8 == 0:
            gift, coins = random.choice([("Rose", 1), ("Finger Heart", 5), ("Doughnut", 30),
                                         ("Galaxy", 200), ("Lion", 600)])
            await handler.on_gift("tiktok", "gifter", "Gifter", gift, 1, coins)
        if i % 13 == 0:
            await handler.on_gift("saweria", "donatur", "Donatur", "Donation", 1, 25,
                                  amount_text="Rp 25.000", note="Semangat streamnya!", amount=25000,
                                  media_url="https://img.youtube.com/vi/dQw4w9WgXcQ/hqdefault.jpg",
                                  media_kind="youtube", media_src="https://www.youtube.com/watch?v=dQw4w9WgXcQ")
        if i % 11 == 0:
            await handler.on_follow("tiktok", f"new{i}", f"Follower{i}")
        if i % 17 == 0:
            await handler.on_subscribe("twitch", f"sub{i}", f"Sub{i}")
        if i % 20 == 0:
            song += 1
            t = songs[song % len(songs)]
            await handler.on_nowplaying({"playing": True, "title": t[0], "artist": t[1], "album": "",
                                         "progress_ms": 0, "duration_ms": 200000})


def load_config(path: str) -> dict:
    config = json.loads(Path(path).read_text(encoding="utf-8"))
    # kompatibel dengan config.json lama yang memakai "tiktok_username"
    old = config.get("tiktok_username")
    if old and not config.get("tiktok", {}).get("username"):
        config.setdefault("tiktok", {}).update({"enabled": True, "username": old})
    return config


async def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--config", default=str(paths.ensure_config()))
    ap.add_argument("--simulate", action="store_true")
    ap.add_argument("--print-only", action="store_true")
    args = ap.parse_args()

    config = load_config(args.config)
    ws_cfg = config["websocket"]
    holder = {}

    async def on_control(msg):
        if "manager" in holder:
            await holder["manager"].apply(msg)

    server = BridgeServer(ws_cfg["host"], ws_cfg["port"], ws_cfg.get("token", ""), on_control)

    async def broadcast(payload):
        if args.print_only or args.simulate:
            print(json.dumps(payload, ensure_ascii=False))
        await server.broadcast(payload)

    handler = EventHandler(config, broadcast)
    tasks = [asyncio.create_task(server.serve())]
    if args.simulate:
        tasks.append(asyncio.create_task(simulate(handler)))
    else:
        holder["manager"] = SourceManager(config, handler)
        await holder["manager"].apply(None)  # sumber dari config.json; mod bisa menimpanya
    await asyncio.gather(*tasks)


def _run():
    if "--spotify-auth" in sys.argv:  # izin Spotify (mode API): LiveChatBridge.exe --spotify-auth --client-id ID --save
        sys.argv.remove("--spotify-auth")
        import spotify_auth
        spotify_auth.main()
        return
    asyncio.run(main())


if __name__ == "__main__":
    try:
        import bundled_modules  # noqa: F401  (hanya agar PyInstaller membungkus semua sumber)
    except ImportError:
        pass
    try:
        _run()
    except KeyboardInterrupt:
        sys.exit(0)
    except SystemExit:
        raise
    except Exception:
        import traceback
        traceback.print_exc()
        if paths.frozen():  # jendela exe tidak langsung tertutup agar galatnya terbaca
            input("\nTerjadi galat. Tekan Enter untuk menutup...")
        sys.exit(1)
