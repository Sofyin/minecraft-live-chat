package livechat;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.ChatFormatting;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/** Menghubungkan pesan dari WebSocket ke antrean, lalu menampilkannya (thread client). */
public class ChatManager {
    /** Lagu yang sedang diputar (dari bridge). progressNow() memperkirakan posisi sekarang. */
    public static class NowPlaying {
        public volatile boolean playing;
        public volatile String title = "";
        public volatile String artist = "";
        public volatile long durationMs;
        public volatile long progressMs;
        public volatile long stamp;
        public volatile long trackChangedAt;
        public volatile long lastActiveAt;

        public long progressNow() {
            long p = progressMs + (playing ? System.currentTimeMillis() - stamp : 0);
            return durationMs > 0 ? Math.max(0, Math.min(p, durationMs)) : Math.max(0, p);
        }

        public boolean visible() {
            return !title.isEmpty() && (playing || System.currentTimeMillis() - lastActiveAt < 8000);
        }
    }

    private final ConfigManager cfg;
    private final MessageQueue queue;
    private final HudOverlay hud;
    private final EffectsManager effects;
    private final SoundPlayer sounds;
    private final GoalManager goals;
    private final WidgetsOverlay widgets;
    private final ChatHistory history;
    private final MediaShare media;
    private final WebFrames web = new WebFrames();
    private long donationSavedAt = 0;
    private boolean donationDirty = false;
    private volatile long simDonation = 0;
    private final TopGifters topGifters = new TopGifters();
    private final NowPlaying nowPlaying = new NowPlaying();
    private final ConcurrentLinkedQueue<Component> systemLines = new ConcurrentLinkedQueue<>();
    private final Map<String, String> platformState = new ConcurrentHashMap<>();
    private final Map<String, String> platformDetail = new ConcurrentHashMap<>();
    private final AtomicLong pendingLikes = new AtomicLong();
    private final AtomicBoolean trackSoundPending = new AtomicBoolean();

    public ChatManager(ConfigManager cfg) {
        this.cfg = cfg;
        this.queue = new MessageQueue(cfg);
        this.hud = new HudOverlay(cfg);
        this.effects = new EffectsManager(cfg);
        this.sounds = new SoundPlayer(cfg);
        this.goals = new GoalManager(cfg);
        this.history = new ChatHistory(cfg);
        this.media = new MediaShare(cfg);
        this.widgets = new WidgetsOverlay(cfg, this);
    }

    public HudOverlay hud() { return hud; }
    public WidgetsOverlay widgets() { return widgets; }
    public ChatHistory history() { return history; }
    public long simDonation() { return simDonation; }

    // ---- simulasi: semua data asli disimpan lalu dipulihkan, jadi simulasi benar-benar bohongan ----
    private boolean simulating = false;
    private List<long[]> simGoals;
    private List<TopGifters.Entry> simTop;
    private List<ChatHistory.Entry> simHist;
    private Map<String, String> simState, simDetail;
    private boolean simNpPlaying;
    private String simNpTitle = "", simNpArtist = "";
    private long simNpDur, simNpProg, simNpStamp, simNpActive;

    public synchronized boolean simulating() { return simulating; }

    /** Pesan sistem kuning di chat (mis. alasan video gagal). Aman dipanggil dari thread mana pun. */
    public void notice(String text) {
        systemLines.add(Component.literal(cfg.prefix + " " + text).withStyle(ChatFormatting.YELLOW));
    }

    public synchronized void beginSimulation() {
        if (simulating) return;
        simulating = true;
        simGoals = goals.snapshot();
        simTop = topGifters.copy();
        simHist = history.snapshot();
        simState = new java.util.HashMap<>(platformState);
        simDetail = new java.util.HashMap<>(platformDetail);
        simNpPlaying = nowPlaying.playing;
        simNpTitle = nowPlaying.title;
        simNpArtist = nowPlaying.artist;
        simNpDur = nowPlaying.durationMs;
        simNpProg = nowPlaying.progressMs;
        simNpStamp = nowPlaying.stamp;
        simNpActive = nowPlaying.lastActiveAt;
        simDonation = 0;
    }

