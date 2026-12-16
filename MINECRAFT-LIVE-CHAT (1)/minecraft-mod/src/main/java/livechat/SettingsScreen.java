package livechat;

import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;
import java.util.function.Supplier;

/**
 * Layar pengaturan bergaya Mod Menu: sidebar kategori di kiri, daftar yang bisa di-scroll di kanan.
 * Setiap widget (kartu, banner, lagu, top gifter, target) punya halaman sendiri dengan pratinjau kecil
 * dan transform (anchor, X, Y, skala). Semua teks lewat T.t() sehingga bisa Inggris/Indonesia/Jepang.
 */
public class SettingsScreen extends Screen {
    private static final int[] PALETTE = {
            0x55FFFF, 0xFFAA00, 0xFF5555, 0xFF55FF, 0x55FF55, 0xFFFF55,
            0xFFFFFF, 0xAAAAAA, 0x5555FF, 0xFF8800, 0x00D5FF, 0xB266FF
    };

    private record Side(String id, String label, boolean header) { }

    private static final Side[] SIDE = {
            new Side("general", "General", false),
            new Side("sources", "Sources", false),
            new Side("sounds", "Sounds", false),
            new Side("particles", "Particles", false),
            new Side("colors", "Colors", false),
            new Side("animation", "Animation", false),
            new Side("", "WIDGETS", true),
            new Side("w_cards", "Chat Cards", false),
            new Side("w_banner", "Banner", false),
            new Side("w_nowplaying", "Now Playing", false),
            new Side("w_topgifter", "Top Gifters", false),
            new Side("w_goals", "Goals", false),
            new Side("w_donation", "Donation Total", false),
            new Side("w_media", "Media Share", false),
            new Side("w_note", "Note", false),
            new Side("w_web0", "Web widget 1", false),
            new Side("w_web1", "Web widget 2", false),
            new Side("w_web2", "Web widget 3", false),
            new Side("", "SYSTEM", true),
            new Side("connection", "Connection", false)
    };

    private static String lastCat = "general";
    private static double lastScroll = 0;
    private static List<String> gameSounds;

    private final ConfigManager cfg = LiveChatMod.config();
    private final Screen parent;
    private final List<Row> rows = new ArrayList<>();

    private String cat = lastCat;
    private double scroll = lastScroll;
    private int sideScroll = 0;
    private int sideW = 124;
    private int contentX, contentW, viewTop, viewBottom, contentH;
    private AbstractWidget dragging;
    private EditBox focusedField;
    private boolean rebuild = false;

    public SettingsScreen() {
        this(null);
    }

    /** parent = layar yang membuka pengaturan (mis. daftar Mod Menu); ditampilkan lagi saat ditutup. */
    public SettingsScreen(Screen parent) {
        super(Component.literal("Live Chat Bridge"));
        this.parent = parent;
    }

