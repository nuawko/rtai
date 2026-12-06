package dev.rtai.content;

import dev.rtai.script.Scripts;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.world.BossEvent;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.*;
import net.minecraft.world.entity.ai.control.*;
import net.minecraft.world.entity.ai.goal.*;
import net.minecraft.world.entity.ai.goal.target.*;
import net.minecraft.world.entity.ai.navigation.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.core.BlockPos;

public class DynMob extends PathfinderMob {
    private static final EntityDataAccessor<String> DEF = SynchedEntityData.defineId(DynMob.class, EntityDataSerializers.STRING);
    private int appliedVersion = -1;
    private boolean flying;
    private ServerBossEvent bossBar;

    public DynMob(EntityType<? extends DynMob> type, Level level) { super(type, level); }

    public static AttributeSupplier.Builder attributes() {
        return Mob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 20).add(Attributes.MOVEMENT_SPEED, 0.25)
                .add(Attributes.FLYING_SPEED, 0.4).add(Attributes.ATTACK_DAMAGE, 3)
                .add(Attributes.FOLLOW_RANGE, 32);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder b) {
        super.defineSynchedData(b);
        b.define(DEF, "");
    }

    public String getDefId() { return entityData.get(DEF); }

    public Content.Def def() {
        return (level().isClientSide ? Content.CLIENT : Content.SERVER).get("mob", getDefId());
    }

    public void setDef(String id) {
        entityData.set(DEF, id);
        appliedVersion = -1;
        applyDef();
        setHealth(getMaxHealth());
    }

    private void set(net.minecraft.core.Holder<Attribute> a, double v) {
        AttributeInstance i = getAttribute(a);
        if (i != null) i.setBaseValue(v);
    }

    private void applyDef() {
        Content.Def d = def();
        appliedVersion = (level().isClientSide ? Content.CLIENT : Content.SERVER).version;
        if (d == null) return;
        refreshDimensions();
        setCustomName(Component.literal(d.str("name", d.id)));
        if (level().isClientSide) return;
        set(Attributes.MAX_HEALTH, Math.max(1, Math.min(1024, d.num("health", 20))));
        set(Attributes.MOVEMENT_SPEED, d.num("speed", 0.25));
        set(Attributes.FLYING_SPEED, d.num("speed", 0.25) * 2);
        set(Attributes.ATTACK_DAMAGE, d.num("damage", 3));
        flying = d.flag("flying");
        setNoGravity(flying);
        moveControl = flying ? new FlyingMoveControl(this, 20, true) : new MoveControl(this);
        navigation = flying ? new FlyingPathNavigation(this, level()) : new GroundPathNavigation(this, level());
        goalSelector.removeAllGoals(g -> true);
        targetSelector.removeAllGoals(g -> true);
        String behavior = d.str("behavior", "passive");
        if (!flying) goalSelector.addGoal(0, new FloatGoal(this));
        if (behavior.equals("hostile") || behavior.equals("neutral")) {
            goalSelector.addGoal(2, new MeleeAttackGoal(this, 1.2, true));
            targetSelector.addGoal(1, new HurtByTargetGoal(this));
            if (behavior.equals("hostile"))
                targetSelector.addGoal(2, new NearestAttackableTargetGoal<>(this, Player.class, true));
        } else if (behavior.equals("passive")) {
            goalSelector.addGoal(1, new PanicGoal(this, 1.5));
        }
        if (behavior.equals("follow"))
            goalSelector.addGoal(3, new Goal() {
                @Override public boolean canUse() { return level().getNearestPlayer(DynMob.this, 24) != null; }
                @Override public void tick() {
                    Player p = level().getNearestPlayer(DynMob.this, 24);
                    if (p != null && distanceTo(p) > 3 && tickCount % 10 == 0) getNavigation().moveTo(p, 1.2);
                }
            });
        goalSelector.addGoal(6, flying ? new WaterAvoidingRandomFlyingGoal(this, 1.0) : new WaterAvoidingRandomStrollGoal(this, 1.0));
        goalSelector.addGoal(7, new LookAtPlayerGoal(this, Player.class, 10f));
        goalSelector.addGoal(8, new RandomLookAroundGoal(this));
        if (d.flag("boss")) {
            if (bossBar == null) bossBar = new ServerBossEvent(getDisplayName(), BossEvent.BossBarColor.PURPLE, BossEvent.BossBarOverlay.PROGRESS);
            bossBar.setName(getDisplayName());
            setPersistenceRequired();
        }
    }

    @Override
    public void tick() {
        super.tick();
        Content.Store store = level().isClientSide ? Content.CLIENT : Content.SERVER;
        if (appliedVersion != store.version) applyDef();
        if (!level().isClientSide) {
            if (bossBar != null) bossBar.setProgress(getHealth() / getMaxHealth());
            if (tickCount % 10 == 0 && isAlive()) Scripts.hook("mob", getDefId(), "onTick", this);
        }
    }

    @Override
    protected EntityDimensions getDefaultDimensions(Pose pose) {
        // called from the super constructor before synced data exists
        if (entityData == null) return super.getDefaultDimensions(pose);
        Content.Def d = def();
        if (d == null) return super.getDefaultDimensions(pose);
        float w = (float) Math.max(0.2, Math.min(8, d.num("width", 0.8)));
        float h = (float) Math.max(0.2, Math.min(12, d.num("tall", 1.2)));
        return EntityDimensions.scalable(w, h).withEyeHeight(h * 0.85f);
    }

    @Override
    public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        if (DEF.equals(key)) appliedVersion = -1;
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        boolean r = super.hurt(source, amount);
        if (r && !level().isClientSide) Scripts.hook("mob", getDefId(), "onHurt", this, source.getEntity(), amount);
        return r;
    }

    @Override
    public void die(DamageSource source) {
        super.die(source);
        if (level().isClientSide) return;
        Content.Def d = def();
        if (d != null && d.data.has("drops"))
            spawnAtLocation(Lookup.stack(d.str("drops", ""), (int) d.num("dropCount", 1)));
        if (d != null) for (net.minecraft.world.item.ItemStack s : Lookup.loot(d.data.get("loot"), random)) spawnAtLocation(s);
        Scripts.hook("mob", getDefId(), "onDeath", this, source.getEntity());
    }

    @Override
    public net.minecraft.world.entity.LivingEntity getControllingPassenger() {
        return getFirstPassenger() instanceof Player p ? p : null;
    }

    @Override
    public void travel(net.minecraft.world.phys.Vec3 input) {
        Content.Def d = def();
        if (isAlive() && d != null && d.flag("rideable") && getControllingPassenger() instanceof Player rider) {
            setYRot(rider.getYRot());
            yRotO = getYRot();
            setXRot(rider.getXRot() * 0.5f);
            setRot(getYRot(), getXRot());
            yBodyRot = getYRot();
            yHeadRot = yBodyRot;
            float side = rider.xxa * 0.5f, fwd = rider.zza;
            if (fwd <= 0) fwd *= 0.25f;
            setSpeed((float) getAttributeValue(Attributes.MOVEMENT_SPEED) * 1.4f);
            super.travel(new net.minecraft.world.phys.Vec3(side, 0, fwd));
            if (flying) {
                double vy = rider.isShiftKeyDown() ? -0.3 : (fwd > 0 ? -rider.getXRot() / 90.0 * 0.5 : 0);
                setDeltaMovement(getDeltaMovement().x, vy, getDeltaMovement().z);
            }
            return;
        }
        super.travel(input);
    }

    @Override
    protected InteractionResult mobInteract(Player player, InteractionHand hand) {
        Content.Def dd = def();
        if (hand == InteractionHand.MAIN_HAND && dd != null && dd.flag("rideable") && !isVehicle() && player.getMainHandItem().isEmpty()) {
            if (!level().isClientSide) player.startRiding(this);
            return InteractionResult.sidedSuccess(level().isClientSide);
        }
        if (hand == InteractionHand.MAIN_HAND && player instanceof ServerPlayer && Scripts.has("mob", getDefId(), "onInteract")) {
            Scripts.hook("mob", getDefId(), "onInteract", this, player);
            return InteractionResult.SUCCESS;
        }
        return super.mobInteract(player, hand);
    }

    @Override
    public boolean causeFallDamage(float dist, float mult, DamageSource src) {
        return !flying && super.causeFallDamage(dist, mult, src);
    }

    @Override
    public boolean removeWhenFarAway(double dist) {
        Content.Def d = def();
        return d != null && d.str("behavior", "").equals("hostile") && !d.flag("boss");
    }

    @Override
    public void startSeenByPlayer(ServerPlayer p) {
        super.startSeenByPlayer(p);
        if (bossBar != null) bossBar.addPlayer(p);
    }

    @Override
    public void stopSeenByPlayer(ServerPlayer p) {
        super.stopSeenByPlayer(p);
        if (bossBar != null) bossBar.removePlayer(p);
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
        appliedVersion = -1;
    }
}
