package livechat;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.util.Identifier;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.metadata.IIOMetadataNode;
import javax.imageio.stream.ImageInputStream;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Media share dari donasi: menampilkan gambar/GIF (atau thumbnail YouTube) bersama nama, nominal, dan pesan.
 * Video tidak diputar; untuk video hanya kartu teks yang tampil.
 * Keamanan: hanya https, host privat/loopback ditolak, redirect diperiksa ulang, ukuran dibatasi.
 */
public class MediaShare {
    public static class Panel {
        public final String donor, amountText, note, platform;
        public final String url;
        public final String kind;
        public volatile List<Identifier> frames = List.of();
        public volatile int[] delays = new int[0];
        public volatile int imgW, imgH;
        public volatile boolean ready;
        public volatile boolean preview;
        public volatile VideoPlayer video;
        public final String src;
        public long shownAt;
        final long queuedAt = System.currentTimeMillis();

        Panel(String donor, String amountText, String note, String platform, String url, String kind, String src) {
            this.src = src == null ? "" : src;
            this.donor = donor;
            this.amountText = amountText;
            this.note = note;
            this.platform = platform;
            this.url = url;
            this.kind = kind;
        }

        public boolean isReady() {
            VideoPlayer v = video;
            return ready && (v == null || v.settled());
        }

        public Identifier frameAt(long now) {
            VideoPlayer v = video;
            if (v != null) {
                v.pump(now);
                Identifier t = v.texture();
                if (t != null) {
                    imgW = v.width();
                    imgH = v.height();
                    return t;
                }
            }
            List<Identifier> f = frames;
            if (f.isEmpty()) return null;
            if (f.size() == 1) return f.get(0);
            int total = 0;
            for (int d : delays) total += d;
            if (total <= 0) return f.get(0);
            long t = (now - shownAt) % total;
            for (int i = 0; i < f.size(); i++) {
                t -= delays[i];
                if (t < 0) return f.get(i);
            }
            return f.get(f.size() - 1);
        }
    }

    private static final ExecutorService EXEC = Executors.newFixedThreadPool(2, r -> {
        Thread t = new Thread(r, "livechat-media");
        t.setDaemon(true);
        return t;
    });
    private static final ExecutorService VIDEO_EXEC = Executors.newFixedThreadPool(2, r -> {
        Thread t = new Thread(r, "livechat-video");
        t.setDaemon(true);
        return t;
    });
    private static final AtomicInteger SEQ = new AtomicInteger();
    private static final int MAX_BYTES = 5 * 1024 * 1024;
    private static final int MAX_DIM = 320;
    private static final int MAX_FRAMES = 40;

    private final ConfigManager cfg;
    private final ArrayDeque<Panel> queue = new ArrayDeque<>();
    private Panel current;
    private long currentSince;

    public MediaShare(ConfigManager cfg) {
        this.cfg = cfg;
    }

    public synchronized Panel current() { return current; }

    /** Dipanggil saat donasi yang membawa media share tampil. */
    public synchronized void show(LiveMessage m) {
        if (!cfg.mediaOn) return;
        if (m.mediaKind().isEmpty() && m.mediaUrl().isEmpty()) return;
        Panel p = new Panel(m.nickname(), m.amountText(), m.note(), m.platform(), m.mediaUrl(), m.mediaKind(),
                m.mediaSrc());
        while (queue.size() >= 5) release(queue.pollFirst());
        queue.addLast(p);
        if (!p.url.isEmpty() && !"video".equals(p.kind)) EXEC.execute(() -> load(p));
        else p.ready = true;
        if (cfg.mediaVideo && !p.src.isEmpty() && ("video".equals(p.kind) || "youtube".equals(p.kind))) {
            VideoPlayer v = new VideoPlayer(cfg, p.src);
            p.video = v;
            VIDEO_EXEC.execute(v::run);
        }
    }

