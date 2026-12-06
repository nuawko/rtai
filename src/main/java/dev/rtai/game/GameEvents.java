package dev.rtai.game;

import com.mojang.brigadier.arguments.StringArgumentType;
import dev.rtai.content.*;
import dev.rtai.script.Scripts;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.*;
import net.neoforged.neoforge.event.entity.living.*;
import net.neoforged.neoforge.event.entity.player.*;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.server.*;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

public class GameEvents {
    @SubscribeEvent
    public static void started(ServerStartedEvent e) {
        Rounds.reset();
        Scripts.load(e.getServer());
        Scripts.recipes();
    }

    @SubscribeEvent
    public static void stopping(ServerStoppingEvent e) {
        Rounds.reset();
        Scripts.unload();
    }

    @SubscribeEvent
    public static void tick(ServerTickEvent.Post e) {
        Rounds.tick(e.getServer());
        Scripts.tick();
        if (e.getServer().getTickCount() % 200 == 0) naturalSpawns(e);
    }

    /** Custom mobs with "spawnChance" appear on their own near players. */
    private static void naturalSpawns(ServerTickEvent.Post e) {
        for (ServerPlayer p : e.getServer().getPlayerList().getPlayers()) {
            ServerLevel level = p.serverLevel();
            if (level.dimension() != net.minecraft.world.level.Level.OVERWORLD || p.isSpectator()) continue;
            for (Content.Def d : Content.SERVER.all()) {
                if (!d.kind.equals("mob") || level.random.nextDouble() >= d.num("spawnChance", 0)) continue;
                if (level.getEntitiesOfClass(DynMob.class, p.getBoundingBox().inflate(64)).size() >= 20) break;
                int x = p.getBlockX() + level.random.nextInt(49) - 24, z = p.getBlockZ() + level.random.nextInt(49) - 24;
                int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
                DynMob m = dev.rtai.RTAI.MOB.get().create(level);
                m.moveTo(x + 0.5, y + (d.flag("flying") ? 4 : 0), z + 0.5, 0, 0);
                m.setDef(d.id);
                level.addFreshEntity(m);
            }
        }
    }

    @SubscribeEvent
    public static void datapack(OnDatapackSyncEvent e) {
        if (e.getPlayer() != null) Scripts.sync(e.getPlayer());
        else Scripts.recipes();
    }

    @SubscribeEvent
    public static void join(PlayerEvent.PlayerLoggedInEvent e) {
        if (e.getEntity() instanceof ServerPlayer p) Scripts.fire("join", p);
    }

    @SubscribeEvent
    public static void broke(BlockEvent.BreakEvent e) {
        if (e.getPlayer() instanceof ServerPlayer p)
            Scripts.fire("block_break", p, e.getPos(), net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(e.getState().getBlock()).toString());
    }

    @SubscribeEvent
    public static void placed(BlockEvent.EntityPlaceEvent e) {
        if (e.getEntity() instanceof ServerPlayer p) Scripts.fire("block_place", p, e.getPos());
    }

    @SubscribeEvent
    public static void death(LivingDeathEvent e) {
        if (!e.getEntity().level().isClientSide) Scripts.fire("death", e.getEntity(), e.getSource().getEntity());
    }

    @SubscribeEvent
    public static void hurt(LivingIncomingDamageEvent e) {
        if (e.getEntity().level().isClientSide) return;
        if (e.getSource().getDirectEntity() instanceof LivingEntity a && a.getMainHandItem().getItem() instanceof DynItem item) {
            Content.Def d = Content.SERVER.slot("item", item.slot);
            if (d != null && d.data.has("damage")) e.setAmount((float) d.num("damage", e.getAmount()));
        }
        Scripts.fire("hurt", e.getEntity(), e.getSource().getEntity(), e.getAmount());
    }

    @SubscribeEvent
    public static void rightBlock(PlayerInteractEvent.RightClickBlock e) {
        if (e.getEntity() instanceof ServerPlayer p && e.getHand() == net.minecraft.world.InteractionHand.MAIN_HAND)
            Scripts.fire("right_click_block", p, e.getPos());
    }

    @SubscribeEvent
    public static void rightEntity(PlayerInteractEvent.EntityInteract e) {
        if (e.getEntity() instanceof ServerPlayer p && e.getHand() == net.minecraft.world.InteractionHand.MAIN_HAND)
            Scripts.fire("right_click_entity", p, e.getTarget());
    }

    @SubscribeEvent
    public static void chat(ServerChatEvent e) {
        Scripts.fire("chat", e.getPlayer(), e.getRawText());
    }

    @SubscribeEvent
    public static void commands(RegisterCommandsEvent e) {
        e.getDispatcher().register(Commands.literal("rtai")
                .then(Commands.literal("do").requires(s -> s.hasPermission(2))
                        .then(Commands.argument("request", StringArgumentType.greedyString()).executes(c -> {
                            Rounds.generate(c.getSource().getServer(), c.getSource().getTextName(), StringArgumentType.getString(c, "request"));
                            return 1;
                        })))
                .then(Commands.literal("now").requires(s -> s.hasPermission(2))
                        .executes(c -> Rounds.choose(c.getSource().getServer()) ? 1 : 0))
                .then(Commands.literal("start").requires(s -> s.hasPermission(2)).executes(c -> {
                    Rounds.enabled = true;
                    c.getSource().sendSuccess(() -> Component.literal("AI rounds on"), true);
                    return 1;
                }))
                .then(Commands.literal("stop").requires(s -> s.hasPermission(2)).executes(c -> {
                    Rounds.enabled = false;
                    c.getSource().sendSuccess(() -> Component.literal("AI rounds off"), true);
                    return 1;
                }))
                .then(Commands.literal("undo").requires(s -> s.hasPermission(2)).executes(c -> {
                    boolean ok = Scripts.undo();
                    c.getSource().sendSuccess(() -> Component.literal(ok ? "Last change removed" : "Nothing to undo"), true);
                    return ok ? 1 : 0;
                }))
                .then(Commands.literal("list").executes(c -> {
                    c.getSource().sendSuccess(() -> Component.literal(Scripts.describe()), false);
                    return 1;
                })));
    }
}
