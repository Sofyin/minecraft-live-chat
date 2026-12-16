package livechat;

import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

/** Dialog kecil untuk mengimpor file: tempel path lalu Import, atau seret file ke jendela game. */
public class ImportScreen extends Screen {
    public interface Importer {
        void run(Path file) throws IOException;
    }


    private final Screen parent;
    private final String title;
    private final String hint;
    private final Importer importer;
    private EditBox field;
    private String status = "";
    private boolean error = false;
    private int px, py, pw, ph;

    public ImportScreen(Screen parent, String title, String hint, Importer importer) {
        super(Component.literal(title));
        this.parent = parent;
        this.title = title;
        this.hint = hint;
        this.importer = importer;
    }

    @Override
    public boolean isPauseScreen() { return false; }

    @Override
    public void onClose() {
        if (minecraft != null) minecraft.gui.setScreen(parent);
    }

    @Override
    protected void init() {
        pw = Math.min(380, width - 30);
        ph = 112;
        px = (width - pw) / 2;
        py = (height - ph) / 2;
        field = new EditBox(font, px + 8, py + 46, pw - 16, 18, Component.literal("path"));
        field.setHint(Component.literal(T.t("Paste a file path to import")));
        field.setMaxLength(400);
        addRenderableWidget(field);
        setInitialFocus(field);
        addRenderableWidget(Button.builder(Component.literal(T.t("Import")), b -> doImport(field.getText()))
                .bounds(px + 8, py + ph - 26, 90, 18).build());
        addRenderableWidget(Button.builder(Component.literal(T.t("Close")), b -> onClose())
                .bounds(px + pw - 98, py + ph - 26, 90, 18).build());
    }

    private void doImport(String raw) {
        String p = raw == null ? "" : raw.trim();
        if (p.startsWith("\"") && p.endsWith("\"") && p.length() > 1) p = p.substring(1, p.length() - 1);
        if (p.isEmpty()) return;
        try {
            importer.run(Path.of(p));
            status = T.t("Imported.");
            error = false;
            field.setText("");
        } catch (Exception e) {
            status = e.getMessage() == null ? e.toString() : e.getMessage();
            error = true;
        }
    }

    /** Tanpa @Override agar aman antarversi mapping. */
    public void onFilesDrop(List<Path> paths) {
        for (Path p : paths) doImport(p.toString());
    }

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
        ctx.fill(px, py, px + pw, py + ph, Theme.panel());
        ctx.fill(px, py, px + pw, py + 1, Theme.accent());
        Gx.shadow(ctx, font, Component.literal(title), px + 8, py + 8, 0xFFFFFFFF);
        Gx.text(ctx, font, font.plainSubstrByWidth(hint, pw - 16), px + 8, py + 24, 0xFF8A8F9C, false);
        Gx.text(ctx, font, font.plainSubstrByWidth(T.t("Or drag & drop the file onto the game window."), pw - 16),
                px + 8, py + 34, 0xFF8A8F9C, false);
        if (!status.isEmpty()) {
            Gx.text(ctx, font, font.plainSubstrByWidth(status, pw - 16), px + 8, py + 70,
                    error ? 0xFFFF6666 : 0xFF66DD88, false);
        }
        super.extractRenderState(ctx);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        int keyCode = event.key();
        if ((Gx.isEnter(keyCode)) && field.isFocused()) {
            doImport(field.getText());
            return true;
        }
        return super.keyPressed(event);
    }
}
