package livechat;

/** Nama, singkatan, dan warna tiap platform. Logo resmi bisa dipasang sendiri (lihat IconManager). */
public final class Platforms {
    public static final String[] ALL = {"tiktok", "youtube", "twitch", "saweria"};

    private Platforms() { }

    public static String normalize(String p) {
        if (p == null) return "tiktok";
        switch (p.toLowerCase()) {
            case "youtube": case "twitch": case "saweria": case "spotify": case "donation": return p.toLowerCase();
            default: return "tiktok";
        }
    }

    public static String tag(String p) {
        switch (p) {
            case "youtube": return "YT";
            case "twitch": return "TW";
            case "saweria": return "SW";
            case "spotify": return "SP";
            case "donation": return "DN";
            default: return "TT";
        }
    }

    public static String displayName(String p) {
        switch (p) {
            case "youtube": return "YouTube";
            case "twitch": return "Twitch";
            case "saweria": return "Saweria";
            case "spotify": return "Spotify";
            case "donation": return "Donation";
            default: return "TikTok";
        }
    }

    public static int color(ConfigManager cfg, String p) {
        switch (p) {
            case "youtube": return ConfigManager.rgb(cfg.platformColorYouTube, 0xFF0000);
            case "twitch": return ConfigManager.rgb(cfg.platformColorTwitch, 0x9146FF);
            case "saweria": case "donation": return ConfigManager.rgb(cfg.platformColorSaweria, 0xFAA21B);
            case "spotify": return 0x1DB954;
            default: return ConfigManager.rgb(cfg.platformColorTikTok, 0xFE2C55);
        }
    }
}
