package livechat;

/** Warna antarmuka pengaturan: gelap dan kalem agar nyaman dilihat lama saat streaming. */
public final class Theme {
    private record P(int accent, int accentDark, int bg, int sidebar, int panel, int line, int active, int hover) { }

    public static final String[] NAMES = {"midnight", "twitch", "ocean", "ember"};

    private static final P MIDNIGHT = new P(0xFF7F8CFF, 0xFF3F4A9E, 0xF0090B11, 0xF5060810, 0xF40D1018, 0xFF1D2230, 0xFF161B29, 0xFF0F131D);
    private static final P TWITCH = new P(0xFF9146FF, 0xFF5B2DA3, 0xF00B0A12, 0xF5070610, 0xF40F0D18, 0xFF1F1B2E, 0xFF1A1630, 0xFF121020);
    private static final P OCEAN = new P(0xFF2EC4B6, 0xFF17706A, 0xF0080D10, 0xF5050A0D, 0xF40B1318, 0xFF16262C, 0xFF102129, 0xFF0C171C);
    private static final P EMBER = new P(0xFFFF8A4C, 0xFF9C4A22, 0xF00E0B09, 0xF5090605, 0xF4140F0C, 0xFF2A1F19, 0xFF221813, 0xFF17100C);

    private Theme() { }

    private static P p() {
        String t = LiveChatMod.config() == null ? "midnight" : LiveChatMod.config().uiTheme;
        if (t == null) return MIDNIGHT;
        return switch (t) {
            case "twitch" -> TWITCH;
            case "ocean" -> OCEAN;
            case "ember" -> EMBER;
            default -> MIDNIGHT;
        };
    }

    public static String label(String name) {
        return switch (name) {
            case "twitch" -> T.t("Violet");
            case "ocean" -> T.t("Ocean");
            case "ember" -> T.t("Ember");
            default -> T.t("Midnight");
        };
    }

    public static int accent() { return p().accent; }

    public static int accentDark() { return p().accentDark; }

    public static int accentFaint() { return (0x40 << 24) | (p().accent & 0xFFFFFF); }

    public static int accentSel() { return (0x70 << 24) | (p().accent & 0xFFFFFF); }

    public static int bg() { return p().bg; }

    public static int sidebar() { return p().sidebar; }

    public static int panel() { return p().panel; }

    public static int line() { return p().line; }

    public static int active() { return p().active; }

    public static int hover() { return p().hover; }
}
