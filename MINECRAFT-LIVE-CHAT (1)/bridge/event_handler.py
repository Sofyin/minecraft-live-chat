"""Mengubah event dari semua platform menjadi pesan JSON standar untuk mod Minecraft."""
import asyncio
import logging
import time

from message_queue import SpamFilter
from priority_manager import PriorityManager

log = logging.getLogger("bridge.events")


class EventHandler:
    def __init__(self, config: dict, broadcast):
        self.cfg = config
        self.broadcast = broadcast  # async callable(dict)
        self.prio = PriorityManager(config.get("priority", {}))
        self.spam = SpamFilter(config.get("spam", {}))
        self._like_pending = 0
        self._like_total = 0
        self._like_platform = "tiktok"
        self._like_task = None

    @staticmethod
    def _base(kind, platform, username, nickname, message, priority):
        return {
            "type": kind,
            "platform": platform,
            "username": username,
            "nickname": nickname,
            "message": message,
            "priority": priority,
            "source": platform,
            "timestamp": int(time.time()),
        }

    @staticmethod
    def _key(platform, username):
        return f"{platform}:{username}"

    async def on_comment(self, platform, username, nickname, text, is_member=False):
        username, nickname = str(username or "unknown"), str(nickname or username or "unknown")
        text = (text or "").strip()
        if not text:
            return
        key = self._key(platform, username)
        priority = self.prio.classify(key, text, is_member)
        if not self.spam.allow(key, text, priority):
            return
        await self.broadcast(self._base("comment", platform, username, nickname, text, priority))

    async def on_gift(self, platform, username, nickname, gift_name, count, coins,
                      amount_text="", note="", amount=0, media_url="", media_kind="", media_src=""):
        """Gift TikTok, bits Twitch, Super Chat YouTube, donasi Saweria."""
        username, nickname = str(username or "unknown"), str(nickname or username or "unknown")
        pcfg = self.cfg.get("priority", {})
        coins = int(coins or 0)
        # donasi uang selalu ditampilkan, berapa pun nilainya
        if coins < pcfg.get("min_gift_coins", 1) and not amount_text:
            return
        self.prio.mark_gifter(self._key(platform, username))
        payload = self._base("gift", platform, username, nickname,
                             f"{gift_name} x{count}" if not amount_text else amount_text, "priority")
        payload.update({"gift_name": gift_name, "count": count, "coins": coins,
                        "amount_text": amount_text, "note": note, "amount": int(amount or 0),
                        "media_url": media_url or "", "media_kind": media_kind or "", "media_src": media_src or ""})
        await self.broadcast(payload)

    async def on_media(self, platform, username, amount_text, note, media_url, media_kind, media_src):
        """Hanya menampilkan media share (tanpa baris chat/gift)."""
        payload = self._base("media", platform, str(username or "unknown"), str(username or "unknown"), amount_text or "", "normal")
        payload.update({"amount_text": amount_text or "", "note": note or "", "media_url": media_url or "",
                        "media_kind": media_kind or "", "media_src": media_src or ""})
        await self.broadcast(payload)

    async def on_web_frame(self, wid, w, h, png_b64):
        await self.broadcast({"type": "web", "id": wid, "w": w, "h": h, "png": png_b64})

    async def on_web_status(self, wid, state, detail=""):
        await self.broadcast({"type": "web_status", "id": wid, "state": state, "detail": detail or ""})

    async def on_follow(self, platform, username, nickname):
        pcfg = self.cfg.get("priority", {})
        if not pcfg.get("follow_notification", True):
            return
        prio = "priority" if pcfg.get("follow_priority", False) else "normal"
        await self.broadcast(self._base("follow", platform, str(username), str(nickname or username),
                                        "mulai mengikuti", prio))

    async def on_subscribe(self, platform, username, nickname, detail="menjadi member"):
        await self.broadcast(self._base("subscribe", platform, str(username), str(nickname or username),
                                        detail or "menjadi member", "priority"))

    async def on_like(self, platform, count, total=0):
        """Like digabung per detik supaya tidak membanjiri mod."""
        self._like_pending += max(1, int(count or 1))
        self._like_total = max(self._like_total, int(total or 0))
        self._like_platform = platform
        if self._like_task is None or self._like_task.done():
            self._like_task = asyncio.create_task(self._flush_likes())

    async def _flush_likes(self):
        await asyncio.sleep(1.0)
        n, self._like_pending = self._like_pending, 0
        if n:
            await self.broadcast({"type": "like", "platform": self._like_platform, "count": n,
                                  "total": self._like_total, "timestamp": int(time.time())})

    async def on_status(self, platform, state: str, detail: str = ""):
        await self.broadcast({"type": "status", "platform": platform, "state": state,
                              "detail": detail, "timestamp": int(time.time())})

    async def on_nowplaying(self, data: dict):
        payload = {"type": "nowplaying", "platform": "spotify", "timestamp": int(time.time())}
        payload.update(data)
        await self.broadcast(payload)
