package dev.rtai;

import dev.rtai.content.*;
import dev.rtai.game.GameEvents;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.*;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.registries.*;
import java.util.*;

/** Registries are frozen after startup, so we pre-register empty "slots" and give them meaning at runtime. */
@Mod(RTAI.ID)
public class RTAI {
    public static final String ID = "rtai";
    public static final int ITEM_SLOTS = 1024, BLOCK_SLOTS = 512, EFFECT_SLOTS = 64;

    static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(ID);
    static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(ID);
    static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES = DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, ID);
    static final DeferredRegister<EntityType<?>> ENTITIES = DeferredRegister.create(Registries.ENTITY_TYPE, ID);

    static final DeferredRegister<net.minecraft.world.effect.MobEffect> EFFECTS =
            DeferredRegister.create(Registries.MOB_EFFECT, ID);
    public static final List<DeferredHolder<net.minecraft.world.effect.MobEffect, DynEffect>> EFFECT_POOL = new ArrayList<>();

    public static final List<DeferredItem<DynItem>> ITEM_POOL = new ArrayList<>();
    public static final List<DeferredBlock<DynBlock>> BLOCK_POOL = new ArrayList<>();
    public static final List<DeferredItem<DynBlockItem>> BLOCK_ITEM_POOL = new ArrayList<>();

    static {
        for (int i = 0; i < ITEM_SLOTS; i++) {
            int n = i;
            ITEM_POOL.add(ITEMS.register("item_" + n, () -> new DynItem(n, new Item.Properties())));
        }
        for (int i = 0; i < EFFECT_SLOTS; i++) {
            int n = i;
            EFFECT_POOL.add(EFFECTS.register("effect_" + n, () -> new DynEffect(n)));
        }
        for (int i = 0; i < BLOCK_SLOTS; i++) {
            int n = i;
            DeferredBlock<DynBlock> b = BLOCKS.register("block_" + n,
                    () -> new DynBlock(n, BlockBehaviour.Properties.of().strength(1.5f, 6f).noOcclusion().dynamicShape()));
            BLOCK_POOL.add(b);
            BLOCK_ITEM_POOL.add(ITEMS.register("block_" + n, () -> new DynBlockItem(n, b.get(), new Item.Properties())));
        }
    }

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<DynBlockEntity>> BLOCK_ENTITY =
            BLOCK_ENTITIES.register("block", () -> BlockEntityType.Builder.of(DynBlockEntity::new,
                    BLOCK_POOL.stream().map(DeferredBlock::get).toArray(Block[]::new)).build(null));

    public static final DeferredHolder<EntityType<?>, EntityType<DynMob>> MOB =
            ENTITIES.register("mob", () -> EntityType.Builder.of(DynMob::new, MobCategory.CREATURE)
                    .sized(0.8f, 1.2f).clientTrackingRange(10).build("mob"));

    public static final DeferredHolder<EntityType<?>, EntityType<DynProjectile>> PROJECTILE =
            ENTITIES.register("projectile", () -> EntityType.Builder.<DynProjectile>of(DynProjectile::new, MobCategory.MISC)
                    .sized(0.4f, 0.4f).clientTrackingRange(8).updateInterval(2).build("projectile"));

    public RTAI(IEventBus bus, ModContainer container) {
        BLOCKS.register(bus);
        ITEMS.register(bus);
        BLOCK_ENTITIES.register(bus);
        ENTITIES.register(bus);
        EFFECTS.register(bus);
        bus.addListener((EntityAttributeCreationEvent e) -> e.put(MOB.get(), DynMob.attributes().build()));
        bus.addListener(Net::register);
        container.registerConfig(ModConfig.Type.COMMON, Config.SPEC);
        NeoForge.EVENT_BUS.register(GameEvents.class);
    }

    public static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(ID, path);
    }
}
