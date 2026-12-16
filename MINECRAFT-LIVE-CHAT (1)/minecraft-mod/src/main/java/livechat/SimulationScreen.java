package livechat;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;

import java.util.Random;

/**
 * Layar simulasi layar penuh: latar transparan/redup, semua widget asli tetap tampil, dan tombol di bawah
 * memicu kejadian palsu. "Tes stream" menjalankan siaran palsu (sepi / normal / ramai / raid) lengkap dengan
 * status koneksi, lagu, like, gift, donasi + media. Semuanya bohongan: data asli (target, ranking, riwayat,
 * status, lagu) disimpan saat masuk dan dipulihkan saat keluar; donasi simulasi tidak masuk total permanen.
 */
public class SimulationScreen extends Screen {
    private static final String[] COMMENTS = {"Hello from the live!", "Nice stream, look right!", "WATCH OUT behind you!",
            "Where are you playing from?", "Love this build!", "Try the cave on the left!"};
    private static final String[] PLATFORMS = {"tiktok", "youtube", "twitch"};
    private static final String[] SONGS = {"Sample Song With A Very Long Title", "Another Song", "Third Song"};
    private static final int[] COINS = {5, 50, 200, 1000};
    /** Ketukan per kejadian (tick/20 = detik) untuk tiap level tes stream: Off, Quiet, Normal, Busy, Raid. */
    private static final int[] INTERVAL = {0, 50, 24, 10, 3};
    private static final String[] LEVELS = {"Off", "Quiet", "Normal", "Busy", "Raid"};

    private final Screen parent;
    private final Random rnd = new Random();
    private boolean dim = true;
    private int level = 0;
    private int streamTicks = 0;
    private int songTicks = 0;
    private int coinIdx = 0;
    private int counter = 0;
    private long songStart = 0;
    private String songTitle = SONGS[0];

    public SimulationScreen(Screen parent) {
        super(Component.literal("Simulation"));
        this.parent = parent;
    }

    @Override
    public boolean isPauseScreen() { return false; }

    @Override
    public void onClose() {
        if (minecraft != null) minecraft.gui.setScreen(parent);
    }

    @Override
    public void removed() {
        LiveChatMod.chat().endSimulation(); // pulihkan data asli
    }

    @Override
    protected void init() {
        LiveChatMod.chat().beginSimulation();
        String[] names = {"Comment", "Priority", "Urgent", "Gift", "Follow", "Member", "Likes", "Donation", "Video donation", "Song"};
        Runnable[] acts = {() -> comment("normal"), () -> comment("priority"), () -> comment("urgent"), this::gift,
                this::follow, this::member, () -> LiveChatMod.chat().addLikes(100 + rnd.nextInt(200)),
                () -> donation(false), () -> donation(true), () -> song(true)};
        int bw = 0;
        int[] ws = new int[names.length];
        for (int i = 0; i < names.length; i++) {
            ws[i] = font.width(T.t(names[i])) + 10;
            bw += ws[i] + 3;
        }
        // jika terlalu lebar, bagi jadi dua baris
        int y = height - 50;
        int x = Math.max(6, (width - Math.min(bw, width - 12)) / 2);
        int startX = x;
        for (int i = 0; i < names.length; i++) {
            if (x + ws[i] > width - 6) {
                x = startX;
                y -= 22;
            }
            Runnable r = acts[i];
            addRenderableWidget(Button.builder(Component.literal(T.t(names[i])), b -> r.run())
                    .bounds(x, y, ws[i], 18).build());
            x += ws[i] + 3;
        }
        int y2 = y - 22;
        String[] extra = {T.t("Test stream") + ": " + T.t(LEVELS[level]), T.t("Connect sequence"),
                dim ? T.t("Background: dim") : T.t("Background: clear"), T.t("Reset"), T.t("Exit")};
        int ew = 0;
        int[] es = new int[extra.length];
        for (int i = 0; i < extra.length; i++) {
            es[i] = font.width(extra[i]) + 14;
            ew += es[i] + 3;
        }
        int ex = Math.max(6, (width - ew) / 2);
        Runnable[] ea = {() -> { level = (level + 1) % LEVELS.length; streamTicks = 0; clearAndInit(); },
                this::connectSequence, () -> { dim = !dim; clearAndInit(); },
                () -> LiveChatMod.chat().resetSimulation(), this::close};
        for (int i = 0; i < extra.length; i++) {
            Runnable r = ea[i];
            addRenderableWidget(Button.builder(Component.literal(extra[i]), b -> r.run())
                    .bounds(ex, y2, es[i], 18).build());
            ex += es[i] + 3;
        }
    }

    // ---- kejadian palsu ----
    private String plat() { return PLATFORMS[rnd.nextInt(PLATFORMS.length)]; }

