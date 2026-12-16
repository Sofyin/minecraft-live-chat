package livechat;

import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Pemilih dengan kotak cari dan daftar yang bisa di-scroll (untuk suara dan partikel).
 * Klik satu kali = pratinjau, klik dua kali atau tombol Select = pilih.
 * Tab "My files" menampilkan tombol impor: tempel path file atau seret file ke jendela game.
 */
public class PickerScreen extends Screen {
    public record Tab(String name, Supplier<List<String>> items, boolean files) { }

    private static final int ROW = 14;

    private final Screen parent;
    private final String title;
    private final List<Tab> tabs;
    private final Consumer<String> onPick;
    private final Consumer<String> onPreview; // boleh null
    private final Function<String, String> label;
    private final String current;

    private int tab = 0;
    private String selected;
    private List<String> all = List.of();
    private List<String> filtered = new ArrayList<>();
    private EditBox search;
    private EditBox pathField;
    private double scroll = 0;
    private int px, py, pw, ph, listTop, listBottom;
    private String status = "";
    private boolean statusError = false;
    private long lastClickAt = 0;
    private String lastClickItem = "";
    private boolean rebuild = false;

    public PickerScreen(Screen parent, String title, List<Tab> tabs, String current,
                        Consumer<String> onPick, Consumer<String> onPreview, Function<String, String> label) {
        super(Component.literal(title));
        this.parent = parent;
        this.title = title;
        this.tabs = tabs;
        this.current = current;
        this.selected = current;
        this.onPick = onPick;
        this.onPreview = onPreview;
        this.label = label == null ? s -> s : label;
        // buka di tab yang berisi nilai saat ini
        for (int i = 0; i < tabs.size(); i++) {
            if (tabs.get(i).items().get().contains(current)) { tab = i; break; }
        }
    }

    private boolean fileTab() { return tabs.get(tab).files(); }

    @Override
    public boolean isPauseScreen() { return false; }

    @Override
    public void onClose() {
        if (minecraft != null) minecraft.gui.setScreen(parent);
    }

    @Override
    protected void init() {
        pw = Math.min(400, width - 30);
        ph = Math.min(280, height - 20);
        px = (width - pw) / 2;
        py = (height - ph) / 2;

        int tw = (pw - 16) / tabs.size();
        for (int i = 0; i < tabs.size(); i++) {
            int idx = i;
            Button b = Button.builder(Component.literal(T.t(tabs.get(i).name())), btn -> {
                tab = idx;
                scroll = 0;
                rebuild = true;
            }).bounds(px + 8 + i * tw, py + 20, tw - 2, 18).build();
            b.active = i != tab;
            addRenderableWidget(b);
        }

        search = new EditBox(font, px + 8, py + 44, pw - 16, 18, Component.literal("search"));
        search.setHint(Component.literal(T.t("Search...")));
        search.setMaxLength(60);
        search.setResponder(s -> { applyFilter(); scroll = 0; });
        addRenderableWidget(search);
        setInitialFocus(search);

        all = tabs.get(tab).items().get();
        applyFilter();

        boolean files = fileTab();
        listTop = py + 68;
        listBottom = py + ph - (files ? 86 : 42);

        if (files) {
            pathField = new EditBox(font, px + 8, py + ph - 56, pw - 90, 18, Component.literal("path"));
            pathField.setHint(Component.literal(T.t("Paste a file path (.wav) to import")));
            pathField.setMaxLength(400);
            addRenderableWidget(pathField);
            addRenderableWidget(Button.builder(Component.literal(T.t("Import")), b -> {
                doImport(pathField.getText());
                pathField.setText("");
            }).bounds(px + pw - 78, py + ph - 56, 70, 18).build());
        } else {
            pathField = null;
        }

        int by = py + ph - 24;
        int bw = (pw - 24) / 3;
        addRenderableWidget(Button.builder(Component.literal(T.t("None")), b -> {
            onPick.accept("none");
            onClose();
        }).bounds(px + 8, by, bw, 18).build());
        addRenderableWidget(Button.builder(Component.literal(T.t("Select")), b -> pick())
                .bounds(px + 12 + bw, by, bw, 18).build());
        addRenderableWidget(Button.builder(Component.literal(T.t("Cancel")), b -> onClose())
                .bounds(px + 16 + 2 * bw, by, bw, 18).build());
    }

    private void applyFilter() {
        String q = search == null ? "" : search.getText().trim().toLowerCase(Locale.ROOT);
        filtered = new ArrayList<>();
        for (String s : all) {
            if (q.isEmpty() || s.toLowerCase(Locale.ROOT).contains(q) || label.apply(s).toLowerCase(Locale.ROOT).contains(q)) {
                filtered.add(s);
            }
        }
    }

    private void pick() {
        if (selected != null && !selected.isEmpty()) onPick.accept(selected);
        onClose();
    }

    private void doImport(String raw) {
        String p = raw == null ? "" : raw.trim();
        if (p.startsWith("\"") && p.endsWith("\"") && p.length() > 1) p = p.substring(1, p.length() - 1);
        if (p.isEmpty()) return;
        try {
            String src = SoundPlayer.importFile(Path.of(p));
            status = T.f("Imported: %s", src);
            statusError = false;
            all = tabs.get(tab).items().get();
            applyFilter();
            selected = src;
            int i = filtered.indexOf(src);
            if (i >= 0) scroll = Math.max(0, i * ROW - (listBottom - listTop) / 2.0);
            if (onPreview != null) onPreview.accept(src);
        } catch (Exception e) {
            status = e.getMessage() == null ? e.toString() : e.getMessage();
            statusError = true;
        }
    }

