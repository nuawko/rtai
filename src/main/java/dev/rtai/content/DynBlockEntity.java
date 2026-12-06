package dev.rtai.content;

import dev.rtai.RTAI;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** Draws the block with a runtime model and optionally stores up to 54 items. */
public class DynBlockEntity extends BlockEntity {
    public final SimpleContainer container = new SimpleContainer(54);

    public DynBlockEntity(BlockPos pos, BlockState state) {
        super(RTAI.BLOCK_ENTITY.get(), pos, state);
        container.addListener(c -> setChanged());
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider provider) {
        super.saveAdditional(tag, provider);
        tag.put("Items", container.createTag(provider));
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider provider) {
        super.loadAdditional(tag, provider);
        if (tag.contains("Items")) container.fromTag(tag.getList("Items", 10), provider);
    }
}
