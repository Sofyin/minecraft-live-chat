package livechat;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.ChatFormatting;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Konfigurasi mod, disimpan di config/livechat.json. Bisa diubah lewat layar pengaturan (tombol K). */
public class ConfigManager {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path PATH = FabricLoader.getInstance().getConfigDir().resolve("livechat.json");

    /** Suara: "none", id suara Minecraft (mis. minecraft:block.note_block.pling) atau "file:nama.wav". */
    public static class SoundCfg {
        public String source = "none";
        public int volume = 100;
        public int pitch = 100; // hanya untuk suara Minecraft

        public SoundCfg() { }

        public static SoundCfg of(String source, int volume, int pitch) {
            SoundCfg s = new SoundCfg();
            s.source = source;
            s.volume = volume;
            s.pitch = pitch;
            return s;
        }
    }

    /** Efek partikel satu kejadian: aliran terus-menerus (main) dan ledakan sekali (burst). */
    public static class FxCfg {
        public String main = "none";
        public String burst = "none";
        public int perTick = 2;
        public int ticks = 30;
        public int burstCount = 30;
        public double radius = 1.5;
        public double rise = 0.05;
        public double burstSpeed = 0.4;

        public FxCfg() { }

        public static FxCfg of(String main, int perTick, int ticks, String burst, int burstCount, double burstSpeed) {
            FxCfg f = new FxCfg();
            f.main = main;
            f.perTick = perTick;
            f.ticks = ticks;
            f.burst = burst;
            f.burstCount = burstCount;
            f.burstSpeed = burstSpeed;
            return f;
        }
    }

    /** Posisi dan ukuran satu widget: anchor di layar + offset X/Y dari anchor + skala. */
    public static class Transform {
        public String anchor = "top-left"; // top-left, top-center, top-right, center-left, center, center-right, bottom-*
        public int x = 0;
        public int y = 0;
        public int scale = 100;
        public int bgOpacity = 100; // opacity latar widget (0..100 persen dari desain)

        public Transform() { }

        public static Transform of(String anchor, int x, int y, int scale) {
            Transform t = new Transform();
            t.anchor = anchor;
            t.x = x;
            t.y = y;
            t.scale = scale;
            return t;
        }
    }

    /** Widget web (seperti Browser Source OBS): halaman web dirender bridge lewat Chrome/Edge tanpa jendela. */
    public static class WebWidget {
        public boolean enabled = false;
        public String url = "";
        public int displayWidth = 200;   // lebar di layar (px GUI); tinggi mengikuti rasio render
        public int renderW = 480;        // ukuran halaman yang dirender (px)
        public int renderH = 270;
        public int fps = 4;              // 1..15
        public Transform tf = Transform.of("top-right", 6, 100, 100);

        public WebWidget() {
            tf.bgOpacity = 0; // overlay web biasanya sudah transparan; latar gelap opsional
        }

        public int displayHeight() {
            return Math.max(20, Math.round(displayWidth * (Math.max(90, renderH) / (float) Math.max(160, renderW))));
        }

        public boolean active() { return enabled && url != null && !url.isBlank(); }
    }

    public static final int WEB_SLOTS = 3;
    public List<WebWidget> webWidgets = new ArrayList<>();
    public String webBrowser = ""; // kosong = cari Chrome/Edge otomatis

    /** Pastikan daftar widget web lengkap (config lama belum punya). */
    private void fixup() {
        if (webWidgets == null) webWidgets = new ArrayList<>();
        while (webWidgets.size() < WEB_SLOTS) {
            WebWidget w = new WebWidget();
            w.tf.y = 100 + webWidgets.size() * 20;
            webWidgets.add(w);
        }
        for (WebWidget w : webWidgets) if (w.tf == null) w.tf = Transform.of("top-right", 6, 100, 100);
        if (webBrowser == null) webBrowser = "";
    }

    /** Pengali opacity latar untuk satu widget (per-widget x global), 0..1. */
    public float bgFactor(Transform t) {
        int a = t == null ? 100 : Math.max(0, Math.min(100, t.bgOpacity));
        int g = Math.max(0, Math.min(100, bgOpacityGlobal));
        return a / 100f * g / 100f;
    }

    // ---- Bahasa antarmuka: en, id, ja ----
    public String language = "en";
    public String uiTheme = "midnight"; // midnight, twitch, ocean, ember

    // ---- Koneksi ke bridge ----
    public String serverUrl = "ws://127.0.0.1:8765";
    public String token = ""; // kosong = tanpa token (bridge juga kosong)

