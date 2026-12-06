package dev.rtai.content;

import dev.rtai.script.Scripts;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import java.util.List;

public class DynItem extends Item {
    public final int slot;

    public DynItem(int slot, Properties p) {
        super(p);
        this.slot = slot;
    }

    private Content.Def def() { return Content.slot("item", slot); }

    @Override
    public Component getName(ItemStack stack) {
        Content.Def d = def();
        return Component.literal(d == null ? "Empty AI slot " + slot : d.str("name", d.id));
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext ctx, List<Component> lines, TooltipFlag flag) {
        Content.Def d = def();
        if (d != null && d.data.has("lore")) lines.add(Component.literal("§7" + d.str("lore", "")));
    }

    @Override
    public int getMaxStackSize(ItemStack stack) {
        Content.Def d = def();
        return d == null ? 64 : (int) Math.max(1, Math.min(99, d.num("maxStack", 64)));
    }

    @Override
    public float getDestroySpeed(ItemStack stack, BlockState state) {
        Content.Def d = def();
        return d == null ? 1f : (float) d.num("miningSpeed", 1);
    }

    @Override
    public boolean isCorrectToolForDrops(ItemStack stack, BlockState state) {
        Content.Def d = def();
        return d != null && d.num("miningSpeed", 1) >= 6;
    }

    @Override
    public boolean isFoil(ItemStack stack) {
        Content.Def d = def();
        return d != null && d.flag("glint");
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        Content.Def d = def();
        if (d == null) return InteractionResultHolder.pass(stack);
        if (player instanceof ServerPlayer sp) {
            Scripts.hook("item", d.id, "onUse", sp, stack);
            int cd = (int) d.num("cooldown", 0);
            if (cd > 0) sp.getCooldowns().addCooldown(this, cd);
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
    }

    @Override
    public InteractionResult useOn(UseOnContext ctx) {
        Content.Def d = def();
        if (d == null || !Scripts.has("item", d.id, "onUseBlock")) return InteractionResult.PASS;
        if (ctx.getPlayer() instanceof ServerPlayer sp) Scripts.hook("item", d.id, "onUseBlock", sp, ctx.getClickedPos(), ctx.getClickedFace());
        return InteractionResult.sidedSuccess(ctx.getLevel().isClientSide);
    }

    @Override
    public boolean hurtEnemy(ItemStack stack, LivingEntity target, LivingEntity attacker) {
        Content.Def d = def();
        if (d != null && !attacker.level().isClientSide) Scripts.hook("item", d.id, "onHit", attacker, target);
        return true;
    }

    @Override
    public void inventoryTick(ItemStack stack, Level level, Entity entity, int slotId, boolean selected) {
        Content.Def d = def();
        if (d != null && selected && !level.isClientSide && level.getGameTime() % 10 == 0)
            Scripts.hook("item", d.id, "onHeldTick", entity, stack);
    }
}
