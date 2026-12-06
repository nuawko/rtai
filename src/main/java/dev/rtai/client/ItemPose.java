package dev.rtai.client;

import com.google.gson.*;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.rtai.content.Content;
import net.minecraft.world.item.ItemDisplayContext;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import java.util.ArrayList;
import java.util.List;

/** Places a runtime item in the inventory, hands, on the ground and in frames. Units are model pixels. */
public class ItemPose {
    public static void apply(Content.Def d, ItemDisplayContext ctx, PoseStack pose) {
        boolean model = ModelRenderer.hasModel(d);
        boolean left = ctx == ItemDisplayContext.FIRST_PERSON_LEFT_HAND || ctx == ItemDisplayContext.THIRD_PERSON_LEFT_HAND;
        boolean first = ctx.firstPerson();
        boolean hand = first || ctx == ItemDisplayContext.THIRD_PERSON_LEFT_HAND || ctx == ItemDisplayContext.THIRD_PERSON_RIGHT_HAND;
        boolean flatView = ctx == ItemDisplayContext.GUI || ctx == ItemDisplayContext.FIXED;
        float size = (float) Math.max(0.1, Math.min(4, d.num("scale", 1)));
        List<Vector3f> points = model ? corners(d) : List.of();
        Vector3f min = new Vector3f(0, 0, 0), max = new Vector3f(16, 16, 16);
        if (!points.isEmpty()) {
            min.set(points.get(0));
            max.set(points.get(0));
            points.forEach(p -> { min.min(p); max.max(p); });
        }
        Vector3f center = new Vector3f(min).add(max).mul(0.5f);
        boolean elongated = max.y - min.y > 1.8f * Math.max(max.x - min.x, max.z - min.z);

        float[] move = {0, 0, 0}, rot = {0, 0, 0};
        float scale = 1;
        // the model point that ends up in the middle of the slot (or in the fist)
        Vector3f anchor = new Vector3f(8, 8, 8);
        String key = null;

        if (flatView) {
            key = ctx == ItemDisplayContext.GUI ? "gui" : "frame";
            if (model) {
                anchor.set(center);
                rot = ctx != ItemDisplayContext.GUI ? new float[]{0, 0, 0}
                        : elongated ? new float[]{0, 0, -45} : new float[]{30, -35, 0};
                // fit whatever the AI built into the slot
                Quaternionf q = rotation(rot);
                float extent = 1;
                for (Vector3f p : points) {
                    Vector3f r = q.transform(new Vector3f(p).sub(center));
                    extent = Math.max(extent, 2 * Math.max(Math.abs(r.x), Math.abs(r.y)));
                }
                scale = 15.5f / extent;
            }
        } else if (hand) {
            key = first ? "firstPerson" : "hand";
            if (model) {
                anchor.set(8, 8, 8);
                Vector3f grip = new Vector3f(center.x, min.y + Math.min(2, (max.y - min.y) / 4), center.z);
                if (d.data.has("grip")) grip.set(vec(d.data.get("grip"), grip));
                rot = first ? new float[]{0, -90, -20} : new float[]{0, -90, 10};
                scale = (first ? 0.68f : 0.85f) * size;
                // keep the grip in the fist at any size
                Vector3f fist = first ? new Vector3f(1.13f, -1.3f, -0.5f) : new Vector3f(0, -1.9f, 1.55f);
                Vector3f offset = rotation(rot).transform(new Vector3f(0, -6, 0)).mul(first ? 0.68f : 0.85f);
                move = new float[]{fist.x - offset.x, fist.y - offset.y, fist.z - offset.z};
                anchor.set(grip).add(0, 6, 0);
            } else if (d.flag("handheld")) {
                rot = first ? new float[]{0, -90, 25} : new float[]{0, -90, 55};
                move = first ? new float[]{1.13f, 3.2f, 1.13f} : new float[]{0, 4, 0.5f};
                scale = (first ? 0.68f : 0.85f) * size;
            } else {
                rot = first ? new float[]{0, -90, 25} : new float[]{0, 0, 0};
                move = first ? new float[]{1, 3, 1} : new float[]{0, 3, 1};
                scale = (first ? 0.7f : 0.6f) * size;
            }
        } else if (ctx == ItemDisplayContext.GROUND) {
            key = "ground";
            move = new float[]{0, 2, 0};
            scale = 0.5f * size;
            if (model) anchor.set(center);
        } else {
            scale = size;
        }

        if (key != null && d.data.has("display") && d.data.get("display").isJsonObject()) {
            JsonElement el = d.data.getAsJsonObject("display").get(key);
            if (el != null && el.isJsonObject()) {
                JsonObject o = el.getAsJsonObject();
                if (o.has("rot")) rot = array(vec(o.get("rot"), new Vector3f(rot)));
                if (o.has("move")) move = array(vec(o.get("move"), new Vector3f(move)));
                if (o.has("scale") && o.get("scale").isJsonPrimitive()) scale *= o.get("scale").getAsFloat();
            }
        }

        float mirror = left ? -1 : 1;
        pose.translate(0.5, 0.5, 0.5);
        pose.translate(mirror * move[0] / 16, move[1] / 16, move[2] / 16);
        pose.mulPose(rotation(new float[]{rot[0], mirror * rot[1], mirror * rot[2]}));
        pose.scale(scale, scale, scale);
        pose.translate(-anchor.x / 16, -anchor.y / 16, -anchor.z / 16);
    }

    private static Quaternionf rotation(float[] deg) {
        float k = (float) (Math.PI / 180);
        return new Quaternionf().rotationXYZ(deg[0] * k, deg[1] * k, deg[2] * k);
    }

    private static float[] array(Vector3f v) { return new float[]{v.x, v.y, v.z}; }

    private static Vector3f vec(JsonElement e, Vector3f fallback) {
        try {
            JsonArray a = e.getAsJsonArray();
            return new Vector3f(a.get(0).getAsFloat(), a.get(1).getAsFloat(), a.get(2).getAsFloat());
        } catch (RuntimeException ex) {
            return fallback;
        }
    }

    /** All cuboid corners, including their static rotation. */
    private static List<Vector3f> corners(Content.Def d) {
        List<Vector3f> out = new ArrayList<>();
        for (JsonElement el : d.data.getAsJsonArray("model")) {
            if (out.size() >= 1600 || !el.isJsonObject()) break;
            JsonObject c = el.getAsJsonObject();
            Vector3f from = vec(c.get("from"), new Vector3f()), s = vec(c.get("size"), new Vector3f(1, 1, 1));
            Vector3f pivot = vec(c.get("pivot"), new Vector3f(s).mul(0.5f).add(from));
            float[] r = array(vec(c.get("rot"), new Vector3f()));
            float k = (float) (Math.PI / 180);
            Quaternionf q = new Quaternionf().rotationZYX(r[2] * k, r[1] * k, r[0] * k);
            for (int i = 0; i < 8; i++) {
                Vector3f p = new Vector3f(from).add((i & 1) * s.x, (i >> 1 & 1) * s.y, (i >> 2 & 1) * s.z);
                out.add(q.transform(p.sub(pivot)).add(pivot));
            }
        }
        return out;
    }
}