    // ---- Sumber (dikirim ke bridge; kolom kosong = pakai bridge/config.json) ----
    public boolean tiktokEnabled = true;
    public String tiktokUsername = "";
    public boolean youtubeEnabled = false;
    public String youtubeMode = "pytchat"; // "pytchat" (tanpa API key) atau "api"
    public String youtubeVideo = "";
    public String youtubeApiKey = "";
    public int youtubeUnitsPerCoin = 1;
    public boolean twitchEnabled = false;
    public String twitchChannel = "";
    public boolean donationEnabled = false;
    public List<String> donationUrls = new ArrayList<>(List.of("")); // satu link per kolom; saat ini hanya Saweria yang terbaca
    public int donationRupiahPerCoin = 1000;
    public boolean spotifyEnabled = false;
    public String spotifyMode = "local"; // "local" = baca aplikasi Spotify (tanpa API/Premium), "api" = Spotify Web API
    public String spotifyClientId = "";
    public String spotifyClientSecret = "";
    public String spotifyRefreshToken = "";

    // ---- Tampilan ----
    public String prefix = "[LIVE]";
    public boolean showNormal = true;
    public boolean highlightPriority = true;
    public boolean highlightUrgent = true;
    public boolean showGifts = true;
    public boolean showFollows = true;
    public String displayMode = "both"; // "chat", "hud", atau "both"

    // ---- Platform: tag di chat dan logo ----
    public boolean platformTagChat = true;
    public boolean platformBadgeHud = true;
    public boolean platformBadgeBanner = true;
    public int platformBadgeSize = 11;
    public String platformColorTikTok = "#FE2C55";
    public String platformColorYouTube = "#FF0000";
    public String platformColorTwitch = "#9146FF";
    public String platformColorSaweria = "#FAA21B";

    // ---- Warna chat (hex "#RRGGBB"; nama warna Minecraft lama seperti "aqua" tetap terbaca) ----
    public String normalColor = "#55FFFF";
    public String priorityColor = "#FFAA00";
    public String urgentColor = "#FF5555";
    public String giftColor = "#FF55FF";

    // ---- Warna HUD ----
    public String hudNormalAccent = "#55FFFF";
    public String hudPriorityAccent = "#FFAA00";
    public String hudUrgentAccent = "#FF5555";

    // ---- Warna banner ----
    public String giftColor0 = "#55FF55";
    public String giftColor1 = "#55FFFF";
    public String giftColor2 = "#FFAA00";
    public String giftColor3 = "#FF55FF";
    public String followColor = "#FF55FF";
    public String subscribeColor = "#FFAA00";

    // ---- Kartu komentar (HUD) ----
    public Transform tfCards = Transform.of("top-right", 6, 30, 100);
    public int hudWidth = 190;
    public int hudMaxCards = 6;
    public int hudLifetimeSeconds = 10;
    public int hudOpacityPercent = 100;

    // ---- Banner gift/follow ----
    public Transform tfBanner = Transform.of("top-center", 0, 6, 100);

    // ---- Widget: posisi ----
    public Transform tfNowPlaying = Transform.of("top-left", 6, 6, 100);
    public Transform tfTopGifter = Transform.of("top-left", 6, 44, 100);
    public Transform tfGoals = Transform.of("top-center", 0, 40, 100);

    // ---- Lagu yang sedang diputar (Spotify) ----
    public boolean nowPlayingOn = true;
    public boolean npShowProgress = true;
    public boolean npEqualizer = true;
    public int npWidth = 170;
    public boolean npAnnounceChat = false;

    // ---- Top gifter ----
    public boolean topGifterOn = true;
    public int topGifterCount = 3;
    public int tgWidth = 150;

    // ---- Target (goal) ----
    public boolean goalFollowOn = true;
    public int goalFollowTarget = 10;
    public boolean goalLikeOn = true;
    public int goalLikeTarget = 1000;
    public boolean goalCoinOn = false;
    public int goalCoinTarget = 100;
    public boolean goalSubOn = false;
    public int goalSubTarget = 5;
    public boolean goalAutoNext = true; // setelah tercapai, target digandakan
    public int goalWidth = 170;
    public String goalColorFollow = "#FF55AA";
    public String goalColorLike = "#55FFFF";
    public String goalColorCoin = "#FFAA00";
    public String goalColorSub = "#AA66FF";

    // ---- Judul widget (kosong = judul bawaan, ikut bahasa) ----
    public String tgTitle = "";
    public String donationTitle = "";
    public String goalLabelFollow = "";
    public String goalLabelLike = "";
    public String goalLabelCoin = "";
    public String goalLabelSub = "";

    // ---- Total donasi ----
    public boolean donationTotalOn = true;
    public Transform tfDonation = Transform.of("top-left", 6, 100, 100);
    public int donationWidth = 150;
    public String donationCurrency = "Rp";
    public long donationTotal = 0;          // tersimpan antar sesi
    public boolean donationGoalOn = false;
    public int donationGoalTarget = 1000000;
    public String donationColor = "#FAA21B";

