package dev.rtai.content;

import dev.rtai.script.Scripts;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.*;
import net.minecraft.util.RandomSource;
import java.util.List;

public class DynBlock extends Block implements EntityBlock {
    public final int slot;

    public DynBlock(int slot, Properties p) {
        super(p.randomTicks());
        this.slot = slot;
    }

    private Content.Def def() { return Content.slot("block", slot); }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) { return new DynBlockEntity(pos, state); }

    @Override
    protected RenderShape getRenderShape(BlockState state) { return RenderShape.ENTITYBLOCK_ANIMATED; }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        Content.Def d = def();
        double h = d == null ? 1 : Math.max(0.0625, Math.min(1, d.num("height", 1)));
        return Shapes.box(0, 0, 0, 1, h, 1);
    }

    @Override
    protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        Content.Def d = def();
        return d != null && d.flag("passable") ? Shapes.empty() : getShape(state, level, pos, ctx);
    }

    @Override
    public int getLightEmission(BlockState state, BlockGetter level, BlockPos pos) {
        Content.Def d = def();
        return d == null ? 0 : (int) Math.max(0, Math.min(15, d.num("light", 0)));
    }

    @Override
    public SoundType getSoundType(BlockState state, LevelReader level, BlockPos pos, Entity entity) {
        Content.Def d = def();
        return switch (d == null ? "stone" : d.str("sound", "stone")) {
            case "wood" -> SoundType.WOOD;
            case "glass" -> SoundType.GLASS;
            case "metal" -> SoundType.METAL;
            case "grass" -> SoundType.GRASS;
            case "wool" -> SoundType.WOOL;
            case "sand" -> SoundType.SAND;
            case "slime" -> SoundType.SLIME_BLOCK;
            case "crystal" -> SoundType.AMETHYST;
            default -> SoundType.STONE;
        };
    }

    @Override
    protected float getDestroyProgress(BlockState state, Player player, BlockGetter level, BlockPos pos) {
        Content.Def d = def();
        double hardness = d == null ? 1.5 : d.num("hardness", 1.5);
        if (hardness < 0) return 0;
        float speed = player.getDestroySpeed(state);
        return (float) (speed / Math.max(0.05, hardness) / 30.0);
    }

    @Override
    protected List<ItemStack> getDrops(BlockState state, LootParams.Builder params) {
        Content.Def d = def();
        if (d != null && d.data.has("loot")) return Lookup.loot(d.data.get("loot"), net.minecraft.util.RandomSource.create());
        if (d != null && d.data.has("drops"))
            return List.of(Lookup.stack(d.str("drops", ""), (int) d.num("dropCount", 1)));
        return List.of(new ItemStack(this));
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        Content.Def d = def();
        int rows = d == null ? 0 : (int) Math.max(0, Math.min(6, d.num("inventory", 0)));
        if (d == null || rows == 0 && !Scripts.has("block", d.id, "onUse") && !d.flag("interactive")) return InteractionResult.PASS;
        if (player instanceof ServerPlayer sp) {
            Scripts.hook("block", d.id, "onUse", sp, pos);
            if (rows > 0 && level.getBlockEntity(pos) instanceof DynBlockEntity be) {
                var type = switch (rows) {
                    case 1 -> net.minecraft.world.inventory.MenuType.GENERIC_9x1;
                    case 2 -> net.minecraft.world.inventory.MenuType.GENERIC_9x2;
                    case 3 -> net.minecraft.world.inventory.MenuType.GENERIC_9x3;
                    case 4 -> net.minecraft.world.inventory.MenuType.GENERIC_9x4;
                    case 5 -> net.minecraft.world.inventory.MenuType.GENERIC_9x5;
                    default -> net.minecraft.world.inventory.MenuType.GENERIC_9x6;
                };
                sp.openMenu(new net.minecraft.world.SimpleMenuProvider(
                        (id, inv, pl) -> new net.minecraft.world.inventory.ChestMenu(type, id, inv, be.container, rows),
                        net.minecraft.network.chat.Component.literal(d.str("name", d.id))));
            }
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moved) {
        if (!level.isClientSide && !state.is(newState.getBlock()) && level.getBlockEntity(pos) instanceof DynBlockEntity be)
            net.minecraft.world.Containers.dropContents(level, pos, be.container);
        super.onRemove(state, level, pos, newState, moved);
    }

    @Override
    protected boolean isSignalSource(BlockState state) {
        Content.Def d = def();
        return d != null && d.num("power", 0) > 0;
    }

    @Override
    protected int getSignal(BlockState state, BlockGetter level, BlockPos pos, net.minecraft.core.Direction dir) {
        Content.Def d = def();
        return d == null ? 0 : (int) Math.max(0, Math.min(15, d.num("power", 0)));
    }

    @Override
    protected void neighborChanged(BlockState state, Level level, BlockPos pos, Block block, BlockPos from, boolean moved) {
        Content.Def d = def();
        if (d != null && !level.isClientSide) Scripts.hook("block", d.id, "onNeighbor", level, pos);
    }

    @Override
    public void stepOn(Level level, BlockPos pos, BlockState state, Entity entity) {
        Content.Def d = def();
        if (d != null && !level.isClientSide && entity.tickCount % 5 == 0) Scripts.hook("block", d.id, "onStep", entity, pos);
    }

    @Override
    protected void randomTick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        Content.Def d = def();
        if (d != null) Scripts.hook("block", d.id, "onRandomTick", level, pos);
    }
}
