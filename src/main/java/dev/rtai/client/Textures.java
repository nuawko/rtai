package dev.rtai.client;

import com.google.gson.*;
import com.mojang.blaze3d.platform.NativeImage;
import dev.rtai.RTAI;
import dev.rtai.content.Content;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import java.util.*;

/** Turns palette pixel art into GPU textures on the fly. */
public class Textures {
    public record Tex(ResourceLocation id, int w, int h, boolean[] opaque, boolean translucent) {}
    public record Anim(Tex[] frames, int fps) {}
    private static final Map<String, Anim> CACHE = new HashMap<>();
    private static int version = -1, counter;

    public static Tex get(Content.Def def, String name) {
        if (version != Content.CLIENT.version) {
            var manager = Minecraft.getInstance().getTextureManager();
            CACHE.values().forEach(a -> { for (Tex t : a.frames) manager.release(t.id); });
            CACHE.clear();
            version = Content.CLIENT.version;
        }
        Anim a = CACHE.computeIfAbsent(def.kind + ":" + def.id + ":" + name, k -> {
            try {
                JsonObject src = null;
                if (!name.isEmpty() && def.data.has("textures") && def.data.getAsJsonObject("textures").has(name))
                    src = def.data.getAsJsonObject("textures").getAsJsonObject(name);
                else if (def.data.has("texture")) src = def.data.getAsJsonObject("texture");
                if (src == null) return new Anim(new Tex[]{fallback(def.id)}, 1);
                if (src.has("frames") && src.get("frames").isJsonArray()) {
                    JsonArray fr = src.getAsJsonArray("frames");
                    int n = Math.min(32, fr.size());
                    Tex[] frames = new Tex[n];
                    for (int i = 0; i < n; i++) frames[i] = build(fr.get(i).getAsJsonArray(), src.getAsJsonObject("palette"));
                    return new Anim(frames, src.has("fps") ? Math.max(1, src.get("fps").getAsInt()) : 4);
                }
                return new Anim(new Tex[]{build(src.getAsJsonArray("rows"), src.getAsJsonObject("palette"))}, 1);
            } catch (RuntimeException e) {
                return new Anim(new Tex[]{fallback(def.id)}, 1);
            }
        });
        return a.frames.length == 1 ? a.frames[0] : a.frames[(int) (System.currentTimeMillis() * a.fps / 1000 % a.frames.length)];
    }

    private static Tex build(JsonArray rows, JsonObject palette) {
        int h = Math.max(1, Math.min(128, rows.size())), w = 1;
        for (int y = 0; y < h; y++) w = Math.max(w, Math.min(128, rows.get(y).getAsString().length()));
        int[] argb = new int[w * h];
        for (int y = 0; y < h; y++) {
            String row = rows.get(y).getAsString();
            for (int x = 0; x < Math.min(w, row.length()); x++) {
                String key = String.valueOf(row.charAt(x));
                if (!key.equals(".") && !key.equals(" ") && palette.has(key)) argb[y * w + x] = color(palette.get(key).getAsString());
            }
        }
        return upload(argb, w, h);
    }

    /** "#rrggbb" or "#aarrggbb" */
    public static int color(String s) {
        try {
            String hex = s.replace("#", "");
            long v = Long.parseLong(hex, 16);
            return hex.length() > 6 ? (int) v : (int) (0xff000000L | v);
        } catch (NumberFormatException e) {
            return 0xffff00ff;
        }
    }

    private static Tex fallback(String seed) {
        Random r = new Random(seed.hashCode());
        int base = r.nextInt(0xffffff);
        int[] argb = new int[256];
        for (int i = 0; i < 256; i++) argb[i] = 0xff000000 | (r.nextBoolean() ? base : (base >> 1) & 0x7f7f7f);
        return upload(argb, 16, 16);
    }

    private static Tex upload(int[] argb, int w, int h) {
        NativeImage img = new NativeImage(w, h, true);
        boolean[] opaque = new boolean[w * h];
        boolean translucent = false;
        for (int y = 0; y < h; y++)
            for (int x = 0; x < w; x++) {
                int c = argb[y * w + x], a = c >>> 24;
                // NativeImage wants ABGR
                img.setPixelRGBA(x, y, (c & 0xff00ff00) | ((c & 0xff) << 16) | ((c >> 16) & 0xff));
                opaque[y * w + x] = a > 25;
                translucent |= a > 25 && a < 250;
            }
        ResourceLocation id = RTAI.id("dyn/" + counter++);
        Minecraft.getInstance().getTextureManager().register(id, new DynamicTexture(img));
        return new Tex(id, w, h, opaque, translucent);
    }
}
