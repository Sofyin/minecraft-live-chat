"""Klasifikasi prioritas: urgent > priority > normal."""
import re
import time


def _compile(words):
    """Keyword dicocokkan sebagai kata/frasa utuh (bukan potongan huruf)."""
    patterns = []
    for w in words:
        w = w.strip()
        if w:
            patterns.append(re.compile(r"(?<!\w)" + re.escape(w) + r"(?!\w)", re.IGNORECASE))
    return patterns


class PriorityManager:
    def __init__(self, cfg: dict):
        self.cfg = cfg
        kw = cfg.get("keywords", {})
        self.urgent_kw = _compile(kw.get("urgent", []))
        self.priority_kw = _compile(kw.get("priority", []))
        self.manual_urgent = {u.lower().lstrip("@") for u in cfg.get("manual_urgent_users", [])}
        self.gifters = {}  # username -> waktu kedaluwarsa

    def mark_gifter(self, username: str):
        secs = self.cfg.get("gift_priority_seconds", 60)
        self.gifters[username.lower()] = time.time() + secs

    def _is_recent_gifter(self, username: str) -> bool:
        exp = self.gifters.get(username.lower())
        if exp is None:
            return False
        if exp < time.time():
            del self.gifters[username.lower()]
            return False
        return True

    def classify(self, username: str, message: str, is_member: bool = False) -> str:
        # 1. Urgent
        if username.lower() in self.manual_urgent:
            return "urgent"
        if any(p.search(message) for p in self.urgent_kw):
            return "urgent"
        # 2. Priority
        if any(p.search(message) for p in self.priority_kw):
            return "priority"
        if self.cfg.get("member_is_priority", True) and is_member:
            return "priority"
        if self.cfg.get("gift_is_priority", True) and self._is_recent_gifter(username):
            return "priority"
        # 3. Normal
        return "normal"
