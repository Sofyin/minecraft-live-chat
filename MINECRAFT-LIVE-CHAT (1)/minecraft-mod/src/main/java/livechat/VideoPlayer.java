package livechat;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.util.Identifier;

import javax.imageio.ImageIO;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.Clip;
import javax.sound.sampled.FloatControl;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Memutar video media share donasi. Mod tidak punya decoder video, jadi memakai program luar
 * yang harus terpasang di PC pengguna: ffmpeg (wajib) dan yt-dlp (hanya untuk link YouTube/TikTok).
 * Alur: unduh file (atau yt-dlp) ke folder sementara -> ffmpeg ekstrak audio WAV (diputar lewat javax.sound)
 * -> ffmpeg mengeluarkan frame MJPEG ke pipe -> frame dijadikan tekstur sesuai jam video.
 * Keamanan: ffmpeg hanya menerima FILE LOKAL (protocol_whitelist file,pipe); yt-dlp hanya untuk host
 * YouTube/TikTok dan argumen URL diberi "--"; ukuran dan durasi dibatasi; semua proses ada batas waktu.
 */
public class VideoPlayer {
    private static final int FPS = 12;
    private static final int WIDTH = 320;
    private static final long MAX_BYTES = 25L * 1024 * 1024;
    private static final AtomicInteger SEQ = new AtomicInteger();
    private static final java.util.Map<String, Boolean> TOOL_OK = new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.Map<String, Long> TOOL_FAIL = new java.util.concurrent.ConcurrentHashMap<>();

    private final ConfigManager cfg;
    private final String src;
    private final int id = SEQ.incrementAndGet();
    private final ArrayBlockingQueue<byte[]> frames = new ArrayBlockingQueue<>(4);
    private final int maxSeconds;

    private volatile boolean stopped;
    private volatile boolean failed;
    private volatile boolean decodeDone;
    private volatile String status = "";
    private volatile boolean firstFrame;
    private volatile long startMs;      // saat frame pertama ditampilkan
    private volatile int frameIndex;
    private volatile Identifier texture;
    private volatile int w, h;
    private Process proc;
    private Clip clip;
    private Path tmp;
    private long lastFrameMs;

    public VideoPlayer(ConfigManager cfg, String src) {
        this.cfg = cfg;
        this.src = src == null ? "" : src;
        this.maxSeconds = Math.max(3, Math.min(60, cfg.mediaVideoMaxSeconds));
    }

    // ---------------- status ----------------
    /** true saat sudah ada frame pertama atau gagal (tidak perlu ditunggu lagi). */
    public boolean settled() { return firstFrame || failed || !frames.isEmpty(); }

    public boolean failed() { return failed; }

    public String status() { return status; }

    public boolean finished() { return failed || (decodeDone && frames.isEmpty()); }

    public Identifier texture() { return texture; }

    public int width() { return w; }

    public int height() { return h; }

    /** Waktu (ms epoch) frame terakhir diterima, 0 jika belum mulai. */
    public long lastFrameAt() { return lastFrameMs; }

    public long startedAt() { return startMs; }

    public int maxSeconds() { return maxSeconds; }

    // ---------------- alat luar ----------------
    private static String toolPath(String custom, String def) {
        return custom == null || custom.isBlank() ? def : custom.trim();
    }

    static boolean toolAvailable(String exe, String versionArg) {
        Boolean known = TOOL_OK.get(exe);
        if (known != null) return known;
        Long failedAt = TOOL_FAIL.get(exe);
        if (failedAt != null && System.currentTimeMillis() - failedAt < 10_000) return false; // cek ulang tiap 10 dtk
        boolean ok = probe(exe, versionArg);
        if (ok) TOOL_OK.put(exe, true);
        else TOOL_FAIL.put(exe, System.currentTimeMillis());
        return ok;
    }

    private static boolean probe(String exe, String versionArg) {
        {
            try {
                Process p = new ProcessBuilder(exe, versionArg).redirectErrorStream(true).start();
                p.getInputStream().readAllBytes();
                if (!p.waitFor(8, TimeUnit.SECONDS)) {
                    p.destroyForcibly();
                    return false;
                }
                return p.exitValue() == 0;
            } catch (Exception e) {
                return false;
            }
        }
    }

    public static boolean ffmpegAvailable(ConfigManager cfg) {
        return toolAvailable(toolPath(cfg.ffmpegPath, "ffmpeg"), "-version");
    }

    static boolean downloadableHost(String url) {
        try {
            String host = URI.create(url).getHost();
            if (host == null) return false;
            host = host.toLowerCase(Locale.ROOT);
            return host.equals("youtu.be") || host.endsWith(".youtu.be") || host.equals("youtube.com")
                    || host.endsWith(".youtube.com") || host.equals("tiktok.com") || host.endsWith(".tiktok.com");
        } catch (Exception e) {
            return false;
        }
    }

