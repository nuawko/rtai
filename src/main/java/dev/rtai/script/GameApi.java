package dev.rtai.script;

import com.google.gson.*;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import dev.rtai.Net;
import dev.rtai.RTAI;
import dev.rtai.content.*;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.core.Holder;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.*;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.*;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import org.joml.Vector3f;
import org.mozilla.javascript.*;
import java.util.*;

/** Everything exposed to AI scripts as the global "game". */
public class GameApi {
    private record Placement(ServerLevel level, BlockPos pos, BlockState state) {}
    private final ArrayList<Placement> queue = new ArrayList<>();
    private int cursor;

    // ---- new content ----

    private static String json(Scriptable spec) {
        return String.valueOf(NativeJSON.stringify(Context.getCurrentContext(), Scripts.scope, spec, null, null));
    }

    private String define(String kind, int max, Scriptable spec) {
        JsonObject data = JsonParser.parseString(json(spec)).getAsJsonObject();
        if (!data.has("id")) throw new IllegalArgumentException(kind + " needs an id");
        String id = data.get("id").getAsString();
        if (!id.matches("[a-z0-9_]{1,48}")) throw new IllegalArgumentException("id must match [a-z0-9_]: " + id);
        String key = kind + ":" + id;
        Integer slot = Scripts.slots.get(key);
        if (slot == null) {
            Set<Integer> used = new HashSet<>();
            Scripts.slots.forEach((k, v) -> { if (k.startsWith(kind + ":")) used.add(v); });
            slot = 0;
            while (used.contains(slot)) slot++;
            if (slot >= max) throw new IllegalStateException("No free " + kind + " slots");
            Scripts.slots.put(key, slot);
        }
        Content.Def def = new Content.Def(kind, id, slot, data);
        String packet = def.toJson();
        if (packet.length() > 250000) throw new IllegalArgumentException(key + " definition is too large");
        Map<String, Function> fns = new HashMap<>();
        for (Object name : spec.getIds())
            if (name instanceof String s && ScriptableObject.getProperty(spec, s) instanceof Function f) fns.put(s, f);
        Scripts.hooks.put(key, fns);
        Content.SERVER.put(def);
        Scripts.send("def", packet);
        return "rtai:" + id;
    }

    public String item(Scriptable spec) { return define("item", RTAI.ITEM_SLOTS, spec); }
    public String block(Scriptable spec) { return define("block", RTAI.BLOCK_SLOTS, spec); }
    public String mob(Scriptable spec) { return define("mob", 10000, spec); }

    public void recipe(String result, int count, Scriptable pattern, Scriptable keys) {
        JsonObject r = new JsonObject();
        r.addProperty("type", "shaped");
        r.addProperty("result", result);
        r.addProperty("count", count);
        r.add("pattern", JsonParser.parseString(json(pattern)));
        r.add("keys", JsonParser.parseString(json(keys)));
        buildRecipe(r, 0); // validates now
        Scripts.recipes.add(r);
    }

    public void shapeless(String result, int count, Scriptable ingredients) {
        JsonObject r = new JsonObject();
        r.addProperty("type", "shapeless");
        r.addProperty("result", result);
        r.addProperty("count", count);
        r.add("ingredients", JsonParser.parseString(json(ingredients)));
        buildRecipe(r, 0);
        Scripts.recipes.add(r);
    }

    /** kind: smelting | blasting | smoking | campfire */
    public void smelt(String result, int count, String input, double xp, int ticks, String kind) {
        JsonObject r = new JsonObject();
        r.addProperty("type", kind);
        r.addProperty("result", result);
        r.addProperty("count", count);
        r.addProperty("input", input);
        r.addProperty("xp", xp);
        r.addProperty("ticks", ticks);
        buildRecipe(r, 0);
        Scripts.recipes.add(r);
    }

