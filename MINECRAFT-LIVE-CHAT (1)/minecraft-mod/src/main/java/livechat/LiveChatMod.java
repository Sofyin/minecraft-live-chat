package livechat;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.KeyMapping;
import net.minecraft.resources.Identifier;
import net.minecraft.network.chat.Component;
import net.minecraft.ChatFormatting;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class LiveChatMod implements ClientModInitializer {
    public static final Logger LOGGER = LoggerFactory.getLogger("livechat");

    private static ConfigManager config;
    private static ChatManager chat;
    private static WebSocketClient ws;
    private static KeyMapping settingsKey;
    private static KeyMapping historyKey;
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
            if (config.showBridgeErrors) chat.notifyLocal(Component.literal(config.prefix + " " + msg).withStyle(ChatFormatting.RED));
        });
        // pengaturan sumber (username, API key, dll.) dikirim ke bridge setiap kali tersambung
        ws.setOpenMessage(() -> config.sourcesJson());
    }

    /** Kirim ulang pengaturan sumber ke bridge (dipanggil saat layar pengaturan ditutup). */
    public static boolean pushConfig() {
        return ws != null && ws.send(config.sourcesJson());
    }

    private static int say(com.mojang.brigadier.context.CommandContext<net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource> ctx,
                           String msg, ChatFormatting f) {
        ctx.getSource().sendFeedback(Component.literal(config.prefix + " " + msg).withStyle(f));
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

        KeyMapping.Category category = KeyMapping.Category.register(Identifier.fromNamespaceAndPath("livechat", "main"));
        settingsKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.livechat.settings", InputConstants.Type.KEYSYM, InputConstants.KEY_K, category));

        historyKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.livechat.history", InputConstants.Type.KEYSYM, InputConstants.KEY_H, category));

        ClientTickEvents.END_CLIENT_TICK.register(c -> {
            chat.tick(c);
            while (historyKey.consumeClick()) {
                if (c.gui.screen() == null) openScreen = 2;
            }
            if (openScreen != 0 && c.gui.screen() == null) {
                int which = openScreen;
                openScreen = 0;
                if (which == 2) c.gui.setScreen(new HistoryScreen(null));
                else if (which == 3) c.gui.setScreen(new SimulationScreen(null));
            }
            while (settingsKey.consumeClick()) {
                if (c.gui.screen() == null) openSettings = true;
            }
            if (openSettings && c.gui.screen() == null) {
                openSettings = false;
                c.gui.setScreen(new SettingsScreen());
            }
        });
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("livechat", "overlay"), ctx -> {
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
                                        + " | " + T.t("Queue") + ": " + chat.queued(), ChatFormatting.YELLOW)))
                        .then(ClientCommandManager.literal("reconnect").executes(ctx -> {
                            ws.restart();
                            return say(ctx, T.t("Reconnecting to the bridge..."), ChatFormatting.YELLOW);
                        }))
                        .then(ClientCommandManager.literal("apply").executes(ctx ->
                                pushConfig() ? say(ctx, T.t("Source settings sent to the bridge."), ChatFormatting.GREEN)
                                        : say(ctx, T.t("Bridge is not connected."), ChatFormatting.RED)))
                        .then(ClientCommandManager.literal("reload").executes(ctx -> {
                            config = ConfigManager.load();
                            T.setLanguage(config.language);
                            chat = new ChatManager(config);
                            IconManager.get().reset();
                            ws.stop();
                            ws = new WebSocketClient(config, chat::onRaw, () -> { });
                            wireClient();
                            ws.start();
                            return say(ctx, T.t("Config reloaded."), ChatFormatting.GREEN);
                        }))
                        // /livechat mode <chat|hud|both>
                        .then(ClientCommandManager.literal("mode")
                                .then(ClientCommandManager.argument("mode", StringArgumentType.word()).executes(ctx -> {
                                    String mode = StringArgumentType.getString(ctx, "mode").toLowerCase();
                                    if (!mode.equals("chat") && !mode.equals("hud") && !mode.equals("both")) {
                                        return say(ctx, T.t("Choose: chat, hud, or both"), ChatFormatting.RED);
                                    }
                                    config.displayMode = mode;
                                    config.save();
                                    return say(ctx, T.t("Display mode") + ": " + mode, ChatFormatting.GREEN);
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
                                    return say(ctx, T.t("Goals reset."), ChatFormatting.GREEN);
                                })))
                        .then(ClientCommandManager.literal("topgifter")
                                .then(ClientCommandManager.literal("reset").executes(ctx -> {
                                    chat.topGifters().reset();
                                    return say(ctx, T.t("Top gifters reset."), ChatFormatting.GREEN);
                                })))));
    }
}
