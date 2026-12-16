package livechat;

import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.OrderedText;
import net.minecraft.text.Text;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/** Menampilkan riwayat chat (baru di bawah). Scroll dengan roda mouse. */
public class HistoryScreen extends Screen {

    private final Screen parent;
    private final List<List<OrderedText>> lines = new ArrayList<>();
    private final List<String> stamps = new ArrayList<>();
    private int px, py, pw, ph;
    private int contentH;
    private double scroll;
    private boolean stick = true; // tetap di bawah saat pertama dibuka

    public HistoryScreen(Screen parent) {
        super(Text.literal("History"));
        this.parent = parent;
    }

    @Override
    public boolean shouldPause() { return false; }

    @Override
    public void close() {
        if (client != null) client.setScreen(parent);
    }

    @Override
    protected void init() {
        pw = Math.min(460, width - 30);
        ph = height - 30;
        px = (width - pw) / 2;
        py = 15;
        addDrawableChild(ButtonWidget.builder(Text.literal(T.t("Clear")), b -> {
            LiveChatMod.chat().history().clear();
            rebuild();
        }).dimensions(px + pw - 140, py + ph - 24, 64, 18).build());
        addDrawableChild(ButtonWidget.builder(Text.literal(T.t("Close")), b -> close())
                .dimensions(px + pw - 72, py + ph - 24, 64, 18).build());
        rebuild();
    }

    private void rebuild() {
        lines.clear();
        stamps.clear();
        SimpleDateFormat fmt = new SimpleDateFormat("HH:mm:ss");
        int wrap = pw - 24 - 50;
        int total = 0;
        for (ChatHistory.Entry e : LiveChatMod.chat().history().snapshot()) {
            List<OrderedText> l = textRenderer.wrapLines(e.text(), wrap);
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
    @Override
    public void renderBackground(DrawContext ctx, int mouseX, int mouseY, float delta) { }

    private void drawBg(DrawContext ctx, int mouseX, int mouseY, float delta) {
        ctx.fill(0, 0, width, height, 0x90000000);
    }

    @Override
    public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
        drawBg(ctx, mouseX, mouseY, delta);
        TextRenderer tr = textRenderer;
        ctx.fill(px, py, px + pw, py + ph, Theme.panel());
        ctx.fill(px, py, px + pw, py + 1, Theme.accent());
        ctx.drawTextWithShadow(tr, Text.literal(T.t("Chat history")), px + 8, py + 7, 0xFFFFFFFF);
        String info = T.f("%s messages (max %s)", String.valueOf(lines.size()), String.valueOf(LiveChatMod.config().historyMax));
        ctx.drawText(tr, info, px + pw - 8 - tr.getWidth(info), py + 7, 0xFF8A8F9C, false);

        int top = viewTop(), bottom = top + viewH();
        ctx.enableScissor(px + 4, top, px + pw - 4, bottom);
        int y = top - (int) scroll;
        for (int i = 0; i < lines.size(); i++) {
            List<OrderedText> l = lines.get(i);
            int h = l.size() * 10 + 3;
            if (y + h >= top && y <= bottom) {
                ctx.drawText(tr, stamps.get(i), px + 8, y + 1, 0xFF6A6F7C, false);
                int ly = y + 1;
                for (OrderedText o : l) {
                    ctx.drawText(tr, o, px + 8 + 50, ly, 0xFFFFFFFF, true);
                    ly += 10;
                }
            }
            y += h;
        }
        if (lines.isEmpty()) ctx.drawText(tr, T.t("No messages yet."), px + 8, top + 4, 0xFF888888, false);
        ctx.disableScissor();
        super.render(ctx, mouseX, mouseY, delta);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double horizontal, double vertical) {
        double max = Math.max(0, contentH - viewH());
        scroll = Math.max(0, Math.min(max, scroll - vertical * 24));
        stick = scroll >= max - 1;
        return true;
    }
}
