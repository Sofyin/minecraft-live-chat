"""Lokasi file saat jalan sebagai skrip biasa atau sebagai satu file .exe (PyInstaller)."""
import shutil
import sys
from pathlib import Path


def frozen() -> bool:
    return bool(getattr(sys, "frozen", False))


def app_dir() -> Path:
    """Folder tempat config.json berada: di samping .exe, atau folder skrip ini."""
    return Path(sys.executable).resolve().parent if frozen() else Path(__file__).resolve().parent


def config_path() -> Path:
    return app_dir() / "config.json"


def ensure_config() -> Path:
    """Pastikan config.json ada di samping exe; jika belum, salin bawaan yang ikut terbungkus di dalam exe."""
    dst = config_path()
    if not dst.exists():
        src = (Path(getattr(sys, "_MEIPASS", "")) if frozen() else Path(__file__).resolve().parent) / "config.json"
        if src.exists():
            shutil.copyfile(src, dst)
    return dst
