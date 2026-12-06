package dev.rtai.client;

import com.google.gson.*;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import dev.rtai.content.Content;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;

/** Draws a runtime cuboid model; no resource reload or model baking involved. */
public class ModelRenderer {
    /** same order as the quads in box() */
    private static final String[] FACES = {"south", "north", "east", "west", "up", "down"};
    private static final int ALL = 63;

    public record Anim(float time, float swing, float amount, float headYaw, float headPitch) {
        public static Anim idle(float time) { return new Anim(time, 0, 0, 0, 0); }
    }

    private static float[] vec(JsonObject o, String key, float[] fallback) {
        if (!o.has(key)) return fallback;
        JsonArray a = o.getAsJsonArray(key);
        return new float[]{a.get(0).getAsFloat(), a.get(1).getAsFloat(), a.get(2).getAsFloat()};
    }

    public static boolean hasModel(Content.Def d) {
        return d.data.has("model") && d.data.get("model").isJsonArray() && !d.data.getAsJsonArray("model").isEmpty();
    }

    public static void model(Content.Def def, PoseStack pose, MultiBufferSource buffers, int light, int overlay, Anim anim) {
        int count = 0;
        for (JsonElement el : def.data.getAsJsonArray("model")) {
            if (++count > 200) break;
            pose.pushPose();
            try {
                JsonObject c = el.getAsJsonObject();
                float[] f = vec(c, "from", new float[]{0, 0, 0}), s = vec(c, "size", new float[]{1, 1, 1});
                JsonObject ao = c.has("anim") && c.get("anim").isJsonObject() ? c.getAsJsonObject("anim") : null;
                String a = c.has("anim") && c.get("anim").isJsonPrimitive() ? c.get("anim").getAsString() : "";
                float[] mid = {f[0] + s[0] / 2, f[1] + s[1] / 2, f[2] + s[2] / 2};
                if (a.startsWith("leg") || a.startsWith("arm")) mid[1] = f[1] + s[1];
                float[] p = vec(c, "pivot", mid), rot = vec(c, "rot", new float[]{0, 0, 0});
                pose.translate(p[0] / 16, p[1] / 16, p[2] / 16);
                float walk = (float) Math.cos(anim.swing * 0.6662f) * anim.amount * 60;
                float flap = (float) Math.sin(anim.time * 0.6f) * 35;
                switch (a) {
                    case "leg_a", "arm_b" -> pose.mulPose(Axis.XP.rotationDegrees(walk));
                    case "leg_b", "arm_a" -> pose.mulPose(Axis.XP.rotationDegrees(-walk));
                    case "wing_l" -> pose.mulPose(Axis.ZP.rotationDegrees(flap));
                    case "wing_r" -> pose.mulPose(Axis.ZP.rotationDegrees(-flap));
                    case "tail" -> pose.mulPose(Axis.YP.rotationDegrees((float) Math.sin(anim.time * 0.2f) * 25));
                    case "spin" -> pose.mulPose(Axis.YP.rotationDegrees(anim.time * 6 % 360));
                    case "bob" -> pose.translate(0, Math.sin(anim.time * 0.15f) * 0.08, 0);
                    case "head" -> {
                        pose.mulPose(Axis.YP.rotationDegrees(-anim.headYaw));
                        pose.mulPose(Axis.XP.rotationDegrees(anim.headPitch));
                    }
                    default -> {}
                }
                if (ao != null) {
                    // custom animation: {type:"sin|spin|walk", axis:"x|y|z", amp:deg, speed:1, offset:0, move:false}
                    float sp = ao.has("speed") ? ao.get("speed").getAsFloat() : 1, amp = ao.has("amp") ? ao.get("amp").getAsFloat() : 30;
                    float off = ao.has("offset") ? ao.get("offset").getAsFloat() : 0;
                    String type = ao.has("type") ? ao.get("type").getAsString() : "sin", ax = ao.has("axis") ? ao.get("axis").getAsString() : "x";
                    float v = switch (type) {
                        case "spin" -> anim.time * sp * 3f % 360;
                        case "walk" -> (float) Math.cos(anim.swing * 0.6662f) * anim.amount * amp;
                        default -> (float) Math.sin(anim.time * 0.1f * sp + off) * amp;
                    };
                    if (ao.has("move") && ao.get("move").getAsBoolean())
                        pose.translate(ax.equals("x") ? v / 16 : 0, ax.equals("y") ? v / 16 : 0, ax.equals("z") ? v / 16 : 0);
                    else pose.mulPose((ax.equals("x") ? Axis.XP : ax.equals("y") ? Axis.YP : Axis.ZP).rotationDegrees(v));
                }
                pose.mulPose(Axis.ZP.rotationDegrees(rot[2]));
                pose.mulPose(Axis.YP.rotationDegrees(rot[1]));
                pose.mulPose(Axis.XP.rotationDegrees(rot[0]));
                pose.translate(-p[0] / 16, -p[1] / 16, -p[2] / 16);
                Textures.Tex tex = Textures.get(def, c.has("texture") ? c.get("texture").getAsString() : "");
                int color = c.has("color") ? Textures.color(c.get("color").getAsString()) : -1;
                boolean glow = c.has("glow") && c.get("glow").getAsBoolean();
                int lit = glow ? LightTexture.FULL_BRIGHT : light;
                JsonObject faces = c.has("faces") ? c.getAsJsonObject("faces") : null;
                if (faces == null)
                    box(pose.last(), buffer(buffers, tex), f[0], f[1], f[2], f[0] + s[0], f[1] + s[1], f[2] + s[2],
                            0, 0, 1, 1, color, lit, overlay, ALL);
                else
                    for (int i = 0; i < FACES.length; i++) {
                        Textures.Tex own = faces.has(FACES[i]) ? Textures.get(def, faces.get(FACES[i]).getAsString()) : tex;
                        box(pose.last(), buffer(buffers, own), f[0], f[1], f[2], f[0] + s[0], f[1] + s[1], f[2] + s[2],
                                0, 0, 1, 1, color, lit, overlay, 1 << i);
                    }
            } catch (RuntimeException ignored) {
                // a malformed cuboid from the AI must not crash the renderer
            } finally {
                pose.popPose();
            }
        }
    }

