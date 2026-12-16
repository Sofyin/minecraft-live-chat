"""Pembaca lagu Spotify TANPA API (tanpa Premium, tanpa akun developer).

Membaca aplikasi Spotify desktop di komputer yang sama:
- Windows : judul jendela Spotify.exe ("Artis - Judul"), hanya pustaka standar Python.
- macOS   : AppleScript (judul, artis, durasi, posisi).
- Linux   : `playerctl` (MPRIS) harus terpasang.
Mode "web" membaca Spotify Web Player (open.spotify.com) di browser, jadi aplikasi tidak perlu terpasang:
- Windows : judul jendela browser yang aktif di tab Spotify ("Judul • Artis - Google Chrome").
- macOS   : AppleScript membaca judul tab Chrome/Edge/Brave/Safari yang membuka open.spotify.com.
- Linux   : `playerctl` + MPRIS browser (metadata url open.spotify.com).
Batasan web: di Windows tab Spotify harus menjadi tab AKTIF di jendelanya, tanpa progres.
Batasan: di Windows durasi/progres tidak tersedia (bar progres disembunyikan), dan saat dijeda
judul jendela berubah jadi "Spotify", jadi dianggap tidak ada lagu.
"""
import asyncio
import logging
import platform
import subprocess

log = logging.getLogger("bridge.spotify_local")
PLATFORM = "spotify"
SEP = "|||"
IDLE_TITLES = ("spotify", "spotify free", "spotify premium", "default ime", "msctfime ui")


def split_title(title: str):
    """'Artis - Judul' -> (artis, judul); None jika bukan judul lagu."""
    t = (title or "").strip()
    if not t or t.lower() in IDLE_TITLES or t.lower().startswith("spotify"):
        return None
    if " - " not in t:
        return None
    artist, song = t.split(" - ", 1)
    return artist.strip(), song.strip()


BROWSER_EXES = ("chrome.exe", "msedge.exe", "firefox.exe", "brave.exe", "opera.exe", "vivaldi.exe", "arc.exe")
BROWSER_SUFFIXES = (" - google chrome", " - microsoft edge", " - mozilla firefox", " — mozilla firefox",
                    " - brave", " - opera", " - vivaldi", " - chromium", " - microsoft\u200b edge")


def split_web_title(title: str):
    """'Judul • Artis - Google Chrome' -> (artis, judul); None jika bukan tab pemutar Spotify."""
    t = (title or "").strip()
    low = t.lower()
    for suf in BROWSER_SUFFIXES:
        if low.endswith(suf):
            t = t[: -len(suf)].strip()
            low = t.lower()
            break
    if not t or low.startswith("spotify") or " • " not in t:
        return None
    song, artist = t.rsplit(" • ", 1)
    song, artist = song.strip(), artist.strip()
    if not song or not artist:
        return None
    return artist, song


def _windows_titles(exes=("spotify.exe",)):
    import ctypes
    from ctypes import wintypes

    user32, kernel32 = ctypes.windll.user32, ctypes.windll.kernel32
    titles = []
    PROCESS_QUERY_LIMITED = 0x1000
    enum_proc = ctypes.WINFUNCTYPE(wintypes.BOOL, wintypes.HWND, wintypes.LPARAM)

    def cb(hwnd, _):
        if not user32.IsWindowVisible(hwnd):
            return True
        n = user32.GetWindowTextLengthW(hwnd)
        if n <= 0:
            return True
        pid = wintypes.DWORD()
        user32.GetWindowThreadProcessId(hwnd, ctypes.byref(pid))
        h = kernel32.OpenProcess(PROCESS_QUERY_LIMITED, False, pid.value)
        if not h:
            return True
        try:
            buf = ctypes.create_unicode_buffer(1024)
            size = wintypes.DWORD(1024)
            if kernel32.QueryFullProcessImageNameW(h, 0, buf, ctypes.byref(size)):
                if buf.value.lower().endswith(tuple(exes)):
                    tb = ctypes.create_unicode_buffer(n + 1)
                    user32.GetWindowTextW(hwnd, tb, n + 1)
                    titles.append(tb.value)
        finally:
            kernel32.CloseHandle(h)
        return True

    user32.EnumWindows(enum_proc(cb), 0)
    return titles


def read_windows():
    for t in _windows_titles():
        parsed = split_title(t)
        if parsed:
            return {"playing": True, "artist": parsed[0], "title": parsed[1], "album": "",
                    "progress_ms": 0, "duration_ms": 0}
    return None


def read_windows_web():
    for t in _windows_titles(BROWSER_EXES):
        parsed = split_web_title(t)
        if parsed:
            return {"playing": True, "artist": parsed[0], "title": parsed[1], "album": "",
                    "progress_ms": 0, "duration_ms": 0}
    return None