    /** Dipanggil tiap tick: ganti panel saat waktunya habis. */
    public synchronized void tick() {
        long now = System.currentTimeMillis();
        if (current != null && over(current, now)) {
            release(current);
            current = null;
        }
        if (current == null) {
            Panel next = queue.peekFirst();
            // tunggu gambar siap, maksimal 6 detik sejak masuk antrean
            if (next != null && (next.isReady() || now - next.queuedAt > 6000)) {
                queue.pollFirst();
                current = next;
                currentSince = now;
                next.shownAt = now;
            }
        }
    }

    /** Panel selesai: waktu dasar habis, dan video (jika ada) sudah selesai atau melewati batas. */
    private boolean over(Panel p, long now) {
        long base = Math.max(2, cfg.mediaSeconds) * 1000L;
        VideoPlayer v = p.video;
        if (v == null || v.failed()) return now - currentSince > base;
        if (v.startedAt() == 0) return now - currentSince > base + 25000L; // video belum mulai: tunggu sebentar
        boolean done = v.finished() && now - v.lastFrameAt() > 800;
        long hardCap = (v.maxSeconds() + 2) * 1000L;
        if (now - v.startedAt() > hardCap) return true;
        return done && now - currentSince > base;
    }

    public synchronized void clear() {
        for (Panel p : queue) release(p);
        queue.clear();
        if (current != null) release(current);
        current = null;
    }

    private void release(Panel p) {
        VideoPlayer v = p.video;
        if (v != null) {
            p.video = null;
            v.stop();
        }
        List<Identifier> f = p.frames;
        if (f.isEmpty()) return;
        MinecraftClient mc = MinecraftClient.getInstance();
        mc.execute(() -> {
            for (Identifier id : f) mc.getTextureManager().destroyTexture(id);
        });
        p.frames = List.of();
    }

    // ---------- pengunduhan ----------
    private static boolean safeHost(URI u) {
        try {
            if (!"https".equalsIgnoreCase(u.getScheme()) || u.getHost() == null) return false;
            for (InetAddress a : InetAddress.getAllByName(u.getHost())) {
                if (a.isAnyLocalAddress() || a.isLoopbackAddress() || a.isSiteLocalAddress()
                        || a.isLinkLocalAddress() || a.isMulticastAddress()) return false;
            }
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** Unduh aman ke file (untuk video). Aturan sama seperti gambar, batas ukuran lebih besar. */
    static void downloadTo(String url, Path dest, long maxBytes) throws Exception {
        byte[] data = download(url, maxBytes);
        java.nio.file.Files.write(dest, data);
    }

    private static byte[] download(String url) throws Exception {
        return download(url, MAX_BYTES);
    }

    private static byte[] download(String url, long maxBytes) throws Exception {
        HttpClient http = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER)
                .connectTimeout(Duration.ofSeconds(6)).build();
        URI u = URI.create(url);
        for (int hop = 0; hop < 4; hop++) {
            if (!safeHost(u)) throw new IllegalStateException("blocked host");
            HttpRequest req = HttpRequest.newBuilder(u).timeout(Duration.ofSeconds(10)).GET().build();
            HttpResponse<InputStream> res = http.send(req, HttpResponse.BodyHandlers.ofInputStream());
            int code = res.statusCode();
            if (code >= 300 && code < 400) {
                String loc = res.headers().firstValue("location").orElse(null);
                res.body().close();
                if (loc == null) throw new IllegalStateException("bad redirect");
                u = u.resolve(loc);
                continue;
            }
            if (code != 200) { res.body().close(); throw new IllegalStateException("HTTP " + code); }
            try (InputStream in = res.body()) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n, total = 0;
                while ((n = in.read(buf)) > 0) {
                    total += n;
                    if (total > maxBytes) throw new IllegalStateException("too large");
                    out.write(buf, 0, n);
                }
                return out.toByteArray();
            }
        }
        throw new IllegalStateException("too many redirects");
    }

    private static int gifDelay(ImageReader r, int i) {
        try {
            IIOMetadataNode root = (IIOMetadataNode) r.getImageMetadata(i).getAsTree("javax_imageio_gif_image_1.0");
            IIOMetadataNode gce = (IIOMetadataNode) root.getElementsByTagName("GraphicControlExtension").item(0);
            if (gce != null) return Math.max(40, Integer.parseInt(gce.getAttribute("delayTime")) * 10);
        } catch (Exception ignored) { }
        return 100;
    }

