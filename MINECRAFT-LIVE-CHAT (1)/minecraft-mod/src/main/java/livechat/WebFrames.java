package livechat;

import com.google.gson.JsonObject;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.util.Identifier;

import java.io.ByteArrayInputStream;
import java.util.Base64;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;

/** Frame gambar widget web dari bridge (id "w1".."w3") -> tekstur. Dekode PNG dan tekstur dibuat di thread render. */
public class WebFrames {
    private static final int MAX_PNG_BYTES = 6 * 1024 * 1024;

    private static class Slot {
        final AtomicReference<byte[]> pending = new AtomicReference<>();
        volatile String state = "";
        volatile String detail = "";
        volatile long lastFrameAt;
        volatile int w, h;
        Identifier tex;     // hanya diakses thread render
        int seq;
    }

    private final Map<String, Slot> slots = new ConcurrentHashMap<>();

    private Slot slot(String id) { return slots.computeIfAbsent(id, k -> new Slot()); }

    /** Thread WebSocket: simpan frame terbaru (frame lama yang belum dipakai dibuang). */
    public void onFrame(JsonObject o) {
        String id = LiveMessage.str(o, "id", "");
        String b64 = LiveMessage.str(o, "png", "");
        if (id.isEmpty() || b64.isEmpty() || b64.length() > MAX_PNG_BYTES * 4 / 3 + 16) return;
        try {
            byte[] png = Base64.getDecoder().decode(b64);
            Slot s = slot(id);
            s.w = LiveMessage.num(o, "w", 0);
            s.h = LiveMessage.num(o, "h", 0);
            s.pending.set(png);
            s.lastFrameAt = System.currentTimeMillis();
        } catch (IllegalArgumentException ignored) { }
    }

    public void onStatus(JsonObject o) {
        String id = LiveMessage.str(o, "id", "");
        if (id.isEmpty()) return;
        Slot s = slot(id);
        s.state = LiveMessage.str(o, "state", "");
        s.detail = LiveMessage.str(o, "detail", "");
    }

    public String state(String id) { return slot(id).state; }

    public String detail(String id) { return slot(id).detail; }

    /** Thread render: ambil frame terbaru jadi tekstur. Mengembalikan tekstur saat ini (bisa null). */
    public Identifier texture(String id) {
        Slot s = slot(id);
        byte[] png = s.pending.getAndSet(null);
        if (png != null) {
            try {
                NativeImage ni = NativeImage.read(new ByteArrayInputStream(png));
                MinecraftClient mc = MinecraftClient.getInstance();
                Identifier next = Identifier.of("livechat", "web_" + id + "_" + (++s.seq));
                mc.getTextureManager().registerTexture(next, new NativeImageBackedTexture(ni));
                Identifier old = s.tex;
                s.tex = next;
                if (old != null) mc.getTextureManager().destroyTexture(old);
            } catch (Exception e) {
                LiveChatMod.LOGGER.warn("Frame web tidak valid: {}", e.toString());
            }
        }
        return s.tex;
    }

    /** Lepas tekstur widget yang dimatikan. */
    public void release(String id) {
        Slot s = slots.get(id);
        if (s == null) return;
        s.pending.set(null);
        if (s.tex != null) {
            MinecraftClient.getInstance().getTextureManager().destroyTexture(s.tex);
            s.tex = null;
        }
        s.state = "";
        s.detail = "";
    }
}
