"""WebSocket server lokal. Butuh websockets>=13.

Token bersifat opsional: kosong di config.json = tanpa token. Server hanya mendengarkan 127.0.0.1
dan menolak koneksi dari halaman web (header Origin), jadi aman tanpa token untuk pemakaian biasa.
Jika token diisi, mod harus memakai token yang sama persis.

Arah pesan:
  bridge -> mod : comment, gift, follow, subscribe, like, status, nowplaying, media, web, web_status
  mod -> bridge : config (pengaturan sumber: username TikTok, channel Twitch, kunci API, dll.)
"""
import asyncio
import json
import logging
from urllib.parse import urlparse, parse_qs

import websockets

log = logging.getLogger("bridge.ws")

MAX_INCOMING = 20000


class BridgeServer:
    def __init__(self, host: str, port: int, token: str = "", on_control=None):
        self.host, self.port = host, port
        self.token = (token or "").strip()
        self.on_control = on_control  # async callable(dict)
        self.clients = set()
        self.statuses = {}        # platform -> pesan status terakhir
        self.last_nowplaying = None

    async def _handler(self, ws):
        req = getattr(ws, "request", None)
        path = getattr(req, "path", None) or getattr(ws, "path", "") or ""
        headers = getattr(req, "headers", None)

        # Browser selalu mengirim Origin; mod Minecraft tidak. Tolak agar halaman web tak bisa menyadap.
        if headers is not None and headers.get("Origin"):
            log.warning("Koneksi ditolak: berasal dari halaman web (Origin)")
            await ws.close(code=4403, reason="origin not allowed")
            return

        if self.token:
            supplied = parse_qs(urlparse(path).query).get("token", [""])[0].strip()
            if supplied != self.token:
                log.warning("Koneksi ditolak: token salah (samakan token di mod dan config.json, "
                            "atau kosongkan keduanya)")
                await ws.close(code=4401, reason="unauthorized")
                return

        self.clients.add(ws)
        log.info("Mod Minecraft terhubung (%d klien)", len(self.clients))
        try:
            for st in list(self.statuses.values()):
                await ws.send(json.dumps(st, ensure_ascii=False))
            if self.last_nowplaying:
                await ws.send(json.dumps(self.last_nowplaying, ensure_ascii=False))
            async for raw in ws:
                if not isinstance(raw, str) or len(raw) > MAX_INCOMING:
                    continue
                try:
                    msg = json.loads(raw)
                except ValueError:
                    continue
                if isinstance(msg, dict) and msg.get("type") == "config" and self.on_control:
                    asyncio.create_task(self._safe_control(msg))
        except websockets.ConnectionClosed:
            pass
        finally:
            self.clients.discard(ws)
            log.info("Mod Minecraft terputus (%d klien)", len(self.clients))

    async def _safe_control(self, msg):
        try:
            await self.on_control(msg)
        except Exception:  # jangan sampai kesalahan konfigurasi mematikan server
            log.exception("Gagal menerapkan konfigurasi dari mod")

    async def broadcast(self, payload: dict):
        kind = payload.get("type")
        if kind == "status":
            self.statuses[payload.get("platform", "tiktok")] = payload
        elif kind == "nowplaying":
            self.last_nowplaying = payload
        elif kind == "web_status":
            self.statuses["web:" + str(payload.get("id"))] = payload
        if not self.clients:
            return
        data = json.dumps(payload, ensure_ascii=False)
        await asyncio.gather(*(c.send(data) for c in list(self.clients)), return_exceptions=True)

    async def serve(self):
        async with websockets.serve(self._handler, self.host, self.port):
            log.info("WebSocket server aktif di ws://%s:%d (%s)", self.host, self.port,
                     "dengan token" if self.token else "tanpa token")
            await asyncio.Future()  # jalan selamanya
