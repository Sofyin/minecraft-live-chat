package livechat;

/** Menghitung posisi widget dari anchor + offset + skala. */
public final class Layout {
    public static final String[] ANCHORS = {
            "top-left", "top-center", "top-right",
            "center-left", "center", "center-right",
            "bottom-left", "bottom-center", "bottom-right"
    };

    private Layout() { }

    public static int col(String a) {
        if (a.endsWith("left")) return 0;
        if (a.endsWith("right")) return 2;
        return 1;
    }

    public static int row(String a) {
        if (a.startsWith("top")) return 0;
        if (a.startsWith("bottom")) return 2;
        return 1;
    }

    public static float scale(ConfigManager.Transform t) {
        return Math.max(0.3f, t.scale / 100f);
    }

    /** w,h = ukuran kotak setelah diskalakan. Offset X/Y selalu menjauh dari tepi anchor ke arah dalam layar. */
    public static int[] place(ConfigManager.Transform t, int sw, int sh, int w, int h) {
        int c = col(t.anchor), r = row(t.anchor);
        int ax = c == 0 ? 0 : c == 1 ? sw / 2 : sw;
        int ay = r == 0 ? 0 : r == 1 ? sh / 2 : sh;
        int left = ax - (c == 0 ? 0 : c == 1 ? w / 2 : w) + (c == 2 ? -t.x : t.x);
        int top = ay - (r == 0 ? 0 : r == 1 ? h / 2 : h) + (r == 2 ? -t.y : t.y);
        return new int[]{left, top};
    }
}