    /** Kembalikan data asli (target, ranking, riwayat, status, lagu) dan bersihkan tampilan simulasi. */
    public synchronized void endSimulation() {
        if (!simulating) return;
        simulating = false;
        queue.clear();
        goals.restore(simGoals);
        topGifters.restore(simTop);
        history.restore(simHist);
        platformState.clear();
        platformState.putAll(simState);
        platformDetail.clear();
        platformDetail.putAll(simDetail);
        nowPlaying.playing = simNpPlaying;
        nowPlaying.title = simNpTitle;
        nowPlaying.artist = simNpArtist;
        nowPlaying.durationMs = simNpDur;
        nowPlaying.progressMs = simNpProg;
        nowPlaying.stamp = simNpStamp;
        nowPlaying.lastActiveAt = simNpActive;
        simDonation = 0;
        pendingLikes.set(0);
        media.clear();
        hud.clear();
    }

    /** Tombol Reset di simulasi: kembali ke data asli lalu mulai simulasi baru. */
    public void resetSimulation() {
        endSimulation();
        beginSimulation();
    }
    public MediaShare media() { return media; }
    public WebFrames web() { return web; }

    /** Nama target: judul kustom dari pengaturan, atau bawaan (ikut bahasa). */
    public String goalLabel(GoalManager.Goal g) {
        String custom = switch (g.id) {
            case "follow" -> cfg.goalLabelFollow;
            case "like" -> cfg.goalLabelLike;
            case "coin" -> cfg.goalLabelCoin;
            default -> cfg.goalLabelSub;
        };
        return custom == null || custom.isBlank() ? T.t(g.label) : custom.trim();
    }
    public EffectsManager effects() { return effects; }
    public SoundPlayer sounds() { return sounds; }
    public GoalManager goals() { return goals; }
    public TopGifters topGifters() { return topGifters; }
    public NowPlaying nowPlaying() { return nowPlaying; }
    public int queued() { return queue.size(); }

    public String platformState(String platform) {
        return platformState.getOrDefault(platform, "-");
    }

    /** Ringkasan status semua sumber yang pernah melapor, mis. "TikTok: connected | Twitch: connecting". */
    public String platformSummary() {
        Map<String, String> m = new LinkedHashMap<>();
        for (String p : new String[]{"tiktok", "youtube", "twitch", "saweria", "donation", "spotify"}) {
            String s = platformState.get(p);
            if (s != null) m.put(Platforms.displayName(p), s);
        }
        if (m.isEmpty()) return T.t("no active sources");
        StringBuilder sb = new StringBuilder();
        m.forEach((k, v) -> sb.append(sb.length() == 0 ? "" : " | ").append(k).append(": ").append(T.t(v)));
        return sb.toString();
    }

    /** Dipanggil dari thread WebSocket. */
    public void onRaw(String json) {
        JsonObject o = JsonParser.parseString(json).getAsJsonObject();
        String type = LiveMessage.str(o, "type", "");
        switch (type) {
            case "status" -> onStatus(o);
            case "like" -> pendingLikes.addAndGet(Math.max(1, LiveMessage.num(o, "count", 1)));
            case "nowplaying" -> onNowPlaying(o);
            case "web" -> web.onFrame(o);
            case "web_status" -> web.onStatus(o);
            case "media" -> media.show(LiveMessage.fromJson(o)); // hanya panel media share
            default -> {
                LiveMessage m = LiveMessage.fromJson(o);
                if ("comment".equals(m.type()) && !cfg.showNormal && !m.isPriority() && !m.isUrgent()) return;
                if ("gift".equals(m.type()) && !cfg.showGifts) return;
                if ("follow".equals(m.type()) && !cfg.showFollows) return;
                queue.offer(m);
            }
        }
    }

    private void onStatus(JsonObject o) {
        String platform = Platforms.normalize(LiveMessage.str(o, "platform", "tiktok"));
        String state = LiveMessage.str(o, "state", "disconnected");
        String detail = LiveMessage.str(o, "detail", "");
        String prevState = platformState.put(platform, state);
        String prevDetail = platformDetail.put(platform, detail);
        if (!cfg.showStatusMessages) return; // status tetap dicatat, hanya teksnya disembunyikan
        boolean changed = !state.equals(prevState)
                || (!"connected".equals(state) && !detail.equals(prevDetail));
        if (!changed) return;
        ChatFormatting c = "connected".equals(state) ? ChatFormatting.GREEN
                : "connecting".equals(state) ? ChatFormatting.YELLOW : ChatFormatting.RED;
        systemLines.add(Component.literal(cfg.prefix + " " + Platforms.displayName(platform) + ": " + T.t(state)
                + (detail.isEmpty() ? "" : " (" + detail + ")")).withStyle(c));
    }

