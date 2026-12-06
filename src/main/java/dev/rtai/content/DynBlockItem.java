package dev.rtai.content;

import net.minecraft.network.chat.Component;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.Block;

public class DynBlockItem extends BlockItem {
    public final int slot;

    public DynBlockItem(int slot, Block block, Properties p) {
        super(block, p);
        this.slot = slot;
    }

    @Override
    public Component getName(ItemStack stack) {
        Content.Def d = Content.slot("block", slot);
        return Component.literal(d == null ? "Empty AI block " + slot : d.str("name", d.id));
    }
}
