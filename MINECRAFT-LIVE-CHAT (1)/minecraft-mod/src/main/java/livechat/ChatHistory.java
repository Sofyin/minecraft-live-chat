package livechat;

import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/** Riwayat pesan yang sudah tampil (termasuk yang sudah hilang dari HUD). Yang melebihi batas dibuang. */
public class ChatHistory {
    public record Entry(long time, Component text, String type) { }

    private final ConfigManager cfg;
    private final List<Entry> entries = new ArrayList<>();

    public ChatHistory(ConfigManager cfg) {
        this.cfg = cfg;
    }

    public synchronized void add(Component text, String type) {
        int max = Math.max(0, cfg.historyMax);
        if (max == 0) {
            entries.clear();
            return;
        }
        entries.add(new Entry(System.currentTimeMillis(), text, type));
        while (entries.size() > max) entries.remove(0);
    }

    /** Salinan, urutan lama ke baru. */
    public synchronized List<Entry> snapshot() {
        int max = Math.max(0, cfg.historyMax);
        while (entries.size() > max) entries.remove(0); // batas diperkecil di pengaturan
        return new ArrayList<>(entries);
    }

    public synchronized void restore(List<Entry> saved) {
        entries.clear();
        entries.addAll(saved);
    }

    public synchronized void clear() {
        entries.clear();
    }
}
