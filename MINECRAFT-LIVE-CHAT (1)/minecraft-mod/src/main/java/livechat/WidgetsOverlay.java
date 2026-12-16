package livechat;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.util.math.MatrixStack;

import java.util.ArrayList;
import java.util.List;

/**
 * Panel lagu yang sedang diputar, top gifter, dan bar target. Posisi/skala dibaca dari
 * ConfigManager.tfNowPlaying / tfTopGifter / tfGoals. Fungsi preview* dipakai layar pengaturan.
 */
public class WidgetsOverlay {
    private static final int SPOTIFY = 0x1DB954;
    private static final int[] MEDAL = {0xFFD700, 0xC0C0C0, 0xCD7F32};

    private final ConfigManager cfg;
    private final ChatManager chat;
    private long lastFrame = 0;
    private long npSince, tgSince, goalSince, donSince, noteSince, mediaSince;
    private final long[] webSince = new long[ConfigManager.WEB_SLOTS];

    public WidgetsOverlay(ConfigManager cfg, ChatManager chat) {
        this.cfg = cfg;
        this.chat = chat;
    }

    private static float clamp01(float t) { return t < 0 ? 0 : Math.min(t, 1f); }

    private static float easeOutCubic(float t) {
        float u = 1f - clamp01(t);
        return 1f - u * u * u;
    }

    private float alphaMul = 1f; // dipakai gaya animasi "fade"
    private float bgMul = 1f;    // opacity latar widget yang sedang digambar

    private int bgArgb(int a, int rgb) {
        int v = Math.max(0, Math.min(255, Math.round(a * alphaMul * bgMul)));
        return (v << 24) | (rgb & 0xFFFFFF);
    }

    private int argb(int a, int rgb) {
        int v = Math.max(8, Math.min(255, Math.round(a * alphaMul)));
        return (v << 24) | (rgb & 0xFFFFFF);
    }

    private static String pick(String custom, String def) {
        return custom == null || custom.isBlank() ? T.t(def) : custom.trim();
    }

