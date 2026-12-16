package livechat;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;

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
    private TextFieldWidget field;
    private String status = "";
    private boolean error = false;
    private int px, py, pw, ph;

    public ImportScreen(Screen parent, String title, String hint, Importer importer) {
        super(Text.literal(title));
        this.parent = parent;
        this.title = title;
        this.hint = hint;
        this.importer = importer;
    }

    @Override
    public boolean shouldPause() { return false; }

    @Override
    public void close() {
        if (client != null) client.setScreen(parent);
    }

    @Override
    protected void init() {
        pw = Math.min(380, width - 30);
        ph = 112;
        px = (width - pw) / 2;
        py = (height - ph) / 2;
        field = new TextFieldWidget(textRenderer, px + 8, py + 46, pw - 16, 18, Text.literal("path"));
        field.setPlaceholder(Text.literal(T.t("Paste a file path to import")));
        field.setMaxLength(400);
        addDrawableChild(field);
        setInitialFocus(field);
        addDrawableChild(ButtonWidget.builder(Text.literal(T.t("Import")), b -> doImport(field.getText()))
                .dimensions(px + 8, py + ph - 26, 90, 18).build());
        addDrawableChild(ButtonWidget.builder(Text.literal(T.t("Close")), b -> close())
                .dimensions(px + pw - 98, py + ph - 26, 90, 18).build());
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
    public void onFilesDropped(List<Path> paths) {
        for (Path p : paths) doImport(p.toString());
    }

    /** Screen.render() memanggil ini lagi di super.render(); dikosongkan agar tidak menimpa isi layar. */
    @Override
    public void renderBackground(DrawContext ctx, int mouseX, int mouseY, float delta) { }

    private void drawBg(DrawContext ctx, int mouseX, int mouseY, float delta) {
        ctx.fill(0, 0, width, height, 0x90000000);
    }

    @Override
    public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
        drawBg(ctx, mouseX, mouseY, delta);
        ctx.fill(px, py, px + pw, py + ph, Theme.panel());
        ctx.fill(px, py, px + pw, py + 1, Theme.accent());
        ctx.drawTextWithShadow(textRenderer, Text.literal(title), px + 8, py + 8, 0xFFFFFFFF);
        ctx.drawText(textRenderer, textRenderer.trimToWidth(hint, pw - 16), px + 8, py + 24, 0xFF8A8F9C, false);
        ctx.drawText(textRenderer, textRenderer.trimToWidth(T.t("Or drag & drop the file onto the game window."), pw - 16),
                px + 8, py + 34, 0xFF8A8F9C, false);
        if (!status.isEmpty()) {
            ctx.drawText(textRenderer, textRenderer.trimToWidth(status, pw - 16), px + 8, py + 70,
                    error ? 0xFFFF6666 : 0xFF66DD88, false);
        }
        super.render(ctx, mouseX, mouseY, delta);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if ((keyCode == 257 || keyCode == 335) && field.isFocused()) {
            doImport(field.getText());
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }
}
