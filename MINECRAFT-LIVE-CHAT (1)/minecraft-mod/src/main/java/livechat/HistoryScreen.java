package livechat;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.components.Button;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.network.chat.Component;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/** Menampilkan riwayat chat (baru di bawah). Scroll dengan roda mouse. */
public class HistoryScreen extends Screen {

    private final Screen parent;
    private final List<List<FormattedCharSequence>> lines = new ArrayList<>();
    private final List<String> stamps = new ArrayList<>();
    private int px, py, pw, ph;
    private int contentH;
    private double scroll;
    private boolean stick = true; // tetap di bawah saat pertama dibuka

    public HistoryScreen(Screen parent) {
        super(Component.literal("History"));
        this.parent = parent;
    }

    @Override
    public boolean isPauseScreen() { return false; }

    @Override
    public void onClose() {
        if (minecraft != null) minecraft.gui.setScreen(parent);
    }

    @Override
    protected void init() {
        pw = Math.min(460, width - 30);
        ph = height - 30;
        px = (width - pw) / 2;
        py = 15;
        addRenderableWidget(Button.builder(Component.literal(T.t("Clear")), b -> {
            LiveChatMod.chat().history().clear();
            rebuild();
        }).bounds(px + pw - 140, py + ph - 24, 64, 18).build());
        addRenderableWidget(Button.builder(Component.literal(T.t("Close")), b -> onClose())
                .bounds(px + pw - 72, py + ph - 24, 64, 18).build());
        rebuild();
    }

    private void rebuild() {
        lines.clear();
        stamps.clear();
        SimpleDateFormat fmt = new SimpleDateFormat("HH:mm:ss");
        int wrap = pw - 24 - 50;
        int total = 0;
        for (ChatHistory.Entry e : LiveChatMod.chat().history().snapshot()) {
            List<FormattedCharSequence> l = font.split(e.text(), wrap);
            lines.add(l);
            stamps.add(fmt.format(new Date(e.time())));
            total += l.size() * 10 + 3;
        }
        contentH = total;
        if (stick) scroll = Math.max(0, contentH - viewH());
    }

    private int viewTop() { return py + 22; }

    private int viewH() { return ph - 22 - 30; }

    /** Screen.render() memanggil ini lagi di super.render(); dikosongkan agar tidak menimpa isi layar. */
    public void extractBackground(GuiGraphicsExtractor ctx) { }

    private void drawBg(GuiGraphicsExtractor ctx, int mouseX, int mouseY, float delta) {
        ctx.fill(0, 0, width, height, 0x90000000);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor ctx) {
        int mouseX = Gx.mouseX(ctx), mouseY = Gx.mouseY(ctx);
        float delta = Gx.partial(ctx);
        drawBg(ctx, mouseX, mouseY, delta);
        Font tr = font;
        ctx.fill(px, py, px + pw, py + ph, Theme.panel());
        ctx.fill(px, py, px + pw, py + 1, Theme.accent());
        Gx.shadow(ctx, tr, Component.literal(T.t("Chat history")), px + 8, py + 7, 0xFFFFFFFF);
        String info = T.f("%s messages (max %s)", String.valueOf(lines.size()), String.valueOf(LiveChatMod.config().historyMax));
        Gx.text(ctx, tr, info, px + pw - 8 - tr.width(info), py + 7, 0xFF8A8F9C, false);

        int top = viewTop(), bottom = top + viewH();
        ctx.enableScissor(px + 4, top, px + pw - 4, bottom);
        int y = top - (int) scroll;
        for (int i = 0; i < lines.size(); i++) {
            List<FormattedCharSequence> l = lines.get(i);
            int h = l.size() * 10 + 3;
            if (y + h >= top && y <= bottom) {
                Gx.text(ctx, tr, stamps.get(i), px + 8, y + 1, 0xFF6A6F7C, false);
                int ly = y + 1;
                for (FormattedCharSequence o : l) {
                    Gx.text(ctx, tr, o, px + 8 + 50, ly, 0xFFFFFFFF, true);
                    ly += 10;
                }
            }
            y += h;
        }
        if (lines.isEmpty()) Gx.text(ctx, tr, T.t("No messages yet."), px + 8, top + 4, 0xFF888888, false);
        ctx.disableScissor();
        super.extractRenderState(ctx);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double horizontal, double vertical) {
        double max = Math.max(0, contentH - viewH());
        scroll = Math.max(0, Math.min(max, scroll - vertical * 24));
        stick = scroll >= max - 1;
        return true;
    }
}