    /** Item without a model: its texture extruded one pixel thick, like vanilla items. */
    public static void sprite(Content.Def def, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        Textures.Tex t = Textures.get(def, "");
        VertexConsumer vc = buffer(buffers, t);
        float pw = 16f / t.w(), ph = 16f / t.h();
        for (int y = 0; y < t.h(); y++)
            for (int x = 0; x < t.w(); x++) {
                if (!t.opaque()[y * t.w() + x]) continue;
                float u = (x + 0.5f) / t.w(), v = (y + 0.5f) / t.h();
                box(pose.last(), vc, x * pw, 16 - (y + 1) * ph, 7.5f, (x + 1) * pw, 16 - y * ph, 8.5f,
                        u, v, u, v, -1, light, overlay, ALL);
            }
    }

    public static void cube(Content.Def def, PoseStack pose, MultiBufferSource buffers, int light, int overlay, float height) {
        box(pose.last(), buffer(buffers, Textures.get(def, "")), 0, 0, 0, 16, height * 16, 16, 0, 0, 1, 1, -1, light, overlay, ALL);
    }

    private static VertexConsumer buffer(MultiBufferSource buffers, Textures.Tex t) {
        return buffers.getBuffer(t.translucent() ? RenderType.entityTranslucent(t.id()) : RenderType.entityCutoutNoCull(t.id()));
    }

    private static void box(PoseStack.Pose p, VertexConsumer vc, float x0, float y0, float z0, float x1, float y1, float z1,
                            float u0, float v0, float u1, float v1, int color, int light, int overlay, int mask) {
        x0 /= 16; y0 /= 16; z0 /= 16; x1 /= 16; y1 /= 16; z1 /= 16;
        float[][][] faces = {
                {{x0, y1, z1}, {x0, y0, z1}, {x1, y0, z1}, {x1, y1, z1}, {0, 0, 1}},
                {{x1, y1, z0}, {x1, y0, z0}, {x0, y0, z0}, {x0, y1, z0}, {0, 0, -1}},
                {{x1, y1, z1}, {x1, y0, z1}, {x1, y0, z0}, {x1, y1, z0}, {1, 0, 0}},
                {{x0, y1, z0}, {x0, y0, z0}, {x0, y0, z1}, {x0, y1, z1}, {-1, 0, 0}},
                {{x0, y1, z0}, {x0, y1, z1}, {x1, y1, z1}, {x1, y1, z0}, {0, 1, 0}},
                {{x0, y0, z1}, {x0, y0, z0}, {x1, y0, z0}, {x1, y0, z1}, {0, -1, 0}}};
        float[][] uv = {{u0, v0}, {u0, v1}, {u1, v1}, {u1, v0}};
        for (int n = 0; n < faces.length; n++) {
            if ((mask & 1 << n) == 0) continue;
            float[][] f = faces[n];
            for (int i = 0; i < 4; i++)
                vc.addVertex(p, f[i][0], f[i][1], f[i][2]).setColor(color).setUv(uv[i][0], uv[i][1])
                        .setOverlay(overlay).setLight(light).setNormal(p, f[4][0], f[4][1], f[4][2]);
        }
    }
}
