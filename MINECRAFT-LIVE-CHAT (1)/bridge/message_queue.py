"""Filter spam sisi bridge: duplikat dan banjir komentar dari satu pengguna.

Pesan Urgent tidak pernah difilter. Antrean + rate limit utama ada di sisi mod.
"""
import time
from collections import defaultdict, deque


class SpamFilter:
    def __init__(self, cfg: dict):
        self.dup_window = cfg.get("duplicate_window_seconds", 10)
        self.max_per_user = cfg.get("max_per_user", 5)
        self.user_window = cfg.get("per_user_window_seconds", 5)
        self._recent = {}  # (user, msg) -> waktu
        self._per_user = defaultdict(deque)

    def allow(self, username: str, message: str, priority: str) -> bool:
        if priority == "urgent":
            return True
        now = time.time()
        # bersihkan entri lama
        if len(self._recent) > 2000:
            self._recent = {k: t for k, t in self._recent.items() if now - t < self.dup_window}

        key = (username.lower(), message.strip().lower())
        last = self._recent.get(key)
        if last is not None and now - last < self.dup_window:
            return False
        self._recent[key] = now

        q = self._per_user[username.lower()]
        while q and now - q[0] > self.user_window:
            q.popleft()
        if len(q) >= self.max_per_user:
            return False
        q.append(now)
        return True