    // ---- Media share saat donasi ----
    public boolean mediaOn = true;
    public Transform tfMedia = Transform.of("bottom-right", 6, 40, 100);
    public int mediaWidth = 160;
    public int mediaSeconds = 8;
    public boolean mediaVideo = true;       // putar video donasi (butuh ffmpeg)
    public int mediaVolume = 60;            // volume suara video 0..100
    public int mediaVideoMaxSeconds = 20;   // potong video setelah sekian detik
    public String ffmpegPath = "";          // kosong = cari di PATH
    public String ytdlpPath = "";           // kosong = cari di PATH
    public int bgOpacityGlobal = 100;       // pengali opacity latar semua widget (persen)

    // ---- Catatan (widget bebas diisi, default mati) ----
    public boolean noteOn = false;
    public Transform tfNote = Transform.of("top-left", 6, 140, 100);
    public int noteWidth = 150;
    public String noteTitle = "";
    public String noteText = "";
    public String noteColor = "#FFD166";

    // ---- Riwayat chat dan pesan koneksi ----
    public int historyMax = 200; // 0 = riwayat dimatikan
    public boolean showStatusMessages = true;
    public boolean showBridgeErrors = true;

    // ---- Gaya animasi masuk: slide, fade, zoom, drop ----
    public String animStyleCards = "slide";
    public String animStyleBanner = "drop";
    public String animStyleWidgets = "slide";

    // ---- Animasi ----
    public boolean animationsEnabled = true;
    public int animSpeedPercent = 100;
    public boolean cardBounce = true;
    public boolean cardShine = true;
    public boolean urgentShake = true;
    public boolean urgentPulse = true;
    public boolean bannerPop = true;
    public boolean bannerShine = true;
    public boolean bannerSparkles = true;
    public boolean bannerCountUp = true;
    public boolean rainbowTitle = true;
    public int bannerSeconds = 4;

    // ---- Suara ----
    public boolean soundsEnabled = true;
    public int soundMasterVolume = 100;
    public SoundCfg soundNormal = SoundCfg.of("none", 100, 100);
    public SoundCfg soundPriority = SoundCfg.of("minecraft:block.note_block.bell", 60, 100);
    public SoundCfg soundUrgent = SoundCfg.of("minecraft:block.note_block.pling", 100, 150);
    public SoundCfg soundGift0 = SoundCfg.of("none", 100, 100);
    public SoundCfg soundGift1 = SoundCfg.of("minecraft:entity.experience_orb.pickup", 100, 100);
    public SoundCfg soundGift2 = SoundCfg.of("minecraft:entity.player.levelup", 100, 100);
    public SoundCfg soundGift3 = SoundCfg.of("minecraft:ui.toast.challenge_complete", 100, 100);
    public SoundCfg soundFollow = SoundCfg.of("minecraft:entity.experience_orb.pickup", 70, 150);
    public SoundCfg soundSubscribe = SoundCfg.of("minecraft:ui.toast.challenge_complete", 100, 100);
    public SoundCfg soundGoal = SoundCfg.of("minecraft:ui.toast.challenge_complete", 100, 100);
    public SoundCfg soundTrack = SoundCfg.of("none", 100, 100);

    // ---- Efek partikel ----
    public boolean effectsEnabled = true;
    public boolean effectsGift = true;
    public boolean effectsFollow = true;
    public boolean giftBanner = true;
    public int particleDensityPercent = 100;
    public int giftTier1Coins = 10;   // di bawah ini: efek kecil
    public int giftTier2Coins = 100;  // efek sedang
    public int giftTier3Coins = 500;  // efek besar
    public FxCfg fxGift0 = FxCfg.of("happy_villager", 1, 20, "none", 0, 0.3);
    public FxCfg fxGift1 = FxCfg.of("heart", 2, 30, "firework", 20, 0.25);
    public FxCfg fxGift2 = FxCfg.of("heart", 3, 40, "totem_of_undying", 50, 0.45);
    public FxCfg fxGift3 = FxCfg.of("end_rod", 4, 80, "totem_of_undying", 140, 0.6);
    public FxCfg fxFollow = FxCfg.of("heart", 1, 30, "none", 0, 0.3);
    public FxCfg fxSubscribe = FxCfg.of("firework", 3, 40, "totem_of_undying", 50, 0.45);
    public FxCfg fxGoal = FxCfg.of("firework", 4, 60, "totem_of_undying", 100, 0.55);

    // ---- Peringatan Urgent ----
    public boolean urgentTitle = true;
    public int urgentTitleSeconds = 3;

