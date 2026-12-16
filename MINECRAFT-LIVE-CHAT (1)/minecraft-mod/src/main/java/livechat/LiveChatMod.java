package livechat;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class LiveChatMod implements ClientModInitializer {
    public static final Logger LOGGER = LoggerFactory.getLogger("livechat");

    private static ConfigManager config;
    private static ChatManager chat;
    private static WebSocketClient ws;
    private static KeyBinding settingsKey;
    private static KeyBinding historyKey;
    private static volatile int openScreen = 0; // 1 = pengaturan, 2 = riwayat, 3 = simulasi
    private static volatile boolean openSettings = false;

    public static ConfigManager config() { return config; }
    public static ChatManager chat() { return chat; }
    public static WebSocketClient ws() { return ws; }

    /** Layar dibuka pada tick berikutnya, setelah layar chat tertutup. */
    public static void requestSettings() { openSettings = true; }

    public static void requestScreen(int which) { openScreen = which; }

    /** Tampilkan kesalahan koneksi bridge di chat (merah), bukan hanya di log. */
    private static void wireClient() {
        ws.setErrorListener(msg -> {
            if (config.showBridgeErrors) chat.notifyLocal(Text.literal(config.prefix + " " + msg).formatted(Formatting.RED));
        });
        // pengaturan sumber (username, API key, dll.) dikirim ke bridge setiap kali tersambung
        ws.setOpenMessage(() -> config.sourcesJson());
    }

    /** Kirim ulang pengaturan sumber ke bridge (dipanggil saat layar pengaturan ditutup). */
    public static boolean pushConfig() {
        return ws != null && ws.send(config.sourcesJson());
    }

    private static int say(com.mojang.brigadier.context.CommandContext<net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource> ctx,
                           String msg, Formatting f) {
        ctx.getSource().sendFeedback(Text.literal(config.prefix + " " + msg).formatted(f));
        return 1;
    }

    @Override
    public void onInitializeClient() {
        config = ConfigManager.load();
        T.setLanguage(config.language);
        chat = new ChatManager(config);
        ws = new WebSocketClient(config, chat::onRaw, () -> { });
        wireClient();
        ws.start();

        settingsKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.livechat.settings", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_K, "category.livechat"));

        historyKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.livechat.history", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_H, "category.livechat"));

        ClientTickEvents.END_CLIENT_TICK.register(c -> {
            chat.tick(c);
            while (historyKey.wasPressed()) {
                if (c.currentScreen == null) openScreen = 2;
            }
            if (openScreen != 0 && c.currentScreen == null) {
                int which = openScreen;
                openScreen = 0;
                if (which == 2) c.setScreen(new HistoryScreen(null));
                else if (which == 3) c.setScreen(new SimulationScreen(null));
            }
            while (settingsKey.wasPressed()) {
                if (c.currentScreen == null) openSettings = true;
            }
            if (openSettings && c.currentScreen == null) {
                openSettings = false;
                c.setScreen(new SettingsScreen());
            }
        });
        HudRenderCallback.EVENT.register((ctx, tickCounter) -> {
            chat.hud().render(ctx);
            chat.widgets().render(ctx);
        });
        ClientLifecycleEvents.CLIENT_STOPPING.register(c -> {
            config.save();
            ws.stop();
        });

        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) ->
                dispatcher.register(ClientCommandManager.literal("livechat")
                        .then(ClientCommandManager.literal("settings").executes(ctx -> {
                            requestSettings();
                            return 1;
                        }))
                        .then(ClientCommandManager.literal("history").executes(ctx -> {
                            requestScreen(2);
                            return 1;
                        }))
                        .then(ClientCommandManager.literal("simulate").executes(ctx -> {
                            requestScreen(3);
                            return 1;
                        }))
                        .then(ClientCommandManager.literal("status").executes(ctx ->
                                say(ctx, "Bridge: " + ws.getState() + " | " + chat.platformSummary()
                                        + " | " + T.t("Queue") + ": " + chat.queued(), Formatting.YELLOW)))
                        .then(ClientCommandManager.literal("reconnect").executes(ctx -> {
                            ws.restart();
                            return say(ctx, T.t("Reconnecting to the bridge..."), Formatting.YELLOW);
                        }))
                        .then(ClientCommandManager.literal("apply").executes(ctx ->
                                pushConfig() ? say(ctx, T.t("Source settings sent to the bridge."), Formatting.GREEN)
                                        : say(ctx, T.t("Bridge is not connected."), Formatting.RED)))
                        .then(ClientCommandManager.literal("reload").executes(ctx -> {
                            config = ConfigManager.load();
                            T.setLanguage(config.language);
                            chat = new ChatManager(config);
                            IconManager.get().reset();
                            ws.stop();
                            ws = new WebSocketClient(config, chat::onRaw, () -> { });
                            wireClient();
                            ws.start();
                            return say(ctx, T.t("Config reloaded."), Formatting.GREEN);
                        }))
                        // /livechat mode <chat|hud|both>
                        .then(ClientCommandManager.literal("mode")
                                .then(ClientCommandManager.argument("mode", StringArgumentType.word()).executes(ctx -> {
                                    String mode = StringArgumentType.getString(ctx, "mode").toLowerCase();
                                    if (!mode.equals("chat") && !mode.equals("hud") && !mode.equals("both")) {
                                        return say(ctx, T.t("Choose: chat, hud, or both"), Formatting.RED);
                                    }
                                    config.displayMode = mode;
                                    config.save();
                                    return say(ctx, T.t("Display mode") + ": " + mode, Formatting.GREEN);
                                })))
                        .then(ClientCommandManager.literal("clear").executes(ctx -> {
                            chat.clear();
                            return 1;
                        }))
                        // /livechat test <normal|priority|urgent>
                        .then(ClientCommandManager.literal("test")
                                .then(ClientCommandManager.argument("level", StringArgumentType.word()).executes(ctx -> {
                                    String level = StringArgumentType.getString(ctx, "level");
                                    chat.inject(LiveMessage.local("comment", "tiktok", "Tester",
                                            T.t("This is a test message, level") + " " + level + " #" + (System.currentTimeMillis() % 1000),
                                            level, "", 1, 0));
                                    return 1;
                                })))
                        // /livechat testgift <coin>
                        .then(ClientCommandManager.literal("testgift")
                                .then(ClientCommandManager.argument("coins", IntegerArgumentType.integer(1)).executes(ctx -> {
                                    int coins = IntegerArgumentType.getInteger(ctx, "coins");
                                    chat.inject(LiveMessage.local("gift", "tiktok", "Tester", "Rose x1",
                                            "priority", "Rose", 1, coins));
                                    return 1;
                                })))
                        // /livechat testdonate <rupiah> — donasi gaya Saweria
                        .then(ClientCommandManager.literal("testdonate")
                                .then(ClientCommandManager.argument("rupiah", IntegerArgumentType.integer(1)).executes(ctx -> {
                                    int rp = IntegerArgumentType.getInteger(ctx, "rupiah");
                                    chat.inject(LiveMessage.donation("saweria", "Tester",
                                            String.format("Rp %,d", rp).replace(',', '.'),
                                            Math.max(1, rp / Math.max(1, config.donationRupiahPerCoin)),
                                            T.t("Keep up the great stream!"), rp,
                                            "https://img.youtube.com/vi/dQw4w9WgXcQ/hqdefault.jpg", "youtube", ""));
                                    return 1;
                                })))
                        .then(ClientCommandManager.literal("testfollow").executes(ctx -> {
                            chat.inject(LiveMessage.local("follow", "tiktok", "Tester", "mulai mengikuti",
                                    "normal", "", 1, 0));
                            return 1;
                        }))
                        .then(ClientCommandManager.literal("testlike")
                                .then(ClientCommandManager.argument("n", IntegerArgumentType.integer(1)).executes(ctx -> {
                                    chat.addLikes(IntegerArgumentType.getInteger(ctx, "n"));
                                    return 1;
                                })))
                        .then(ClientCommandManager.literal("testnow").executes(ctx -> {
                            chat.onRaw("{\"type\":\"nowplaying\",\"playing\":true,\"title\":\"Sample Song With A Very Long Title\","
                                    + "\"artist\":\"Sample Artist\",\"duration_ms\":180000,\"progress_ms\":30000}");
                            return 1;
                        }))
                        .then(ClientCommandManager.literal("goal")
                                .then(ClientCommandManager.literal("reset").executes(ctx -> {
                                    chat.goals().reset();
                                    return say(ctx, T.t("Goals reset."), Formatting.GREEN);
                                })))
                        .then(ClientCommandManager.literal("topgifter")
                                .then(ClientCommandManager.literal("reset").executes(ctx -> {
                                    chat.topGifters().reset();
                                    return say(ctx, T.t("Top gifters reset."), Formatting.GREEN);
                                })))));
    }
}
