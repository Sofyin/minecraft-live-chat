package livechat;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Antrean tiga tingkat. Urgent langsung diproses, Priority dibatasi per detik,
 * Normal dibatasi per detik dan tetap berjalan (tidak tergeser oleh Priority).
 * Jika penuh, pesan paling lama di tingkat yang sama dibuang.
 */
public class MessageQueue {
    private final ConfigManager cfg;
    private final ArrayDeque<LiveMessage> urgent = new ArrayDeque<>();
    private final ArrayDeque<LiveMessage> priority = new ArrayDeque<>();
    private final ArrayDeque<LiveMessage> normal = new ArrayDeque<>();
    private final Map<String, Long> recent = new HashMap<>();
    private long lastNormal = 0;
    private long lastPriority = 0;

    public MessageQueue(ConfigManager cfg) {
        this.cfg = cfg;
    }

    public synchronized void offer(LiveMessage m) {
        long now = System.currentTimeMillis();
        if (m.isUrgent()) {
            add(urgent, m, cfg.urgentQueueMax);
            return;
        }
        // filter duplikat (hanya untuk comment)
        if ("comment".equals(m.type())) {
            if (recent.size() > 1000) {
                recent.values().removeIf(t -> now - t > cfg.duplicateWindowSeconds * 1000L);
            }
            String key = m.username().toLowerCase() + "|" + m.message().toLowerCase();
            Long last = recent.get(key);
            if (last != null && now - last < cfg.duplicateWindowSeconds * 1000L) return;
            recent.put(key, now);
        }
        if (m.isPriority()) add(priority, m, cfg.priorityQueueMax);
        else add(normal, m, cfg.normalQueueMax);
    }

    private static void add(ArrayDeque<LiveMessage> q, LiveMessage m, int max) {
        while (q.size() >= Math.max(1, max)) q.pollFirst(); // buang yang paling lama
        q.addLast(m);
    }

    /** Dipanggil tiap tick; mengembalikan pesan yang boleh tampil sekarang. */
    public synchronized List<LiveMessage> drain() {
        List<LiveMessage> out = new ArrayList<>();
        long now = System.currentTimeMillis();
        while (!urgent.isEmpty()) out.add(urgent.pollFirst());
        if (!priority.isEmpty() && now - lastPriority >= 1000L / Math.max(1, cfg.priorityPerSecond)) {
            out.add(priority.pollFirst());
            lastPriority = now;
        }
        if (!normal.isEmpty() && now - lastNormal >= 1000L / Math.max(1, cfg.normalPerSecond)) {
            out.add(normal.pollFirst());
            lastNormal = now;
        }
        return out;
    }

    public synchronized int size() {
        return urgent.size() + priority.size() + normal.size();
    }

    public synchronized void clear() {
        urgent.clear();
        priority.clear();
        normal.clear();
    }
}
