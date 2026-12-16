"""Sumber donasi: beberapa link sekaligus (cfg["urls"]).

Saat ini hanya Saweria (saweria.co) yang bisa dibaca. Link layanan lain tidak ditolak, tetapi
ditandai "unsupported" di status karena tiap layanan punya protokol sendiri.
"""
import asyncio
import logging
from urllib.parse import urlparse

import saweria_client

log = logging.getLogger("bridge.donation")


def host_of(url: str) -> str:
    u = url if "://" in url else "https://" + url
    return (urlparse(u).hostname or "").lower()


def is_saweria(url: str) -> bool:
    h = host_of(url)
    return h == "saweria.co" or h.endswith(".saweria.co")


async def run(cfg: dict, handler):
    urls = [u.strip() for u in cfg.get("urls", []) if isinstance(u, str) and u.strip()]
    per_coin = cfg.get("rupiah_per_coin", 1000)
    tasks = []
    for u in dict.fromkeys(urls):  # buang duplikat, urutan tetap
        if is_saweria(u):
            tasks.append(asyncio.create_task(saweria_client.run({"url": u, "rupiah_per_coin": per_coin}, handler)))
        else:
            await handler.on_status("donation", "disconnected", "unsupported: " + host_of(u))
    if not tasks:
        await asyncio.Event().wait()
    try:
        await asyncio.gather(*tasks)
    finally:
        for t in tasks:
            t.cancel()