    private static BufferedImage fit(BufferedImage src) {
        int w = src.getWidth(), h = src.getHeight();
        float s = Math.min(1f, MAX_DIM / (float) Math.max(w, h));
        int nw = Math.max(1, Math.round(w * s)), nh = Math.max(1, Math.round(h * s));
        BufferedImage out = new BufferedImage(nw, nh, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        g.drawImage(src, 0, 0, nw, nh, null);
        g.dispose();
        return out;
    }

    private void load(Panel p) {
        try {
            byte[] data = download(p.url);
            List<BufferedImage> imgs = new ArrayList<>();
            List<Integer> delays = new ArrayList<>();
            try (ImageInputStream iis = ImageIO.createImageInputStream(new ByteArrayInputStream(data))) {
                Iterator<ImageReader> it = ImageIO.getImageReaders(iis);
                if (!it.hasNext()) throw new IllegalStateException("unsupported image");
                ImageReader r = it.next();
                r.setInput(iis);
                int n = Math.min(MAX_FRAMES, r.getNumImages(true));
                BufferedImage canvas = null;
                for (int i = 0; i < n; i++) {
                    BufferedImage f = r.read(i);
                    if (canvas == null) canvas = new BufferedImage(f.getWidth(), f.getHeight(), BufferedImage.TYPE_INT_ARGB);
                    Graphics2D g = canvas.createGraphics();
                    g.drawImage(f, 0, 0, null); // frame GIF ditumpuk di atas frame sebelumnya
                    g.dispose();
                    BufferedImage copy = new BufferedImage(canvas.getWidth(), canvas.getHeight(), BufferedImage.TYPE_INT_ARGB);
                    Graphics2D g2 = copy.createGraphics();
                    g2.drawImage(canvas, 0, 0, null);
                    g2.dispose();
                    imgs.add(fit(copy));
                    delays.add(n > 1 ? gifDelay(r, i) : 100);
                }
                r.dispose();
            }
            if (imgs.isEmpty()) throw new IllegalStateException("empty image");
            List<byte[]> pngs = new ArrayList<>();
            for (BufferedImage b : imgs) {
                ByteArrayOutputStream o = new ByteArrayOutputStream();
                ImageIO.write(b, "png", o);
                pngs.add(o.toByteArray());
            }
            int w = imgs.get(0).getWidth(), h = imgs.get(0).getHeight();
            int id = SEQ.incrementAndGet();
            MinecraftClient mc = MinecraftClient.getInstance();
            mc.execute(() -> {
                try {
                    List<Identifier> ids = new ArrayList<>();
                    for (int i = 0; i < pngs.size(); i++) {
                        NativeImage ni = NativeImage.read(new ByteArrayInputStream(pngs.get(i)));
                        Identifier tex = Identifier.of("livechat", "media_" + id + "_" + i);
                        mc.getTextureManager().registerTexture(tex, new NativeImageBackedTexture(ni));
                        ids.add(tex);
                    }
                    p.imgW = w;
                    p.imgH = h;
                    p.delays = delays.stream().mapToInt(Integer::intValue).toArray();
                    p.frames = ids;
                } catch (Exception e) {
                    LiveChatMod.LOGGER.warn("Media share texture failed: {}", e.toString());
                } finally {
                    p.ready = true;
                }
            });
        } catch (Exception e) {
            LiveChatMod.LOGGER.warn("Media share load failed: {}", e.toString());
            p.ready = true; // tetap tampil sebagai kartu teks
        }
    }

    /** Panel contoh untuk pratinjau di pengaturan (tanpa gambar, hanya penanda). */
    public static Panel samplePanel() {
        Panel p = new Panel("Rina", "Rp 25.000", T.t("Keep up the great stream!"), "saweria", "", "image", "");
        p.preview = true;
        p.ready = true;
        p.shownAt = System.currentTimeMillis();
        return p;
    }
}
