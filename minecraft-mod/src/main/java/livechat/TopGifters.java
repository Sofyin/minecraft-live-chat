package livechat;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Peringkat pemberi gift terbanyak (total coin) selama sesi. Gift beda platform dihitung terpisah. */
public class TopGifters {
    public static class Entry {
        public final String key;
        public final String name;
        public final String platform;
        public long coins;
        public float shownRow = -1f;   // posisi baris yang digambar (bergerak halus)
        public long flashUntil;

        Entry(String key, String name, String platform) {
            this.key = key;
            this.name = name;
            this.platform = platform;
        }
    }

    private final Map<String, Entry> entries = new HashMap<>();

    public synchronized void add(String platform, String username, String nickname, long coins) {
        if (coins <= 0) coins = 1; // donasi kecil tetap tercatat
        String key = platform + ":" + username.toLowerCase();
        Entry e = entries.computeIfAbsent(key, k -> new Entry(k, nickname, platform));
        e.coins += coins;
        e.flashUntil = System.currentTimeMillis() + 900;
    }

    public synchronized List<Entry> top(int n) {
        List<Entry> list = new ArrayList<>(entries.values());
        list.sort((a, b) -> Long.compare(b.coins, a.coins));
        return list.subList(0, Math.min(Math.max(0, n), list.size()));
    }

    public synchronized List<Entry> copy() {
        List<Entry> out = new ArrayList<>();
        for (Entry e : entries.values()) {
            Entry c = new Entry(e.key, e.name, e.platform);
            c.coins = e.coins;
            out.add(c);
        }
        return out;
    }

    public synchronized void restore(List<Entry> saved) {
        entries.clear();
        for (Entry e : saved) entries.put(e.key, e);
    }

    public synchronized void reset() {
        entries.clear();
    }

    public static String compact(long v) {
        if (v >= 1_000_000) return String.format("%.1fM", v / 1_000_000.0);
        if (v >= 10_000) return String.format("%.1fK", v / 1000.0);
        return Long.toString(v);
    }
}