    // ---------------- jalur kerja (thread latar) ----------------
    public void run() {
        try {
            status = T.t("downloading video...");
            String ffmpeg = toolPath(cfg.ffmpegPath, "ffmpeg");
            if (!toolAvailable(ffmpeg, "-version")) {
                fail(T.t("ffmpeg not found"));
                return;
            }
            tmp = Files.createTempDirectory("livechat_media");
            tmp.toFile().deleteOnExit();
            boolean sim = src.equals("sim:testvideo");
            Path file = null;
            if (!sim) {
                file = obtain();
                if (file == null || stopped) return;
            }
            prepareAudio(ffmpeg, file, sim);
            if (stopped) return;
            decodeFrames(ffmpeg, file, sim);
        } catch (Exception e) {
            if (!stopped) fail(T.t("video failed"));
            LiveChatMod.LOGGER.warn("Video share failed: {}", e.toString());
        } finally {
            decodeDone = true;
        }
    }

    private void fail(String why) {
        failed = true;
        status = why;
        LiveChatMod.chat().notice(T.t("Video share") + ": " + why);
    }

    private Path obtain() throws Exception {
        if (!src.startsWith("https://")) {
            fail(T.t("video failed"));
            return null;
        }
        if (downloadableHost(src)) {
            String ytdlp = toolPath(cfg.ytdlpPath, "yt-dlp");
            if (!toolAvailable(ytdlp, "--version")) {
                fail(T.t("yt-dlp not found"));
                return null;
            }
            List<String> cmd = new ArrayList<>(List.of(ytdlp, "--no-config", "--no-playlist", "--no-exec",
                    "--max-filesize", "25M", "--socket-timeout", "10",
                    "--match-filters", "duration<=600",
                    "-f", "best[height<=360][ext=mp4]/best[height<=360]/worst",
                    "-o", tmp.resolve("v.%(ext)s").toString(), "--", src));
            String tail = runTool(cmd, 90);
            try (var s = Files.list(tmp)) {
                for (Path p : (Iterable<Path>) s::iterator) {
                    String n = p.getFileName().toString();
                    if (n.startsWith("v.") && !n.endsWith(".part") && !n.endsWith(".ytdl") && Files.size(p) > 0) return p;
                }
            }
            LiveChatMod.LOGGER.warn("yt-dlp output: {}", tail);
            fail("yt-dlp: " + (tail.isBlank() ? T.t("video failed") : tail));
            return null;
        }
        Path f = tmp.resolve("v.bin");
        MediaShare.downloadTo(src, f, MAX_BYTES);
        return f;
    }