    private void onNowPlaying(JsonObject o) {
        long now = System.currentTimeMillis();
        String title = LiveMessage.str(o, "title", "");
        String artist = LiveMessage.str(o, "artist", "");
        boolean playing = o.has("playing") && o.get("playing").isJsonPrimitive() && o.get("playing").getAsBoolean();
        boolean changed = !title.equals(nowPlaying.title) || !artist.equals(nowPlaying.artist);
        nowPlaying.title = title;
        nowPlaying.artist = artist;
        nowPlaying.durationMs = LiveMessage.num(o, "duration_ms", 0);
        nowPlaying.progressMs = LiveMessage.num(o, "progress_ms", 0);
        nowPlaying.stamp = now;
        nowPlaying.playing = playing;
        if (playing) nowPlaying.lastActiveAt = now;
        if (changed && !title.isEmpty()) {
            nowPlaying.trackChangedAt = now;
            trackSoundPending.set(true);
            if (cfg.npAnnounceChat) {
                systemLines.add(Component.literal("♪ " + title + (artist.isEmpty() ? "" : " - " + artist))
                        .withStyle(ChatFormatting.GREEN));
            }
        }
    }

    /** Dipakai tombol dan perintah uji. */
    public void inject(LiveMessage m) { queue.offer(m); }

    public void addLikes(long n) { pendingLikes.addAndGet(n); }

    public void clear() {
        queue.clear();
        hud.clear();
        effects.clear();
        media.clear();
    }

    public void notifyLocal(Component t) { systemLines.add(t); }

    private boolean toChat() { return !"hud".equalsIgnoreCase(cfg.displayMode); }
    private boolean toHud() { return !"chat".equalsIgnoreCase(cfg.displayMode); }

    /** Dipanggil tiap tick di thread client. */
    public void tick(Minecraft client) {
        // tahan pesan sampai masuk dunia (kecuali layar simulasi di menu utama)
        if (client.gui == null || (client.player == null && !simulating)) return;
        Component t;
        while ((t = systemLines.poll()) != null) {
            client.gui.getChat().addMessage(t); // pesan sistem selalu di chat
        }
        goals.syncTargets();
        long likes = pendingLikes.getAndSet(0);
        if (likes > 0) addGoal(client, "like", likes);
        if (trackSoundPending.getAndSet(false)) sounds.play(cfg.soundTrack);

        List<LiveMessage> ready = queue.drain();
        for (LiveMessage m : ready) {
            Component rendered = MessageRenderer.render(m, cfg);
            if (toChat()) client.gui.getChat().addMessage(rendered);
            if (toHud()) hud.add(rendered, m.priority(), m.platform());
            history.add(rendered, m.type());
            onDisplayed(client, m);
        }
        media.tick();
        effects.tick(client);
        if (donationDirty && System.currentTimeMillis() - donationSavedAt > 5000) {
            cfg.save(); // simpan total donasi (tidak tiap donasi agar tidak sering menulis file)
            donationSavedAt = System.currentTimeMillis();
            donationDirty = false;
        }
    }