def read_macos_web():
    apps = [("Google Chrome", "URL", "title"), ("Microsoft Edge", "URL", "title"), ("Brave Browser", "URL", "title")]
    for app, _u, _t in apps:
        script = ('if application "' + app + '" is running then\n'
                  'tell application "' + app + '"\n'
                  'repeat with w in windows\nrepeat with t in tabs of w\n'
                  'if URL of t contains "open.spotify.com" then return title of t\n'
                  'end repeat\nend repeat\nend tell\nend if')
        out = subprocess.run(["osascript", "-e", script], capture_output=True, text=True, timeout=5).stdout.strip()
        parsed = split_web_title(out + " - Google Chrome")
        if parsed:
            return {"playing": True, "artist": parsed[0], "title": parsed[1], "album": "",
                    "progress_ms": 0, "duration_ms": 0}
    script = ('if application "Safari" is running then\ntell application "Safari"\n'
              'repeat with w in windows\nrepeat with t in tabs of w\n'
              'if URL of t contains "open.spotify.com" then return name of t\n'
              'end repeat\nend repeat\nend tell\nend if')
    out = subprocess.run(["osascript", "-e", script], capture_output=True, text=True, timeout=5).stdout.strip()
    parsed = split_web_title(out + " - Google Chrome")
    if parsed:
        return {"playing": True, "artist": parsed[0], "title": parsed[1], "album": "",
                "progress_ms": 0, "duration_ms": 0}
    return None


def read_linux_web():
    players = subprocess.run(["playerctl", "-l"], capture_output=True, text=True, timeout=5).stdout.split()
    fmt = "{{artist}}" + SEP + "{{title}}" + SEP + "{{mpris:length}}" + SEP + "{{position}}" + SEP + "{{xesam:url}}"
    for p in players:
        if subprocess.run(["playerctl", "-p", p, "status"], capture_output=True, text=True,
                          timeout=5).stdout.strip() != "Playing":
            continue
        out = subprocess.run(["playerctl", "-p", p, "metadata", "--format", fmt],
                             capture_output=True, text=True, timeout=5).stdout.strip()
        if "open.spotify.com" not in out:
            continue
        data = _parse_fields(out.rsplit(SEP, 1)[0], duration_scale=0.001)
        if data:
            return data
    return None


def read_macos():
    script = ('if application "Spotify" is running then\n'
              'tell application "Spotify"\n'
              'if player state is playing then\n'
              'return (artist of current track) & "' + SEP + '" & (name of current track) & "' + SEP +
              '" & (duration of current track) & "' + SEP + '" & (player position * 1000)\n'
              'end if\nend tell\nend if')
    out = subprocess.run(["osascript", "-e", script], capture_output=True, text=True, timeout=5).stdout.strip()
    return _parse_fields(out, duration_scale=1.0)


def read_linux():
    fmt = "{{artist}}" + SEP + "{{title}}" + SEP + "{{mpris:length}}" + SEP + "{{position}}"
    st = subprocess.run(["playerctl", "-p", "spotify", "status"], capture_output=True, text=True, timeout=5)
    if st.stdout.strip() != "Playing":
        return None
    out = subprocess.run(["playerctl", "-p", "spotify", "metadata", "--format", fmt],
                         capture_output=True, text=True, timeout=5).stdout.strip()
    return _parse_fields(out, duration_scale=0.001)  # mikrodetik -> ms


def _parse_fields(out: str, duration_scale: float):
    parts = out.split(SEP)
    if len(parts) < 2 or not parts[1]:
        return None

    def num(s):
        try:
            return int(float(s) * duration_scale)
        except ValueError:
            return 0

    return {"playing": True, "artist": parts[0], "title": parts[1], "album": "",
            "duration_ms": num(parts[2]) if len(parts) > 2 else 0,
            "progress_ms": num(parts[3]) if len(parts) > 3 else 0}


def read_now(web: bool = False):
    system = platform.system()
    if web:
        if system == "Windows":
            return read_windows_web()
        if system == "Darwin":
            return read_macos_web()
        return read_linux_web()
    if system == "Windows":
        return read_windows()
    if system == "Darwin":
        return read_macos()
    return read_linux()


async def run(cfg: dict, handler):
    interval = max(1, int(cfg.get("poll_seconds", 2) or 2))
    last_key, last_sent = None, 0.0
    loop = asyncio.get_running_loop()
    web = str(cfg.get("mode", "local")).lower() == "web"
    await handler.on_status(PLATFORM, "connected", "web player (tanpa app/API)" if web else "lokal (tanpa API)")
    while True:
        try:
            data = await asyncio.to_thread(read_now, web)
        except FileNotFoundError:
            await handler.on_status(PLATFORM, "disconnected", "playerctl/osascript tidak ditemukan")
            await asyncio.sleep(10)
            continue
        except asyncio.CancelledError:
            raise
        except Exception as e:  # noqa: BLE001
            log.warning("Spotify lokal gagal: %s", e)
            data = None
        key = (data["title"], data["artist"]) if data else None
        now = loop.time()
        if key != last_key or (data and now - last_sent > 15):
            await handler.on_nowplaying(data or {"playing": False, "title": "", "artist": "",
                                                 "album": "", "progress_ms": 0, "duration_ms": 0})
            last_key, last_sent = key, now
        await asyncio.sleep(interval)
