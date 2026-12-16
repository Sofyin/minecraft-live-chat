package livechat;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.renderer.pipeline.GuiPipeline;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;
import org.joml.Matrix3x2fStack;

/**
 * SEMUA pemanggilan API gambar Minecraft 26.x dikumpulkan di sini.
 * Jika build 26.4 gagal karena nama method/class, perbaikannya cukup di file ini.
 */
public final class Gx {
    private Gx() { }

    // ---- teks ----
    public static void text(GuiGraphicsExtractor g, Font f, String s, int x, int y, int color, boolean shadow) {
        g.text(f, s, x, y, color, shadow);
    }

    public static void text(GuiGraphicsExtractor g, Font f, Component s, int x, int y, int color, boolean shadow) {
        g.text(f, s, x, y, color, shadow);
    }

    public static void text(GuiGraphicsExtractor g, Font f, FormattedCharSequence s, int x, int y, int color, boolean shadow) {
        g.text(f, s, x, y, color, shadow);
    }

    public static void shadow(GuiGraphicsExtractor g, Font f, String s, int x, int y, int color) {
        g.text(f, s, x, y, color, true);
    }

    public static void shadow(GuiGraphicsExtractor g, Font f, Component s, int x, int y, int color) {
        g.text(f, s, x, y, color, true);
    }

    public static void shadow(GuiGraphicsExtractor g, Font f, FormattedCharSequence s, int x, int y, int color) {
        g.text(f, s, x, y, color, true);
    }

    public static void centered(GuiGraphicsExtractor g, Font f, Component s, int cx, int y, int color) {
        g.text(f, s, cx - f.width(s) / 2, y, color, true);
    }

    public static void centered(GuiGraphicsExtractor g, Font f, String s, int cx, int y, int color) {
        g.text(f, s, cx - f.width(s) / 2, y, color, true);
    }

    // ---- tekstur ----
    public static void blit(GuiGraphicsExtractor g, Identifier tex, int x, int y, float u, float v,
                            int w, int h, int texW, int texH) {
        g.blit(GuiPipeline.TEXTURED, tex, x, y, u, v, w, h, texW, texH);
    }

    /** Tekstur dinamis dari gambar (konstruktor DynamicTexture berubah antar versi). */
    public static AbstractTexture texture(NativeImage img) {
        return new DynamicTexture(() -> "livechat", img);
    }

    // ---- matriks 2D (push/translate/scale/pop) ----
    public static Mat mat(GuiGraphicsExtractor g) {
        return new Mat(g.pose());
    }

    public static final class Mat {
        private final Matrix3x2fStack p;

        Mat(Matrix3x2fStack p) { this.p = p; }

        public void push() { p.pushMatrix(); }

        public void pop() { p.popMatrix(); }

        public void translate(double x, double y, double z) { p.translate((float) x, (float) y); }

        public void scale(double x, double y, double z) { p.scale((float) x, (float) y); }
    }

    // ---- widget & layar ----
    /** Menggambar satu widget (dipakai layar Settings yang mengatur barisnya sendiri). */
    public static void widget(GuiGraphicsExtractor g, AbstractWidget w) {
        w.extractRenderState(g);
    }

    public static int mouseX(GuiGraphicsExtractor g) { return (int) g.mouseX(); }

    public static int mouseY(GuiGraphicsExtractor g) { return (int) g.mouseY(); }

    public static float partial(GuiGraphicsExtractor g) { return g.partialTicks(); }

    // ---- input ----
    public static final int KEY_ESC = InputConstants.KEY_ESCAPE;
    public static final int KEY_DOWN = InputConstants.KEY_DOWN;
    public static final int KEY_UP = InputConstants.KEY_UP;

    public static boolean isEnter(int key) {
        return key == InputConstants.KEY_RETURN || key == InputConstants.KEY_NUMPADENTER;
    }

    public static boolean left(int button) { return button == InputConstants.MOUSE_BUTTON_LEFT; }
}