    private void onDisplayed(Minecraft client, LiveMessage m) {
        switch (m.type()) {
            case "comment" -> {
                if (m.isUrgent()) {
                    alertUrgent(client, m);
                    sounds.play(cfg.soundUrgent);
                } else if (m.isPriority()) {
                    sounds.play(cfg.soundPriority);
                } else {
                    sounds.play(cfg.soundNormal);
                }
            }
            case "gift" -> {
                int tier = effects.giftTier(m.coins());
                sounds.play(tier >= 3 ? cfg.soundGift3 : tier == 2 ? cfg.soundGift2
                        : tier == 1 ? cfg.soundGift1 : cfg.soundGift0);
                effects.onEvent(client, m);
                if (cfg.giftBanner && toHud()) showBanner(m);
                topGifters.add(m.platform(), m.username(), m.nickname(), m.coins());
                if (!m.amountText().isEmpty() && m.amount() > 0) { // donasi uang masuk ke total
                    if ("tester".equals(m.username())) {
                        simDonation += m.amount(); // simulasi: tidak disimpan permanen
                    } else {
                        cfg.donationTotal += m.amount();
                        donationDirty = true;
                    }
                }
                if (!m.mediaUrl().isEmpty() || !m.mediaKind().isEmpty()) media.show(m);
                addGoal(client, "coin", Math.max(1, m.coins()));
            }
            case "follow" -> {
                sounds.play(cfg.soundFollow);
                effects.onEvent(client, m);
                if (cfg.giftBanner && toHud()) showBanner(m);
                addGoal(client, "follow", 1);
            }
            case "subscribe" -> {
                sounds.play(cfg.soundSubscribe);
                effects.onEvent(client, m);
                if (cfg.giftBanner && toHud()) showBanner(m);
                addGoal(client, "sub", 1);
            }
            default -> { }
        }
    }

    private void addGoal(Minecraft client, String id, long n) {
        GoalManager.Goal g = goals.add(id, n);
        if (g == null) return;
        effects.goalReached(client);
        sounds.play(cfg.soundGoal);
        int c = goals.color(g.id);
        if (toHud()) {
            hud.banner(T.f("%s GOAL REACHED!", goalLabel(g).toUpperCase()), false, c,
                    cfg.goalAutoNext ? T.f("Next goal: %s", TopGifters.compact(g.target)) : T.t("Thank you everyone!"),
                    0, c, 14, null);
        }
        systemLines.add(Component.literal(cfg.prefix + " " + T.f("%s goal reached!", goalLabel(g)))
                .withStyle(st -> st.withColor(c).withBold(true)));
    }

    private void showBanner(LiveMessage m) {
        String name = MessageRenderer.clean(m.nickname(), 40);
        switch (m.type()) {
            case "gift" -> {
                int tier = effects.giftTier(m.coins());
                String[] colors = {cfg.giftColor0, cfg.giftColor1, cfg.giftColor2, cfg.giftColor3};
                int accent = ConfigManager.rgb(colors[tier], 0xFFFFFF);
                int titleRgb = tier == 2 ? accent : 0xFFFFFF;
                int[] sparkles = {0, 4, 8, 14};
                String sub;
                int coins;
                if (!m.amountText().isEmpty()) { // donasi uang: tampilkan nominal dan pesan
                    String note = MessageRenderer.clean(m.note(), 60);
                    sub = m.amountText() + (note.isEmpty() ? "" : "  \"" + note + "\"");
                    coins = 0;
                } else {
                    sub = MessageRenderer.clean(m.giftName(), 40);
                    coins = m.coins();
                }
                hud.banner("★ " + name + " ★", tier >= 3, titleRgb, sub, coins, accent, sparkles[tier], m.platform());
            }
            case "follow" -> {
                int c = ConfigManager.rgb(cfg.followColor, 0xFF55FF);
                hud.banner("♥ " + name, false, c, T.t("started following"), 0, c, 3, m.platform());
            }
            case "subscribe" -> {
                int c = ConfigManager.rgb(cfg.subscribeColor, 0xFFAA00);
                hud.banner("★ " + name + " ★", false, c, T.t("became a member!"), 0, c, 8, m.platform());
            }
            default -> { }
        }
    }

    private void alertUrgent(Minecraft client, LiveMessage m) {
        if (!cfg.urgentTitle) return;
        int c = ConfigManager.rgb(cfg.urgentColor, 0xFF5555);
        client.gui.setTimes(4, Math.max(1, cfg.urgentTitleSeconds) * 20, 12);
        client.gui.setSubtitle(Component.literal("— " + MessageRenderer.clean(m.nickname(), 40)
                + " (" + Platforms.displayName(m.platform()) + ")").withStyle(ChatFormatting.GRAY));
        client.gui.setTitle(Component.literal(MessageRenderer.clean(m.message(), 40))
                .withStyle(st -> st.withColor(c).withBold(true)));
    }
}
