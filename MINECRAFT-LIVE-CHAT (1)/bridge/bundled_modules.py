"""Daftar impor statis agar PyInstaller ikut membungkus semua sumber (source_manager memuatnya lewat importlib).

Tidak dipakai saat runtime; paket opsional yang tidak terpasang dilewati.
"""
# ruff: noqa
for _m in ("tiktok_client", "youtube_client", "twitch_client", "donation_client", "saweria_client",
           "spotify_client", "spotify_local", "spotify_auth", "web_capture"):
    try:
        __import__(_m)
    except ImportError:
        pass

try:  # pragma: no cover
    import tiktok_client, youtube_client, twitch_client, donation_client, saweria_client  # noqa
    import spotify_client, spotify_local, spotify_auth, web_capture  # noqa
except ImportError:
    pass