    /** Jalankan program luar, kembalikan baris ERROR/WARNING terakhir dari outputnya (untuk pesan galat). */
    private String runTool(List<String> cmd, int timeoutSec) throws Exception {
        Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
        synchronized (this) { proc = p; }
        String last = "";
        try (java.io.BufferedReader r = new java.io.BufferedReader(
                new java.io.InputStreamReader(p.getInputStream(), java.nio.charset.StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) {
                String l = line.trim();
                if (l.startsWith("ERROR") || l.startsWith("WARNING")) last = l;
            }
        }
        if (!p.waitFor(timeoutSec, TimeUnit.SECONDS)) {
            p.destroyForcibly();
            throw new IOException("timeout");
        }
        return last.length() > 200 ? last.substring(0, 200) : last;
    }

    private void prepareAudio(String ffmpeg, Path file, boolean sim) {
        try {
            Path wav = tmp.resolve("a.wav");
            List<String> cmd = new ArrayList<>(List.of(ffmpeg, "-hide_banner", "-loglevel", "error", "-y"));
            if (sim) {
                cmd.addAll(List.of("-f", "lavfi", "-i", "sine=frequency=330:duration=" + Math.min(6, maxSeconds)));
            } else {
                cmd.addAll(List.of("-protocol_whitelist", "file,pipe", "-i", file.toString(),
                        "-vn", "-t", String.valueOf(maxSeconds)));
            }
            cmd.addAll(List.of("-ac", "2", "-ar", "44100", "-c:a", "pcm_s16le", wav.toString()));
            runTool(cmd, 40);
            status = T.t("loading...");
            if (!Files.isRegularFile(wav) || Files.size(wav) < 1000) return; // video tanpa audio
            AudioInputStream ais = AudioSystem.getAudioInputStream(wav.toFile());
            Clip c = AudioSystem.getClip();
            c.open(ais);
            if (c.isControlSupported(FloatControl.Type.MASTER_GAIN)) {
                FloatControl g = (FloatControl) c.getControl(FloatControl.Type.MASTER_GAIN);
                float vol = Math.max(0.0001f, cfg.mediaVolume / 100f);
                float db = (float) (20.0 * Math.log10(vol));
                g.setValue(Math.max(g.getMinimum(), Math.min(g.getMaximum(), db)));
            }
            synchronized (this) {
                if (stopped) c.close();
                else clip = c;
            }
        } catch (Exception e) {
            LiveChatMod.LOGGER.info("Video audio skipped: {}", e.toString());
        }
    }

    private void decodeFrames(String ffmpeg, Path file, boolean sim) throws Exception {
        List<String> cmd = new ArrayList<>(List.of(ffmpeg, "-hide_banner", "-loglevel", "error"));
        if (sim) {
            cmd.addAll(List.of("-f", "lavfi", "-i", "testsrc2=size=" + WIDTH + "x180:rate=" + FPS,
                    "-t", String.valueOf(Math.min(6, maxSeconds))));
        } else {
            cmd.addAll(List.of("-protocol_whitelist", "file,pipe", "-i", file.toString(),
                    "-t", String.valueOf(maxSeconds), "-an"));
        }
        cmd.addAll(List.of("-vf", "fps=" + FPS + ",scale=" + WIDTH + ":-2", "-f", "image2pipe", "-c:v", "mjpeg",
                "-q:v", "5", "pipe:1"));
        Process p = new ProcessBuilder(cmd).redirectError(ProcessBuilder.Redirect.DISCARD).start();
        synchronized (this) {
            if (stopped) {
                p.destroyForcibly();
                return;
            }
            proc = p;
        }
        try (InputStream in = p.getInputStream()) {
            ByteArrayOutputStream cur = new ByteArrayOutputStream(64 * 1024);
            byte[] buf = new byte[32 * 1024];
            int prev = -1, n;
            while (!stopped && (n = in.read(buf)) > 0) {
                for (int i = 0; i < n; i++) {
                    int b = buf[i] & 0xFF;
                    cur.write(b);
                    if (prev == 0xFF && b == 0xD9) { // akhir satu frame JPEG
                        pushFrame(cur.toByteArray());
                        cur.reset();
                    }
                    prev = b;
                    if (cur.size() > 4 * 1024 * 1024) throw new IOException("frame too large");
                }
            }
        } finally {
            p.destroyForcibly();
        }
    }

    private void pushFrame(byte[] jpeg) throws Exception {
        BufferedImage bi = ImageIO.read(new ByteArrayInputStream(jpeg));
        if (bi == null) return;
        ByteArrayOutputStream png = new ByteArrayOutputStream();
        ImageIO.write(bi, "png", png);
        w = bi.getWidth();
        h = bi.getHeight();
        byte[] data = png.toByteArray();
        while (!stopped && !frames.offer(data, 200, TimeUnit.MILLISECONDS)) { /* tunggu render menyusul */ }
    }

    // ---------------- thread render ----------------
    /** Dipanggil dari thread render tiap gambar: ambil frame yang sudah waktunya jadi tekstur. */
    public void pump(long now) {
        if (stopped || failed) return;
        byte[] latest = null;
        if (!firstFrame) {
            latest = frames.poll();
            if (latest != null) {
                startMs = now;
                frameIndex = 1;
                firstFrame = true;
                lastFrameMs = now;
                Clip c;
                synchronized (this) { c = clip; }
                if (c != null) c.start();
            }
        } else {
            long due = (now - startMs) * FPS / 1000L + 1; // jumlah frame yang seharusnya sudah tampil
            while (frameIndex < due) {
                byte[] f = frames.poll();
                if (f == null) break;
                latest = f;
                frameIndex++;
            }
            if (latest != null) lastFrameMs = now;
        }
        if (latest == null) return;
        try {
            NativeImage ni = NativeImage.read(new ByteArrayInputStream(latest));
            MinecraftClient mc = MinecraftClient.getInstance();
            Identifier next = Identifier.of("livechat", "video_" + id + "_" + frameIndex);
            mc.getTextureManager().registerTexture(next, new NativeImageBackedTexture(ni));
            Identifier old = texture;
            texture = next;
            if (old != null) mc.getTextureManager().destroyTexture(old);
        } catch (Exception e) {
            LiveChatMod.LOGGER.warn("Video frame failed: {}", e.toString());
        }
    }

    /** Hentikan semua: proses, audio, tekstur, folder sementara. Aman dipanggil berulang. */
    public void stop() {
        stopped = true;
        Process p;
        Clip c;
        synchronized (this) {
            p = proc;
            c = clip;
            clip = null;
        }
        if (p != null) p.destroyForcibly();
        if (c != null) {
            try { c.stop(); c.close(); } catch (Exception ignored) { }
        }
        frames.clear();
        Identifier t = texture;
        texture = null;
        if (t != null) {
            MinecraftClient mc = MinecraftClient.getInstance();
            mc.execute(() -> mc.getTextureManager().destroyTexture(t));
        }
        Path dir = tmp;
        if (dir != null) {
            new Thread(() -> {
                try {
                    Thread.sleep(500);
                    try (var s = Files.walk(dir)) {
                        s.sorted(java.util.Comparator.reverseOrder()).map(Path::toFile).forEach(File::delete);
                    }
                } catch (Exception ignored) { }
            }, "livechat-media-clean").start();
        }
    }
}