    // ---- Antrean ----
    public int normalPerSecond = 3;
    public int priorityPerSecond = 1;
    public int normalQueueMax = 100;
    public int priorityQueueMax = 30;
    public int urgentQueueMax = 50;
    public int duplicateWindowSeconds = 10;
    public int maxMessageLength = 200;

    // ---- Reconnect ----
    public int reconnectMinSeconds = 2;
    public int reconnectMaxSeconds = 30;

    // ---- Folder data (suara .wav dan logo .png kustom) ----
    public static Path dataDir() {
        return FabricLoader.getInstance().getConfigDir().resolve("livechat");
    }

    // ---- Util warna ----
    public static Integer parseHex(String s) {
        if (s == null) return null;
        s = s.trim();
        if (s.startsWith("#")) s = s.substring(1);
        if (!s.matches("[0-9a-fA-F]{6}")) return null;
        return Integer.parseInt(s, 16);
    }

    /** Membaca warna dari "#RRGGBB" atau nama warna Minecraft; kalau gagal pakai def. */
    public static int rgb(String s, int def) {
        Integer v = parseHex(s);
        if (v != null) return v;
        if (s != null) {
            ChatFormatting f = ChatFormatting.getByName(s.trim().toLowerCase());
            if (f != null && f.getColorValue() != null) return f.getColorValue();
        }
        return def;
    }

    public static String hex(int rgb) {
        return String.format("#%06X", rgb & 0xFFFFFF);
    }

    /** Pengaturan sumber untuk dikirim ke bridge. */
    public String sourcesJson() {
        JsonObject o = new JsonObject();
        o.addProperty("type", "config");

        JsonObject tt = new JsonObject();
        tt.addProperty("enabled", tiktokEnabled);
        tt.addProperty("username", tiktokUsername.replace("@", "").trim());
        o.add("tiktok", tt);

        JsonObject yt = new JsonObject();
        yt.addProperty("enabled", youtubeEnabled);
        yt.addProperty("mode", youtubeMode);
        yt.addProperty("video", youtubeVideo);
        yt.addProperty("api_key", youtubeApiKey);
        yt.addProperty("units_per_coin", Math.max(1, youtubeUnitsPerCoin));
        o.add("youtube", yt);

        JsonObject tw = new JsonObject();
        tw.addProperty("enabled", twitchEnabled);
        tw.addProperty("channel", twitchChannel);
        o.add("twitch", tw);

        JsonObject dn = new JsonObject();
        dn.addProperty("enabled", donationEnabled);
        com.google.gson.JsonArray urls = new com.google.gson.JsonArray();
        for (String u : donationUrls) if (u != null && !u.isBlank()) urls.add(u.trim());
        dn.add("urls", urls);
        dn.addProperty("rupiah_per_coin", Math.max(1, donationRupiahPerCoin));
        o.add("donation", dn);

        JsonObject sp = new JsonObject();
        sp.addProperty("enabled", spotifyEnabled);
        sp.addProperty("mode", spotifyMode);
        sp.addProperty("client_id", spotifyClientId);
        sp.addProperty("client_secret", spotifyClientSecret);
        sp.addProperty("refresh_token", spotifyRefreshToken);
        o.add("spotify", sp);

        JsonObject web = new JsonObject();
        com.google.gson.JsonArray items = new com.google.gson.JsonArray();
        for (int i = 0; i < webWidgets.size(); i++) {
            WebWidget w = webWidgets.get(i);
            if (!w.active()) continue;
            JsonObject it = new JsonObject();
            it.addProperty("id", "w" + (i + 1));
            it.addProperty("url", w.url.trim());
            it.addProperty("w", Math.max(160, Math.min(1280, w.renderW)));
            it.addProperty("h", Math.max(90, Math.min(1024, w.renderH)));
            it.addProperty("fps", Math.max(1, Math.min(15, w.fps)));
            items.add(it);
        }
        web.addProperty("enabled", items.size() > 0);
        web.addProperty("browser", webBrowser.trim());
        web.add("items", items);
        o.add("web", web);
        return o.toString();
    }

    // ---- Simpan / muat ----
    public static ConfigManager load() {
        try {
            if (Files.exists(PATH)) {
                ConfigManager c = GSON.fromJson(Files.readString(PATH), ConfigManager.class);
                if (c != null) {
                    c.fixup();
                    c.save(); // tulis ulang agar field baru muncul di file
                    return c;
                }
            }
        } catch (Exception e) {
            LiveChatMod.LOGGER.error("Gagal membaca config, memakai default", e);
        }
        ConfigManager c = new ConfigManager();
        c.fixup();
        c.save();
        return c;
    }

    public void save() {
        try {
            Files.createDirectories(PATH.getParent());
            Files.writeString(PATH, GSON.toJson(this));
        } catch (IOException e) {
            LiveChatMod.LOGGER.error("Gagal menyimpan config", e);
        }
    }
}