    private RecipeHolder<?> buildRecipe(JsonObject r, int index) {
        String type = r.has("type") ? r.get("type").getAsString() : "shaped";
        ItemStack result = Lookup.stack(r.get("result").getAsString(), r.get("count").getAsInt());
        Recipe<?> recipe;
        switch (type) {
            case "shapeless" -> {
                net.minecraft.core.NonNullList<Ingredient> list = net.minecraft.core.NonNullList.create();
                r.getAsJsonArray("ingredients").forEach(e -> list.add(Ingredient.of(Lookup.item(e.getAsString()))));
                recipe = new ShapelessRecipe("", CraftingBookCategory.MISC, result, list);
            }
            case "smelting", "blasting", "smoking", "campfire" -> {
                Ingredient in = Ingredient.of(Lookup.item(r.get("input").getAsString()));
                float xp = r.get("xp").getAsFloat();
                int t = Math.max(1, r.get("ticks").getAsInt());
                recipe = switch (type) {
                    case "blasting" -> new BlastingRecipe("", CookingBookCategory.MISC, in, result, xp, t);
                    case "smoking" -> new SmokingRecipe("", CookingBookCategory.MISC, in, result, xp, t);
                    case "campfire" -> new CampfireCookingRecipe("", CookingBookCategory.MISC, in, result, xp, t);
                    default -> new SmeltingRecipe("", CookingBookCategory.MISC, in, result, xp, t);
                };
            }
            default -> {
                Map<Character, Ingredient> keys = new HashMap<>();
                r.getAsJsonObject("keys").entrySet().forEach(e ->
                        keys.put(e.getKey().charAt(0), Ingredient.of(Lookup.item(e.getValue().getAsString()))));
                List<String> rows = new ArrayList<>();
                r.getAsJsonArray("pattern").forEach(e -> rows.add(e.getAsString()));
                recipe = new ShapedRecipe("", CraftingBookCategory.MISC, ShapedRecipePattern.of(keys, rows), result);
            }
        }
        return new RecipeHolder<Recipe<?>>(RTAI.id("ai_" + index), recipe);
    }

    /** Swaps our recipes into the live recipe manager and tells clients. */
    public void syncRecipes() {
        if (Scripts.server == null) return;
        var manager = Scripts.server.getRecipeManager();
        List<RecipeHolder<?>> all = new ArrayList<>();
        for (RecipeHolder<?> h : manager.getRecipes()) if (!h.id().getNamespace().equals(RTAI.ID)) all.add(h);
        for (int i = 0; i < Scripts.recipes.size(); i++) all.add(buildRecipe(Scripts.recipes.get(i), i));
        manager.replaceRecipes(all);
        Scripts.server.getPlayerList().getPlayers().forEach(this::sendRecipes);
    }

    void sendRecipes(ServerPlayer p) {
        p.connection.send(new ClientboundUpdateRecipesPacket(p.server.getRecipeManager().getRecipes()));
    }

    // ---- logic ----

    public void on(String event, Function fn) {
        Scripts.events.computeIfAbsent(event, k -> new ArrayList<>()).add(new Scripts.Listener(fn));
    }

    /** Wall-clock milliseconds. java.lang.System is not available to scripts; Date.now() works too. */
    public double now() { return System.currentTimeMillis(); }
    /** Server ticks since start */
    public int ticks() { return Scripts.server.getTickCount(); }

    public void every(int ticks, Function fn) { Scripts.timers.add(new Scripts.Timer(fn, ticks, true)); }
    public void after(int ticks, Function fn) { Scripts.timers.add(new Scripts.Timer(fn, ticks, false)); }

    /** One-time world changes: skipped when saved scripts are re-run after a restart. */
    public void once(Function fn) {
        if (!Scripts.replaying) Scripts.onceQueue.add(fn);
    }

    public void save(String key, Object value) {
        Object s = NativeJSON.stringify(Context.getCurrentContext(), Scripts.scope, value, null, null);
        Scripts.store.add(key, JsonParser.parseString(String.valueOf(s)));
        Scripts.saveState();
    }

    public Object load(String key) {
        if (!Scripts.store.has(key)) return null;
        return Context.getCurrentContext().evaluateString(Scripts.scope, "(" + Scripts.store.get(key) + ")", "load", 1, null);
    }

    // ---- players and entities ----

    private static Object array(List<?> list) {
        Object[] a = list.stream().map(o -> Context.javaToJS(o, Scripts.scope)).toArray();
        return Context.getCurrentContext().newArray(Scripts.scope, a);
    }

