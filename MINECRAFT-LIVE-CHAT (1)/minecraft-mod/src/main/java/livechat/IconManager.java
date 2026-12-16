package livechat;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.util.Identifier;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Logo platform. Secara bawaan berupa lencana berwarna dengan singkatan (TT, YT, TW, SW).
 * Untuk memakai logo sungguhan, taruh PNG milikmu di config/livechat/icons/
 * dengan nama tiktok.png, youtube.png, twitch.png, saweria.png, spotify.png.
 */
public final class IconManager {
    private record Icon(Identifier id, int w, int h) { }

    private static final IconManager INSTANCE = new IconManager();
    private final Map<String, Icon> icons = new HashMap<>();
    private final Set<String> tried = new HashSet<>();

    public static IconManager get() { return INSTANCE; }

    /** Muat ulang logo kustom (dipanggil saat /livechat reload). */
    public void reset() {
        icons.clear();
        tried.clear();
    }

    /** Impor logo dari file gambar apa pun (PNG/JPG/GIF) dan simpan sebagai PNG untuk platform tersebut. */
    public static void importLogo(String platform, Path src) throws IOException {
        BufferedImage img = ImageIO.read(src.toFile());
        if (img == null) throw new IOException(T.t("This image file cannot be read."));
        Path dir = ConfigManager.dataDir().resolve("icons");
        Files.createDirectories(dir);
        ImageIO.write(img, "png", dir.resolve(platform + ".png").toFile());
        INSTANCE.reset();
    }

    public static boolean hasCustom(String platform) {
        return Files.isRegularFile(ConfigManager.dataDir().resolve("icons").resolve(platform + ".png"));
    }

    public static void removeLogo(String platform) throws IOException {
        Files.deleteIfExists(ConfigManager.dataDir().resolve("icons").resolve(platform + ".png"));
        INSTANCE.reset();
    }

    private Icon icon(String platform) {
        if (tried.add(platform)) load(platform);
        return icons.get(platform);
    }

    private void load(String platform) {
        Path f = ConfigManager.dataDir().resolve("icons").resolve(platform + ".png");
        if (!Files.isRegularFile(f)) return;
        try (InputStream in = Files.newInputStream(f)) {
            NativeImage img = NativeImage.read(in);
            Identifier id = Identifier.of("livechat", "icon_" + platform);
            MinecraftClient.getInstance().getTextureManager()
                    .registerTexture(id, new NativeImageBackedTexture(img));
            icons.put(platform, new Icon(id, img.getWidth(), img.getHeight()));
        } catch (Exception e) {
            LiveChatMod.LOGGER.warn("Gagal memuat logo {}: {}", f.getFileName(), e.toString());
        }
    }

    /** Lebar yang dipakai badge (piksel GUI), untuk mengatur tata letak. */
    public int width(TextRenderer tr, ConfigManager cfg, String platform) {
        if (icon(platform) != null) return cfg.platformBadgeSize;
        return tr.getWidth(Platforms.tag(platform)) + 5;
    }

    /** Menggambar logo/lencana di (x, y). alpha 0-255. */
    public void draw(DrawContext ctx, TextRenderer tr, ConfigManager cfg, String platform, int x, int y, int alpha) {
        int size = cfg.platformBadgeSize;
        Icon ic = icon(platform);
        if (ic != null) {
            ctx.drawTexture(RenderLayer::getGuiTextured, ic.id(), x, y, 0f, 0f, size, size, ic.w(), ic.h());
            return;
        }
        int a = Math.max(8, Math.min(255, alpha));
        int w = width(tr, cfg, platform);
        ctx.fill(x, y, x + w, y + size, (a << 24) | Platforms.color(cfg, platform));
        ctx.drawText(tr, Platforms.tag(platform), x + 3, y + (size - 8) / 2 + 1, (a << 24) | 0xFFFFFF, false);
    }
}
