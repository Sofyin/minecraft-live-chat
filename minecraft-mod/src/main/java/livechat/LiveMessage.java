package livechat;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/** Satu pesan dari bridge (comment, gift, follow, subscribe). */
public record LiveMessage(String type, String platform, String username, String nickname, String message,
                          String priority, String giftName, int count, int coins,
                          String amountText, String note,
                          long amount, String mediaUrl, String mediaKind, String mediaSrc) {

    public static LiveMessage fromJson(JsonObject o) {
        return new LiveMessage(
                str(o, "type", "comment"),
                Platforms.normalize(str(o, "platform", "tiktok")),
                str(o, "username", "unknown"),
                str(o, "nickname", str(o, "username", "unknown")),
                str(o, "message", ""),
                str(o, "priority", "normal"),
                str(o, "gift_name", ""),
                num(o, "count", 1),
                num(o, "coins", 0),
                str(o, "amount_text", ""),
                str(o, "note", ""),
                lng(o, "amount", 0),
                str(o, "media_url", ""),
                str(o, "media_kind", ""),
                str(o, "media_src", ""));
    }

    /** Pesan buatan lokal untuk pengujian (tombol uji dan perintah /livechat test...). */
    public static LiveMessage local(String type, String platform, String nickname, String message,
                                    String priority, String giftName, int count, int coins) {
        return new LiveMessage(type, platform, "tester", nickname, message, priority, giftName, count, coins, "", "", 0, "", "", "");
    }

    public static LiveMessage donation(String platform, String nickname, String amountText, int coins, String note,
                                       long amount, String mediaUrl, String mediaKind, String mediaSrc) {
        return new LiveMessage("gift", platform, "tester", nickname, amountText, "priority", "Donation", 1, coins,
                amountText, note, amount, mediaUrl, mediaKind, mediaSrc);
    }

    static String str(JsonObject o, String key, String def) {
        JsonElement e = o.get(key);
        return e != null && e.isJsonPrimitive() ? e.getAsString() : def;
    }

    static long lng(JsonObject o, String key, long def) {
        JsonElement e = o.get(key);
        try {
            return e != null && e.isJsonPrimitive() ? e.getAsLong() : def;
        } catch (NumberFormatException ex) {
            return def;
        }
    }

    static int num(JsonObject o, String key, int def) {
        JsonElement e = o.get(key);
        try {
            return e != null && e.isJsonPrimitive() ? (int) Math.min(Integer.MAX_VALUE, e.getAsLong()) : def;
        } catch (NumberFormatException ex) {
            return def;
        }
    }

    public boolean isUrgent() { return "urgent".equals(priority); }
    public boolean isPriority() { return "priority".equals(priority); }
}
