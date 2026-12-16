package livechat;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.resources.Identifier;

import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.Clip;
import javax.sound.sampled.FloatControl;
import javax.sound.sampled.LineEvent;
import javax.sound.sampled.UnsupportedAudioFileException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.stream.Stream;

/**
 * Memutar suara kejadian: suara bawaan Minecraft (id suara) atau file .wav milikmu di
 * config/livechat/sounds/ (tulis "file:nama.wav"). Format file yang didukung: WAV/AIFF/AU (PCM).
 */
public class SoundPlayer {
    /** Pilihan cepat untuk tombol ">" di layar pengaturan. */
    public static final String[] VANILLA_PRESETS = {
            "none",
            "minecraft:block.note_block.pling",
            "minecraft:block.note_block.bell",
            "minecraft:block.note_block.chime",
            "minecraft:block.note_block.harp",
            "minecraft:block.note_block.xylophone",
            "minecraft:entity.experience_orb.pickup",
            "minecraft:entity.player.levelup",
            "minecraft:ui.toast.challenge_complete",
            "minecraft:entity.firework_rocket.blast",
            "minecraft:entity.firework_rocket.twinkle",
            "minecraft:block.amethyst_block.chime",
            "minecraft:entity.arrow.hit_player",
            "minecraft:entity.villager.yes"
    };

    private static final ExecutorService EXEC = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "livechat-sound");
        t.setDaemon(true);
        return t;
    });

    private final ConfigManager cfg;

    public SoundPlayer(ConfigManager cfg) {
        this.cfg = cfg;
    }

    public static Path soundsDir() {
        return ConfigManager.dataDir().resolve("sounds");
    }

    /** Preset bawaan ditambah semua file .wav/.aiff/.au yang ada di folder sounds. */
    public static List<String> presets() {
        List<String> out = new ArrayList<>(List.of(VANILLA_PRESETS));
        Path dir = soundsDir();
        if (Files.isDirectory(dir)) {
            try (Stream<Path> s = Files.list(dir)) {
                s.map(p -> p.getFileName().toString())
                        .filter(n -> n.toLowerCase().matches(".*\\.(wav|wave|aif|aiff|au)$"))
                        .sorted()
                        .forEach(n -> out.add("file:" + n));
            } catch (IOException ignored) { }
        }
        return out;
    }

    /**
     * Menyalin file audio dari luar ke folder sounds dan mengembalikan sumbernya ("file:nama.wav").
     * Hanya WAV/AIFF/AU (PCM) yang bisa dimainkan tanpa library tambahan.
     */
    public static String importFile(Path src) throws IOException {
        String n = src.getFileName().toString();
        if (!n.toLowerCase().matches(".*\\.(wav|wave|aif|aiff|au)$")) {
            throw new IOException(T.t("Unsupported format. Use WAV, AIFF or AU (convert MP3/OGG to WAV first)."));
        }
        try {
            AudioSystem.getAudioFileFormat(src.toFile());
        } catch (UnsupportedAudioFileException e) {
            throw new IOException(T.t("This audio file cannot be read."));
        }
        Files.createDirectories(soundsDir());
        String safe = n.replaceAll("[^A-Za-z0-9._ -]", "_");
        int dot = safe.lastIndexOf('.');
        String base = dot > 0 ? safe.substring(0, dot) : safe;
        String ext = dot > 0 ? safe.substring(dot) : "";
        Path dst = soundsDir().resolve(safe);
        for (int i = 2; Files.exists(dst); i++) dst = soundsDir().resolve(base + "-" + i + ext);
        Files.copy(src, dst);
        return "file:" + dst.getFileName();
    }

    public void play(ConfigManager.SoundCfg s) {
        if (s == null || !cfg.soundsEnabled) return;
        String src = s.source == null ? "" : s.source.trim();
        if (src.isEmpty() || src.equalsIgnoreCase("none")) return;
        float vol = Math.max(0f, Math.min(1f, s.volume / 100f * cfg.soundMasterVolume / 100f));
        if (vol <= 0f) return;
        if (src.toLowerCase().startsWith("file:")) {
            playFile(src.substring(5).trim(), vol);
        } else {
            playVanilla(src, Math.max(0.5f, Math.min(2f, s.pitch / 100f)), vol);
        }
    }

    private void playVanilla(String id, float pitch, float vol) {
        Identifier ident = Identifier.tryParse(id);
        if (ident == null) return;
        Minecraft mc = Minecraft.getInstance();
        mc.execute(() -> mc.getSoundManager().play(
                SimpleSoundInstance.forUI(SoundEvent.createVariableRangeEvent(ident), pitch, vol)));
    }

    private void playFile(String name, float vol) {
        Path file = soundsDir().resolve(Path.of(name).getFileName().toString()); // cegah path keluar folder
        if (!Files.isRegularFile(file)) {
            LiveChatMod.LOGGER.warn("File suara tidak ditemukan: {}", file);
            return;
        }
        EXEC.execute(() -> {
            try (AudioInputStream in = AudioSystem.getAudioInputStream(file.toFile())) {
                Clip clip = AudioSystem.getClip();
                clip.open(in);
                if (clip.isControlSupported(FloatControl.Type.MASTER_GAIN)) {
                    FloatControl gain = (FloatControl) clip.getControl(FloatControl.Type.MASTER_GAIN);
                    float db = (float) (20.0 * Math.log10(Math.max(vol, 0.0001f)));
                    gain.setValue(Math.max(gain.getMinimum(), Math.min(gain.getMaximum(), db)));
                }
                clip.addLineListener(e -> {
                    if (e.getType() == LineEvent.Type.STOP) clip.close();
                });
                clip.start();
            } catch (Exception e) {
                LiveChatMod.LOGGER.warn("Gagal memutar {}: {}", file.getFileName(), e.toString());
            }
        });
    }
}
