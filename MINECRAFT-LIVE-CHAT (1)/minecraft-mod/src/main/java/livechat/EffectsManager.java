package livechat;

import net.minecraft.client.Minecraft;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Efek partikel sisi client untuk gift, follow, member, dan target tercapai.
 * Jenis partikel tiap kejadian dipilih di pengaturan (aliran + ledakan). Hanya visual.
 */
public class EffectsManager {
    /** Pilihan partikel di layar pengaturan. Semuanya partikel tanpa parameter di 1.21.4. */
    public static final String[] PARTICLES = {
            "none", "heart", "happy_villager", "firework", "totem_of_undying", "end_rod", "note", "flame",
            "soul_fire_flame", "cloud", "enchant", "glow", "electric_spark", "cherry_leaves", "crit",
            "snowflake", "witch", "composter"
    };

    private static class Emitter {
        final ParticleOptions type;
        final int perTick;
        final double radius;
        final double rise;
        int ticksLeft;

        Emitter(ParticleOptions type, int perTick, double radius, double rise, int ticks) {
            this.type = type;
            this.perTick = perTick;
            this.radius = radius;
            this.rise = rise;
            this.ticksLeft = ticks;
        }
    }

    private final ConfigManager cfg;
    private final List<Emitter> emitters = new ArrayList<>();
    private final Map<String, ParticleOptions> cache = new HashMap<>();
    private final Random rnd = new Random();

    public EffectsManager(ConfigManager cfg) {
        this.cfg = cfg;
    }

    /** 0 = kecil, 1 = sedang, 2 = besar, 3 = sangat besar. */
    public int giftTier(int coins) {
        if (coins >= cfg.giftTier3Coins) return 3;
        if (coins >= cfg.giftTier2Coins) return 2;
        if (coins >= cfg.giftTier1Coins) return 1;
        return 0;
    }

    public ConfigManager.FxCfg fxForTier(int tier) {
        switch (tier) {
            case 0: return cfg.fxGift0;
            case 1: return cfg.fxGift1;
            case 2: return cfg.fxGift2;
            default: return cfg.fxGift3;
        }
    }

    private ParticleOptions resolve(String name) {
        if (name == null || name.isBlank() || name.equalsIgnoreCase("none")) return null;
        ParticleOptions cached = cache.get(name);
        if (cached != null) return cached;
        Identifier id = Identifier.tryParse(name.contains(":") ? name : "minecraft:" + name);
        if (id == null) return null;
        ParticleType<?> t = BuiltInRegistries.PARTICLE_TYPE.getValue(id);
        if (t instanceof ParticleOptions pe) {
            cache.put(name, pe);
            return pe;
        }
        return null;
    }

    /** Memicu satu efek (dipakai juga untuk pratinjau di layar pengaturan). */
    public void play(Minecraft mc, ConfigManager.FxCfg fx) {
        if (fx == null || mc.level == null || mc.player == null) return;
        ParticleOptions main = resolve(fx.main);
        if (main != null && fx.ticks > 0 && fx.perTick > 0) {
            emitters.add(new Emitter(main, fx.perTick, fx.radius, fx.rise, fx.ticks));
        }
        ParticleOptions burst = resolve(fx.burst);
        if (burst != null && fx.burstCount > 0) burst(mc, burst, fx.burstCount, fx.burstSpeed);
    }

    public void onEvent(Minecraft mc, LiveMessage m) {
        if (!cfg.effectsEnabled) return;
        switch (m.type()) {
            case "gift" -> {
                if (cfg.effectsGift) play(mc, fxForTier(giftTier(m.coins())));
            }
            case "follow" -> {
                if (cfg.effectsFollow) play(mc, cfg.fxFollow);
            }
            case "subscribe" -> {
                if (cfg.effectsGift) play(mc, cfg.fxSubscribe);
            }
            default -> { }
        }
    }

    public void goalReached(Minecraft mc) {
        if (cfg.effectsEnabled) play(mc, cfg.fxGoal);
    }

    /** Dipanggil tiap tick di thread client. */
    public void tick(Minecraft mc) {
        if (mc.level == null || mc.player == null) {
            emitters.clear();
            return;
        }
        double px = mc.player.getX();
        double py = mc.player.getY();
        double pz = mc.player.getZ();
        for (Iterator<Emitter> it = emitters.iterator(); it.hasNext(); ) {
            Emitter e = it.next();
            int count = scaled(e.perTick);
            for (int i = 0; i < count; i++) {
                double a = rnd.nextDouble() * Math.PI * 2;
                double r = e.radius * (0.6 + rnd.nextDouble() * 0.4);
                double y = py + 0.2 + rnd.nextDouble() * 1.8;
                mc.level.addParticle(e.type, px + Math.cos(a) * r, y, pz + Math.sin(a) * r, 0, e.rise, 0);
            }
            if (--e.ticksLeft <= 0) it.remove();
        }
    }

    private void burst(Minecraft mc, ParticleOptions type, int n, double speed) {
        double cx = mc.player.getX();
        double cy = mc.player.getY() + 1.2;
        double cz = mc.player.getZ();
        n = scaled(n);
        for (int i = 0; i < n; i++) {
            double theta = rnd.nextDouble() * Math.PI * 2;
            double phi = Math.acos(2 * rnd.nextDouble() - 1);
            double vx = Math.sin(phi) * Math.cos(theta) * speed;
            double vy = Math.cos(phi) * speed;
            double vz = Math.sin(phi) * Math.sin(theta) * speed;
            mc.level.addParticle(type, cx, cy, cz, vx, vy, vz);
        }
    }

    /** Jumlah partikel setelah dikalikan pengaturan kepadatan (pecahan dibulatkan acak). */
    private int scaled(float base) {
        float v = base * cfg.particleDensityPercent / 100f;
        int n = (int) v;
        if (rnd.nextFloat() < v - n) n++;
        return n;
    }

    public void clear() {
        emitters.clear();
    }
}