    // ---------- render nyata ----------
    public void render(DrawContext ctx) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.options.hudHidden || (mc.player == null && !chat.simulating())) return;
        long now = System.currentTimeMillis();
        float dt = lastFrame == 0 ? 0.016f : Math.min(0.1f, (now - lastFrame) / 1000f);
        lastFrame = now;
        float speed = Math.max(0.25f, cfg.animSpeedPercent / 100f);
        int sw = ctx.getScaledWindowWidth(), sh = ctx.getScaledWindowHeight();
        TextRenderer tr = mc.textRenderer;

        if (cfg.nowPlayingOn) {
            ChatManager.NowPlaying np = chat.nowPlaying();
            if (np.visible()) {
                float fade = np.playing ? 1f : Math.max(0.3f, 1f - (now - np.lastActiveAt) / 8000f);
                if (npSince == 0) npSince = now;
                float in = progress(Math.max(npSince, np.trackChangedAt), now, speed);
                withTransform(ctx, cfg.tfNowPlaying, sw, sh, nowPlayingW(), nowPlayingH(), in,
                        () -> drawNowPlaying(ctx, tr, np, now, speed, fade));
            } else {
                npSince = 0;
            }
        } else {
            npSince = 0;
        }
        if (cfg.topGifterOn) {
            List<TopGifters.Entry> top = chat.topGifters().top(Math.max(1, Math.min(10, cfg.topGifterCount)));
            if (!top.isEmpty()) {
                if (tgSince == 0) tgSince = now;
                withTransform(ctx, cfg.tfTopGifter, sw, sh, cfg.tgWidth, topGifterH(top.size()), progress(tgSince, now, speed),
                        () -> drawTopGifters(ctx, tr, top, now, dt, speed));
            } else {
                tgSince = 0;
            }
        } else {
            tgSince = 0;
        }
        List<GoalManager.Goal> goals = new ArrayList<>();
        for (GoalManager.Goal g : chat.goals().all()) if (chat.goals().enabled(g.id)) goals.add(g);
        if (!goals.isEmpty()) {
            if (goalSince == 0) goalSince = now;
            withTransform(ctx, cfg.tfGoals, sw, sh, cfg.goalWidth, goalsH(goals.size()), progress(goalSince, now, speed),
                    () -> drawGoals(ctx, tr, goals, now, dt, speed));
        } else {
            goalSince = 0;
        }
        if (cfg.donationTotalOn) {
            if (donSince == 0) donSince = now;
            withTransform(ctx, cfg.tfDonation, sw, sh, cfg.donationWidth, donationH(), progress(donSince, now, speed),
                    () -> drawDonation(ctx, tr, cfg.donationTotal + chat.simDonation(), now, speed));
        } else {
            donSince = 0;
        }
        if (cfg.noteOn && !cfg.noteText.isBlank()) {
            if (noteSince == 0) noteSince = now;
            List<String> lines = noteLines(tr);
            withTransform(ctx, cfg.tfNote, sw, sh, cfg.noteWidth, noteH(lines), progress(noteSince, now, speed),
                    () -> drawNote(ctx, tr, lines));
        } else {
            noteSince = 0;
        }
        for (int i = 0; i < cfg.webWidgets.size(); i++) {
            ConfigManager.WebWidget ww = cfg.webWidgets.get(i);
            String wid = "w" + (i + 1);
            if (!ww.active()) {
                if (webSince[i] != 0) chat.web().release(wid);
                webSince[i] = 0;
                continue;
            }
            if (webSince[i] == 0) webSince[i] = now;
            withTransform(ctx, ww.tf, sw, sh, ww.displayWidth, ww.displayHeight(), progress(webSince[i], now, speed),
                    () -> drawWeb(ctx, tr, ww, wid, false));
        }
        MediaShare.Panel mp = chat.media().current();
        if (mp != null) {
            if (mediaSince != mp.shownAt) mediaSince = mp.shownAt;
            withTransform(ctx, cfg.tfMedia, sw, sh, cfg.mediaWidth, mediaH(tr, mp), progress(mediaSince, now, speed),
                    () -> drawMedia(ctx, tr, mp, now));
        }
    }

    /**
     * Posisikan kotak (w,h belum diskalakan) dengan transform, lalu jalankan gambar di koordinat lokal (0,0).
     * p = kemajuan animasi masuk 0..1 (1 = selesai); gaya diambil dari cfg.animStyleWidgets.
     */
    private void withTransform(DrawContext ctx, ConfigManager.Transform tf, int sw, int sh, int w, int h,
                               float p, Runnable draw) {
        float s = Layout.scale(tf);
        int[] pos = Layout.place(tf, sw, sh, Math.round(w * s), Math.round(h * s));
        float ox = 0, oy = 0, zoom = 1f;
        alphaMul = 1f;
        bgMul = cfg.bgFactor(tf);
        if (p < 1f) {
            switch (cfg.animStyleWidgets) {
                case "fade" -> alphaMul = Math.max(0.05f, clamp01(p));
                case "zoom" -> zoom = 0.4f + 0.6f * Anim.easeOutBack(p);
                case "drop" -> oy = -(1f - Anim.easeOutBounce(p)) * (h + 20);
                default -> {
                    int c = Layout.col(tf.anchor);
                    float q = 1f - easeOutCubic(p);
                    if (c == 0) ox = -q * (w + 20);
                    else if (c == 2) ox = q * (w + 20);
                    else oy = -q * (h + 20);
                }
            }
        }
        MatrixStack m = ctx.getMatrices();
        m.push();
        m.translate(pos[0], pos[1], 0);
        m.scale(s, s, 1f);
        m.translate(ox, oy, 0);
        if (zoom != 1f) {
            m.translate(w / 2f, h / 2f, 0);
            m.scale(zoom, zoom, 1f);
            m.translate(-w / 2f, -h / 2f, 0);
        }
        draw.run();
        m.pop();
        alphaMul = 1f;
        bgMul = 1f;
    }

    /** Kemajuan animasi masuk sejak 'since' (ms); 1 jika animasi mati. */
    private float progress(long since, long now, float speed) {
        if (!cfg.animationsEnabled || since == 0) return 1f;
        return clamp01((now - since) * speed / 450f);
    }

    // ---------- pratinjau ----------
    public void previewNowPlaying(DrawContext ctx, TextRenderer tr, int sw, int sh, long now) {
        ChatManager.NowPlaying np = new ChatManager.NowPlaying();
        np.playing = true;
        np.title = T.t("Sample Song Title");
        np.artist = T.t("Sample Artist");
        np.durationMs = 120_000;
        np.progressMs = now % 120_000;
        np.stamp = System.currentTimeMillis();
        np.lastActiveAt = np.stamp;
        withTransform(ctx, cfg.tfNowPlaying, sw, sh, nowPlayingW(), nowPlayingH(), 1f,
                () -> drawNowPlaying(ctx, tr, np, now, 1f, 1f));
    }

    public void previewTopGifters(DrawContext ctx, TextRenderer tr, int sw, int sh, long now) {
        int n = Math.max(1, Math.min(10, cfg.topGifterCount));
        String[] names = {"Rina", "Budi", "Sora", "Aiko", "Dewi", "Hana", "Joko", "Kenji", "Lina", "Mika"};
        String[] plats = {"tiktok", "youtube", "twitch", "saweria"};
        List<TopGifters.Entry> list = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            TopGifters.Entry e = new TopGifters.Entry("p" + i, names[i], plats[i % plats.length]);
            e.coins = 5000L / (i + 1);
            e.shownRow = i;
            list.add(e);
        }
        withTransform(ctx, cfg.tfTopGifter, sw, sh, cfg.tgWidth, topGifterH(n), 1f,
                () -> drawTopGifters(ctx, tr, list, now, 0.016f, 1f));
    }

    public void previewGoals(DrawContext ctx, TextRenderer tr, int sw, int sh, long now) {
        List<GoalManager.Goal> list = new ArrayList<>();
        long[][] sample = {{81, 160}, {640, 1000}, {45, 100}, {3, 5}};
        String[] ids = {"follow", "like", "coin", "sub"};
        String[] labels = {"Follow", "Like", "Coin", "Member"};
        for (int i = 0; i < ids.length; i++) {
            if (!chat.goals().enabled(ids[i])) continue;
            GoalManager.Goal g = new GoalManager.Goal(ids[i], labels[i]);
            g.current = sample[i][0];
            g.target = sample[i][1];
            g.shown = g.current;
            list.add(g);
        }
        if (list.isEmpty()) { // belum ada target aktif: tampilkan dua contoh
            for (int i = 0; i < 2; i++) {
                GoalManager.Goal g = new GoalManager.Goal(ids[i], labels[i]);
                g.current = sample[i][0];
                g.target = sample[i][1];
                g.shown = g.current;
                list.add(g);
            }
        }
        withTransform(ctx, cfg.tfGoals, sw, sh, cfg.goalWidth, goalsH(list.size()), 1f,
                () -> drawGoals(ctx, tr, list, now, 0.016f, 1f));
    }

    // ---------- lagu ----------
    private int nowPlayingW() { return Math.max(100, cfg.npWidth); }

    private int nowPlayingH() { return cfg.npShowProgress ? 32 : 26; }

    private void drawNowPlaying(DrawContext ctx, TextRenderer tr, ChatManager.NowPlaying np, long now, float speed,
                                float fade) {
        int w = nowPlayingW();
        int h = nowPlayingH();
        int a = (int) (255 * fade);
        ctx.fill(0, 0, w, h, bgArgb((int) (170 * fade), 0x000000));
        ctx.fill(0, 0, 2, h, argb(a, SPOTIFY));

        int tx;
        if (cfg.npEqualizer) {
            for (int i = 0; i < 4; i++) {
                float phase = np.playing && cfg.animationsEnabled
                        ? (float) (Math.sin(now * speed / (90.0 + i * 35) + i * 1.7) + 1) / 2f : 0.2f;
                int bh = 3 + Math.round(phase * 9);
                int bx = 6 + i * 4;
                ctx.fill(bx, 17 - bh, bx + 3, 17, argb(a, SPOTIFY));
            }
            tx = 26;
        } else {
            ctx.drawText(tr, "♪", 6, 4, argb(a, SPOTIFY), false);
            tx = 18;
        }
        int avail = w - 6 - tx;
        ctx.drawText(tr, marquee(tr, np.title, avail, now, speed), tx, 4, argb(a, 0xFFFFFF), true);
        ctx.drawText(tr, marquee(tr, np.artist, avail, now + 700, speed), tx, 15, argb(a, 0xAAAAAA), false);

        if (cfg.npShowProgress && np.durationMs > 0) {
            int by = h - 6;
            int bw = w - 12;
            float p = np.progressNow() / (float) np.durationMs;
            ctx.fill(6, by, 6 + bw, by + 3, argb((int) (120 * fade), 0x555555));
            ctx.fill(6, by, 6 + Math.round(bw * clamp01(p)), by + 3, argb(a, SPOTIFY));
        }
    }

    /** Teks berjalan jika lebih lebar dari area; jika tidak, teks statis. */
    private static String marquee(TextRenderer tr, String s, int avail, long now, float speed) {
        if (s == null || s.isEmpty()) return "";
        if (tr.getWidth(s) <= avail) return s;
        String loop = s + "   ";
        int pos = (int) ((now * speed / 180f) % loop.length());
        String rot = loop.substring(pos) + loop.substring(0, pos) + loop;
        return tr.trimToWidth(rot, avail);
    }

    // ---------- top gifter ----------
    private static int topGifterH(int rows) { return 14 + rows * 11; }

    private void drawTopGifters(DrawContext ctx, TextRenderer tr, List<TopGifters.Entry> top, long now, float dt,
                                float speed) {
        int w = cfg.tgWidth;
        int h = topGifterH(top.size());
        IconManager icons = IconManager.get();
        ctx.fill(0, 0, w, h, bgArgb(160, 0x000000));
        ctx.fill(0, 0, 2, h, argb(255, 0xFFD700));
        ctx.drawText(tr, pick(cfg.tgTitle, "TOP GIFTERS"), 6, 3, argb(255, 0xFFD700), true);

        float follow = Math.min(1f, dt * 10f * speed);
        for (int i = 0; i < top.size(); i++) {
            TopGifters.Entry e = top.get(i);
            if (e.shownRow < 0 || !cfg.animationsEnabled) e.shownRow = i;
            else e.shownRow += (i - e.shownRow) * follow;
            int ry = 14 + Math.round(e.shownRow * 11);
            boolean flash = now < e.flashUntil && (now / 120) % 2 == 0;
            int color = i < 3 ? MEDAL[i] : 0xFFFFFF;
            if (flash) ctx.fill(2, ry - 1, w, ry + 10, argb(50, 0xFFFFFF));
            ctx.drawText(tr, (i + 1) + ".", 6, ry, argb(255, color), false);
            int nx = 6 + tr.getWidth("10.");
            if (cfg.platformBadgeHud) {
                int bw = icons.width(tr, cfg, e.platform);
                icons.draw(ctx, tr, cfg, e.platform, nx, ry - 1, 255);
                nx += bw + 3;
            }
            String coins = TopGifters.compact(e.coins);
            int cw = tr.getWidth(coins);
            String name = tr.trimToWidth(e.name, w - 6 - cw - 4 - nx);
            ctx.drawText(tr, name, nx, ry, argb(255, 0xFFFFFF), true);
            ctx.drawText(tr, coins, w - 6 - cw, ry, argb(255, color), false);
        }
    }

    // ---------- target ----------
    private static int goalsH(int n) { return n * 17 - 3; }

    private void drawGoals(DrawContext ctx, TextRenderer tr, List<GoalManager.Goal> goals, long now, float dt,
                           float speed) {
        int w = Math.max(100, cfg.goalWidth);
        int y = 0;
        float follow = Math.min(1f, dt * 6f * speed);
        for (GoalManager.Goal g : goals) {
            if (!cfg.animationsEnabled) g.shown = g.current;
            else g.shown += (g.current - g.shown) * follow;
            int color = chat.goals().color(g.id);
            float p = clamp01(g.shown / Math.max(1f, g.target));
            boolean flash = now < g.flashUntil && (now / 130) % 2 == 0;
            int h = 14;
            ctx.fill(0, y, w, y + h, bgArgb(160, 0x000000));
            int fillW = Math.round((w - 2) * p);
            ctx.fill(1, y + 1, 1 + fillW, y + h - 1, argb(flash ? 255 : 200, color));
            if (cfg.animationsEnabled && fillW > 12) { // kilau yang menyapu bar
                long sp = (long) (now * speed / 8) % (fillW + 40);
                int sx = 1 + (int) sp - 10;
                int a = Math.max(1, sx), b = Math.min(1 + fillW, sx + 8);
                if (b > a) ctx.fill(a, y + 1, b, y + h - 1, argb(60, 0xFFFFFF));
            }
            String label = chat.goalLabel(g) + "  " + TopGifters.compact(g.current) + " / " + TopGifters.compact(g.target);
            ctx.drawCenteredTextWithShadow(tr, label, w / 2, y + 3, argb(255, 0xFFFFFF));
            y += h + 3;
        }
    }
    // ---------- total donasi ----------
    private int donationH() { return cfg.donationGoalOn ? 42 : 30; }

    private static String money(String cur, long v) {
        return cur + " " + String.format("%,d", v).replace(',', '.');
    }

    private void drawDonation(DrawContext ctx, TextRenderer tr, long total, long now, float speed) {
        int w = cfg.donationWidth;
        int h = donationH();
        int accent = ConfigManager.rgb(cfg.donationColor, 0xFAA21B);
        ctx.fill(0, 0, w, h, bgArgb(160, 0x000000));
        ctx.fill(0, 0, 2, h, argb(255, accent));
        ctx.drawText(tr, pick(cfg.donationTitle, "DONATIONS"), 6, 3, argb(255, accent), true);
        // angka naik halus menuju total
        if (donShown < 0 || !cfg.animationsEnabled) donShown = total;
        else donShown += (total - donShown) * 0.12;
        if (Math.abs(total - donShown) < 1) donShown = total;
        String s = money(cfg.donationCurrency, Math.round(donShown));
        ctx.drawText(tr, s, 6, 15, argb(255, 0xFFFFFF), true);
        if (cfg.donationGoalOn) {
            long target = Math.max(1, cfg.donationGoalTarget);
            float p = clamp01(total / (float) target);
            ctx.fill(6, h - 9, w - 6, h - 5, argb(120, 0x555555));
            ctx.fill(6, h - 9, 6 + Math.round((w - 12) * p), h - 5, argb(255, accent));
            String t = Math.round(p * 100) + "%";
            ctx.drawText(tr, t, w - 6 - tr.getWidth(t), 15, argb(255, accent), false);
        }
    }

    private double donShown = -1;

    // ---------- catatan ----------
    private List<String> noteLines(TextRenderer tr) {
        List<String> out = new ArrayList<>();
        int avail = cfg.noteWidth - 12;
        for (String part : cfg.noteText.split("\\|")) {
            String p = part.trim();
            if (p.isEmpty()) continue;
            for (var o : tr.wrapLines(net.minecraft.text.Text.literal(p), avail)) {
                StringBuilder sb = new StringBuilder();
                o.accept((i, st, cp) -> { sb.appendCodePoint(cp); return true; });
                out.add(sb.toString());
            }
        }
        if (out.size() > 12) out = new ArrayList<>(out.subList(0, 12));
        return out;
    }

    private int noteH(List<String> lines) {
        boolean title = !cfg.noteTitle.isBlank();
        return 8 + (title ? 12 : 0) + Math.max(1, lines.size()) * 10;
    }

    private void drawNote(DrawContext ctx, TextRenderer tr, List<String> lines) {
        int w = cfg.noteWidth;
        int h = noteH(lines);
        int accent = ConfigManager.rgb(cfg.noteColor, 0xFFD166);
        ctx.fill(0, 0, w, h, bgArgb(160, 0x000000));
        ctx.fill(0, 0, 2, h, argb(255, accent));
        int y = 4;
        if (!cfg.noteTitle.isBlank()) {
            ctx.drawText(tr, cfg.noteTitle.trim(), 6, y, argb(255, accent), true);
            y += 12;
        }
        for (String l : lines) {
            ctx.drawText(tr, l, 6, y, argb(255, 0xFFFFFF), false);
            y += 10;
        }
    }

    // ---------- media share ----------
    private static final int MEDIA_TEXT_H = 34;

    private int mediaImgH(MediaShare.Panel p) {
        int w = cfg.mediaWidth - 8;
        if (p.preview || p.imgW <= 0) return p.url.isEmpty() && p.video == null && !p.preview ? 0 : Math.round(w * 0.56f);
        return Math.min(Math.round(w * 0.9f), Math.max(20, Math.round(w * (p.imgH / (float) p.imgW))));
    }

    private int mediaH(TextRenderer tr, MediaShare.Panel p) {
        return 8 + mediaImgH(p) + (mediaImgH(p) > 0 ? 4 : 0) + MEDIA_TEXT_H;
    }

    private void drawMedia(DrawContext ctx, TextRenderer tr, MediaShare.Panel p, long now) {
        int w = cfg.mediaWidth;
        int h = mediaH(tr, p);
        int accent = Platforms.color(cfg, p.platform);
        ctx.fill(0, 0, w, h, bgArgb(190, 0x000000));
        ctx.fill(0, 0, w, 2, argb(255, accent));
        int y = 4;
        int ih = mediaImgH(p);
        if (ih > 0) {
            int iw = w - 8;
            net.minecraft.util.Identifier tex = p.preview ? null : p.frameAt(now);
            if (tex != null) {
                ctx.drawTexture(net.minecraft.client.render.RenderLayer::getGuiTextured, tex, 4, y, 0f, 0f, iw, ih,
                        iw, ih);
            } else {
                ctx.fill(4, y, 4 + iw, y + ih, argb(255, 0x23262E));
                String ph = p.preview ? T.t("MEDIA") : T.t("loading...");
                VideoPlayer lv = p.video;
                if (!p.preview && lv != null && !lv.status().isEmpty() && !lv.failed()) ph = lv.status();
                ctx.drawCenteredTextWithShadow(tr, ph, w / 2, y + ih / 2 - 4, argb(255, 0x8A8F9C));
            }
            y += ih + 4;
        }
        String head = tr.trimToWidth(p.donor + "  " + p.amountText, w - 8);
        ctx.drawText(tr, head, 4, y, argb(255, accent), true);
        String note = tr.trimToWidth(p.note == null ? "" : p.note, w - 8);
        ctx.drawText(tr, note, 4, y + 11, argb(255, 0xDDDDDD), false);
        VideoPlayer vp = p.video;
        if (vp != null && vp.failed() && !vp.status().isEmpty()) {
            ctx.drawText(tr, tr.trimToWidth("▶ " + vp.status(), w - 8), 4, y + 22, argb(255, 0xFF8A8A), false);
        } else if (p.url.isEmpty() && !p.preview && "video".equals(p.kind) && vp == null) {
            ctx.drawText(tr, "▶ " + T.t("video media share"), 4, y + 22, argb(255, 0x8A8F9C), false);
        }
    }

    private void drawWeb(DrawContext ctx, TextRenderer tr, ConfigManager.WebWidget ww, String wid, boolean preview) {
        int w = ww.displayWidth, h = ww.displayHeight();
        ctx.fill(0, 0, w, h, bgArgb(160, 0x000000));
        net.minecraft.util.Identifier tex = chat.web().texture(wid);
        if (tex != null) {
            ctx.drawTexture(net.minecraft.client.render.RenderLayer::getGuiTextured, tex, 0, 0, 0f, 0f, w, h, w, h);
            return;
        }
        String st = chat.web().state(wid);
        String msg = "error".equals(st) ? chat.web().detail(wid)
                : T.t(preview ? "Web widget" : "loading...");
        int color = "error".equals(st) ? 0xFFFF8A8A : 0xFF8A8F9C;
        ctx.fill(0, 0, w, h, argb(120, 0x23262E));
        int y = Math.max(2, h / 2 - 4 * Math.min(3, Math.max(1, tr.getWidth(msg) / Math.max(40, w - 8) + 1)));
        for (net.minecraft.text.OrderedText line : tr.wrapLines(net.minecraft.text.Text.literal(msg), w - 8)) {
            if (y > h - 9) break;
            ctx.drawTextWithShadow(tr, line, 4, y, color);
            y += 10;
        }
    }

    public void previewWeb(DrawContext ctx, TextRenderer tr, int sw, int sh, long now, int index) {
        if (index < 0 || index >= cfg.webWidgets.size()) return;
        ConfigManager.WebWidget ww = cfg.webWidgets.get(index);
        withTransform(ctx, ww.tf, sw, sh, ww.displayWidth, ww.displayHeight(), 1f,
                () -> drawWeb(ctx, tr, ww, "w" + (index + 1), true));
    }

    public void previewDonation(DrawContext ctx, TextRenderer tr, int sw, int sh, long now) {
        withTransform(ctx, cfg.tfDonation, sw, sh, cfg.donationWidth, donationH(), 1f,
                () -> drawDonation(ctx, tr, Math.max(cfg.donationTotal, 125000), now, 1f));
    }

    public void previewNote(DrawContext ctx, TextRenderer tr, int sw, int sh, long now) {
        String saved = cfg.noteText;
        if (saved.isBlank()) cfg.noteText = T.t("Your note goes here.");
        try {
            List<String> lines = noteLines(tr);
            withTransform(ctx, cfg.tfNote, sw, sh, cfg.noteWidth, noteH(lines), 1f, () -> drawNote(ctx, tr, lines));
        } finally {
            cfg.noteText = saved;
        }
    }

    public void previewMedia(DrawContext ctx, TextRenderer tr, int sw, int sh, long now) {
        MediaShare.Panel p = MediaShare.samplePanel();
        withTransform(ctx, cfg.tfMedia, sw, sh, cfg.mediaWidth, mediaH(tr, p), 1f, () -> drawMedia(ctx, tr, p, now));
    }
}
