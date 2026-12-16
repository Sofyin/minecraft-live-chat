package livechat;

import net.minecraft.text.MutableText;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

/** Mengubah LiveMessage menjadi teks chat Minecraft berwarna. */
public class MessageRenderer {

    private static MutableText colored(String s, int rgb, boolean bold) {
        return Text.literal(s).styled(st -> st.withColor(rgb).withBold(bold));
    }

    /** Buang karakter kontrol dan kode warna agar penonton tak bisa memalsukan format. */
    static String clean(String s, int maxLen) {
        if (s == null) return "";
        s = s.replace('§', ' ').replaceAll("\\p{Cntrl}", " ").trim();
        return s.length() > maxLen ? s.substring(0, maxLen - 1) + "…" : s;
    }

    /** Tag platform berwarna di awal baris chat, mis. [TT] atau [YT]. */
    private static MutableText platformTag(LiveMessage m, ConfigManager cfg) {
        if (!cfg.platformTagChat) return Text.empty();
        return colored("[" + Platforms.tag(m.platform()) + "] ", Platforms.color(cfg, m.platform()), true);
    }

    public static Text render(LiveMessage m, ConfigManager cfg) {
        MutableText tag = platformTag(m, cfg);
        return tag.append(renderBody(m, cfg));
    }

    private static MutableText renderBody(LiveMessage m, ConfigManager cfg) {
        String name = clean(m.nickname(), 40);
        String body = clean(m.message(), cfg.maxMessageLength);

        switch (m.type()) {
            case "gift": {
                int c = ConfigManager.rgb(cfg.giftColor, 0xFF55FF);
                String gift = m.amountText().isEmpty() ? clean(m.giftName(), 40) + " x" + m.count()
                        : m.amountText() + (m.note().isEmpty() ? "" : " \"" + clean(m.note(), 80) + "\"");
                return colored("★ " + cfg.prefix + " ", c, false)
                        .append(colored(name, c, true))
                        .append(colored(" " + T.f("sent %s!", gift), c, false));
            }
            case "follow":
                return Text.literal(cfg.prefix + " " + name + " " + T.t("started following"))
                        .formatted(Formatting.GRAY, Formatting.ITALIC);
            case "subscribe": {
                int c = ConfigManager.rgb(cfg.subscribeColor, 0xFFAA00);
                return colored("★ " + cfg.prefix + " " + name + " " + T.t("became a member!"), c, true);
            }
            default:
                break;
        }

        boolean urgent = m.isUrgent() && cfg.highlightUrgent;
        boolean prio = m.isPriority() && cfg.highlightPriority;

        if (urgent) {
            int c = ConfigManager.rgb(cfg.urgentColor, 0xFF5555);
            return colored("★★ ", c, true)
                    .append(colored(cfg.prefix + " ", c, true))
                    .append(colored(name, c, true))
                    .append(Text.literal(": ").formatted(Formatting.WHITE))
                    .append(colored(body, c, true));
        }
        if (prio) {
            int c = ConfigManager.rgb(cfg.priorityColor, 0xFFAA00);
            return colored("★ ", c, false)
                    .append(colored(cfg.prefix + " ", c, false))
                    .append(colored(name, c, true))
                    .append(Text.literal(": ").formatted(Formatting.WHITE))
                    .append(Text.literal(body).formatted(Formatting.YELLOW));
        }
        int c = ConfigManager.rgb(cfg.normalColor, 0x55FFFF);
        return colored(cfg.prefix + " ", c, false)
                .append(colored(name, c, false))
                .append(Text.literal(": ").formatted(Formatting.GRAY))
                .append(Text.literal(body).formatted(Formatting.WHITE));
    }
}