    private void comment(String lv) {
        String text = switch (lv) {
            case "urgent" -> T.t("WATCH OUT behind you!");
            case "priority" -> T.t("Nice stream, look right!");
            default -> T.t(COMMENTS[rnd.nextInt(COMMENTS.length)]);
        };
        LiveChatMod.chat().inject(LiveMessage.local("comment", plat(), "Tester" + (++counter % 9), text, lv, "", 1, 0));
    }

    private void gift() {
        LiveChatMod.chat().inject(LiveMessage.local("gift", "tiktok", "Gifter" + (counter++ % 5), "Rose x1", "priority",
                "Rose", 1, COINS[coinIdx++ % COINS.length]));
    }

    private void follow() {
        LiveChatMod.chat().inject(LiveMessage.local("follow", plat(), "Follower" + (++counter), "", "normal", "", 1, 0));
    }

    private void member() {
        LiveChatMod.chat().inject(LiveMessage.local("subscribe", "twitch", "Member" + (++counter), "", "priority", "", 1, 0));
    }

    private void donation(boolean video) {
        long rp = (1 + rnd.nextInt(10)) * 5000L;
        LiveChatMod.chat().inject(LiveMessage.donation("saweria", "Donor" + (counter++ % 4),
                "Rp " + String.format("%,d", rp).replace(',', '.'), (int) Math.max(1, rp / 1000),
                T.t("Keep up the great stream!"), rp, "", video ? "video" : "", video ? "sim:testvideo" : ""));
    }

    private void song(boolean change) {
        long now = System.currentTimeMillis();
        if (change || songStart == 0) {
            songTitle = SONGS[rnd.nextInt(SONGS.length)];
            songStart = now;
        }
        long prog = Math.min(179000, now - songStart);
        LiveChatMod.chat().onRaw("{\"type\":\"nowplaying\",\"playing\":true,\"title\":\"" + songTitle
                + "\",\"artist\":\"Sample Artist\",\"duration_ms\":180000,\"progress_ms\":" + prog + "}");
    }

    private void status(String platform, String state, String detail) {
        LiveChatMod.chat().onRaw("{\"type\":\"status\",\"platform\":\"" + platform + "\",\"state\":\"" + state
                + "\",\"detail\":\"" + detail + "\"}");
    }

    /** Urutan sambung ke platform, supaya pesan connecting/connected (dan opsi menyembunyikannya) terlihat. */
    private void connectSequence() {
        for (String p : PLATFORMS) status(p, "connecting", "");
        pendingConnect = 40;
    }

    private int pendingConnect = 0;

    @Override
    public void tick() {
        if (pendingConnect > 0 && --pendingConnect == 0) {
            for (String p : PLATFORMS) status(p, "connected", "");
        }
        if (level == 0) return;
        if (++songTicks >= 60) { // lagu: progres diperbarui tiap 3 detik
            songTicks = 0;
            song(false);
        }
        if (++streamTicks < INTERVAL[level]) return;
        streamTicks = 0;
        int burst = level == 4 ? 2 : 1;
        for (int i = 0; i < burst; i++) {
            int r = rnd.nextInt(level >= 3 ? 20 : 16);
            if (r < 8) comment(r == 0 ? "urgent" : r < 3 ? "priority" : "normal");
            else if (r < 10) gift();
            else if (r == 10) follow();
            else if (r == 11) LiveChatMod.chat().addLikes(60 + rnd.nextInt(level * 120));
            else if (r == 12) member();
            else if (r == 13) donation(rnd.nextInt(5) == 0);
            else if (r == 14 && level >= 3) status(plat(), "disconnected", T.t("simulated drop"));
            else if (r == 15 && level >= 3) status(plat(), "connected", "");
            else comment("normal");
        }
    }

    /** Screen.render() memanggil ini lagi di super.render(); dikosongkan agar tidak menimpa isi layar. */
    public void extractBackground(GuiGraphicsExtractor ctx) { }

    private void drawBg(GuiGraphicsExtractor ctx, int mouseX, int mouseY, float delta) {
        if (dim) ctx.fill(0, 0, width, height, 0x50000000);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor ctx) {
        int mouseX = Gx.mouseX(ctx), mouseY = Gx.mouseY(ctx);
        float delta = Gx.partial(ctx);
        drawBg(ctx, mouseX, mouseY, delta);
        // tanpa dunia (menu utama) HUD game tidak digambar, jadi gambar widget di sini
        if (minecraft != null && minecraft.level == null) {
            LiveChatMod.chat().hud().render(ctx);
            LiveChatMod.chat().widgets().render(ctx);
        }
        String label = T.t("SIMULATION") + "  -  " + T.t("fake events, nothing is saved");
        Gx.centered(ctx, font, label, width / 2, 8, Theme.accent());
        super.extractRenderState(ctx);
    }
}
