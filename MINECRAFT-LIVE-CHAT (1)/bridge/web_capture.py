"""Widget web (seperti Browser Source di OBS): membuka URL di Chrome/Edge tanpa jendela (headless), mengambil
gambar halaman beberapa kali per detik lewat Chrome DevTools Protocol, lalu mengirimnya ke mod sebagai PNG.

Yang perlu: Chrome, Edge (sudah ada di Windows), Chromium atau Brave terpasang di PC ini. Tidak perlu paket pip baru.
Batasan: hanya gambar (tanpa suara, tanpa klik); frame rate rendah (1-15 fps); latar halaman dibuat transparan,
jadi overlay bergaya OBS tampil tembus pandang. Hanya URL http/https. URL boleh memuat token rahasia: config.json dan
livechat.json menyimpannya sebagai teks biasa.
"""
import asyncio
import base64
import hashlib
import json
import logging
import os
import shutil
import socket
import sys
import tempfile
import time
import urllib.request
from urllib.parse import urlparse

import websockets

log = logging.getLogger("bridge.web")


def find_browser(custom: str = ""):
    """Cari Chrome/Edge/Chromium/Brave. custom = path manual dari pengaturan."""
    if custom and os.path.isfile(custom):
        return custom
    cands = []
    if sys.platform.startswith("win"):
        roots = [os.environ.get(k, "") for k in ("ProgramFiles", "ProgramFiles(x86)", "LOCALAPPDATA")]
        rel = [r"Google\Chrome\Application\chrome.exe", r"Microsoft\Edge\Application\msedge.exe",
               r"BraveSoftware\Brave-Browser\Application\brave.exe", r"Chromium\Application\chrome.exe"]
        cands = [os.path.join(r, p) for p in rel for r in roots if r]
    elif sys.platform == "darwin":
        cands = ["/Applications/Google Chrome.app/Contents/MacOS/Google Chrome",
                 "/Applications/Microsoft Edge.app/Contents/MacOS/Microsoft Edge",
                 "/Applications/Brave Browser.app/Contents/MacOS/Brave Browser",
                 "/Applications/Chromium.app/Contents/MacOS/Chromium"]
    else:
        for n in ("google-chrome", "google-chrome-stable", "chromium", "chromium-browser", "microsoft-edge",
                  "brave-browser"):
            p = shutil.which(n)
            if p:
                cands.append(p)
    for c in cands:
        if os.path.isfile(c):
            return c
    return None


def safe_url(u: str):
    """Hanya http/https dengan host. Tolak file:, chrome:, javascript:, data: dll."""
    try:
        p = urlparse((u or "").strip())
    except ValueError:
        return None
    if p.scheme not in ("http", "https") or not p.netloc:
        return None
    return u.strip()


def clamp(v, lo, hi, default):
    try:
        return max(lo, min(hi, int(v)))
    except (TypeError, ValueError):
        return default


def _free_port():
    with socket.socket() as s:
        s.bind(("127.0.0.1", 0))
        return s.getsockname()[1]


def _get_json(url):
    with urllib.request.urlopen(url, timeout=3) as r:  # hanya 127.0.0.1
        return json.loads(r.read().decode("utf-8"))


class Cdp:
    """Klien CDP minimal: kirim perintah, tunggu jawaban dengan id yang sama (event diabaikan)."""

    def __init__(self, ws):
        self.ws = ws
        self.n = 0

    async def call(self, method, params=None, timeout=15):
        self.n += 1
        mid = self.n
        await self.ws.send(json.dumps({"id": mid, "method": method, "params": params or {}}))
        end = time.monotonic() + timeout
        while True:
            left = end - time.monotonic()
            if left <= 0:
                raise TimeoutError(method)
            msg = json.loads(await asyncio.wait_for(self.ws.recv(), left))
            if msg.get("id") == mid:
                if "error" in msg:
                    raise RuntimeError(f"{method}: {msg['error'].get('message')}")
                return msg.get("result", {})