    /** Dipanggil saat file diseret ke jendela game (tanpa @Override agar aman antarversi mapping). */
    public void onFilesDrop(List<Path> paths) {
        if (!fileTab()) {
            status = T.t("Open the \"My files\" tab to import sounds.");
            statusError = true;
            return;
        }
        for (Path p : paths) doImport(p.toString());
    }

    private double maxScroll() {
        return Math.max(0, filtered.size() * ROW - (listBottom - listTop));
    }

    /** Screen.render() memanggil ini lagi di super.render(); dikosongkan agar tidak menimpa isi layar. */
    public void extractBackground(GuiGraphicsExtractor ctx) { }

    private void drawBg(GuiGraphicsExtractor ctx, int mouseX, int mouseY, float delta) {
        ctx.fill(0, 0, width, height, 0x90000000); // tembus pandang agar efek partikel tetap terlihat
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor ctx) {
        int mouseX = Gx.mouseX(ctx), mouseY = Gx.mouseY(ctx);
        float delta = Gx.partial(ctx);
        if (rebuild) {
            rebuild = false;
            clearAndInit();
        }
        drawBg(ctx, mouseX, mouseY, delta);
        ctx.fill(px, py, px + pw, py + ph, Theme.panel());
        ctx.fill(px, py, px + pw, py + 1, Theme.accent());
        Gx.shadow(ctx, font, Component.literal(title), px + 8, py + 6, 0xFFFFFFFF);
        String count = filtered.size() + " / " + all.size();
        Gx.shadow(ctx, font, Component.literal(count), px + pw - 8 - font.width(count), py + 6,
                0xFFAAAAAA);

        // daftar
        ctx.fill(px + 8, listTop, px + pw - 8, listBottom, 0xFF0C0F14);
        ctx.enableScissor(px + 8, listTop, px + pw - 8, listBottom);
        int first = Math.max(0, (int) (scroll / ROW));
        for (int i = first; i < filtered.size(); i++) {
            int y = listTop + i * ROW - (int) scroll;
            if (y > listBottom) break;
            String item = filtered.get(i);
            boolean sel = item.equals(selected);
            boolean hover = mouseX >= px + 8 && mouseX < px + pw - 14 && mouseY >= y && mouseY < y + ROW
                    && mouseY >= listTop && mouseY < listBottom;
            if (sel) ctx.fill(px + 8, y, px + pw - 8, y + ROW, Theme.accentSel());
            else if (hover) ctx.fill(px + 8, y, px + pw - 8, y + ROW, 0x30FFFFFF);
            String text = label.apply(item);
            if (item.equals(current)) text = "● " + text;
            Gx.text(ctx, font, font.plainSubstrByWidth(text, pw - 36), px + 12, y + 3,
                    sel ? 0xFFFFFFFF : 0xFFCCCCCC, false);
        }
        if (filtered.isEmpty()) {
            Gx.text(ctx, font, T.t("No results"), px + 12, listTop + 4, 0xFF888888, false);
        }
        ctx.disableScissor();
        double ms = maxScroll();
        if (ms > 0) { // scrollbar
            int trackH = listBottom - listTop;
            int barH = Math.max(14, (int) (trackH * (trackH / (double) (filtered.size() * ROW))));
            int barY = listTop + (int) ((trackH - barH) * (scroll / ms));
            ctx.fill(px + pw - 12, barY, px + pw - 9, barY + barH, Theme.accent());
        }

        if (fileTab()) {
            Gx.text(ctx, font, font.plainSubstrByWidth(
                    T.t("Or drag & drop a .wav / .aiff / .au file onto the game window."), pw - 16),
                    px + 8, listBottom + 3, 0xFF999999, false);
        }
        if (!status.isEmpty()) {
            Gx.text(ctx, font, font.plainSubstrByWidth(status, pw - 16), px + 8, listBottom + (fileTab() ? 14 : 3),
                    statusError ? 0xFFFF6666 : 0xFF66DD88, false);
        }
        super.extractRenderState(ctx);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        double mx = event.x(), my = event.y();
        int button = event.button();
        if (super.mouseClicked(event, doubleClick)) return true;
        if (Gx.left(button) && mx >= px + 8 && mx < px + pw - 14 && my >= listTop && my < listBottom) {
            int idx = (int) ((my - listTop + scroll) / ROW);
            if (idx >= 0 && idx < filtered.size()) {
                String item = filtered.get(idx);
                long now = System.currentTimeMillis();
                if (item.equals(lastClickItem) && now - lastClickAt < 350) {
                    selected = item;
                    pick();
                    return true;
                }
                selected = item;
                lastClickItem = item;
                lastClickAt = now;
                if (onPreview != null) onPreview.accept(item);
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double horizontal, double vertical) {
        scroll = Math.max(0, Math.min(maxScroll(), scroll - vertical * ROW * 3));
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        int keyCode = event.key();
        if (keyCode == Gx.KEY_DOWN || keyCode == Gx.KEY_UP) { // panah bawah / atas
            int idx = filtered.indexOf(selected);
            idx = keyCode == Gx.KEY_DOWN ? Math.min(filtered.size() - 1, idx + 1) : Math.max(0, idx - 1);
            if (idx >= 0 && idx < filtered.size()) {
                selected = filtered.get(idx);
                if (idx * ROW < scroll) scroll = idx * ROW;
                if ((idx + 1) * ROW > scroll + (listBottom - listTop)) scroll = (idx + 1) * ROW - (listBottom - listTop);
                if (onPreview != null) onPreview.accept(selected);
            }
            return true;
        }
        if ((Gx.isEnter(keyCode)) && (pathField == null || !pathField.isFocused())) { // Enter
            pick();
            return true;
        }
        if ((Gx.isEnter(keyCode)) && pathField != null && pathField.isFocused()) {
            doImport(pathField.getText());
            pathField.setText("");
            return true;
        }
        return super.keyPressed(event);
    }
}
