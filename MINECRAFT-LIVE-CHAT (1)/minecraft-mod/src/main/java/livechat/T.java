package livechat;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/**
 * Terjemahan sederhana. Teks sumber di kode adalah bahasa Inggris; bahasa lain dimuat dari
 * assets/livechat/i18n/&lt;kode&gt;.json (kunci = teks Inggris). Teks yang belum diterjemahkan tampil dalam Inggris.
 */
public final class T {
    public static final String[] LANGS = {"en", "id", "ja"};
    private static Map<String, String> map = new HashMap<>();
    private static String lang = "en";

    private T() { }

    public static String name(String code) {
        return switch (code) {
            case "id" -> "Bahasa Indonesia";
            case "ja" -> "日本語";
            default -> "English";
        };
    }

    public static String current() { return lang; }

    public static void setLanguage(String code) {
        if (code == null) code = "en";
        lang = code;
        map = new HashMap<>();
        if (code.equals("en")) return;
        try (InputStream in = T.class.getResourceAsStream("/assets/livechat/i18n/" + code + ".json")) {
            if (in == null) return;
            JsonObject o = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
            o.entrySet().forEach(e -> map.put(e.getKey(), e.getValue().getAsString()));
        } catch (Exception e) {
            LiveChatMod.LOGGER.warn("Failed to load language {}: {}", code, e.toString());
        }
    }

    public static String t(String s) {
        String v = map.get(s);
        return v != null ? v : s;
    }

    public static String f(String s, Object... args) {
        return String.format(t(s), args);
    }
}
