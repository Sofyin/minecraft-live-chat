"""Sumber donasi Saweria dari URL overlay/mediashare (memakai stream key di URL).

Catatan: Saweria tidak punya API resmi untuk ini. Alamat WebSocket dan format pesan di bawah
mengikuti library komunitas dan bisa berubah kapan saja. Yang tampil: data donasi (nama,
nominal, pesan) dan, jika ada, gambar/GIF atau thumbnail YouTube dari media share (video tidak diputar). Jalankan bridge dengan LIVECHAT_DEBUG=1 untuk
melihat pesan mentah dari Saweria jika donasi tidak muncul.
"""
import asyncio
import json
import logging
import re
import time
from urllib.parse import urlparse, parse_qs

import websockets

log = logging.getLogger("bridge.saweria")
PLATFORM = "saweria"
URL = "wss://events.saweria.co/stream?streamKey={key}"


def extract_stream_key(s: str):
    s = (s or "").strip()
    if not s:
        return None
    if s.startswith("http"):
        u = urlparse(s)
        q = parse_qs(u.query)
        for name in ("streamKey", "stream_key", "key"):
            if q.get(name):
                return q[name][0]
        seg = u.path.rstrip("/").split("/")[-1]
        return seg if re.fullmatch(r"[A-Za-z0-9_-]{16,}", seg) else None
    return s


def rupiah(amount: float) -> str:
    return "Rp " + f"{int(amount):,}".replace(",", ".")


YT_RE = re.compile(r"(?:https?://)?(?:www\.|m\.|music\.)?(?:youtube\.com/(?:watch\?[^\s\"']*?v=|embed/|shorts/|live/)|youtu\.be/)"
                   r"([A-Za-z0-9_-]{11})")
SKIP_KEYS = ("donator_avatar", "avatar", "profile_picture", "profile", "picture")


def _media_from(x: dict):
    """Cari media share di data donasi. Mengembalikan (url, jenis, src) atau ("", "", "").

    jenis: "image" (gambar/GIF), "youtube" (url = thumbnail), "video" (tanpa pratinjau).
    src = link asli video/halaman (untuk diputar mod via ffmpeg/yt-dlp). Semua nilai teks di data dipindai
    (nama field Saweria tidak pasti); link YouTube di kolom pesan dipakai sebagai cadangan terakhir.
    """
    strings = []  # (key, value)

    def walk(v, key=""):
        if isinstance(v, dict):
            for k, vv in v.items():
                if str(k).lower() in SKIP_KEYS:
                    continue
                walk(vv, str(k).lower())
        elif isinstance(v, list):
            for vv in v:
                walk(vv, key)
        elif isinstance(v, str) and v.strip():
            strings.append((key, v.strip()))

    walk(x)
    main = [(k, v) for k, v in strings if k != "message"]
    msg = [(k, v) for k, v in strings if k == "message"]

    for k, v in main + msg:
        m = YT_RE.search(v)
        if m:
            vid = m.group(1)
            return (f"https://img.youtube.com/vi/{vid}/hqdefault.jpg", "youtube",
                    f"https://www.youtube.com/watch?v={vid}")
        if ("youtube" in k or "video" in k) and re.fullmatch(r"[A-Za-z0-9_-]{11}", v):  # hanya ID video
            return (f"https://img.youtube.com/vi/{v}/hqdefault.jpg", "youtube",
                    f"https://www.youtube.com/watch?v={v}")
    for k, v in main:
        if v.startswith("https://") and v.lower().split("?")[0].endswith((".gif", ".png", ".jpg", ".jpeg", ".webp")):
            return v, "image", ""
    for k, v in main + msg:
        low = v.lower().split("?")[0]
        if v.startswith("https://") and ("tiktok.com" in v.lower() or low.endswith((".mp4", ".webm", ".mov", ".m4v"))):
            return "", "video", v
    return "", "", ""


def parse_donations(raw: str):
    """Mengembalikan daftar dict {name, amount, message, media_url, media_kind} dari satu pesan Saweria."""
    try:
        msg = json.loads(raw)
    except ValueError:
        return []
    items = msg if isinstance(msg, list) else [msg]
    out = []
    for it in items:
        if not isinstance(it, dict):
            continue
        typ = str(it.get("type") or "").lower()
        is_media_event = "media" in typ  # overlay Media Share punya jenis pesan sendiri
        if typ not in ("", "donation", "donations") and not is_media_event:
            continue
        d = it.get("data", it)
        ds = d if isinstance(d, list) else [d]
        for x in ds:
            if not isinstance(x, dict):
                continue
            try:
                amount = float(x.get("amount") or x.get("amount_raw") or 0)
            except (TypeError, ValueError):
                amount = 0
            murl, mkind, msrc = _media_from(x)
            if amount <= 0 and not mkind:
                continue
            name = x.get("donator") or x.get("donator_name") or x.get("name") or "Anonim"
            # event media share (atau tanpa nominal) hanya menampilkan media; donasinya dihitung dari event donasi
            out.append({"name": str(name), "amount": amount, "message": str(x.get("message") or ""),
                        "media_url": murl, "media_kind": mkind, "media_src": msrc,
                        "media_only": is_media_event or amount <= 0})
    return out


async def run(cfg: dict, handler):
    key = extract_stream_key(cfg.get("url", ""))
    per_coin = float(cfg.get("rupiah_per_coin", 1000) or 1000)
    rc = handler.cfg.get("reconnect", {})
    delay_min, delay_max = rc.get("min_delay_seconds", 3), rc.get("max_delay_seconds", 60)
    delay = delay_min
    recent = {}
    while True:
        try:
            if not key:
                raise RuntimeError("stream key tidak ditemukan di URL")
            await handler.on_status(PLATFORM, "connecting", "")
            async with websockets.connect(URL.format(key=key)) as ws:
                await handler.on_status(PLATFORM, "connected", "")
                delay = delay_min
                async for raw in ws:
                    log.debug("saweria raw: %s", raw)
                    for d in parse_donations(str(raw)):
                        if d["media_only"]:
                            sig = d["media_src"] or d["media_url"]
                            now = time.monotonic()
                            if sig and now - recent.get(sig, -999) < 25:
                                continue  # sudah dikirim lewat event donasi
                            recent[sig] = now
                            log.info("Media share dari %s: %s %s", d["name"], d["media_kind"], sig)
                            await handler.on_media(PLATFORM, d["name"], rupiah(d["amount"]) if d["amount"] > 0 else "",
                                                   d["message"], d["media_url"], d["media_kind"], d["media_src"])
                            continue
                        if d["media_kind"]:
                            recent[d["media_src"] or d["media_url"]] = time.monotonic()
                            log.info("Donasi dari %s membawa media: %s %s", d["name"], d["media_kind"], d["media_src"] or d["media_url"])
                        else:
                            log.info("Donasi dari %s tanpa media yang dikenali. Cek LIVECHAT_DEBUG=1 untuk melihat data mentah.", d["name"])
                        coins = max(1, int(d["amount"] / per_coin))
                        await handler.on_gift(PLATFORM, d["name"], d["name"], "Donation", 1, coins,
                                              amount_text=rupiah(d["amount"]), note=d["message"],
                                              amount=int(d["amount"]), media_url=d["media_url"],
                                              media_kind=d["media_kind"], media_src=d["media_src"])
        except asyncio.CancelledError:
            raise
        except Exception as e:
            log.warning("Saweria gagal/terputus: %s", e)
            await handler.on_status(PLATFORM, "disconnected", str(e)[:120])
        await asyncio.sleep(delay)
        delay = min(delay * 2, delay_max)
