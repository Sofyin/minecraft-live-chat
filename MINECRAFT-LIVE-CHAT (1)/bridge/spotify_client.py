"""Pembaca lagu yang sedang diputar di Spotify, memakai kredensial Spotify milikmu sendiri.

Butuh: Client ID aplikasi Spotify buatanmu dan refresh token (dapatkan dengan spotify_auth.py).
Client secret hanya perlu jika refresh token didapat lewat Authorization Code biasa, bukan PKCE.
"""
import asyncio
import base64
import json
import logging
import time
import urllib.error
import urllib.parse
import urllib.request

log = logging.getLogger("bridge.spotify")
PLATFORM = "spotify"
TOKEN_URL = "https://accounts.spotify.com/api/token"
NOW_URL = "https://api.spotify.com/v1/me/player/currently-playing?additional_types=track,episode"


def refresh_access_token(client_id: str, refresh_token: str, client_secret: str = "") -> dict:
    form = {"grant_type": "refresh_token", "refresh_token": refresh_token}
    headers = {"Content-Type": "application/x-www-form-urlencoded"}
    if client_secret:
        basic = base64.b64encode(f"{client_id}:{client_secret}".encode()).decode()
        headers["Authorization"] = "Basic " + basic
    else:
        form["client_id"] = client_id
    req = urllib.request.Request(TOKEN_URL, data=urllib.parse.urlencode(form).encode(), headers=headers)
    try:
        with urllib.request.urlopen(req, timeout=15) as r:
            return json.loads(r.read().decode())
    except urllib.error.HTTPError as e:
        raise RuntimeError(f"gagal memperbarui token Spotify ({e.code}); buat ulang refresh token") from None


def current_track(access_token: str):
    """Mengembalikan (status_http, json atau None, retry_after_detik)."""
    req = urllib.request.Request(NOW_URL, headers={"Authorization": "Bearer " + access_token})
    try:
        with urllib.request.urlopen(req, timeout=15) as r:
            body = r.read().decode()
            return r.status, (json.loads(body) if body else None), 0
    except urllib.error.HTTPError as e:
        retry = int(e.headers.get("Retry-After", "5") or 5) if e.code == 429 else 0
        return e.code, None, retry


def to_payload(data):
    """Mengubah jawaban Spotify menjadi data nowplaying; None jika tidak ada yang diputar."""
    if not data or not data.get("item"):
        return None
    item = data["item"]
    artists = ", ".join(a.get("name", "") for a in item.get("artists", []) if a.get("name"))
    if not artists:
        artists = (item.get("show") or {}).get("name", "")
    return {
        "playing": bool(data.get("is_playing", False)),
        "title": item.get("name", ""),
        "artist": artists,
        "album": (item.get("album") or {}).get("name", ""),
        "progress_ms": int(data.get("progress_ms") or 0),
        "duration_ms": int(item.get("duration_ms") or 0),
    }


async def run(cfg: dict, handler):
    client_id = cfg["client_id"]
    refresh = cfg["refresh_token"]
    secret = cfg.get("client_secret", "")
    interval = max(2, int(cfg.get("poll_seconds", 4) or 4))
    access, expires = None, 0.0
    last_key, last_sent = None, 0.0
    while True:
        try:
            await handler.on_status(PLATFORM, "connecting", "")
            while True:
                if access is None or time.time() > expires - 30:
                    tok = await asyncio.to_thread(refresh_access_token, client_id, refresh, secret)
                    access = tok["access_token"]
                    expires = time.time() + int(tok.get("expires_in", 3600))
                    refresh = tok.get("refresh_token", refresh)
                status, data, retry = await asyncio.to_thread(current_track, access)
                if status == 401:
                    access = None
                    continue
                if status == 429:
                    await asyncio.sleep(max(retry, interval))
                    continue
                if status >= 400:
                    raise RuntimeError(f"Spotify API {status}")
                payload = to_payload(data) if status == 200 else None
                key = (payload["title"], payload["artist"], payload["playing"]) if payload else None
                now = time.time()
                if key != last_key or (payload and now - last_sent > 15):
                    await handler.on_nowplaying(payload or {"playing": False, "title": "", "artist": "",
                                                            "album": "", "progress_ms": 0, "duration_ms": 0})
                    last_key, last_sent = key, now
                if last_key is not None or key is None:
                    await handler.on_status(PLATFORM, "connected", "")
                await asyncio.sleep(interval)
        except asyncio.CancelledError:
            raise
        except Exception as e:
            log.warning("Spotify gagal: %s", e)
            await handler.on_status(PLATFORM, "disconnected", str(e)[:120])
            access = None
            await asyncio.sleep(15)