    @Override
    public void onClose() {
        if (minecraft != null) minecraft.gui.setScreen(parent);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void removed() {
        cfg.save();
        LiveChatMod.pushConfig(); // kirim username/API key terbaru ke bridge
    }

    // ================= init =================
    @Override
    protected void init() {
        contentX = sideW + 12;
        contentW = width - contentX - 10;
        boolean widgetPage = isWidgetPage();
        viewBottom = height - 30;
        viewTop = 42 + (widgetPage ? previewH() + 8 : 0);
        rows.clear();
        dragging = null;
        focusedField = null;
        buildRows();

        addRenderableWidget(Button.builder(Component.literal(T.name(cfg.language)), b -> cycleLanguage())
                .bounds(width - 10 - 100, 8, 100, 18).build());

        // baris bawah: simulasi + selesai
        int by = height - 24;
        addRenderableWidget(Button.builder(Component.literal(T.t("Done")), b -> onClose())
                .bounds(width - 10 - 56, by, 56, 18).build());
        String simLabel = T.t("Open simulation (full screen)");
        addRenderableWidget(Button.builder(Component.literal(simLabel), b -> {
            lastScroll = scroll;
            minecraft.gui.setScreen(new SimulationScreen(this));
        }).bounds(contentX, by, Math.min(contentW - 70, font.width(simLabel) + 20), 18).build());
    }

    private void cycleLanguage() {
        int idx = 0;
        for (int i = 0; i < T.LANGS.length; i++) if (T.LANGS[i].equals(cfg.language)) idx = i;
        cfg.language = T.LANGS[(idx + 1) % T.LANGS.length];
        T.setLanguage(cfg.language);
        cfg.save();
        lastScroll = scroll;
        clearAndInit();
    }

    private boolean isWidgetPage() { return cat.startsWith("w_"); }

    private void openCat(String id) {
        cat = id;
        lastCat = id;
        scroll = 0;
        lastScroll = 0;
        clearAndInit();
    }

    private ConfigManager.Transform currentTransform() {
        return switch (cat) {
            case "w_cards" -> cfg.tfCards;
            case "w_banner" -> cfg.tfBanner;
            case "w_nowplaying" -> cfg.tfNowPlaying;
            case "w_topgifter" -> cfg.tfTopGifter;
            case "w_goals" -> cfg.tfGoals;
            case "w_donation" -> cfg.tfDonation;
            case "w_media" -> cfg.tfMedia;
            case "w_note" -> cfg.tfNote;
            case "w_web0" -> cfg.webWidgets.get(0).tf;
            case "w_web1" -> cfg.webWidgets.get(1).tf;
            case "w_web2" -> cfg.webWidgets.get(2).tf;
            default -> null;
        };
    }

    // ================= halaman =================
    private void buildRows() {
        switch (cat) {
            case "general" -> {
                header("Display");
                choice("Display mode", new String[]{"chat", "hud", "both"}, () -> cfg.displayMode,
                        v -> cfg.displayMode = v, v -> T.t(v.equals("chat") ? "Chat only" : v.equals("hud") ? "HUD only" : "Chat + HUD"));
                toggle("Show normal comments", () -> cfg.showNormal, v -> cfg.showNormal = v);
                toggle("Highlight priority", () -> cfg.highlightPriority, v -> cfg.highlightPriority = v);
                toggle("Highlight urgent", () -> cfg.highlightUrgent, v -> cfg.highlightUrgent = v);
                toggle("Show gifts", () -> cfg.showGifts, v -> cfg.showGifts = v);
                toggle("Show follows", () -> cfg.showFollows, v -> cfg.showFollows = v);
                text("Chat prefix", () -> cfg.prefix, v -> cfg.prefix = v, 12);
                header("Appearance");
                choice("Settings theme", Theme.NAMES, () -> cfg.uiTheme, v -> cfg.uiTheme = v, Theme::label);
                header("Widgets");
                slider("All widgets background opacity", 0, 100, "%", () -> cfg.bgOpacityGlobal, v -> cfg.bgOpacityGlobal = v, false);
                info("Multiplies the per-widget Background opacity (set on each widget's page). 0 = text only, no background.");
                header("Connection messages");
                toggle("Show connecting / disconnected messages", () -> cfg.showStatusMessages, v -> cfg.showStatusMessages = v);
                toggle("Show bridge error messages", () -> cfg.showBridgeErrors, v -> cfg.showBridgeErrors = v);
                header("Chat history");
                slider("History size (messages)", 0, 1000, "", () -> cfg.historyMax, v -> cfg.historyMax = v, false);
                info("Messages that already faded from the screen are kept here. Older ones beyond this number are deleted. 0 = off. Open with key H or /livechat history.");
                button("", "Open chat history", () -> minecraft.gui.setScreen(new HistoryScreen(this)));
                header("Urgent alert");
                toggle("Title on Urgent", () -> cfg.urgentTitle, v -> cfg.urgentTitle = v);
                slider("Title duration", 1, 8, " s", () -> cfg.urgentTitleSeconds, v -> cfg.urgentTitleSeconds = v, false);
                header("Queue");
                slider("Max message length", 50, 256, "", () -> cfg.maxMessageLength, v -> cfg.maxMessageLength = v, false);
                slider("Normal per second", 1, 10, "", () -> cfg.normalPerSecond, v -> cfg.normalPerSecond = v, false);
                slider("Priority per second", 1, 5, "", () -> cfg.priorityPerSecond, v -> cfg.priorityPerSecond = v, false);
                slider("Normal queue size", 10, 300, "", () -> cfg.normalQueueMax, v -> cfg.normalQueueMax = v, false);
                slider("Priority queue size", 5, 100, "", () -> cfg.priorityQueueMax, v -> cfg.priorityQueueMax = v, false);
                header("Platform badges");
                toggle("Platform tag in chat", () -> cfg.platformTagChat, v -> cfg.platformTagChat = v);
                slider("Badge size", 8, 20, " px", () -> cfg.platformBadgeSize, v -> cfg.platformBadgeSize = v, false);
                for (String pl : Platforms.ALL) rows.add(new LogoRow(pl));
                info("Import any image (PNG/JPG/GIF) as the logo of each platform. Reset goes back to the built-in logo.");
            }
            case "sources" -> {
                header("TikTok");
                toggle("Enabled", () -> cfg.tiktokEnabled, v -> cfg.tiktokEnabled = v);
                text("Username", () -> cfg.tiktokUsername, v -> cfg.tiktokUsername = v, 40);
                header("YouTube");
                toggle("Enabled", () -> cfg.youtubeEnabled, v -> cfg.youtubeEnabled = v);
                choice("Mode", new String[]{"pytchat", "api"}, () -> cfg.youtubeMode, v -> cfg.youtubeMode = v,
                        v -> v.equals("api") ? T.t("Data API (own key)") : T.t("pytchat (no key)"));
                text("Video link / ID", () -> cfg.youtubeVideo, v -> cfg.youtubeVideo = v, 120);
                text("API key", () -> cfg.youtubeApiKey, v -> cfg.youtubeApiKey = v, 80);
                header("Twitch");
                toggle("Enabled", () -> cfg.twitchEnabled, v -> cfg.twitchEnabled = v);
                text("Channel", () -> cfg.twitchChannel, v -> cfg.twitchChannel = v, 60);
                info("Twitch: chat, bits and subs only. Follow events are not available.");
                header("Donation");
                toggle("Enabled", () -> cfg.donationEnabled, v -> cfg.donationEnabled = v);
                if (cfg.donationUrls.isEmpty()) cfg.donationUrls.add("");
                for (int i = 0; i < cfg.donationUrls.size(); i++) rows.add(new UrlRow(i));
                button("", "+ Add link", () -> { cfg.donationUrls.add(""); rebuild = true; });
                slider("Rupiah per coin", 100, 10000, "", () -> cfg.donationRupiahPerCoin, v -> cfg.donationRupiahPerCoin = v, false);
                info("Paste every donation page link here, one per field. Use + to add another. Currently only Saweria links are read; other sites show as unsupported.");
                header("Spotify");
                toggle("Enabled", () -> cfg.spotifyEnabled, v -> cfg.spotifyEnabled = v);
                choice("Mode", new String[]{"local", "web", "api"}, () -> cfg.spotifyMode, v -> { cfg.spotifyMode = v; rebuild = true; },
                        v -> v.equals("api") ? T.t("Spotify API (Premium)") : v.equals("web") ? T.t("Web player (no app, no API)") : T.t("Local app (no API, Free OK)"));
                if (cfg.spotifyMode.equals("api")) {
                    text("Client ID", () -> cfg.spotifyClientId, v -> cfg.spotifyClientId = v, 64);
                    text("Client secret", () -> cfg.spotifyClientSecret, v -> cfg.spotifyClientSecret = v, 64);
                    text("Refresh token", () -> cfg.spotifyRefreshToken, v -> cfg.spotifyRefreshToken = v, 300);
                    info("Get the refresh token by running spotify_auth.py (see README).");
                } else if (cfg.spotifyMode.equals("web")) {
                    info("Reads the song from open.spotify.com open in your browser (Chrome, Edge, Firefox, Brave...). No app, no key, Free OK. On Windows the Spotify tab must be the ACTIVE tab of its window; no progress bar.");
                } else {
                    info("Reads the song from the Spotify desktop app on this PC. Works with Free accounts and needs no key. Windows: shows title and artist only; macOS/Linux also give the progress.");
                }
                button("", "Apply sources to bridge", this::applySources);
            }
            case "sounds" -> {
                toggle("Sounds enabled", () -> cfg.soundsEnabled, v -> cfg.soundsEnabled = v);
                slider("Master volume", 0, 100, "%", () -> cfg.soundMasterVolume, v -> cfg.soundMasterVolume = v, false);
                info("Pick any game sound, or import your own file (WAV/AIFF/AU) from the \"My files\" tab.");
                header("Chat");
                sound("Normal comment", cfg.soundNormal);
                sound("Priority comment", cfg.soundPriority);
                sound("Urgent comment", cfg.soundUrgent);
                header("Gifts & events");
                sound("Gift (small)", cfg.soundGift0);
                sound("Gift (medium)", cfg.soundGift1);
                sound("Gift (large)", cfg.soundGift2);
                sound("Gift (huge)", cfg.soundGift3);
                sound("Follow", cfg.soundFollow);
                sound("Member", cfg.soundSubscribe);
                sound("Goal reached", cfg.soundGoal);
                sound("New song", cfg.soundTrack);
            }
            case "particles" -> {
                toggle("Particle effects", () -> cfg.effectsEnabled, v -> cfg.effectsEnabled = v);
                toggle("Gift / member effects", () -> cfg.effectsGift, v -> cfg.effectsGift = v);
                toggle("Follow effects", () -> cfg.effectsFollow, v -> cfg.effectsFollow = v);
                slider("Particle amount", 10, 300, "%", () -> cfg.particleDensityPercent, v -> cfg.particleDensityPercent = v, false);
                header("Gift tiers");
                slider("Medium gift from", 1, 100, " coin", () -> cfg.giftTier1Coins, v -> cfg.giftTier1Coins = v, false);
                slider("Large gift from", 10, 1000, " coin", () -> cfg.giftTier2Coins, v -> cfg.giftTier2Coins = v, false);
                slider("Huge gift from", 50, 5000, " coin", () -> cfg.giftTier3Coins, v -> cfg.giftTier3Coins = v, false);
                header("Effects");
                rows.add(new CaptionRow());
                fx("Gift (small)", cfg.fxGift0);
                fx("Gift (medium)", cfg.fxGift1);
                fx("Gift (large)", cfg.fxGift2);
                fx("Gift (huge)", cfg.fxGift3);
                fx("Follow", cfg.fxFollow);
                fx("Member", cfg.fxSubscribe);
                fx("Goal reached", cfg.fxGoal);
            }
            case "colors" -> {
                header("Chat");
                color("Normal", () -> cfg.normalColor, v -> cfg.normalColor = v);
                color("Priority", () -> cfg.priorityColor, v -> cfg.priorityColor = v);
                color("Urgent", () -> cfg.urgentColor, v -> cfg.urgentColor = v);
                color("Gift", () -> cfg.giftColor, v -> cfg.giftColor = v);
                header("HUD cards");
                color("Normal accent", () -> cfg.hudNormalAccent, v -> cfg.hudNormalAccent = v);
                color("Priority accent", () -> cfg.hudPriorityAccent, v -> cfg.hudPriorityAccent = v);
                color("Urgent accent", () -> cfg.hudUrgentAccent, v -> cfg.hudUrgentAccent = v);
                header("Banner");
                color("Gift (small)", () -> cfg.giftColor0, v -> cfg.giftColor0 = v);
                color("Gift (medium)", () -> cfg.giftColor1, v -> cfg.giftColor1 = v);
                color("Gift (large)", () -> cfg.giftColor2, v -> cfg.giftColor2 = v);
                color("Gift (huge)", () -> cfg.giftColor3, v -> cfg.giftColor3 = v);
                color("Follow", () -> cfg.followColor, v -> cfg.followColor = v);
                color("Member", () -> cfg.subscribeColor, v -> cfg.subscribeColor = v);
                header("Platforms");
                color("TikTok", () -> cfg.platformColorTikTok, v -> cfg.platformColorTikTok = v);
                color("YouTube", () -> cfg.platformColorYouTube, v -> cfg.platformColorYouTube = v);
                color("Twitch", () -> cfg.platformColorTwitch, v -> cfg.platformColorTwitch = v);
                color("Donation", () -> cfg.platformColorSaweria, v -> cfg.platformColorSaweria = v);
            }
            case "animation" -> {
                toggle("All animations", () -> cfg.animationsEnabled, v -> cfg.animationsEnabled = v);
                slider("Animation speed", 50, 250, "%", () -> cfg.animSpeedPercent, v -> cfg.animSpeedPercent = v, false);
                header("Entry style");
                choice("Chat cards", Anim.STYLES, () -> cfg.animStyleCards, v -> cfg.animStyleCards = v, Anim::label);
                choice("Banner", Anim.STYLES, () -> cfg.animStyleBanner, v -> cfg.animStyleBanner = v, Anim::label);
                choice("Widgets", Anim.STYLES, () -> cfg.animStyleWidgets, v -> cfg.animStyleWidgets = v, Anim::label);
                info("Slide, Fade, Zoom and Drop. Extra effects (bounce, shine, shake) are on each widget's page. Use the simulation to see them.");
            }
            case "w_cards" -> {
                transformRows(cfg.tfCards);
                header("Layout");
                slider("Width", 120, 320, "", () -> cfg.hudWidth, v -> cfg.hudWidth = v, false);
                slider("Max cards", 1, 12, "", () -> cfg.hudMaxCards, v -> cfg.hudMaxCards = v, false);
                slider("Card lifetime", 3, 30, " s", () -> cfg.hudLifetimeSeconds, v -> cfg.hudLifetimeSeconds = v, false);
                toggle("Platform badge", () -> cfg.platformBadgeHud, v -> cfg.platformBadgeHud = v);
                header("Animation");
                toggle("Bounce on entry", () -> cfg.cardBounce, v -> cfg.cardBounce = v);
                toggle("Shine", () -> cfg.cardShine, v -> cfg.cardShine = v);
                toggle("Urgent shake", () -> cfg.urgentShake, v -> cfg.urgentShake = v);
                toggle("Urgent pulse", () -> cfg.urgentPulse, v -> cfg.urgentPulse = v);
            }
            case "w_banner" -> {
                transformRows(cfg.tfBanner);
                header("Behavior");
                toggle("Show gift / follow banners", () -> cfg.giftBanner, v -> cfg.giftBanner = v);
                slider("Banner duration", 2, 10, " s", () -> cfg.bannerSeconds, v -> cfg.bannerSeconds = v, false);
                toggle("Platform badge", () -> cfg.platformBadgeBanner, v -> cfg.platformBadgeBanner = v);
                header("Animation");
                toggle("Pop", () -> cfg.bannerPop, v -> cfg.bannerPop = v);
                toggle("Shine", () -> cfg.bannerShine, v -> cfg.bannerShine = v);
                toggle("Sparkles", () -> cfg.bannerSparkles, v -> cfg.bannerSparkles = v);
                toggle("Coin count-up", () -> cfg.bannerCountUp, v -> cfg.bannerCountUp = v);
                toggle("Rainbow title", () -> cfg.rainbowTitle, v -> cfg.rainbowTitle = v);
            }
            case "w_nowplaying" -> {
                transformRows(cfg.tfNowPlaying);
                header("Behavior");
                toggle("Show widget", () -> cfg.nowPlayingOn, v -> cfg.nowPlayingOn = v);
                slider("Width", 100, 300, "", () -> cfg.npWidth, v -> cfg.npWidth = v, false);
                toggle("Progress bar", () -> cfg.npShowProgress, v -> cfg.npShowProgress = v);
                toggle("Equalizer", () -> cfg.npEqualizer, v -> cfg.npEqualizer = v);
                toggle("Announce new songs in chat", () -> cfg.npAnnounceChat, v -> cfg.npAnnounceChat = v);
                info("Needs Spotify enabled under Sources.");
            }
            case "w_topgifter" -> {
                transformRows(cfg.tfTopGifter);
                header("Behavior");
                toggle("Show widget", () -> cfg.topGifterOn, v -> cfg.topGifterOn = v);
                text("Title (empty = default)", () -> cfg.tgTitle, v -> cfg.tgTitle = v, 24);
                slider("Rows", 1, 10, "", () -> cfg.topGifterCount, v -> cfg.topGifterCount = v, false);
                slider("Width", 100, 300, "", () -> cfg.tgWidth, v -> cfg.tgWidth = v, false);
                toggle("Platform badge", () -> cfg.platformBadgeHud, v -> cfg.platformBadgeHud = v);
                button("", "Reset ranking", () -> LiveChatMod.chat().topGifters().reset());
            }
            case "w_goals" -> {
                transformRows(cfg.tfGoals);
                header("Layout");
                slider("Bar width", 100, 300, "", () -> cfg.goalWidth, v -> cfg.goalWidth = v, false);
                toggle("Double the goal after reaching it", () -> cfg.goalAutoNext, v -> cfg.goalAutoNext = v);
                header("Follow goal");
                toggle("Enabled", () -> cfg.goalFollowOn, v -> cfg.goalFollowOn = v);
                text("Title (empty = default)", () -> cfg.goalLabelFollow, v -> cfg.goalLabelFollow = v, 24);
                slider("Target", 1, 1000, "", () -> cfg.goalFollowTarget, v -> cfg.goalFollowTarget = v, true);
                color("Color", () -> cfg.goalColorFollow, v -> cfg.goalColorFollow = v);
                header("Like goal");
                toggle("Enabled", () -> cfg.goalLikeOn, v -> cfg.goalLikeOn = v);
                text("Title (empty = default)", () -> cfg.goalLabelLike, v -> cfg.goalLabelLike = v, 24);
                slider("Target", 10, 100000, "", () -> cfg.goalLikeTarget, v -> cfg.goalLikeTarget = v, false);
                color("Color", () -> cfg.goalColorLike, v -> cfg.goalColorLike = v);
                header("Coin goal");
                toggle("Enabled", () -> cfg.goalCoinOn, v -> cfg.goalCoinOn = v);
                text("Title (empty = default)", () -> cfg.goalLabelCoin, v -> cfg.goalLabelCoin = v, 24);
                slider("Target", 1, 100000, "", () -> cfg.goalCoinTarget, v -> cfg.goalCoinTarget = v, false);
                color("Color", () -> cfg.goalColorCoin, v -> cfg.goalColorCoin = v);
                header("Member goal");
                toggle("Enabled", () -> cfg.goalSubOn, v -> cfg.goalSubOn = v);
                text("Title (empty = default)", () -> cfg.goalLabelSub, v -> cfg.goalLabelSub = v, 24);
                slider("Target", 1, 1000, "", () -> cfg.goalSubTarget, v -> cfg.goalSubTarget = v, true);
                color("Color", () -> cfg.goalColorSub, v -> cfg.goalColorSub = v);
                button("", "Reset counters", () -> LiveChatMod.chat().goals().reset());
            }
            case "w_donation" -> {
                transformRows(cfg.tfDonation);
                header("Behavior");
                toggle("Show widget", () -> cfg.donationTotalOn, v -> cfg.donationTotalOn = v);
                text("Title (empty = default)", () -> cfg.donationTitle, v -> cfg.donationTitle = v, 24);
                slider("Width", 100, 300, "", () -> cfg.donationWidth, v -> cfg.donationWidth = v, false);
                text("Currency", () -> cfg.donationCurrency, v -> cfg.donationCurrency = v, 6);
                color("Color", () -> cfg.donationColor, v -> cfg.donationColor = v);
                header("Goal bar");
                toggle("Show goal bar", () -> cfg.donationGoalOn, v -> cfg.donationGoalOn = v);
                slider("Target", 10000, 100000000, "", () -> (int) Math.min(Integer.MAX_VALUE, cfg.donationGoalTarget),
                        v -> cfg.donationGoalTarget = v, false);
                info("Total donations received so far. It is saved between sessions.");
                button("", "Reset total", () -> { cfg.donationTotal = 0; cfg.save(); });
            }
            case "w_media" -> {
                transformRows(cfg.tfMedia);
                header("Behavior");
                toggle("Show media share", () -> cfg.mediaOn, v -> cfg.mediaOn = v);
                slider("Width", 80, 320, "", () -> cfg.mediaWidth, v -> cfg.mediaWidth = v, false);
                slider("Duration", 3, 30, " s", () -> cfg.mediaSeconds, v -> cfg.mediaSeconds = v, false);
                info("Shows the picture, GIF or YouTube thumbnail attached to a donation. Only https links are loaded.");
                header("Video");
                toggle("Play videos", () -> cfg.mediaVideo, v -> cfg.mediaVideo = v);
                slider("Video volume", 0, 100, "%", () -> cfg.mediaVolume, v -> cfg.mediaVolume = v, false);
                slider("Max video length", 3, 60, " s", () -> cfg.mediaVideoMaxSeconds, v -> cfg.mediaVideoMaxSeconds = v, false);
                text("ffmpeg path (empty = auto)", () -> cfg.ffmpegPath, v -> cfg.ffmpegPath = v, 260);
                text("yt-dlp path (empty = auto)", () -> cfg.ytdlpPath, v -> cfg.ytdlpPath = v, 260);
                rows.add(new LiveRow(() -> T.t("ffmpeg") + ": " + (VideoPlayer.ffmpegAvailable(cfg) ? T.t("found") : T.t("not found"))));
                info("Video needs ffmpeg installed on this PC (and yt-dlp for YouTube/TikTok links). Without them only the thumbnail is shown. Direct .mp4/.webm links need only ffmpeg.");
            }
            case "w_web0", "w_web1", "w_web2" -> {
                int wi = cat.charAt(cat.length() - 1) - '0';
                ConfigManager.WebWidget ww = cfg.webWidgets.get(wi);
                String wid = "w" + (wi + 1);
                transformRows(ww.tf);
                header("Web page");
                toggle("Enabled", () -> ww.enabled, v -> ww.enabled = v);
                text("URL (http/https)", () -> ww.url, v -> ww.url = v, 400);
                rows.add(new LiveRow(() -> {
                    String st = LiveChatMod.chat().web().state(wid);
                    return T.t("Status") + ": " + (st.isEmpty() ? "-" : "error".equals(st) ? LiveChatMod.chat().web().detail(wid) : T.t(st));
                }));
                slider("Display width", 80, 480, "", () -> ww.displayWidth, v -> ww.displayWidth = v, false);
                slider("Render width", 160, 1280, "", () -> ww.renderW, v -> ww.renderW = v, false);
                slider("Render height", 90, 1024, "", () -> ww.renderH, v -> ww.renderH = v, false);
                slider("Refresh rate", 1, 15, " fps", () -> ww.fps, v -> ww.fps = v, false);
                text("Browser path (empty = auto)", () -> cfg.webBrowser, v -> cfg.webBrowser = v, 260);
                info("Shows a web page like an OBS Browser Source, e.g. a stream alert or goal overlay URL. The bridge opens it in Chrome/Edge without a window and sends pictures, so there is no sound or clicking, and the page needs a transparent background to look like an overlay. The URL may contain secret tokens; it is saved as plain text.");
                button("", "Apply sources to bridge", this::applySources);
            }
            case "w_note" -> {
                transformRows(cfg.tfNote);
                header("Behavior");
                toggle("Show note", () -> cfg.noteOn, v -> cfg.noteOn = v);
                text("Title (empty = none)", () -> cfg.noteTitle, v -> cfg.noteTitle = v, 24);
                text("Component", () -> cfg.noteText, v -> cfg.noteText = v, 240);
                info("Write anything. Use | to start a new line.");
                slider("Width", 80, 320, "", () -> cfg.noteWidth, v -> cfg.noteWidth = v, false);
                color("Color", () -> cfg.noteColor, v -> cfg.noteColor = v);
            }
            default -> {
                header("Bridge");
                text("Bridge URL", () -> cfg.serverUrl, v -> cfg.serverUrl = v, 80);
                text("Token (optional)", () -> cfg.token, v -> cfg.token = v, 80);
                info("The token may stay empty if the bridge token is empty too.");
                button("", "Reconnect to bridge", () -> LiveChatMod.ws().restart());
                button("", "Apply sources to bridge", this::applySources);
                header("Status");
                rows.add(new LiveRow(() -> T.t("Bridge") + ": " + T.t(String.valueOf(LiveChatMod.ws().getState()).toLowerCase())));
                rows.add(new LiveRow(() -> LiveChatMod.chat().platformSummary()));
            }
        }
    }

    private void transformRows(ConfigManager.Transform t) {
        header("Transform");
        slider("X", 0, 800, "", () -> t.x, v -> t.x = v, true);
        slider("Y", 0, 600, "", () -> t.y, v -> t.y = v, true);
        slider("Scale", 30, 300, "%", () -> t.scale, v -> t.scale = v, true);
        slider("Background opacity", 0, 100, "%", () -> t.bgOpacity, v -> t.bgOpacity = v, false);
        info("X and Y are measured from the chosen anchor. Pick the anchor in the preview panel.");
    }

    private void applySources() {
        boolean ok = LiveChatMod.pushConfig();
        LiveChatMod.chat().notifyLocal(Component.literal(cfg.prefix + " " + (ok
                ? T.t("Source settings sent to the bridge.")
                : T.t("Bridge is not connected yet; settings are sent automatically once it connects."))));
    }

    // ================= pembuat baris =================
    private void header(String s) { rows.add(new HeaderRow(s)); }

    private void info(String s) { rows.add(new InfoRow(s)); }

    private void toggle(String label, BooleanSupplier get, Consumer<Boolean> set) { rows.add(new ToggleRow(label, get, set)); }

    private void slider(String label, int min, int max, String unit, IntSupplier get, IntConsumer set, boolean fine) {
        rows.add(new SliderRow(label, min, max, unit, get.getAsInt(), set, fine));
    }

    private void choice(String label, String[] values, Supplier<String> get, Consumer<String> set,
                        Function<String, String> disp) {
        rows.add(new ChoiceRow(label, values, get, set, disp));
    }

    private void text(String label, Supplier<String> get, Consumer<String> set, int maxLen) {
        rows.add(new TextRow(label, get, set, maxLen));
    }

    private void color(String label, Supplier<String> get, Consumer<String> set) { rows.add(new ColorRow(label, get, set)); }

    private void sound(String label, ConfigManager.SoundCfg sc) { rows.add(new SoundRow(label, sc)); }

    private void fx(String label, ConfigManager.FxCfg fc) { rows.add(new FxRow(label, fc)); }

    private void button(String label, String btn, Runnable action) { rows.add(new ButtonRow(label, btn, action)); }

    // ================= pemilih =================
    private static List<String> gameSounds() {
        if (gameSounds == null) {
            List<String> l = new ArrayList<>();
            for (Identifier id : BuiltInRegistries.SOUND_EVENT.keySet()) l.add(id.toString());
            Collections.sort(l);
            gameSounds = l;
        }
        return gameSounds;
    }

    private static List<String> fileSounds() {
        List<String> l = new ArrayList<>();
        for (String s : SoundPlayer.presets()) if (s.startsWith("file:")) l.add(s);
        return l;
    }

    private static List<String> particleList() {
        List<String> l = new ArrayList<>();
        for (Identifier id : BuiltInRegistries.PARTICLE_TYPE.keySet()) {
            ParticleType<?> t = BuiltInRegistries.PARTICLE_TYPE.getValue(id);
            if (t instanceof ParticleOptions) l.add(id.getNamespace().equals("minecraft") ? id.getPath() : id.toString());
        }
        Collections.sort(l);
        l.add(0, "none");
        return l;
    }

    static String soundLabel(String s) {
        if (s == null || s.isEmpty() || s.equalsIgnoreCase("none")) return T.t("None");
        if (s.startsWith("file:")) return "♫ " + s.substring(5);
        return s.startsWith("minecraft:") ? s.substring(10) : s;
    }

    private static String particleLabel(String s) {
        return s.equals("none") ? T.t("None") : s;
    }

    private void openSoundPicker(String label, ConfigManager.SoundCfg sc) {
        lastScroll = scroll;
        minecraft.gui.setScreen(new PickerScreen(this, T.t(label),
                List.of(new PickerScreen.Tab("Game sounds", SettingsScreen::gameSounds, false),
                        new PickerScreen.Tab("My files", SettingsScreen::fileSounds, true)),
                sc.source, v -> sc.source = v,
                v -> LiveChatMod.chat().sounds().play(ConfigManager.SoundCfg.of(v, sc.volume, sc.pitch)),
                SettingsScreen::soundLabel));
    }

    private void openParticlePicker(String label, ConfigManager.FxCfg fc, boolean main) {
        lastScroll = scroll;
        minecraft.gui.setScreen(new PickerScreen(this, T.t(label),
                List.of(new PickerScreen.Tab("Particles", SettingsScreen::particleList, false)),
                main ? fc.main : fc.burst,
                v -> { if (main) fc.main = v; else fc.burst = v; },
                v -> LiveChatMod.chat().effects().play(minecraft, main
                        ? ConfigManager.FxCfg.of(v, 3, 20, "none", 0, 0.3)
                        : ConfigManager.FxCfg.of("none", 0, 0, v, 30, 0.4)),
                SettingsScreen::particleLabel));
    }

    // ================= baris =================
    private abstract class Row {
        int y;
        int h = 22;
        final List<AbstractWidget> ws = new ArrayList<>();

        void layout(int x, int w) { }

        void draw(GuiGraphicsExtractor ctx, int x, int w, int mx, int my) { }

        boolean click(int x, int w, double mx, double my) { return false; }

        boolean hover(int x, int w, int mx, int my) {
            return mx >= x && mx < x + w && my >= y && my < y + h && my >= viewTop && my < viewBottom;
        }

        void label(GuiGraphicsExtractor ctx, String s, int x) {
            Gx.text(ctx, font, T.t(s), x + 6, y + (h - 8) / 2, 0xFFE0E0E0, false);
        }
    }

    private class HeaderRow extends Row {
        final String text;

        HeaderRow(String text) { this.text = text; h = 26; }

        @Override
        void draw(GuiGraphicsExtractor ctx, int x, int w, int mx, int my) {
            Gx.text(ctx, font, T.t(text).toUpperCase(), x + 2, y + 12, Theme.accent(), true);
            ctx.fill(x, y + 23, x + w, y + 24, Theme.accentFaint());
        }
    }

    private class InfoRow extends Row {
        final List<FormattedCharSequence> lines;

        InfoRow(String text) {
            lines = font.split(Component.literal(T.t(text)), Math.max(60, contentW - 24));
            h = lines.size() * 10 + 8;
        }

        @Override
        void draw(GuiGraphicsExtractor ctx, int x, int w, int mx, int my) {
            int ly = y + 4;
            for (FormattedCharSequence l : lines) {
                Gx.text(ctx, font, l, x + 6, ly, 0xFF8A8F9C, false);
                ly += 10;
            }
        }
    }

    private class LiveRow extends Row {
        final Supplier<String> s;

        LiveRow(Supplier<String> s) { this.s = s; h = 14; }

        @Override
        void draw(GuiGraphicsExtractor ctx, int x, int w, int mx, int my) {
            Gx.text(ctx, font, font.plainSubstrByWidth(s.get(), w - 12), x + 6, y + 3, 0xFFB8BCC8, false);
        }
    }

    private class CaptionRow extends Row {
        CaptionRow() { h = 14; }

        @Override
        void draw(GuiGraphicsExtractor ctx, int x, int w, int mx, int my) {
            int r = x + w - 10;
            Gx.text(ctx, font, T.t("Stream"), r - 24 - FX_W * 2 - 4 + 4, y + 3, 0xFF8A8F9C, false);
            Gx.text(ctx, font, T.t("Burst"), r - 24 - FX_W + 4, y + 3, 0xFF8A8F9C, false);
        }
    }

    private class ToggleRow extends Row {
        final String label;
        final BooleanSupplier get;
        final Consumer<Boolean> set;

        ToggleRow(String label, BooleanSupplier get, Consumer<Boolean> set) {
            this.label = label;
            this.get = get;
            this.set = set;
        }

        @Override
        void draw(GuiGraphicsExtractor ctx, int x, int w, int mx, int my) {
            if (hover(x, w, mx, my)) ctx.fill(x, y, x + w, y + h, 0x18FFFFFF);
            label(ctx, label, x);
            boolean on = get.getAsBoolean();
            int sx = x + w - 10 - 30, sy = y + 4;
            ctx.fill(sx, sy, sx + 30, sy + 14, on ? Theme.accent() : 0xFF4A4F5C);
            ctx.fill(sx + 1, sy + 1, sx + 29, sy + 13, on ? Theme.accentDark() : 0xFF23262E);
            int kx = on ? sx + 17 : sx + 3;
            ctx.fill(kx, sy + 3, kx + 10, sy + 11, on ? 0xFFFFFFFF : 0xFF9AA0AE);
        }

        @Override
        boolean click(int x, int w, double mx, double my) {
            if (!hover(x, w, (int) mx, (int) my)) return false;
            set.accept(!get.getAsBoolean());
            return true;
        }
    }

    private class SliderRow extends Row {
        final String label;
        final IntSlider slider;
        final Button minus, plus;
        final boolean fine;

        SliderRow(String label, int min, int max, String unit, int cur, IntConsumer set, boolean fine) {
            this.label = label;
            this.fine = fine;
            slider = new IntSlider(min, max, cur, unit, set);
            ws.add(slider);
            if (fine) {
                minus = Button.builder(Component.literal("-"), b -> slider.setInt(slider.val() - 1))
                        .bounds(0, 0, 18, 18).build();
                plus = Button.builder(Component.literal("+"), b -> slider.setInt(slider.val() + 1))
                        .bounds(0, 0, 18, 18).build();
                ws.add(minus);
                ws.add(plus);
            } else {
                minus = null;
                plus = null;
            }
        }

        @Override
        void layout(int x, int w) {
            int r = x + w - 10;
            int sw = Math.min(190, Math.max(90, w / 2));
            if (fine) {
                plus.setX(r - 18);
                plus.setY(y + 2);
                slider.setWidth(sw - 40);
                slider.setX(r - 20 - (sw - 40));
                minus.setX(r - 20 - (sw - 40) - 20);
                minus.setY(y + 2);
            } else {
                slider.setWidth(sw);
                slider.setX(r - sw);
            }
            slider.setY(y + 2);
        }

        @Override
        void draw(GuiGraphicsExtractor ctx, int x, int w, int mx, int my) {
            if (hover(x, w, mx, my)) ctx.fill(x, y, x + w, y + h, 0x18FFFFFF);
            label(ctx, label, x);
        }
    }

    private class ChoiceRow extends Row {
        final String label;
        final Button btn;

        ChoiceRow(String label, String[] values, Supplier<String> get, Consumer<String> set,
                  Function<String, String> disp) {
            this.label = label;
            btn = Button.builder(Component.literal(disp.apply(get.get())), b -> {
                int idx = 0;
                for (int i = 0; i < values.length; i++) if (values[i].equalsIgnoreCase(get.get())) idx = i;
                set.accept(values[(idx + 1) % values.length]);
                b.setMessage(Component.literal(disp.apply(get.get())));
            }).bounds(0, 0, 150, 18).build();
            ws.add(btn);
        }

        @Override
        void layout(int x, int w) {
            btn.setWidth(Math.min(190, Math.max(90, w / 2)));
            btn.setX(x + w - 10 - btn.getWidth());
            btn.setY(y + 2);
        }

        @Override
        void draw(GuiGraphicsExtractor ctx, int x, int w, int mx, int my) {
            if (hover(x, w, mx, my)) ctx.fill(x, y, x + w, y + h, 0x18FFFFFF);
            label(ctx, label, x);
        }
    }

    private class TextRow extends Row {
        final String label;
        final EditBox field;

        TextRow(String label, Supplier<String> get, Consumer<String> set, int maxLen) {
            this.label = label;
            field = new EditBox(font, 0, 0, 150, 18, Component.literal(label));
            field.setMaxLength(maxLen);
            field.setText(get.get());
            field.setResponder(set);
            ws.add(field);
        }

        @Override
        void layout(int x, int w) {
            field.setWidth(Math.min(260, Math.max(100, w * 11 / 20)));
            field.setX(x + w - 10 - field.getWidth());
            field.setY(y + 2);
        }

        @Override
        void draw(GuiGraphicsExtractor ctx, int x, int w, int mx, int my) {
            if (hover(x, w, mx, my)) ctx.fill(x, y, x + w, y + h, 0x18FFFFFF);
            label(ctx, label, x);
        }
    }

    private class ColorRow extends Row {
        final String label;
        final Supplier<String> get;
        final Consumer<String> set;
        final EditBox field;

        ColorRow(String label, Supplier<String> get, Consumer<String> set) {
            this.label = label;
            this.get = get;
            this.set = set;
            field = new EditBox(font, 0, 0, 66, 18, Component.literal(label));
            field.setMaxLength(7);
            field.setText(ConfigManager.hex(ConfigManager.rgb(get.get(), 0xFFFFFF)));
            field.setResponder(s -> {
                Integer v = ConfigManager.parseHex(s);
                if (v != null) set.accept(ConfigManager.hex(v));
            });
            ws.add(field);
        }

        private int swatchX(int x, int w) { return x + w - 10 - 66 - 24; }

        @Override
        void layout(int x, int w) {
            field.setX(x + w - 10 - 66);
            field.setY(y + 2);
        }

        @Override
        void draw(GuiGraphicsExtractor ctx, int x, int w, int mx, int my) {
            if (hover(x, w, mx, my)) ctx.fill(x, y, x + w, y + h, 0x18FFFFFF);
            label(ctx, label, x);
            int sx = swatchX(x, w);
            ctx.fill(sx - 1, y + 3, sx + 17, y + 21, 0xFFFFFFFF);
            ctx.fill(sx, y + 4, sx + 16, y + 20, 0xFF000000 | ConfigManager.rgb(get.get(), 0xFFFFFF));
        }

        /** Klik kotak warna = ganti ke warna berikutnya di palet. */
        @Override
        boolean click(int x, int w, double mx, double my) {
            int sx = swatchX(x, w);
            if (mx < sx - 1 || mx > sx + 17 || my < y + 3 || my > y + 21) return false;
            int cur = ConfigManager.rgb(get.get(), 0xFFFFFF);
            int idx = -1;
            for (int i = 0; i < PALETTE.length; i++) if (PALETTE[i] == cur) idx = i;
            field.setText(ConfigManager.hex(PALETTE[(idx + 1) % PALETTE.length]));
            return true;
        }
    }

    private class SoundRow extends Row {
        final String label;
        final ConfigManager.SoundCfg sc;
        final Button pick, play;
        final IntSlider vol;

        SoundRow(String label, ConfigManager.SoundCfg sc) {
            this.label = label;
            this.sc = sc;
            pick = Button.builder(Component.literal(soundLabel(sc.source)), b -> openSoundPicker(label, sc))
                    .bounds(0, 0, 130, 18).build();
            play = Button.builder(Component.literal("▶"), b -> LiveChatMod.chat().sounds().play(sc))
                    .bounds(0, 0, 20, 18).build();
            vol = new IntSlider(0, 100, sc.volume, "%", v -> sc.volume = v);
            ws.add(pick);
            ws.add(play);
            ws.add(vol);
        }

        @Override
        void layout(int x, int w) {
            int r = x + w - 10;
            vol.setWidth(58);
            vol.setX(r - 58);
            vol.setY(y + 2);
            play.setX(r - 58 - 24);
            play.setY(y + 2);
            int pw = Math.min(170, Math.max(80, w - 150 - 58 - 24 - 14));
            pick.setWidth(pw);
            pick.setX(r - 58 - 24 - 4 - pw);
            pick.setY(y + 2);
            pick.setMessage(Component.literal(font.plainSubstrByWidth(soundLabel(sc.source), pw - 8)));
        }

        @Override
        void draw(GuiGraphicsExtractor ctx, int x, int w, int mx, int my) {
            if (hover(x, w, mx, my)) ctx.fill(x, y, x + w, y + h, 0x18FFFFFF);
            label(ctx, label, x);
        }
    }

    private static final int FX_W = 86;

    private class FxRow extends Row {
        final String label;
        final ConfigManager.FxCfg fc;
        final Button main, burst, play;

        FxRow(String label, ConfigManager.FxCfg fc) {
            this.label = label;
            this.fc = fc;
            main = Button.builder(Component.literal(particleLabel(fc.main)), b -> openParticlePicker(label, fc, true))
                    .bounds(0, 0, FX_W, 18).build();
            burst = Button.builder(Component.literal(particleLabel(fc.burst)), b -> openParticlePicker(label, fc, false))
                    .bounds(0, 0, FX_W, 18).build();
            play = Button.builder(Component.literal("▶"), b -> LiveChatMod.chat().effects().play(minecraft, fc))
                    .bounds(0, 0, 20, 18).build();
            ws.add(main);
            ws.add(burst);
            ws.add(play);
        }

        @Override
        void layout(int x, int w) {
            int r = x + w - 10;
            play.setX(r - 20);
            burst.setX(r - 24 - FX_W);
            main.setX(r - 24 - FX_W * 2 - 4);
            for (AbstractWidget c : ws) c.setY(y + 2);
        }

        @Override
        void draw(GuiGraphicsExtractor ctx, int x, int w, int mx, int my) {
            if (hover(x, w, mx, my)) ctx.fill(x, y, x + w, y + h, 0x18FFFFFF);
            label(ctx, label, x);
        }
    }

    /** Satu kolom link donasi + tombol hapus. */
    private class UrlRow extends Row {
        final int idx;
        final EditBox field;
        final Button remove;

        UrlRow(int idx) {
            this.idx = idx;
            field = new EditBox(font, 0, 0, 150, 18, Component.literal("url"));
            field.setMaxLength(300);
            field.setText(cfg.donationUrls.get(idx));
            field.setHint(Component.literal("https://saweria.co/..."));
            field.setResponder(v -> {
                if (idx < cfg.donationUrls.size()) cfg.donationUrls.set(idx, v);
            });
            remove = Button.builder(Component.literal("-"), b -> {
                if (cfg.donationUrls.size() > 1) cfg.donationUrls.remove(idx);
                else cfg.donationUrls.set(0, "");
                rebuild = true;
            }).bounds(0, 0, 18, 18).build();
            ws.add(field);
            ws.add(remove);
        }

        @Override
        void layout(int x, int w) {
            int r = x + w - 10;
            remove.setX(r - 18);
            remove.setY(y + 2);
            field.setWidth(Math.max(100, Math.min(300, w - 100)));
            field.setX(r - 20 - field.getWidth());
            field.setY(y + 2);
        }

        @Override
        void draw(GuiGraphicsExtractor ctx, int x, int w, int mx, int my) {
            if (hover(x, w, mx, my)) ctx.fill(x, y, x + w, y + h, 0x18FFFFFF);
            label(ctx, T.t("Donation link") + " " + (idx + 1), x);
        }
    }

    /** Impor / reset logo satu platform. */
    private class LogoRow extends Row {
        final String platform;
        final Button imp, reset;

        LogoRow(String platform) {
            this.platform = platform;
            imp = Button.builder(Component.literal(T.t("Import")), b -> {
                lastScroll = scroll;
                minecraft.gui.setScreen(new ImportScreen(SettingsScreen.this, T.t("Import logo") + ": " + Platforms.displayName(platform),
                        T.t("PNG, JPG or GIF image"), f -> IconManager.importLogo(platform, f)));
            }).bounds(0, 0, 70, 18).build();
            reset = Button.builder(Component.literal(T.t("Reset")), b -> {
                try { IconManager.removeLogo(platform); } catch (Exception ignored) { }
            }).bounds(0, 0, 50, 18).build();
            ws.add(imp);
            ws.add(reset);
        }

        @Override
        void layout(int x, int w) {
            int r = x + w - 10;
            reset.setX(r - 50);
            reset.setY(y + 2);
            imp.setX(r - 50 - 4 - 70);
            imp.setY(y + 2);
        }

        @Override
        void draw(GuiGraphicsExtractor ctx, int x, int w, int mx, int my) {
            if (hover(x, w, mx, my)) ctx.fill(x, y, x + w, y + h, 0x18FFFFFF);
            label(ctx, T.t("Logo") + ": " + Platforms.displayName(platform), x);
            if (IconManager.hasCustom(platform)) {
                Gx.text(ctx, font, "✔", imp.getX() - 12, y + 7, 0xFF66DD88, false);
            }
        }
    }

    private class ButtonRow extends Row {
        final String label;
        final Button btn;

        ButtonRow(String label, String text, Runnable action) {
            this.label = label;
            btn = Button.builder(Component.literal(T.t(text)), b -> action.run()).bounds(0, 0, 170, 18).build();
            ws.add(btn);
        }

        @Override
        void layout(int x, int w) {
            btn.setWidth(Math.min(190, w - 20));
            btn.setX(x + w - 10 - btn.getWidth());
            btn.setY(y + 2);
        }

        @Override
        void draw(GuiGraphicsExtractor ctx, int x, int w, int mx, int my) {
            if (!label.isEmpty()) label(ctx, label, x);
        }
    }

    private static class IntSlider extends AbstractSliderButton {
        private final int min;
        private final int max;
        private final String unit;
        private final IntConsumer set;

        IntSlider(int min, int max, int cur, String unit, IntConsumer set) {
            super(0, 0, 100, 18, Component.empty(), (Math.max(min, Math.min(max, cur)) - min) / (double) (max - min));
            this.min = min;
            this.max = max;
            this.unit = unit;
            this.set = set;
            updateMessage();
        }

        int val() {
            return min + (int) Math.round(this.value * (max - min));
        }

        void setInt(int v) {
            v = Math.max(min, Math.min(max, v));
            this.value = (v - min) / (double) (max - min);
            applyValue();
            updateMessage();
        }

        @Override
        protected void updateMessage() {
            if (unit == null) return; // dipanggil dari super() sebelum field terisi
            setMessage(Component.literal(val() + unit));
        }

        @Override
        protected void applyValue() {
            set.accept(val());
        }
    }

    // ================= pratinjau =================
    private int previewH() { return 104; }

    private int[] previewRect() {
        int ph = previewH();
        int pw = Math.round(ph * (width / (float) height));
        int maxW = Math.max(120, contentW - 150);
        if (pw > maxW) {
            pw = maxW;
            ph = Math.round(pw * (height / (float) width));
        }
        return new int[]{contentX, 40, pw, ph};
    }

    private int[] gridOrigin() {
        int[] r = previewRect();
        return new int[]{r[0] + r[2] + 18, r[1] + 14};
    }

    private void drawPreview(GuiGraphicsExtractor ctx) {
        int[] r = previewRect();
        int x = r[0], y = r[1], w = r[2], h = r[3];
        ctx.fill(x - 1, y - 1, x + w + 1, y + h + 1, 0xFF555B6B);
        ctx.fillGradient(x, y, x + w, y + h * 2 / 3, 0xFF4F86C8, 0xFF8FBBE8);
        ctx.fill(x, y + h * 2 / 3, x + w, y + h, 0xFF3F6B30);
        ctx.fill(x + w / 2 - 3, y + h / 2, x + w / 2 + 4, y + h / 2 + 1, 0x90FFFFFF); // crosshair
        ctx.fill(x + w / 2, y + h / 2 - 3, x + w / 2 + 1, y + h / 2 + 4, 0x90FFFFFF);

        float k = w / (float) width;
        long now = System.currentTimeMillis();
        ctx.enableScissor(x, y, x + w, y + h);
        Gx.Mat m = Gx.mat(ctx);
        m.push();
        m.translate(x, y, 0);
        m.scale(k, k, 1f);
        ChatManager chat = LiveChatMod.chat();
        switch (cat) {
            case "w_cards" -> chat.hud().previewCards(ctx, font, width, height, now);
            case "w_banner" -> chat.hud().previewBanner(ctx, font, width, height, now);
            case "w_nowplaying" -> chat.widgets().previewNowPlaying(ctx, font, width, height, now);
            case "w_topgifter" -> chat.widgets().previewTopGifters(ctx, font, width, height, now);
            case "w_goals" -> chat.widgets().previewGoals(ctx, font, width, height, now);
            case "w_donation" -> chat.widgets().previewDonation(ctx, font, width, height, now);
            case "w_media" -> chat.widgets().previewMedia(ctx, font, width, height, now);
            case "w_note" -> chat.widgets().previewNote(ctx, font, width, height, now);
            case "w_web0" -> chat.widgets().previewWeb(ctx, font, width, height, now, 0);
            case "w_web1" -> chat.widgets().previewWeb(ctx, font, width, height, now, 1);
            case "w_web2" -> chat.widgets().previewWeb(ctx, font, width, height, now, 2);
            default -> { }
        }
        m.pop();
        ctx.disableScissor();

        // titik anchor pada layar mini
        ConfigManager.Transform t = currentTransform();
        if (t != null) {
            int c = Layout.col(t.anchor), rr = Layout.row(t.anchor);
            int ax = x + (c == 0 ? 0 : c == 1 ? w / 2 : w);
            int ay = y + (rr == 0 ? 0 : rr == 1 ? h / 2 : h);
            ctx.fill(ax - 2, ay - 2, ax + 3, ay + 3, Theme.accent());
        }

        // pemilih anchor 3x3
        int[] g = gridOrigin();
        Gx.text(ctx, font, T.t("Anchor"), g[0], g[1] - 12, 0xFFE0E0E0, false);
        if (t != null) {
            for (int i = 0; i < 9; i++) {
                int gx = g[0] + (i % 3) * 20, gy = g[1] + (i / 3) * 20;
                boolean sel = Layout.ANCHORS[i].equals(t.anchor);
                ctx.fill(gx, gy, gx + 17, gy + 17, sel ? Theme.accent() : 0xFF4A4F5C);
                ctx.fill(gx + 1, gy + 1, gx + 16, gy + 16, sel ? Theme.accentDark() : 0xFF23262E);
                if (sel) ctx.fill(gx + 5, gy + 5, gx + 12, gy + 12, 0xFFFFFFFF);
            }
        }
    }

    // ================= gambar =================
    /** Screen.render() memanggil ini lagi di super.render(); dikosongkan agar tidak menimpa isi layar. */
    public void extractBackground(GuiGraphicsExtractor ctx) { }

    private void drawBg(GuiGraphicsExtractor ctx, int mouseX, int mouseY, float delta) {
        // di dalam dunia: gelapkan sedikit agar tetap terlihat; di menu utama pakai latar bawaan
        ctx.fill(0, 0, width, height, minecraft != null && minecraft.level == null ? 0xFF101018 : 0xB0000000);
        ctx.fill(sideW, 0, width, height, Theme.bg());
    }

    private void layoutRows() {
        int y = viewTop - (int) scroll;
        int total = 0;
        for (Row r : rows) {
            r.y = y;
            r.layout(contentX, contentW - 8);
            y += r.h;
            total += r.h;
        }
        contentH = total;
        double max = Math.max(0, contentH - (viewBottom - viewTop));
        if (scroll > max) scroll = max;
        if (scroll < 0) scroll = 0;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor ctx) {
        int mouseX = Gx.mouseX(ctx), mouseY = Gx.mouseY(ctx);
        float delta = Gx.partial(ctx);
        if (rebuild) {
            rebuild = false;
            lastScroll = scroll;
            clearAndInit();
        }
        drawBg(ctx, mouseX, mouseY, delta);
        layoutRows();
        Font tr = font;

        // sidebar
        ctx.fill(0, 0, sideW, height, Theme.sidebar());
        ctx.fill(sideW, 0, sideW + 1, height, Theme.line());
        Gx.shadow(ctx, tr, Component.literal("Live Chat"), 10, 10, 0xFFFFFFFF);
        Gx.text(ctx, tr, "Bridge", 10, 21, 0xFF8A8F9C, false);
        int stateColor = "CONNECTED".equals(String.valueOf(LiveChatMod.ws().getState())) ? 0xFF55DD77 : 0xFFDD5555;
        ctx.fill(10 + tr.width("Bridge") + 5, 23, 10 + tr.width("Bridge") + 10, 28, stateColor);

        ctx.enableScissor(0, 34, sideW, height);
        int sy = 38 - sideScroll;
        for (Side s : SIDE) {
            if (s.header()) {
                Gx.text(ctx, tr, T.t(s.label()), 10, sy + 6, 0xFF6A6F7C, false);
                sy += 18;
                continue;
            }
            boolean active = s.id().equals(cat);
            boolean hover = mouseX < sideW && mouseY >= sy && mouseY < sy + 20 && mouseY >= 34;
            if (active) {
                ctx.fill(0, sy, sideW, sy + 20, Theme.active());
                ctx.fill(0, sy, 2, sy + 20, Theme.accent());
            } else if (hover) {
                ctx.fill(0, sy, sideW, sy + 20, Theme.hover());
            }
            Gx.text(ctx, tr, T.t(s.label()), 12, sy + 6, active ? 0xFFFFFFFF : 0xFFB0B5C2, false);
            sy += 20;
        }
        ctx.disableScissor();

        // judul halaman
        Gx.shadow(ctx, tr, Component.literal(T.t(catLabel(cat))), contentX, 12, 0xFFFFFFFF);
        if (isWidgetPage()) drawPreview(ctx);

        // daftar baris (dipotong ke area tampil)
        ctx.enableScissor(contentX - 2, viewTop, contentX + contentW, viewBottom);
        for (Row r : rows) {
            if (r.y + r.h < viewTop || r.y > viewBottom) continue;
            r.draw(ctx, contentX, contentW - 8, mouseX, mouseY);
            for (AbstractWidget w : r.ws) Gx.widget(ctx, w);
        }
        ctx.disableScissor();

        // scrollbar
        int trackH = viewBottom - viewTop;
        if (contentH > trackH) {
            int barH = Math.max(16, (int) (trackH * (trackH / (double) contentH)));
            double max = contentH - trackH;
            int barY = viewTop + (int) ((trackH - barH) * (scroll / max));
            ctx.fill(contentX + contentW - 4, viewTop, contentX + contentW - 1, viewBottom, 0xFF1B1F28);
            ctx.fill(contentX + contentW - 4, barY, contentX + contentW - 1, barY + barH, Theme.accent());
        }

        super.extractRenderState(ctx); // tombol bahasa, uji, selesai
    }

    private String catLabel(String id) {
        for (Side s : SIDE) if (s.id().equals(id)) return s.label();
        return "General";
    }

    // ================= input =================
    private boolean inView(double mx, double my) {
        return mx >= contentX - 2 && mx < contentX + contentW && my >= viewTop && my < viewBottom;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        double mx = event.x(), my = event.y();
        int button = event.button();
        if (super.mouseClicked(event, doubleClick)) return true; // tombol bahasa, uji, selesai

        // sidebar
        if (mx < sideW && my >= 34) {
            int sy = 38 - sideScroll;
            for (Side s : SIDE) {
                if (s.header()) { sy += 18; continue; }
                if (my >= sy && my < sy + 20) {
                    if (!s.id().equals(cat)) openCat(s.id());
                    return true;
                }
                sy += 20;
            }
            return true;
        }

        // pemilih anchor
        ConfigManager.Transform t = currentTransform();
        if (t != null && Gx.left(button)) {
            int[] g = gridOrigin();
            for (int i = 0; i < 9; i++) {
                int gx = g[0] + (i % 3) * 20, gy = g[1] + (i / 3) * 20;
                if (mx >= gx && mx < gx + 17 && my >= gy && my < gy + 17) {
                    t.anchor = Layout.ANCHORS[i];
                    return true;
                }
            }
        }

        // baris
        AbstractWidget hit = null;
        boolean handled = false;
        if (inView(mx, my)) {
            for (Row r : rows) {
                if (r.y + r.h < viewTop || r.y > viewBottom) continue;
                for (AbstractWidget w : r.ws) {
                    if (w.mouseClicked(event, doubleClick)) {
                        hit = w;
                        handled = true;
                    }
                }
                if (!handled && r.click(contentX, contentW - 8, mx, my)) handled = true;
            }
        }
        // fokus kotak teks: hanya yang diklik
        for (Row r : rows) {
            for (AbstractWidget w : r.ws) {
                if (w instanceof EditBox tf) tf.setFocused(w == hit);
            }
        }
        focusedField = hit instanceof EditBox tf ? tf : null;
        dragging = hit instanceof AbstractSliderButton ? hit : null;
        return handled;
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (dragging != null && dragging.mouseDragged(event, dx, dy)) return true;
        return super.mouseDragged(event, dx, dy);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (dragging != null) {
            dragging.mouseReleased(event);
            dragging = null;
        }
        return super.mouseReleased(event);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double horizontal, double vertical) {
        if (mx < sideW) {
            int total = 38;
            for (Side s : SIDE) total += s.header() ? 18 : 20;
            int max = Math.max(0, total - height + 8);
            sideScroll = Math.max(0, Math.min(max, sideScroll - (int) (vertical * 18)));
            return true;
        }
        double max = Math.max(0, contentH - (viewBottom - viewTop));
        scroll = Math.max(0, Math.min(max, scroll - vertical * 22));
        lastScroll = scroll;
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        int keyCode = event.key();
        if (focusedField != null && focusedField.isFocused()) {
            if (keyCode == Gx.KEY_ESC) { // Esc: lepas fokus saja
                focusedField.setFocused(false);
                focusedField = null;
                return true;
            }
            if (focusedField.keyPressed(event)) return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        if (focusedField != null && focusedField.isFocused() && focusedField.charTyped(event)) return true;
        return super.charTyped(event);
    }
}