    public Object players() { return array(Scripts.server.getPlayerList().getPlayers()); }
    public ServerPlayer player(String name) { return Scripts.server.getPlayerList().getPlayerByName(name); }
    public ServerLevel overworld() { return Scripts.server.overworld(); }

    public Object nearby(Level level, double x, double y, double z, double r) {
        return array(level.getEntitiesOfClass(LivingEntity.class, new AABB(x - r, y - r, z - r, x + r, y + r, z + r)));
    }

    public boolean isPlayer(Object e) { return e instanceof ServerPlayer; }

    /** "minecraft:zombie" or the id of a custom mob */
    public String typeOf(Entity e) {
        return e instanceof DynMob m ? "rtai:" + m.getDefId() : BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).toString();
    }

    public Entity spawn(ServerLevel level, String id, double x, double y, double z) {
        String custom = id.startsWith("rtai:") ? id.substring(5) : id;
        Entity e;
        if (Content.SERVER.get("mob", custom) != null) {
            DynMob m = RTAI.MOB.get().create(level);
            m.moveTo(x, y, z, level.random.nextFloat() * 360, 0);
            m.setDef(custom);
            e = m;
        } else {
            ResourceLocation rl = ResourceLocation.parse(id);
            if (!BuiltInRegistries.ENTITY_TYPE.containsKey(rl)) throw new IllegalArgumentException("Unknown entity: " + id);
            e = BuiltInRegistries.ENTITY_TYPE.get(rl).create(level);
            if (e == null) throw new IllegalArgumentException("Cannot create " + id);
            e.moveTo(x, y, z, level.random.nextFloat() * 360, 0);
        }
        if (level.getEntitiesOfClass(Entity.class, e.getBoundingBox().inflate(64)).size() > 600)
            throw new IllegalStateException("Too many entities in this area");
        level.addFreshEntity(e);
        return e;
    }

    public ItemStack stack(String id, int count) { return Lookup.stack(id, count); }

    public void give(ServerPlayer p, String id, int count) {
        ItemStack s = Lookup.stack(id, count);
        if (!p.getInventory().add(s)) p.drop(s, false);
    }

    /** id of the item in the main hand */
    public String held(LivingEntity e) { return itemId(e.getMainHandItem()); }

    public String itemId(ItemStack s) {
        if (s.getItem() instanceof DynItem i) {
            Content.Def d = Content.SERVER.slot("item", i.slot);
            if (d != null) return "rtai:" + d.id;
        }
        return BuiltInRegistries.ITEM.getKey(s.getItem()).toString();
    }

    public void effect(LivingEntity e, String id, double seconds, int amplifier) {
        String bare = id.startsWith("rtai:") ? id.substring(5) : id;
        Content.Def d = Content.SERVER.get("effect", bare);
        Holder<MobEffect> holder;
        if (d != null) holder = RTAI.EFFECT_POOL.get(d.slot);
        else holder = BuiltInRegistries.MOB_EFFECT.getHolder(ResourceLocation.parse(id))
                .orElseThrow(() -> new IllegalArgumentException("Unknown effect: " + id));
        e.addEffect(new MobEffectInstance(holder, (int) (seconds * 20), amplifier));
    }

    public String statusEffect(Scriptable spec) { return define("effect", RTAI.EFFECT_SLOTS, spec); }
    public String projectile(Scriptable spec) { return define("projectile", 10000, spec); }
    public String soundDef(Scriptable spec) { return define("sound", 10000, spec); }

    public void removeEffect(LivingEntity e, String id) {
        String bare = id.startsWith("rtai:") ? id.substring(5) : id;
        Content.Def d = Content.SERVER.get("effect", bare);
        if (d != null) e.removeEffect(RTAI.EFFECT_POOL.get(d.slot));
        else BuiltInRegistries.MOB_EFFECT.getHolder(ResourceLocation.parse(id)).ifPresent(e::removeEffect);
    }

    /** Damage with a vanilla damage type ("minecraft:magic", "minecraft:on_fire", "minecraft:player_attack"...) */
    public void damageType(LivingEntity target, double amount, String type, Entity attacker) {
        var key = net.minecraft.resources.ResourceKey.create(Registries.DAMAGE_TYPE, ResourceLocation.parse(type));
        var holder = target.level().registryAccess().registryOrThrow(Registries.DAMAGE_TYPE).getHolderOrThrow(key);
        target.hurt(new net.minecraft.world.damagesource.DamageSource(holder, attacker), (float) amount);
    }

    // ---- projectiles ----

    public Entity shoot(ServerLevel level, String id, LivingEntity shooter, double speed) {
        DynProjectile p = newProjectile(level, id);
        p.setOwner(shooter);
        p.setPos(shooter.getX(), shooter.getEyeY() - 0.1, shooter.getZ());
        p.shootFromRotation(shooter, shooter.getXRot(), shooter.getYRot(), 0f, (float) speed, 0f);
        level.addFreshEntity(p);
        return p;
    }

    public Entity launch(ServerLevel level, String id, double x, double y, double z, double vx, double vy, double vz) {
        DynProjectile p = newProjectile(level, id);
        p.setPos(x, y, z);
        p.setDeltaMovement(vx, vy, vz);
        level.addFreshEntity(p);
        return p;
    }

    private DynProjectile newProjectile(ServerLevel level, String id) {
        String bare = id.startsWith("rtai:") ? id.substring(5) : id;
        if (Content.SERVER.get("projectile", bare) == null) throw new IllegalArgumentException("Unknown projectile: " + id);
        DynProjectile p = RTAI.PROJECTILE.get().create(level);
        p.setDef(bare);
        return p;
    }

    // ---- containers and loot ----

    private SimpleContainer box(ServerLevel level, int x, int y, int z) {
        if (level.getBlockEntity(new BlockPos(x, y, z)) instanceof DynBlockEntity be) return be.container;
        throw new IllegalArgumentException("No AI container block at " + x + " " + y + " " + z);
    }

    public String slotItem(ServerLevel level, int x, int y, int z, int slot) { return itemId(box(level, x, y, z).getItem(slot)); }
    public int slotCount(ServerLevel level, int x, int y, int z, int slot) { return box(level, x, y, z).getItem(slot).getCount(); }

    public void setSlot(ServerLevel level, int x, int y, int z, int slot, String id, int count) {
        box(level, x, y, z).setItem(slot, count <= 0 ? ItemStack.EMPTY : Lookup.stack(id, count));
    }

    /** Places a chest and fills it with [{item,min,max,chance}] */
    public void lootChest(ServerLevel level, int x, int y, int z, Scriptable loot) {
        BlockPos pos = new BlockPos(x, y, z);
        level.setBlock(pos, net.minecraft.world.level.block.Blocks.CHEST.defaultBlockState(), 3);
        if (!(level.getBlockEntity(pos) instanceof net.minecraft.world.level.block.entity.ChestBlockEntity chest)) return;
        List<Integer> slots = new ArrayList<>();
        for (int i = 0; i < 27; i++) slots.add(i);
        Collections.shuffle(slots, new Random(level.random.nextLong()));
        List<ItemStack> items = Lookup.loot(JsonParser.parseString(json(loot)), level.random);
        for (int i = 0; i < Math.min(27, items.size()); i++) chest.setItem(slots.get(i), items.get(i));
    }

    public boolean powered(Level level, int x, int y, int z) { return level.hasNeighborSignal(new BlockPos(x, y, z)); }

    // ---- item tags and custom enchantments ----

    public ItemStack heldStack(LivingEntity e) { return e.getMainHandItem(); }

    public void tag(ItemStack s, String key, String value) {
        net.minecraft.world.item.component.CustomData.update(net.minecraft.core.component.DataComponents.CUSTOM_DATA, s,
                t -> t.putString("rtai_" + key, value));
    }

    public String tagOf(ItemStack s, String key) {
        var d = s.get(net.minecraft.core.component.DataComponents.CUSTOM_DATA);
        if (d == null) return null;
        var t = d.copyTag();
        return t.contains("rtai_" + key) ? t.getString("rtai_" + key) : null;
    }

    public void lore(ItemStack s, String line) {
        var old = s.getOrDefault(net.minecraft.core.component.DataComponents.LORE, net.minecraft.world.item.component.ItemLore.EMPTY);
        s.set(net.minecraft.core.component.DataComponents.LORE, old.withLineAdded(Component.literal(line)));
    }

    /** Custom enchantment: stored on the stack, shown in the tooltip, read it with enchantLevel in your own hooks. */
    public void enchant(ItemStack s, String name, int level) {
        tag(s, "ench_" + name, String.valueOf(level));
        lore(s, "§7" + name + " " + level);
        s.set(net.minecraft.core.component.DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
    }

    public int enchantLevel(ItemStack s, String name) {
        String v = tagOf(s, "ench_" + name);
        return v == null ? 0 : Integer.parseInt(v);
    }

    // ---- commands, sounds, interfaces ----

    public void registerCommand(String name, Function fn) {
        if (!name.matches("[a-z0-9_]{1,24}") || name.equals("rtai")) throw new IllegalArgumentException("Bad command name: " + name);
        var dispatcher = Scripts.server.getCommands().getDispatcher();
        Scripts.commands.put(name, new Scripts.Listener(fn));
        if (!Scripts.registeredCommands.contains(name)) {
            if (dispatcher.getRoot().getChild(name) != null) throw new IllegalArgumentException("/" + name + " already exists");
            com.mojang.brigadier.Command<net.minecraft.commands.CommandSourceStack> run = ctx -> {
                Scripts.Listener l = Scripts.commands.get(name);
                if (l == null) {
                    ctx.getSource().sendFailure(Component.literal("Command removed"));
                    return 0;
                }
                String a;
                try {
                    a = com.mojang.brigadier.arguments.StringArgumentType.getString(ctx, "args");
                } catch (IllegalArgumentException e) {
                    a = "";
                }
                Scripts.run(l, "command /" + name, new ArrayList<>(), ctx.getSource().getPlayer(), a);
                return 1;
            };
            dispatcher.register(net.minecraft.commands.Commands.literal(name).executes(run).then(
                    net.minecraft.commands.Commands.argument("args", com.mojang.brigadier.arguments.StringArgumentType.greedyString()).executes(run)));
            Scripts.registeredCommands.add(name);
        }
        for (ServerPlayer p : Scripts.server.getPlayerList().getPlayers()) Scripts.server.getCommands().sendCommands(p);
    }

    /** Synthesised sound, see soundDef. Vanilla ids ("minecraft:...") are played normally. */
    public void playSound(ServerLevel level, double x, double y, double z, String id, double volume, double pitch) {
        JsonObject o = new JsonObject();
        o.addProperty("id", id.startsWith("rtai:") ? id.substring(5) : id);
        o.addProperty("x", x);
        o.addProperty("y", y);
        o.addProperty("z", z);
        o.addProperty("vol", volume);
        o.addProperty("pitch", pitch);
        for (ServerPlayer p : level.players())
            if (p.distanceToSqr(x, y, z) < 64 * 64) PacketDistributor.sendToPlayer(p, new Net.ToClient("sound", o.toString()));
    }

    /** Opens a screen. spec: {title, widgets:[{type:"text|button|input|item|rect", id, text, x,y,w,h (screen fractions), color, item, close}]}.
     *  callback(player, widgetId, values) runs on a click; widgetId is "__close" when the player pressed Esc. */
    public void ui(ServerPlayer p, Scriptable spec, Function callback) {
        if (callback != null) Scripts.uis.put(p.getUUID(), new Scripts.Listener(callback));
        PacketDistributor.sendToPlayer(p, new Net.ToClient("ui", json(spec)));
    }

    public void closeUi(ServerPlayer p) {
        Scripts.uis.remove(p.getUUID());
        PacketDistributor.sendToPlayer(p, new Net.ToClient("closeui", "{}"));
    }

    public void damage(LivingEntity target, double amount) { target.hurt(target.damageSources().magic(), (float) amount); }

    public void push(Entity e, double x, double y, double z) {
        e.push(x, y, z);
        e.hurtMarked = true;
    }

    public void teleport(Entity e, double x, double y, double z) { e.teleportTo(x, y, z); }

    /** Where the entity is looking: {x, y, z, entity} */
    public Object look(LivingEntity e, double range) {
        Vec3 from = e.getEyePosition(), to = from.add(e.getLookAngle().scale(range));
        Vec3 end = e.pick(range, 1f, false).getLocation();
        LivingEntity hit = null;
        double best = from.distanceToSqr(end);
        for (LivingEntity o : e.level().getEntitiesOfClass(LivingEntity.class, new AABB(from, to).inflate(1), other -> other != e)) {
            var p = o.getBoundingBox().inflate(0.3).clip(from, to);
            if (p.isPresent() && from.distanceToSqr(p.get()) < best) {
                best = from.distanceToSqr(p.get());
                hit = o;
                end = p.get();
            }
        }
        Scriptable out = Context.getCurrentContext().newObject(Scripts.scope);
        ScriptableObject.putProperty(out, "x", end.x);
        ScriptableObject.putProperty(out, "y", end.y);
        ScriptableObject.putProperty(out, "z", end.z);
        ScriptableObject.putProperty(out, "entity", hit == null ? null : Context.javaToJS(hit, Scripts.scope));
        return out;
    }

    // ---- world ----

    private BlockState state(ServerLevel level, String id) {
        String bare = id.startsWith("rtai:") ? id.substring(5) : id;
        if (Content.SERVER.get("block", bare) != null) return Lookup.block(id).defaultBlockState();
        try {
            return BlockStateParser.parseForBlock(level.holderLookup(Registries.BLOCK), id, false).blockState();
        } catch (CommandSyntaxException e) {
            throw new IllegalArgumentException("Bad block " + id + ": " + e.getMessage());
        }
    }

    private void place(ServerLevel level, int x, int y, int z, BlockState s) {
        if (queue.size() - cursor >= 600000) throw new IllegalStateException("Block queue is full");
        queue.add(new Placement(level, new BlockPos(x, y, z), s));
    }

    public void setBlock(ServerLevel level, int x, int y, int z, String id) { place(level, x, y, z, state(level, id)); }

    public void fill(ServerLevel level, int x1, int y1, int z1, int x2, int y2, int z2, String id) {
        long volume = (Math.abs((long) x2 - x1) + 1) * (Math.abs(y2 - y1) + 1) * (Math.abs(z2 - z1) + 1);
        if (volume > 300000) throw new IllegalArgumentException("fill volume too large: " + volume);
        BlockState s = state(level, id);
        for (int y = Math.min(y1, y2); y <= Math.max(y1, y2); y++)
            for (int x = Math.min(x1, x2); x <= Math.max(x1, x2); x++)
                for (int z = Math.min(z1, z2); z <= Math.max(z1, z2); z++) place(level, x, y, z, s);
    }

    public void sphere(ServerLevel level, int cx, int cy, int cz, int r, String id, boolean hollow) {
        if (r > 40) throw new IllegalArgumentException("sphere radius max 40");
        BlockState s = state(level, id);
        for (int y = -r; y <= r; y++)
            for (int x = -r; x <= r; x++)
                for (int z = -r; z <= r; z++) {
                    double d = Math.sqrt(x * x + y * y + z * z);
                    if (d <= r + 0.5 && (!hollow || d > r - 0.5)) place(level, cx + x, cy + y, cz + z, s);
                }
    }

    public String getBlock(ServerLevel level, int x, int y, int z) {
        var block = level.getBlockState(new BlockPos(x, y, z)).getBlock();
        if (block instanceof DynBlock b) {
            Content.Def d = Content.SERVER.slot("block", b.slot);
            if (d != null) return "rtai:" + d.id;
        }
        return BuiltInRegistries.BLOCK.getKey(block).toString();
    }

    public int surfaceY(ServerLevel level, int x, int z) {
        level.getChunk(x >> 4, z >> 4);
        return level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
    }

    void flushBlocks(int budget) {
        while (budget-- > 0 && cursor < queue.size()) {
            Placement p = queue.get(cursor++);
            p.level.setBlock(p.pos, p.state, 2);
        }
        if (cursor >= queue.size()) {
            queue.clear();
            cursor = 0;
        }
    }

    int pendingBlocks() { return queue.size(); }

    void truncateBlocks(int size) {
        while (queue.size() > Math.max(size, cursor)) queue.remove(queue.size() - 1);
    }

    public void explode(ServerLevel level, double x, double y, double z, double power, boolean breakBlocks) {
        level.explode(null, x, y, z, (float) Math.min(power, 20),
                breakBlocks ? Level.ExplosionInteraction.TNT : Level.ExplosionInteraction.NONE);
    }

    public void sound(ServerLevel level, double x, double y, double z, String id, double volume, double pitch) {
        if (id.startsWith("rtai:")) {
            playSound(level, x, y, z, id, volume, pitch);
            return;
        }
        level.playSound(null, x, y, z, SoundEvent.createVariableRangeEvent(ResourceLocation.parse(id)),
                SoundSource.PLAYERS, (float) volume, (float) pitch);
    }

    /** type: a simple particle id, or "#rrggbb" for coloured dust */
    public void particles(ServerLevel level, String type, double x, double y, double z, int count, double spread, double speed) {
        ParticleOptions options;
        if (type.startsWith("#")) {
            int c = Integer.parseInt(type.substring(1), 16);
            options = new DustParticleOptions(new Vector3f((c >> 16 & 255) / 255f, (c >> 8 & 255) / 255f, (c & 255) / 255f), 1.5f);
        } else if (BuiltInRegistries.PARTICLE_TYPE.get(ResourceLocation.parse(type)) instanceof SimpleParticleType simple) {
            options = simple;
        } else throw new IllegalArgumentException("Not a simple particle: " + type);
        level.sendParticles(options, x, y, z, Math.min(count, 500), spread, spread, spread, speed);
    }

    /** Runs a vanilla command with permission level 2 (no op/ban/stop). */
    public void command(String command) {
        var source = Scripts.server.createCommandSourceStack().withPermission(2).withSuppressedOutput();
        Scripts.server.getCommands().performPrefixedCommand(source, command);
    }

    // ---- messages and screen effects ----

    public void broadcast(String msg) { Scripts.server.getPlayerList().broadcastSystemMessage(Component.literal(msg), false); }
    public void tell(ServerPlayer p, String msg) { p.sendSystemMessage(Component.literal(msg)); }
    public void actionbar(ServerPlayer p, String msg) { p.displayClientMessage(Component.literal(msg), true); }

    public void title(ServerPlayer p, String title, String subtitle) {
        p.connection.send(new ClientboundSetSubtitleTextPacket(Component.literal(subtitle)));
        p.connection.send(new ClientboundSetTitleTextPacket(Component.literal(title)));
    }

    private void fx(String key, JsonElement value) {
        if (value == null) Scripts.fx.remove(key);
        else Scripts.fx.add(key, value);
        Scripts.send("fx", Scripts.fx.toString());
    }

    /** Persistent HUD element. x/y are fractions of the screen (0..1). */
    public void hud(String id, String text, double x, double y, String color) {
        JsonObject o = new JsonObject();
        o.addProperty("text", text);
        o.addProperty("x", x);
        o.addProperty("y", y);
        o.addProperty("color", color);
        JsonObject prev = Scripts.fx.has("hud:" + id) ? Scripts.fx.getAsJsonObject("hud:" + id) : null;
        if (!o.equals(prev)) fx("hud:" + id, o);
    }

    /** Persistent filled rectangle, for bars and custom interfaces. All values are screen fractions. */
    public void rect(String id, double x, double y, double w, double h, String color) {
        JsonObject o = new JsonObject();
        o.addProperty("x", x);
        o.addProperty("y", y);
        o.addProperty("w", w);
        o.addProperty("h", h);
        o.addProperty("color", color);
        JsonObject prev = Scripts.fx.has("rect:" + id) ? Scripts.fx.getAsJsonObject("rect:" + id) : null;
        if (!o.equals(prev)) fx("rect:" + id, o);
    }

    public void removeHud(String id) {
        fx("hud:" + id, null);
        fx("rect:" + id, null);
    }

    public void fog(String color) { fx("fog", color == null ? null : new JsonPrimitive(color)); }
    /** "#aarrggbb" overlay over the whole screen */
    public void tint(String color) { fx("tint", color == null ? null : new JsonPrimitive(color)); }
}
