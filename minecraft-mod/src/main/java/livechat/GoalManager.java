package livechat;

import java.util.ArrayList;
import java.util.List;

/** Target (goal) follow, like, coin gift, dan member. Hitungan per sesi; dibaca dari config tiap saat. */
public class GoalManager {
    public static class Goal {
        public final String id;
        public final String label;
        public long current;
        public long target;
        public long lastCfgTarget;
        public float shown;          // nilai yang digambar (bergerak halus menuju current)
        public long flashUntil;      // waktu (ms) hingga efek berkedip selesai
        public boolean done;

        Goal(String id, String label) {
            this.id = id;
            this.label = label;
        }
    }

    private final ConfigManager cfg;
    private final List<Goal> goals = new ArrayList<>();

    public GoalManager(ConfigManager cfg) {
        this.cfg = cfg;
        goals.add(new Goal("follow", "Follow"));
        goals.add(new Goal("like", "Like"));
        goals.add(new Goal("coin", "Coin"));
        goals.add(new Goal("sub", "Member"));
        for (Goal g : goals) {
            g.target = cfgTarget(g.id);
            g.lastCfgTarget = g.target;
        }
    }

    public List<Goal> all() { return goals; }

    public boolean enabled(String id) {
        switch (id) {
            case "follow": return cfg.goalFollowOn;
            case "like": return cfg.goalLikeOn;
            case "coin": return cfg.goalCoinOn;
            default: return cfg.goalSubOn;
        }
    }

    private int cfgTarget(String id) {
        int v;
        switch (id) {
            case "follow": v = cfg.goalFollowTarget; break;
            case "like": v = cfg.goalLikeTarget; break;
            case "coin": v = cfg.goalCoinTarget; break;
            default: v = cfg.goalSubTarget;
        }
        return Math.max(1, v);
    }

    public int color(String id) {
        switch (id) {
            case "follow": return ConfigManager.rgb(cfg.goalColorFollow, 0xFF55AA);
            case "like": return ConfigManager.rgb(cfg.goalColorLike, 0x55FFFF);
            case "coin": return ConfigManager.rgb(cfg.goalColorCoin, 0xFFAA00);
            default: return ConfigManager.rgb(cfg.goalColorSub, 0xAA66FF);
        }
    }

    /** Mengikuti perubahan target dari pengaturan. Dipanggil tiap tick. */
    public void syncTargets() {
        for (Goal g : goals) {
            long c = cfgTarget(g.id);
            if (c != g.lastCfgTarget) { // pengguna mengubah target di pengaturan
                g.lastCfgTarget = c;
                g.target = c;
                g.done = g.current >= g.target;
            }
        }
    }

    /** Menambah hitungan. Mengembalikan goal yang baru saja tercapai, atau null. */
    public Goal add(String id, long n) {
        if (n <= 0) return null;
        for (Goal g : goals) {
            if (!g.id.equals(id)) continue;
            g.current += n;
            if (enabled(id) && !g.done && g.current >= g.target) {
                g.done = true;
                g.flashUntil = System.currentTimeMillis() + 2500;
                if (cfg.goalAutoNext) {
                    long t = g.target;
                    while (t <= g.current) t *= 2;
                    g.target = t;
                    g.done = false;
                }
                return g;
            }
            return null;
        }
        return null;
    }

    /** Salinan nilai (current, target, done) untuk dipulihkan setelah simulasi. */
    public synchronized List<long[]> snapshot() {
        List<long[]> out = new ArrayList<>();
        for (Goal g : goals) out.add(new long[]{g.current, g.target, g.done ? 1 : 0});
        return out;
    }

    public synchronized void restore(List<long[]> saved) {
        for (int i = 0; i < goals.size() && i < saved.size(); i++) {
            Goal g = goals.get(i);
            g.current = saved.get(i)[0];
            g.target = saved.get(i)[1];
            g.lastCfgTarget = g.target;
            g.done = saved.get(i)[2] == 1;
            g.shown = g.current;
            g.flashUntil = 0;
        }
    }

    public void reset() {
        for (Goal g : goals) {
            g.current = 0;
            g.shown = 0;
            g.target = cfgTarget(g.id);
            g.lastCfgTarget = g.target;
            g.done = false;
            g.flashUntil = 0;
        }
    }
}
