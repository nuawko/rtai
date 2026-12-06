package dev.rtai.content;

import dev.rtai.RTAI;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

/** Resolves "diamond", "minecraft:diamond" or "rtai:my_custom_thing". */
public class Lookup {
    private static String custom(String id) { return id.startsWith("rtai:") ? id.substring(5) : id; }

    public static Item item(String id) {
        Content.Def d = Content.get("item", custom(id));
        if (d != null) return RTAI.ITEM_POOL.get(d.slot).get();
        d = Content.get("block", custom(id));
        if (d != null) return RTAI.BLOCK_ITEM_POOL.get(d.slot).get();
        ResourceLocation rl = ResourceLocation.parse(id);
        if (!BuiltInRegistries.ITEM.containsKey(rl)) throw new IllegalArgumentException("Unknown item: " + id);
        return BuiltInRegistries.ITEM.get(rl);
    }

    public static Block block(String id) {
        Content.Def d = Content.get("block", custom(id));
        if (d != null) return RTAI.BLOCK_POOL.get(d.slot).get();
        ResourceLocation rl = ResourceLocation.parse(id);
        if (!BuiltInRegistries.BLOCK.containsKey(rl)) throw new IllegalArgumentException("Unknown block: " + id);
        return rl.getPath().equals("air") ? Blocks.AIR : BuiltInRegistries.BLOCK.get(rl);
    }

    /** [{item, min, max, chance}] -> stacks */
    public static java.util.List<ItemStack> loot(com.google.gson.JsonElement el, net.minecraft.util.RandomSource r) {
        java.util.List<ItemStack> out = new java.util.ArrayList<>();
        if (el == null || !el.isJsonArray()) return out;
        for (com.google.gson.JsonElement e : el.getAsJsonArray()) {
            try {
                com.google.gson.JsonObject o = e.getAsJsonObject();
                double chance = o.has("chance") ? o.get("chance").getAsDouble() : 1;
                if (r.nextDouble() >= chance) continue;
                int min = o.has("min") ? o.get("min").getAsInt() : 1, max = o.has("max") ? o.get("max").getAsInt() : min;
                int n = min + (max > min ? r.nextInt(max - min + 1) : 0);
                if (n > 0) out.add(stack(o.get("item").getAsString(), n));
            } catch (RuntimeException ignored) {
            }
        }
        return out;
    }

    public static ItemStack stack(String id, int count) {
        return new ItemStack(item(id), Math.max(1, count));
    }
}
