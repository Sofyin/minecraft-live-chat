package livechat;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/** Klien WebSocket (java.net.http) dengan reconnect otomatis. */
public class WebSocketClient implements WebSocket.Listener {
    public enum State { DISCONNECTED, CONNECTING, CONNECTED }

    private final ConfigManager cfg;
    private final Consumer<String> onMessage;
    private final Runnable onStateChange;
    private final HttpClient http = HttpClient.newHttpClient();
    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "livechat-ws");
        t.setDaemon(true);
        return t;
    });
    private final StringBuilder buffer = new StringBuilder();

    private volatile State state = State.DISCONNECTED;
    private volatile WebSocket socket;
    private volatile boolean running = false;
    private volatile Consumer<String> errorListener;
    private volatile String lastNotified;
    private volatile java.util.function.Supplier<String> openMessage;
    private volatile int generation = 0; // membuang callback socket lama
    private int attempt = 0;

    public WebSocketClient(ConfigManager cfg, Consumer<String> onMessage, Runnable onStateChange) {
        this.cfg = cfg;
        this.onMessage = onMessage;
        this.onStateChange = onStateChange;
    }

    public State getState() { return state; }

    /** Pesan yang dikirim otomatis setiap kali tersambung (pengaturan sumber untuk bridge). */
    public void setOpenMessage(java.util.function.Supplier<String> s) { this.openMessage = s; }

    /** Kirim teks ke bridge jika sedang tersambung. */
    public boolean send(String text) {
        WebSocket s = socket;
        if (s == null || state != State.CONNECTED) return false;
        s.sendText(text, true);
        return true;
    }

    /** Penerima pesan kesalahan koneksi (dipanggil sekali per jenis kesalahan sampai berhasil tersambung). */
    public void setErrorListener(Consumer<String> l) { this.errorListener = l; }

    private void notifyError(String msg) {
        Consumer<String> l = errorListener;
        if (l == null || msg.equals(lastNotified)) return;
        lastNotified = msg;
        l.accept(msg);
    }

    public void start() {
        running = true;
        scheduler.execute(this::connect);
    }

    public void stop() {
        running = false;
        generation++;
        closeSocket();
        setState(State.DISCONNECTED);
    }

    /** Putuskan lalu sambung ulang segera (dipakai /livechat reconnect & reload). */
    public void restart() {
        generation++;
        closeSocket();
        attempt = 0;
        running = true;
        scheduler.execute(this::connect);
    }

    private void closeSocket() {
        WebSocket s = socket;
        socket = null;
        if (s != null) {
            try { s.abort(); } catch (Exception ignored) { }
        }
    }

    private void setState(State s) {
        state = s;
        onStateChange.run();
    }

    private void connect() {
        if (!running) return;
        final int gen = generation;
        setState(State.CONNECTING);
        try {
            String url = cfg.serverUrl + (cfg.serverUrl.contains("?") ? "&" : "?")
                    + "token=" + URLEncoder.encode(cfg.token, StandardCharsets.UTF_8);
            http.newWebSocketBuilder()
                    .connectTimeout(Duration.ofSeconds(5))
                    .buildAsync(URI.create(url), new Handler(gen))
                    .whenComplete((ws, err) -> {
                        if (gen != generation) {
                            if (ws != null) ws.abort();
                            return;
                        }
                        if (err != null) {
                            notifyError(T.t("Cannot connect to the bridge. Make sure the bridge (python main.py) is running and the URL is correct."));
                            scheduleReconnect(gen);
                        } else {
                            socket = ws;
                        }
                    });
        } catch (Exception e) {
            LiveChatMod.LOGGER.warn("Gagal membuat koneksi: {}", e.toString());
            scheduleReconnect(gen);
        }
    }

    private void scheduleReconnect(int gen) {
        if (!running || gen != generation) return;
        setState(State.DISCONNECTED);
        long delay = Math.min((long) cfg.reconnectMinSeconds * (1L << Math.min(attempt, 10)), cfg.reconnectMaxSeconds);
        attempt++;
        scheduler.schedule(() -> {
            if (gen == generation) connect();
        }, delay, TimeUnit.SECONDS);
    }

    /** Listener per-koneksi agar callback socket lama diabaikan. */
    private class Handler implements WebSocket.Listener {
        private final int gen;

        Handler(int gen) { this.gen = gen; }

        @Override
        public void onOpen(WebSocket ws) {
            if (gen != generation) { ws.abort(); return; }
            attempt = 0;
            lastNotified = null;
            socket = ws;
            setState(State.CONNECTED);
            java.util.function.Supplier<String> om = openMessage;
            if (om != null) {
                try { ws.sendText(om.get(), true); } catch (Exception e) {
                    LiveChatMod.LOGGER.warn("Gagal mengirim pengaturan sumber: {}", e.toString());
                }
            }
            ws.request(1);
        }

        @Override
        public CompletionStage<?> onText(WebSocket ws, CharSequence data, boolean last) {
            if (gen == generation) {
                buffer.append(data);
                if (last) {
                    String full = buffer.toString();
                    buffer.setLength(0);
                    try { onMessage.accept(full); } catch (Exception e) {
                        LiveChatMod.LOGGER.warn("Pesan tidak valid: {}", e.toString());
                    }
                }
            }
            ws.request(1);
            return null;
        }

        @Override
        public CompletionStage<?> onClose(WebSocket ws, int statusCode, String reason) {
            buffer.setLength(0);
            if (gen == generation) {
                if (statusCode == 4401) {
                    notifyError(T.t("Bridge rejected the token. Make the mod and bridge config.json tokens match, or leave both empty."));
                } else if (statusCode == 4403) {
                    notifyError(T.t("Connection refused by the bridge (Origin)."));
                }
                scheduleReconnect(gen);
            }
            return null;
        }

        @Override
        public void onError(WebSocket ws, Throwable error) {
            buffer.setLength(0);
            if (gen == generation) scheduleReconnect(gen);
        }
    }
}
