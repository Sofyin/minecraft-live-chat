package livechat;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.text.MutableText;
import net.minecraft.text.OrderedText;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

import java.awt.Color;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Iterator;
import java.util.List;

/**
 * Kartu komentar dan banner gift/follow dengan animasi. Posisi dan skala dibaca dari
 * ConfigManager.tfCards / tfBanner (anchor + X/Y + skala). Fungsi gambar juga dipakai pratinjau di pengaturan.
 */
public class HudOverlay {
    private static final long CARD_IN_MS = 380;
    private static final long CARD_OUT_MS = 420;
    private static final long BANNER_OUT_MS = 400;

    private static class Card {
        final Text text;
        final String priority;
        final String platform;
        final long createdAt;
        float curY = Float.NaN; // posisi Y (lokal) yang bergerak halus menuju target

        Card(Text text, String priority, String platform, long createdAt) {
            this.text = text;
            this.priority = priority;
            this.platform = platform;
            this.createdAt = createdAt;
        }
    }

    private static class Banner {
        final String title;
        final boolean rainbow;
        final int titleRgb;
        final String sub;
        final int coins;
        final int accent;
        final int sparkles;
        final String platform; // null = tanpa lencana
        long start = 0;

        Banner(String title, boolean rainbow, int titleRgb, String sub, int coins, int accent, int sparkles,
               String platform) {
            this.title = title;
            this.rainbow = rainbow;
            this.titleRgb = titleRgb;
            this.sub = sub;
            this.coins = coins;
            this.accent = accent;
            this.sparkles = sparkles;
            this.platform = platform;
        }
    }

    private final ConfigManager cfg;
    private final ArrayDeque<Card> cards = new ArrayDeque<>();
    private final ArrayDeque<Banner> banners = new ArrayDeque<>();
    private Banner current;
    private long lastFrame = 0;

    public HudOverlay(ConfigManager cfg) {
        this.cfg = cfg;
    }

    public void add(Text text, String priority, String platform) {
        while (cards.size() >= Math.max(1, cfg.hudMaxCards)) cards.pollFirst();
        cards.addLast(new Card(text, priority, platform, System.currentTimeMillis()));
    }

    /** Banner; tampil satu per satu. coins > 0 membuat angka menghitung naik. platform boleh null. */
    public void banner(String title, boolean rainbow, int titleRgb, String sub, int coins, int accent, int sparkles,
                       String platform) {
        while (banners.size() >= 5) banners.pollFirst();
        banners.addLast(new Banner(title, rainbow, titleRgb, sub, coins, accent, sparkles, platform));
    }

    public void clear() {
        cards.clear();
        banners.clear();
        current = null;
    }

    // ---------- easing ----------
    private static float clamp01(float t) { return t < 0 ? 0 : Math.min(t, 1f); }

    private static float easeOutBack(float t) {
        t = clamp01(t);
        float c1 = 1.70158f, c3 = c1 + 1f, u = t - 1f;
        return 1f + c3 * u * u * u + c1 * u * u;
    }

    private static float easeOutCubic(float t) {
        t = clamp01(t);
        float u = 1f - t;
        return 1f - u * u * u;
    }

    private static int darken(int rgb) {
        int r = ((rgb >> 16) & 0xFF) / 5, g = ((rgb >> 8) & 0xFF) / 5, b = (rgb & 0xFF) / 5;
        return (r << 16) | (g << 8) | b;
    }

