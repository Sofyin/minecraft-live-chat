"""Mengelola semua sumber (TikTok, YouTube, Twitch, donasi, Spotify, widget web).

Pengaturan dasar dari config.json; pengaturan yang dikirim mod menimpanya (kolom teks kosong dari
mod diabaikan, jadi nilai di config.json tetap dipakai). Sumber dijalankan ulang hanya jika
pengaturannya berubah.
"""
import asyncio
import importlib
import json
import logging

log = logging.getLogger("bridge.sources")

# nama -> (modul, kolom wajib)
SOURCES = {
    "tiktok": ("tiktok_client", ("username",)),
    "youtube": ("youtube_client", ("video",)),
    "twitch": ("twitch_client", ("channel",)),
    "donation": ("donation_client", ("urls",)),
    "spotify": ("spotify_client", ("client_id", "refresh_token")),
    "web": ("web_capture", ("items",)),
}


class SourceManager:
    def __init__(self, base_config: dict, handler):
        self.base = base_config
        self.handler = handler
        self.running = {}  # nama -> (snapshot, task)

    def _merged(self, name, override):
        cfg = dict(self.base.get(name, {}))
        for k, v in (override or {}).items():
            if v is None or (isinstance(v, str) and not v.strip()):
                continue
            if isinstance(v, list):
                v = [x.strip() if isinstance(x, str) else x for x in v
                     if isinstance(x, dict) or (isinstance(x, str) and x.strip())]
                if not v and not override.get("enabled"):
                    continue
            cfg[k] = v.strip() if isinstance(v, str) else v
        return cfg

    @staticmethod
    def _spec(name, cfg):
        """Modul dan kolom wajib; Spotify memakai pembaca lokal (tanpa API) kecuali mode "api"."""
        modname, required = SOURCES[name]
        if name == "spotify" and str(cfg.get("mode", "local")).lower() != "api":
            return "spotify_local", ()
        return modname, required

    async def _stop(self, name):
        entry = self.running.pop(name, None)
        if entry:
            entry[1].cancel()
            try:
                await entry[1]
            except (asyncio.CancelledError, Exception):
                pass

    async def _runner(self, name, module, cfg):
        try:
            await module.run(cfg, self.handler)
        except asyncio.CancelledError:
            raise
        except Exception as e:
            log.exception("Sumber %s berhenti: %s", name, e)
            await self.handler.on_status(name, "disconnected", str(e)[:120])

    async def apply(self, overrides=None):
        """overrides = pesan config dari mod (atau None untuk memakai config.json saja)."""
        for name in SOURCES:
            cfg = self._merged(name, (overrides or {}).get(name))
            modname, required = self._spec(name, cfg)
            enabled = bool(cfg.get("enabled", False))
            ready = all(bool(cfg.get(f)) and bool(str(cfg.get(f)).strip()) and cfg.get(f) != [] for f in required)
            snapshot = json.dumps(cfg, sort_keys=True)

            current = self.running.get(name)
            if enabled and ready:
                if current and current[0] == snapshot and not current[1].done():
                    continue
                await self._stop(name)
                try:
                    module = importlib.import_module(modname)
                except ImportError as e:
                    log.error("Modul untuk %s belum terpasang: %s", name, e)
                    await self.handler.on_status(name, "disconnected", f"pasang dulu: {e.name}")
                    continue
                task = asyncio.create_task(self._runner(name, module, cfg))
                self.running[name] = (snapshot, task)
                log.info("Sumber %s dijalankan", name)
            else:
                if current:
                    await self._stop(name)
                    await self.handler.on_status(name, "disconnected", "dimatikan")
                elif enabled and not ready:
                    await self.handler.on_status(name, "disconnected", "data belum lengkap")

    async def stop_all(self):
        for name in list(self.running):
            await self._stop(name)
