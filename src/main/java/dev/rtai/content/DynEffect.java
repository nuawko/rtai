package dev.rtai.content;

import dev.rtai.script.Scripts;
import net.minecraft.network.chat.Component;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.entity.LivingEntity;

/** Pre-registered status effect slot whose name, colour and behaviour come from a runtime definition. */
public class DynEffect extends MobEffect {
    public final int slot;

    public DynEffect(int slot) {
        super(MobEffectCategory.NEUTRAL, 0x9b59b6);
        this.slot = slot;
    }

    private Content.Def def() { return Content.slot("effect", slot); }

    @Override
    public Component getDisplayName() {
        Content.Def d = def();
        return Component.literal(d == null ? "AI effect " + slot : d.str("name", d.id));
    }

    @Override
    public int getColor() {
        Content.Def d = def();
        try {
            return d == null ? 0x9b59b6 : Integer.parseInt(d.str("color", "#9b59b6").replace("#", ""), 16) & 0xffffff;
        } catch (NumberFormatException e) {
            return 0x9b59b6;
        }
    }

    @Override
    public MobEffectCategory getCategory() {
        Content.Def d = def();
        return d != null && d.flag("harmful") ? MobEffectCategory.HARMFUL : MobEffectCategory.BENEFICIAL;
    }

    @Override
    public boolean shouldApplyEffectTickThisTick(int duration, int amplifier) {
        Content.Def d = def();
        int every = d == null ? 20 : (int) Math.max(1, d.num("every", 20));
        return duration % every == 0;
    }

    @Override
    public boolean applyEffectTick(LivingEntity entity, int amplifier) {
        Content.Def d = def();
        if (d != null && !entity.level().isClientSide) Scripts.hook("effect", d.id, "onTick", entity, amplifier);
        return true;
    }
}
