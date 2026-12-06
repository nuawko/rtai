package dev.rtai.client;

import com.google.gson.*;
import dev.rtai.content.Content;
import net.minecraft.client.Minecraft;
import net.minecraft.sounds.SoundSource;
import org.lwjgl.openal.AL10;
import org.lwjgl.system.MemoryUtil;
import java.nio.ShortBuffer;
import java.util.*;

/** Synthesises AI-described sounds (oscillator layers) and plays them through OpenAL. */
public class Sounds {
    private static final int RATE = 22050;
    private static final Map<String, Integer> BUFFERS = new HashMap<>();
    private static final List<Integer> SOURCES = new ArrayList<>();

    public static void play(JsonObject msg) {
        try {
            var mc = Minecraft.getInstance();
            Content.Def d = Content.CLIENT.get("sound", msg.get("id").getAsString());
            if (d == null || mc.player == null || SOURCES.size() >= 24) return;
            float pitch = (float) Math.max(0.25, Math.min(4, msg.get("pitch").getAsDouble()));
            String key = d.id + "@" + Math.round(pitch * 100) + "#" + Content.CLIENT.version;
            Integer buf = BUFFERS.get(key);
            if (buf == null) {
                buf = make(d, pitch);
                BUFFERS.put(key, buf);
            }
            float gain = (float) msg.get("vol").getAsDouble() * mc.options.getSoundSourceVolume(SoundSource.PLAYERS)
                    * mc.options.getSoundSourceVolume(SoundSource.MASTER);
            int src = AL10.alGenSources();
            AL10.alSourcei(src, AL10.AL_BUFFER, buf);
            AL10.alSourcef(src, AL10.AL_GAIN, Math.max(0, Math.min(2, gain)));
            AL10.alSource3f(src, AL10.AL_POSITION, (float) msg.get("x").getAsDouble(), (float) msg.get("y").getAsDouble(), (float) msg.get("z").getAsDouble());
            AL10.alSourcef(src, AL10.AL_REFERENCE_DISTANCE, 4);
            AL10.alSourcef(src, AL10.AL_MAX_DISTANCE, 48);
            AL10.alSourcePlay(src);
            SOURCES.add(src);
        } catch (RuntimeException ignored) {
            // sound problems must never break the game
        }
    }

    public static void tick() {
        SOURCES.removeIf(src -> {
            if (AL10.alGetSourcei(src, AL10.AL_SOURCE_STATE) == AL10.AL_PLAYING) return false;
            AL10.alDeleteSources(src);
            return true;
        });
    }

    private static int make(Content.Def d, float pitch) {
        JsonArray layers = d.data.has("layers") && d.data.get("layers").isJsonArray() ? d.data.getAsJsonArray("layers") : new JsonArray();
        if (layers.isEmpty()) layers.add(d.data);
        double total = 0.05;
        for (JsonElement e : layers) {
            JsonObject l = e.getAsJsonObject();
            total = Math.max(total, num(l, "delay", 0) + num(l, "dur", 0.3));
        }
        total = Math.min(5, total / pitch);
        int n = (int) (total * RATE);
        float[] mix = new float[n];
        for (JsonElement e : layers) {
            JsonObject l = e.getAsJsonObject();
            String wave = l.has("wave") ? l.get("wave").getAsString() : "sine";
            double f0 = num(l, "freq", 440), f1 = num(l, "freqEnd", f0), vol = num(l, "vol", 0.5), decay = num(l, "decay", 1);
            int start = (int) (num(l, "delay", 0) / pitch * RATE), len = (int) (num(l, "dur", 0.3) / pitch * RATE);
            int attack = (int) (num(l, "attack", 0.005) * RATE);
            double phase = 0;
            Random rnd = new Random(7);
            for (int i = 0; i < len && start + i < n; i++) {
                double t = i / (double) Math.max(1, len);
                phase += 2 * Math.PI * (f0 + (f1 - f0) * t) * pitch / RATE;
                double cyc = (phase / (2 * Math.PI)) % 1;
                double s = switch (wave) {
                    case "square" -> Math.sin(phase) >= 0 ? 1 : -1;
                    case "saw" -> 2 * cyc - 1;
                    case "tri" -> 4 * Math.abs(cyc - 0.5) - 1;
                    case "noise" -> rnd.nextDouble() * 2 - 1;
                    default -> Math.sin(phase);
                };
                double env = Math.min(1, i / (double) (attack + 1)) * Math.pow(1 - t, decay);
                mix[start + i] += (float) (s * env * vol);
            }
        }
        ShortBuffer sb = MemoryUtil.memAllocShort(n);
        for (int i = 0; i < n; i++) sb.put(i, (short) (Math.max(-1, Math.min(1, mix[i])) * 32000));
        int buf = AL10.alGenBuffers();
        AL10.alBufferData(buf, AL10.AL_FORMAT_MONO16, sb, RATE);
        MemoryUtil.memFree(sb);
        return buf;
    }

    private static double num(JsonObject o, String k, double fallback) {
        return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsDouble() : fallback;
    }

    public static void clear() {
        BUFFERS.clear();
    }
}
