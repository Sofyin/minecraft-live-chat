"""Sumber YouTube Live.

mode "pytchat" : tanpa kunci API (library pytchat, membaca chat seperti halaman web).
mode "api"     : YouTube Data API v3 dengan API key milikmu sendiri. Kuota harian terbatas
                 (polling dibatasi minimal 5 detik), jadi cocok untuk siaran beberapa jam saja.
Yang tersedia: komentar, Super Chat/Super Sticker (sebagai gift), dan member baru.
"""
import asyncio
import json
import logging
import re
import urllib.error
import urllib.parse
import urllib.request

log = logging.getLogger("bridge.youtube")
PLATFORM = "youtube"
API = "https://www.googleapis.com/youtube/v3"


def extract_video_id(s: str):
    s = (s or "").strip()
    m = re.search(r"(?:v=|youtu\.be/|/live/|/embed/|/shorts/)([A-Za-z0-9_-]{11})", s)
    if m:
        return m.group(1)
    if re.fullmatch(r"[A-Za-z0-9_-]{11}", s):
        return s
    return None


def _http_json(url: str) -> dict:
    req = urllib.request.Request(url, headers={"User-Agent": "livechat-bridge"})
    try:
        with urllib.request.urlopen(req, timeout=15) as r:
            return json.loads(r.read().decode("utf-8"))
    except urllib.error.HTTPError as e:
        body = e.read().decode("utf-8", "ignore")[:300]
        raise RuntimeError(f"YouTube API {e.code}: {body}") from None


def _coins(amount: float, cfg: dict) -> int:
    per = float(cfg.get("units_per_coin", 1) or 1)
    return max(1, int(amount / per)) if amount > 0 else 0


# ---------------- pytchat ----------------
async def _emit_pytchat(c, cfg, handler):
    kind = getattr(c, "type", "textMessage")
    author = c.author
    uid = getattr(author, "channelId", "") or getattr(author, "name", "")
    name = getattr(author, "name", "") or uid
    if kind == "textMessage":
        await handler.on_comment(PLATFORM, uid, name, c.message, bool(getattr(author, "isChatSponsor", False)))
    elif kind in ("superChat", "superSticker"):
        amount = float(getattr(c, "amountValue", 0) or 0)
        text = getattr(c, "amountString", "") or f"{amount}"
        await handler.on_gift(PLATFORM, uid, name, "Super Chat", 1, _coins(amount, cfg),
                              amount_text=text, note=getattr(c, "message", "") or "")
    elif kind == "newSponsor":
        await handler.on_subscribe(PLATFORM, uid, name, "menjadi member")


async def _run_pytchat(cfg, handler, vid):
    import pytchat  # pip install pytchat
    loop = asyncio.get_running_loop()
    chat = await loop.run_in_executor(None, lambda: pytchat.create(video_id=vid, interruptable=False))
    await handler.on_status(PLATFORM, "connected", vid)

    def fetch():
        if not chat.is_alive():
            return None
        return list(chat.get().sync_items())

    try:
        while True:
            items = await loop.run_in_executor(None, fetch)
            if items is None:
                raise RuntimeError("chat YouTube berakhir")
            for c in items:
                await _emit_pytchat(c, cfg, handler)
            await asyncio.sleep(1)
    finally:
        try:
            chat.terminate()
        except Exception:
            pass


# ---------------- Data API ----------------
async def _emit_api(item, cfg, handler):
    sn = item.get("snippet", {})
    au = item.get("authorDetails", {})
    uid = au.get("channelId", "")
    name = au.get("displayName", uid)
    kind = sn.get("type", "")
    if kind == "textMessageEvent":
        await handler.on_comment(PLATFORM, uid, name, sn.get("textMessageDetails", {}).get("messageText", ""),
                                 bool(au.get("isChatSponsor", False)))
    elif kind in ("superChatEvent", "superStickerEvent"):
        d = sn.get("superChatDetails") or sn.get("superStickerDetails") or {}
        amount = float(d.get("amountMicros", 0) or 0) / 1_000_000
        await handler.on_gift(PLATFORM, uid, name, "Super Chat", 1, _coins(amount, cfg),
                              amount_text=d.get("amountDisplayString", ""), note=d.get("userComment", "") or "")
    elif kind in ("newSponsorEvent", "memberMilestoneChatEvent"):
        await handler.on_subscribe(PLATFORM, uid, name, "menjadi member")


async def _run_api(cfg, handler, vid):
    key = urllib.parse.quote(cfg["api_key"])
    details = await asyncio.to_thread(
        _http_json, f"{API}/videos?part=liveStreamingDetails&id={vid}&key={key}")
    items = details.get("items", [])
    chat_id = items[0].get("liveStreamingDetails", {}).get("activeLiveChatId") if items else None
    if not chat_id:
        raise RuntimeError("video ini tidak sedang LIVE atau chat dimatikan")
    await handler.on_status(PLATFORM, "connected", vid)
    page, first = None, True
    while True:
        url = (f"{API}/liveChat/messages?liveChatId={urllib.parse.quote(chat_id)}"
               f"&part=snippet,authorDetails&maxResults=200&key={key}")
        if page:
            url += f"&pageToken={urllib.parse.quote(page)}"
        data = await asyncio.to_thread(_http_json, url)
        page = data.get("nextPageToken")
        if not first:  # halaman pertama = riwayat lama, lewati
            for item in data.get("items", []):
                await _emit_api(item, cfg, handler)
        first = False
        await asyncio.sleep(max(5.0, float(data.get("pollingIntervalMillis", 5000)) / 1000))


async def run(cfg: dict, handler):
    vid = extract_video_id(cfg.get("video", ""))
    rc = handler.cfg.get("reconnect", {})
    delay_min, delay_max = rc.get("min_delay_seconds", 3), rc.get("max_delay_seconds", 60)
    delay = delay_min
    while True:
        try:
            if not vid:
                raise RuntimeError("ID/URL video YouTube tidak valid")
            await handler.on_status(PLATFORM, "connecting", vid)
            if cfg.get("mode") == "api":
                if not cfg.get("api_key"):
                    raise RuntimeError("mode api butuh API key")
                await _run_api(cfg, handler, vid)
            else:
                await _run_pytchat(cfg, handler, vid)
            delay = delay_min
        except asyncio.CancelledError:
            raise
        except Exception as e:
            log.warning("YouTube gagal/terputus: %s", e)
            await handler.on_status(PLATFORM, "disconnected", str(e)[:120])
            await asyncio.sleep(delay)
            delay = min(delay * 2, delay_max)
            continue
        await handler.on_status(PLATFORM, "disconnected", f"mencoba lagi dalam {delay}s")
        await asyncio.sleep(delay)
