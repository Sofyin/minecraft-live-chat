"""Sumber TikTok LIVE lewat library TikTokLive (tidak resmi, butuh >=6.0)."""
import asyncio
import logging

from TikTokLive import TikTokLiveClient
from TikTokLive.events import CommentEvent, ConnectEvent, DisconnectEvent, FollowEvent, GiftEvent, LiveEndEvent

try:  # tidak semua versi punya event ini
    from TikTokLive.events import SubscribeEvent
except ImportError:  # pragma: no cover
    SubscribeEvent = None
try:
    from TikTokLive.events import LikeEvent
except ImportError:  # pragma: no cover
    LikeEvent = None

log = logging.getLogger("bridge.tiktok")
PLATFORM = "tiktok"


def _user_fields(user):
    username = getattr(user, "unique_id", None) or getattr(user, "uniqueId", None) or "unknown"
    nickname = getattr(user, "nickname", None) or username
    return str(username), str(nickname)


def _is_member(user) -> bool:
    """Deteksi status member/subscriber. Nama atribut bisa berubah antar versi TikTokLive."""
    for attr in ("is_subscriber", "is_member", "is_subscribed"):
        if getattr(user, attr, False):
            return True
    return False


def _build_client(username: str, handler) -> TikTokLiveClient:
    client = TikTokLiveClient(unique_id="@" + username.lstrip("@"))

    @client.on(ConnectEvent)
    async def _connect(event):
        await handler.on_status(PLATFORM, "connected", f"room {getattr(client, 'room_id', '')}")

    @client.on(CommentEvent)
    async def _comment(event):
        u, n = _user_fields(event.user)
        await handler.on_comment(PLATFORM, u, n, event.comment, _is_member(event.user))

    @client.on(GiftEvent)
    async def _gift(event):
        # Gift beruntun: kirim hanya saat streak selesai
        if event.gift.streakable and event.streaking:
            return
        count = max(1, getattr(event, "repeat_count", 1) or 1)
        coins = (getattr(event.gift, "diamond_count", 0) or 0) * count
        u, n = _user_fields(event.user)
        await handler.on_gift(PLATFORM, u, n, event.gift.name, count, coins)

    @client.on(FollowEvent)
    async def _follow(event):
        u, n = _user_fields(event.user)
        await handler.on_follow(PLATFORM, u, n)

    if SubscribeEvent is not None:
        @client.on(SubscribeEvent)
        async def _sub(event):
            u, n = _user_fields(event.user)
            await handler.on_subscribe(PLATFORM, u, n)

    if LikeEvent is not None:
        @client.on(LikeEvent)
        async def _like(event):
            await handler.on_like(PLATFORM, getattr(event, "count", 1) or 1,
                                  getattr(event, "total", 0) or 0)

    @client.on(LiveEndEvent)
    async def _live_end(event):
        await handler.on_status(PLATFORM, "disconnected", "LIVE berakhir")

    @client.on(DisconnectEvent)
    async def _disc(event):
        await handler.on_status(PLATFORM, "disconnected", "koneksi TikTok terputus")

    return client


async def run(cfg: dict, handler):
    """Jalankan klien TikTok dengan reconnect otomatis (exponential backoff)."""
    rc = handler.cfg.get("reconnect", {})
    delay_min, delay_max = rc.get("min_delay_seconds", 3), rc.get("max_delay_seconds", 60)
    delay = delay_min
    while True:
        client = _build_client(cfg["username"], handler)
        try:
            await handler.on_status(PLATFORM, "connecting", cfg["username"])
            task = await client.start()
            await task  # selesai saat koneksi putus
            delay = delay_min
        except asyncio.CancelledError:
            try:
                await client.disconnect()
            except Exception:
                pass
            raise
        except Exception as e:  # user offline, jaringan, dsb.
            log.warning("TikTok gagal/terputus: %s", e)
        await handler.on_status(PLATFORM, "disconnected", f"mencoba lagi dalam {delay}s")
        await asyncio.sleep(delay)
        delay = min(delay * 2, delay_max)