    // ---------- render nyata ----------
    public void render(DrawContext ctx) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.options.hudHidden) return;
        long now = System.currentTimeMillis();
        float dt = lastFrame == 0 ? 0.016f : Math.min(0.1f, (now - lastFrame) / 1000f);
        lastFrame = now;
        float speed = Math.max(0.25f, cfg.animSpeedPercent / 100f);
        boolean anim = cfg.animationsEnabled;
        int sw = ctx.getScaledWindowWidth(), sh = ctx.getScaledWindowHeight();
        TextRenderer tr = mc.textRenderer;

        // banner
        long bannerMs = Math.max(1, cfg.bannerSeconds) * 1000L;
        if (current != null && now - current.start > bannerMs) current = null;
        if (current == null) {
            current = banners.pollFirst();
            if (current != null) current.start = now;
        }
        if (current != null) drawBanner(ctx, tr, current, sw, sh, now - current.start, now, speed, anim, bannerMs);

        // kartu: buang yang kedaluwarsa (diurutkan dari yang terlama)
        long life = cfg.hudLifetimeSeconds * 1000L;
        for (Iterator<Card> it = cards.iterator(); it.hasNext(); ) {
            if (now - it.next().createdAt > life) it.remove();
            else break;
        }
        drawCards(ctx, tr, sw, sh, now, dt, speed, anim, cards, false);
    }

    // ---------- pratinjau (data contoh, tanpa mengubah state) ----------
    public void previewCards(DrawContext ctx, TextRenderer tr, int sw, int sh, long now) {
        List<Card> sample = new ArrayList<>();
        long created = now - 5000;
        sample.add(new Card(MessageRenderer.render(LiveMessage.local("comment", "tiktok", "Rina",
                T.t("Hello from the live!"), "normal", "", 1, 0), cfg), "normal", "tiktok", created));
        sample.add(new Card(MessageRenderer.render(LiveMessage.local("comment", "youtube", "Budi",
                T.t("Nice stream, look right!"), "priority", "", 1, 0), cfg), "priority", "youtube", created));
        sample.add(new Card(MessageRenderer.render(LiveMessage.local("comment", "twitch", "Sora",
                T.t("WATCH OUT behind you!"), "urgent", "", 1, 0), cfg), "urgent", "twitch", created));
        drawCards(ctx, tr, sw, sh, now, 0.016f, 1f, false, sample, true);
    }

    public void previewBanner(DrawContext ctx, TextRenderer tr, int sw, int sh, long now) {
        float speed = Math.max(0.25f, cfg.animSpeedPercent / 100f);
        int accent = ConfigManager.rgb(cfg.giftColor2, 0xFFAA00);
        Banner b = new Banner("★ Rina ★", false, accent, "Rose x1", 120, accent, 8, "tiktok");
        long loop = 3600;
        long age = now % loop;
        drawBanner(ctx, tr, b, sw, sh, age, now, speed, cfg.animationsEnabled, 10_000);
    }

    // ---------- gambar banner ----------
    private static Text rainbowText(String s, long clock) {
        MutableText t = Text.empty();
        for (int i = 0; i < s.length(); i++) {
            float hue = ((clock / 6 + i * 22L) % 360L) / 360f;
            int rgb = Color.HSBtoRGB(hue, 0.55f, 1f) & 0xFFFFFF;
            t.append(Text.literal(String.valueOf(s.charAt(i))).styled(st -> st.withColor(rgb).withBold(true)));
        }
        return t;
    }

    /** Isi persegi dengan batas kiri/kanan dipotong ke area tertentu (tanpa scissor). */
    private static void fillClipped(DrawContext ctx, int x1, int y1, int x2, int y2, int clipL, int clipR, int argb) {
        int a = Math.max(x1, clipL), b = Math.min(x2, clipR);
        if (b > a) ctx.fill(a, y1, b, y2, argb);
    }

    private void drawBanner(DrawContext ctx, TextRenderer tr, Banner b, int sw, int sh, long age, long now,
                            float speed, boolean anim, long bannerMs) {
        long outMs = Math.max(1L, (long) (BANNER_OUT_MS / speed));
        float t = age * speed; // jam animasi

        String bstyle = cfg.animStyleBanner;
        boolean popStyle = bstyle.equals("drop") || bstyle.equals("zoom");
        float pop = anim && cfg.bannerPop && popStyle ? 0.7f + 0.3f * easeOutBack(t / 350f) : 1f;
        float fadeInB = anim && bstyle.equals("fade") ? clamp01(t / 350f) : 1f;
        float slide = anim ? easeOutCubic(t / 320f) : 1f;
        long left = bannerMs - age;
        float out = left < outMs ? Math.max(0f, left / (float) outMs) : 1f;
        out = Math.min(out, fadeInB);
        float pulse = anim ? 0.7f + 0.3f * (float) Math.sin(t / 140.0) : 1f;

        int aText = Math.max(8, (int) (255 * out));
        int aBg = (int) (200 * out * cfg.bgFactor(cfg.tfBanner));
        int aBorder = Math.max(8, (int) (255 * out * pulse));

        boolean rainbow = b.rainbow && anim && cfg.rainbowTitle;
        int titleRgb = b.rainbow && !rainbow ? b.accent : b.titleRgb;
        Text title = rainbow ? rainbowText(b.title, (long) (now * speed))
                : Text.literal(b.title).styled(st -> st.withColor(titleRgb).withBold(true));
        String subStr = b.sub;
        if (b.coins > 0) {
            float p = anim && cfg.bannerCountUp ? easeOutCubic((t - 150) / 900f) : 1f;
            subStr += "  (" + Math.round(b.coins * p) + " " + T.t("coin") + ")";
        }
        Text sub = Text.literal(subStr).formatted(Formatting.YELLOW);

        IconManager icons = IconManager.get();
        boolean badge = b.platform != null && cfg.platformBadgeBanner;
        int badgeW = badge ? icons.width(tr, cfg, b.platform) + 8 : 0;
        int w = Math.max(tr.getWidth(title), tr.getWidth(sub)) + 40 + badgeW * 2; // simetris agar teks di tengah
        int h = Math.max(30, badge ? cfg.platformBadgeSize + 8 : 0);

        ConfigManager.Transform tf = cfg.tfBanner;
        float s = Layout.scale(tf);
        int[] pos = Layout.place(tf, sw, sh, Math.round(w * s), Math.round(h * s));

        MatrixStack m = ctx.getMatrices();
        m.push();
        m.translate(pos[0], pos[1], 0);
        m.scale(s, s, 1f);
        if (bstyle.equals("drop")) {
            m.translate(0, -(1f - slide) * (h + 14), 0); // meluncur dari atas
        } else if (bstyle.equals("slide")) {
            int dir = Layout.col(tf.anchor) == 0 ? -1 : 1; // masuk dari tepi layar terdekat
            m.translate(dir * (1f - slide) * (w + 40), 0, 0);
        }
        m.translate(w / 2f, h / 2f, 0);
        m.scale(pop, pop, 1f);
        m.translate(-w / 2f, -h / 2f, 0);

        int x = 0, y = 0, cx = w / 2;
        ctx.fill(x, y, x + w, y + h, (aBg << 24) | 0x101010);
        ctx.fill(x, y, x + w, y + 2, (aBorder << 24) | b.accent);
        ctx.fill(x, y + h - 2, x + w, y + h, (aBorder << 24) | b.accent);
        ctx.fill(x, y, x + 2, y + h, (aBorder << 24) | b.accent);
        ctx.fill(x + w - 2, y, x + w, y + h, (aBorder << 24) | b.accent);

        // kilau yang menyapu banner, berulang
        if (anim && cfg.bannerShine && t >= 300) {
            long sp = ((long) t - 300) % 1500;
            if (sp < 700) {
                int bx = x + (int) (sp / 700f * (w + 40)) - 20;
                int aShine = (int) (70 * out);
                fillClipped(ctx, bx, y + 2, bx + 8, y + h - 2, x + 2, x + w - 2, (aShine << 24) | 0xFFFFFF);
                fillClipped(ctx, bx + 8, y + 2, bx + 14, y + h - 2, x + 2, x + w - 2, ((aShine / 2) << 24) | 0xFFFFFF);
            }
        }

        ctx.drawCenteredTextWithShadow(tr, title, cx, y + h / 2 - 9, (aText << 24) | 0xFFFFFF);
        ctx.drawCenteredTextWithShadow(tr, sub, cx, y + h / 2 + 3, (aText << 24) | 0xFFFFFF);
        if (badge) icons.draw(ctx, tr, cfg, b.platform, x + 8, y + (h - cfg.platformBadgeSize) / 2, aText);

        // kilauan berkedip di sekitar banner
        if (anim && cfg.bannerSparkles) {
            for (int i = 0; i < b.sparkles; i++) {
                int sx = x - 6 + (i * 37 + 11) % (w + 12);
                int sy = y - 5 + (i * 53 + 7) % (h + 10);
                float a = ((float) Math.sin(t / 170.0 + i * 0.9) + 1f) / 2f;
                if (a < 0.45f) continue;
                int sa = Math.max(8, (int) (255 * a * out));
                int col = (sa << 24) | 0xFFFFFF;
                ctx.fill(sx - 1, sy, sx + 2, sy + 1, col);
                ctx.fill(sx, sy - 1, sx + 1, sy + 2, col);
                if (a > 0.85f) {
                    ctx.fill(sx - 2, sy, sx + 3, sy + 1, col);
                    ctx.fill(sx, sy - 2, sx + 1, sy + 3, col);
                }
            }
        }
        m.pop();
    }

    // ---------- gambar kartu ----------
    private void drawCards(DrawContext ctx, TextRenderer tr, int sw, int sh, long now, float dt, float speed,
                           boolean anim, Collection<Card> list, boolean preview) {
        if (list.isEmpty()) return;
        IconManager icons = IconManager.get();
        long life = cfg.hudLifetimeSeconds * 1000L;
        long inMs = Math.max(1L, (long) (CARD_IN_MS / speed));
        long outMs = Math.max(1L, (long) (CARD_OUT_MS / speed));
        int width = cfg.hudWidth;

        // lewat 1: ukur tiap kartu supaya kotak total diketahui (untuk anchor tengah/bawah)
        List<List<OrderedText>> allLines = new ArrayList<>();
        List<Boolean> badges = new ArrayList<>();
        List<Integer> badgeWs = new ArrayList<>();
        int total = 0;
        for (Card c : list) {
            boolean badge = c.platform != null && cfg.platformBadgeHud;
            int badgeW = badge ? icons.width(tr, cfg, c.platform) + 3 : 0;
            List<OrderedText> lines = tr.wrapLines(c.text, width - 10 - badgeW);
            int h = Math.max(lines.size() * 10 + 6, badge ? cfg.platformBadgeSize + 6 : 0);
            allLines.add(lines);
            badges.add(badge);
            badgeWs.add(badgeW);
            total += h + 3;
        }
        total -= 3;

        ConfigManager.Transform tf = cfg.tfCards;
        float s = Layout.scale(tf);
        int[] pos = Layout.place(tf, sw, sh, Math.round(width * s), Math.round(total * s));
        boolean fromLeft = Layout.col(tf.anchor) == 0;
        float travel = width + 30f;
        float follow = Math.min(1f, dt * 12f * speed);

        int accNormal = ConfigManager.rgb(cfg.hudNormalAccent, 0x55FFFF);
        int accPrio = ConfigManager.rgb(cfg.hudPriorityAccent, 0xFFAA00);
        int accUrgent = ConfigManager.rgb(cfg.hudUrgentAccent, 0xFF5555);
        float opacity = cfg.bgFactor(cfg.tfCards);

        MatrixStack m = ctx.getMatrices();
        m.push();
        m.translate(pos[0], pos[1], 0);
        m.scale(s, s, 1f);

        int y = 0;
        int idx = 0;
        for (Card c : list) {
            List<OrderedText> lines = allLines.get(idx);
            boolean badge = badges.get(idx);
            int badgeW = badgeWs.get(idx);
            idx++;
            long age = now - c.createdAt;
            long remaining = preview ? Long.MAX_VALUE / 4 : life - age;
            float t = age * speed;
            int h = Math.max(lines.size() * 10 + 6, badge ? cfg.platformBadgeSize + 6 : 0);

            if (Float.isNaN(c.curY) || !anim) c.curY = y;
            else c.curY += (y - c.curY) * follow;
            int cy = Math.round(c.curY);

            // geser masuk (memantul atau halus) dan geser keluar
            String cstyle = cfg.animStyleCards;
            float off = 0f, yOff = 0f, zoom = 1f;
            if (anim) {
                if (age < inMs) {
                    float p = age / (float) inMs;
                    switch (cstyle) {
                        case "slide" -> off = (1f - (cfg.cardBounce ? easeOutBack(p) : easeOutCubic(p))) * travel;
                        case "drop" -> yOff = -(1f - Anim.easeOutBounce(p)) * (h + 30);
                        case "zoom" -> zoom = 0.4f + 0.6f * easeOutBack(p);
                        default -> { }
                    }
                } else if (remaining < outMs && cstyle.equals("slide")) {
                    float p = 1f - Math.max(0, remaining) / (float) outMs;
                    off = p * p * travel;
                }
            }
            int x = Math.round(fromLeft ? -off : off);

            boolean urgent = "urgent".equals(c.priority);
            boolean prio = "priority".equals(c.priority);
            if (anim && urgent && cfg.urgentShake && t < 500) { // getar saat muncul
                x += Math.round((float) Math.sin(t * 0.12) * 4f * (1f - t / 500f));
            }

            float fadeIn = anim ? clamp01(age / (cstyle.equals("fade") ? (float) inMs : 150f)) : 1f;
            float fadeOut = anim && remaining < outMs ? Math.max(0f, remaining / (float) outMs) : 1f;
            float f = Math.min(fadeIn, fadeOut);
            int aText = Math.max(8, (int) (255 * f));

            int accent, bgRgb;
            float bgBase = 170f;
            if (urgent) {
                accent = accUrgent;
                bgRgb = darken(accUrgent);
                bgBase = anim && cfg.urgentPulse ? 175f + 25f * (float) Math.sin(now * speed / 130.0) : 185f;
            } else if (prio) {
                accent = accPrio;
                bgRgb = darken(accPrio);
            } else {
                accent = accNormal;
                bgRgb = 0x000000;
            }
            int aBg = (int) (bgBase * f * opacity);
            int aAccent = anim && urgent && cfg.urgentPulse
                    ? Math.max(8, (int) (aText * (0.65f + 0.35f * (float) Math.sin(now * speed / 110.0))))
                    : aText;

            m.push();
            if (yOff != 0f) m.translate(0, yOff, 0);
            if (zoom != 1f) {
                float zx = x + width / 2f, zy = cy + h / 2f;
                m.translate(zx, zy, 0);
                m.scale(zoom, zoom, 1f);
                m.translate(-zx, -zy, 0);
            }
            ctx.fill(x, cy, x + width, cy + h, (aBg << 24) | bgRgb);
            ctx.fill(x, cy, x + 2, cy + h, (aAccent << 24) | accent);

            // kilau sekali jalan untuk Priority dan Urgent
            if (anim && cfg.cardShine && (urgent || prio) && t >= 200 && t < 900) {
                float p = (t - 200) / 700f;
                int bx = x + (int) (p * (width + 20)) - 10;
                int aShine = (int) (60 * f);
                fillClipped(ctx, bx, cy, bx + 10, cy + h, x + 2, x + width, (aShine << 24) | 0xFFFFFF);
            }

            if (badge) icons.draw(ctx, tr, cfg, c.platform, x + 6, cy + 3, aText);
            int ly = cy + 3;
            for (OrderedText line : lines) {
                ctx.drawText(tr, line, x + 6 + badgeW, ly, (aText << 24) | 0xFFFFFF, true);
                ly += 10;
            }
            m.pop();
            y += h + 3;
        }
        m.pop();
    }
}
