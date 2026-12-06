package dev.rtai.content;

import dev.rtai.script.Scripts;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.ThrowableProjectile;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;

public class DynProjectile extends ThrowableProjectile {
    private static final EntityDataAccessor<String> DEF = SynchedEntityData.defineId(DynProjectile.class, EntityDataSerializers.STRING);

    public DynProjectile(EntityType<? extends DynProjectile> type, Level level) { super(type, level); }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder b) { b.define(DEF, ""); }

    public String getDefId() { return entityData.get(DEF); }
    public void setDef(String id) { entityData.set(DEF, id); }

    public Content.Def def() {
        return (level().isClientSide ? Content.CLIENT : Content.SERVER).get("projectile", getDefId());
    }

    @Override
    protected double getDefaultGravity() {
        Content.Def d = def();
        return d == null ? 0.03 : d.num("gravity", 0.03);
    }

    @Override
    public void tick() {
        super.tick();
        if (level().isClientSide) return;
        Content.Def d = def();
        if (d == null || tickCount > d.num("life", 100)) {
            discard();
            return;
        }
        if (d.data.has("trail") && level() instanceof ServerLevel sl)
            try {
                var type = net.minecraft.core.registries.BuiltInRegistries.PARTICLE_TYPE.get(
                        net.minecraft.resources.ResourceLocation.parse(d.str("trail", "minecraft:flame")));
                if (type instanceof net.minecraft.core.particles.SimpleParticleType s)
                    sl.sendParticles(s, getX(), getY(), getZ(), 2, 0.05, 0.05, 0.05, 0.0);
            } catch (RuntimeException ignored) {
                sl.sendParticles(ParticleTypes.FLAME, getX(), getY(), getZ(), 1, 0, 0, 0, 0);
            }
        if (tickCount % 2 == 0) Scripts.hook("projectile", d.id, "onTick", this);
    }

    @Override
    protected void onHitEntity(EntityHitResult r) {
        super.onHitEntity(r);
        if (level().isClientSide) return;
        Content.Def d = def();
        if (d == null) return;
        if (r.getEntity() == getOwner()) return;
        double dmg = d.num("damage", 0);
        if (dmg > 0 && r.getEntity() instanceof LivingEntity le) le.hurt(damageSources().thrown(this, getOwner()), (float) dmg);
        Scripts.hook("projectile", d.id, "onHit", this, r.getEntity(), getOwner());
        if (!d.flag("pierce")) discard();
    }

    @Override
    protected void onHitBlock(BlockHitResult r) {
        super.onHitBlock(r);
        if (level().isClientSide) return;
        Content.Def d = def();
        if (d == null) return;
        Scripts.hook("projectile", d.id, "onHitBlock", this, r.getBlockPos(), getOwner());
        discard();
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putString("rtaiDef", getDefId());
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        entityData.set(DEF, tag.getString("rtaiDef"));
    }
}