async def run_item(item, browser, handler):
    wid = str(item.get("id") or "web")
    url = safe_url(item.get("url", ""))
    if not url:
        await handler.on_web_status(wid, "error", "URL harus diawali http:// atau https://")
        return
    w = clamp(item.get("w"), 160, 1280, 480)
    h = clamp(item.get("h"), 90, 1024, 270)
    fps = clamp(item.get("fps"), 1, 15, 4)
    delay = 3
    while True:
        tmp = tempfile.mkdtemp(prefix="livechat_web_")
        proc = None
        try:
            await handler.on_web_status(wid, "loading", "")
            port = _free_port()
            args = [browser, "--headless=new", f"--remote-debugging-port={port}", "--remote-debugging-address=127.0.0.1",
                    f"--user-data-dir={tmp}", f"--window-size={w},{h}", "--hide-scrollbars", "--mute-audio", "--disable-gpu",
                    "--no-first-run", "--no-default-browser-check", "--disable-extensions",
                    "--autoplay-policy=no-user-gesture-required", url]
            proc = await asyncio.create_subprocess_exec(*args, stdout=asyncio.subprocess.DEVNULL,
                                                        stderr=asyncio.subprocess.DEVNULL)
            ws_url = None
            for _ in range(60):  # tunggu Chrome siap (maks ~15 dtk)
                await asyncio.sleep(0.25)
                if proc.returncode is not None:
                    raise RuntimeError("browser langsung tertutup (kode %s)" % proc.returncode)
                try:
                    pages = await asyncio.to_thread(_get_json, f"http://127.0.0.1:{port}/json")
                except Exception:
                    continue
                for t in pages:
                    if t.get("type") == "page" and t.get("webSocketDebuggerUrl"):
                        ws_url = t["webSocketDebuggerUrl"]
                        break
                if ws_url:
                    break
            if not ws_url:
                raise RuntimeError("DevTools browser tidak merespons")
            async with websockets.connect(ws_url, max_size=None, open_timeout=10) as cdp_ws:
                cdp = Cdp(cdp_ws)
                await cdp.call("Emulation.setDeviceMetricsOverride",
                               {"width": w, "height": h, "deviceScaleFactor": 1, "mobile": False})
                await cdp.call("Emulation.setDefaultBackgroundColorOverride", {"color": {"r": 0, "g": 0, "b": 0, "a": 0}})
                await asyncio.sleep(1)  # beri waktu halaman memuat
                delay = 3
                last_hash, last_sent = None, 0.0
                ok_sent = False
                while True:
                    t0 = time.monotonic()
                    shot = await cdp.call("Page.captureScreenshot", {"format": "png", "fromSurface": True})
                    data = shot.get("data", "")
                    dg = hashlib.md5(data.encode("ascii")).hexdigest()
                    now = time.monotonic()
                    if dg != last_hash or now - last_sent > 5:  # kirim saat berubah, atau tiap 5 dtk agar klien baru dapat frame
                        await handler.on_web_frame(wid, w, h, data)
                        last_hash, last_sent = dg, now
                        if not ok_sent:
                            ok_sent = True
                            await handler.on_web_status(wid, "ok", "")
                    await asyncio.sleep(max(0.02, 1.0 / fps - (time.monotonic() - t0)))
        except asyncio.CancelledError:
            raise
        except Exception as e:
            log.warning("Widget web %s gagal: %s", wid, e)
            await handler.on_web_status(wid, "error", str(e)[:120])
        finally:
            if proc is not None and proc.returncode is None:
                try:
                    proc.terminate()
                    await asyncio.wait_for(proc.wait(), 5)
                except Exception:
                    try:
                        proc.kill()
                    except Exception:
                        pass
            shutil.rmtree(tmp, ignore_errors=True)
        await asyncio.sleep(delay)
        delay = min(delay * 2, 60)


async def run(cfg: dict, handler):
    items = [i for i in cfg.get("items", []) if isinstance(i, dict) and str(i.get("url", "")).strip()][:3]
    browser = find_browser(str(cfg.get("browser", "")).strip())
    if not browser:
        for i in items:
            await handler.on_web_status(str(i.get("id")), "error", "Chrome/Edge tidak ditemukan (isi path browser)")
        await asyncio.Future()
        return
    log.info("Widget web memakai browser: %s", browser)
    await asyncio.gather(*(run_item(i, browser, handler) for i in items))
