package livechat;

/** Gaya animasi masuk dasar: slide, fade, zoom, drop. */
public final class Anim {
    public static final String[] STYLES = {"slide", "fade", "zoom", "drop"};

    private Anim() { }

    public static String label(String style) {
        return switch (style) {
            case "fade" -> T.t("Fade");
            case "zoom" -> T.t("Zoom");
            case "drop" -> T.t("Drop");
            default -> T.t("Slide");
        };
    }

    public static float clamp01(float t) { return t < 0 ? 0 : Math.min(t, 1f); }

    public static float easeOutCubic(float t) {
        float u = 1f - clamp01(t);
        return 1f - u * u * u;
    }

    public static float easeOutBack(float t) {
        t = clamp01(t);
        float c1 = 1.70158f, c3 = c1 + 1f, u = t - 1f;
        return 1f + c3 * u * u * u + c1 * u * u;
    }

    /** Jatuh lalu memantul kecil di akhir. */
    public static float easeOutBounce(float t) {
        t = clamp01(t);
        float n = 7.5625f, d = 2.75f;
        if (t < 1 / d) return n * t * t;
        if (t < 2 / d) { t -= 1.5f / d; return n * t * t + 0.75f; }
        if (t < 2.5 / d) { t -= 2.25f / d; return n * t * t + 0.9375f; }
        t -= 2.625f / d;
        return n * t * t + 0.984375f;
    }
}
