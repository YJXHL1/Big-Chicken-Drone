package com.example.examplemod.entity;

import com.example.examplemod.Config;
import com.example.examplemod.ModItems;
import com.example.examplemod.item.DroneRemoteControl;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.control.FlyingMoveControl;
import net.minecraft.world.entity.ai.navigation.FlyingPathNavigation;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.entity.animal.FlyingAnimal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.network.NetworkHooks;

import javax.annotation.Nullable;
import java.util.UUID;

public abstract class AbstractDroneEntity extends Mob implements FlyingAnimal {
    private static final EntityDataAccessor<Integer> DAMAGE = SynchedEntityData.defineId(AbstractDroneEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> BATTERY = SynchedEntityData.defineId(AbstractDroneEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> CRASHED = SynchedEntityData.defineId(AbstractDroneEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Integer> AVOIDANCE = SynchedEntityData.defineId(AbstractDroneEntity.class, EntityDataSerializers.INT);
    /** Effective O4 link range in blocks, synced so the client HUD shows the server's value. */
    private static final EntityDataAccessor<Float> LINK_RANGE = SynchedEntityData.defineId(AbstractDroneEntity.class, EntityDataSerializers.FLOAT);

    protected int flightTime;
    protected float maxSpeed;
    protected int cameraQuality;
    /** All series have APAS; this flag selects the more capable envelope. */
    protected boolean hasObstacleAvoidance = true;

    @Nullable private UUID ownerId;
    @Nullable private UUID controllerId;
    @Nullable private BlockPos homePos;
    private int inputMask;
    private float controlYaw;
    private int lastControlTick = -1000;
    private boolean hasNavigationTarget;
    private Vec3 navigationTarget = Vec3.ZERO;
    private long crashTime;
    private int batteryAccumulator;
    private Vec3 apasDirection = Vec3.ZERO;
    /** Non-persistent chunk ticket state (see {@link DroneChunkLoader}). */
    private int chunkTicketRadius = -1;
    private long chunkTicketChunk = Long.MIN_VALUE;

    protected AbstractDroneEntity(EntityType<? extends Mob> entityType, Level level) {
        super(entityType, level);
        this.moveControl = new FlyingMoveControl(this, 20, true);
        this.setNoGravity(true);
        this.homePos = this.blockPosition();
        // Mob lazily enables the 128-block wildlife despawn rule; drones are persistent equipment.
        this.setPersistenceRequired();
    }

    public abstract DroneSeries getSeries();
    public abstract ItemStack getDroneItemStack();
    public abstract void performSpecialAbility();

    public enum DroneSeries { SPARROW_MINI, KESTREL_AIR, EAGLE_MAVIC }

    public static AttributeSupplier.Builder createDroneAttributes() {
        return Mob.createMobAttributes().add(Attributes.MAX_HEALTH, 20)
                .add(Attributes.FLYING_SPEED, 0.4).add(Attributes.MOVEMENT_SPEED, 0.3);
    }

    @Override
    protected void defineSynchedData() {
        super.defineSynchedData();
        this.entityData.define(DAMAGE, 0);
        this.entityData.define(BATTERY, 100);
        this.entityData.define(CRASHED, false);
        this.entityData.define(AVOIDANCE, 0);
        this.entityData.define(LINK_RANGE, (float) defaultO4Range());
        // Drones are physical with blocks, but must not push the operating player.
        this.noPhysics = true;
        // The drone camera can be hundreds of blocks from the pilot (O4 range); never cull the drone.
        this.noCulling = true;
    }

    /** Drones are persistent equipment, not wildlife: never apply Mob's 128-block despawn. */
    @Override
    public void checkDespawn() {
        this.noActionTime = 0;
    }

    @Override
    public boolean removeWhenFarAway(double distanceToClosestPlayer) {
        return false;
    }

    @Override
    public boolean requiresCustomPersistence() {
        return true;
    }

    @Override
    public void setPos(double x, double y, double z) {
        super.setPos(x, y, z);
        // Vanilla updates an entity's section before the next drone tick. Keep the
        // destination alive during that same position update instead of allowing a
        // fast cross-chunk move to unload the entity between two server ticks.
        if (!this.level().isClientSide && this.level() instanceof ServerLevel server
                && this.isAddedToWorld() && !this.isRemoved() && !this.isCrashed()) {
            DroneChunkLoader.update(server, this);
        }
    }

    @Override
    public void tick() {
        super.tick();
        if (!this.level().isClientSide) {
            if (controllerId != null && this.tickCount - lastControlTick > 60) {
                stopFlying();
            }
            if (isCrashed() && getDamageLevel() >= 100) {
                setAvoidanceState(0);
            } else if (!isCrashed()) {
                updateFlightMotion();
                drainFlightBattery();
            }
            if (this.tickCount % 100 == 0) syncLinkRange();
            DroneChunkLoader.tick(this);
        } else {
            spawnClientEffects();
        }
    }

    private void updateFlightMotion() {
        Vec3 requested = Vec3.ZERO;
        Vec3 targetDirection = Vec3.ZERO;
        if (controllerId != null) {
            ServerPlayer pilot = this.level().getServer() == null ? null : this.level().getServer().getPlayerList().getPlayer(controllerId);
            if (pilot == null || pilot.level() != this.level()
                    || horizontalDistanceToSqr(pilot) > getControlRange() * getControlRange()) {
                stopFlying();
                return;
            }
            double radians = Math.toRadians(controlYaw);
            Vec3 forward = new Vec3(-Math.sin(radians), 0, Math.cos(radians));
            Vec3 right = new Vec3(-Math.cos(radians), 0, -Math.sin(radians));
            requested = forward.scale(((inputMask & 1) != 0 ? 1 : 0) - ((inputMask & 2) != 0 ? 1 : 0))
                    .add(right.scale(((inputMask & 8) != 0 ? 1 : 0) - ((inputMask & 4) != 0 ? 1 : 0)));
            requested = requested.add(0, ((inputMask & 16) != 0 ? 1 : 0) - ((inputMask & 32) != 0 ? 1 : 0), 0);
            if (requested.lengthSqr() > 1) requested = requested.normalize();
            requested = requested.scale(maxSpeed * 0.22);
            targetDirection = requested;
            this.setYRot(controlYaw);
            this.yBodyRot = controlYaw;
        } else if (hasNavigationTarget) {
            Vec3 offset = navigationTarget.subtract(this.position());
            double distance = offset.length();
            if (distance < 1.0) {
                hasNavigationTarget = false;
                setAvoidanceState(1);
            } else {
                targetDirection = offset.normalize();
                requested = targetDirection.scale(maxSpeed * 0.2 * Math.min(1, distance / 3));
            }
        }

        if (requested.lengthSqr() > 1.0E-6 && getBatteryLevel() > 0) {
            Vec3 steered = ApasNavigator.steer(this, requested, targetDirection);
            this.setDeltaMovement(this.getDeltaMovement().lerp(steered, 0.2));
            if (getAvoidanceState() == 3 && Config.APAS_PARTICLES.get()
                    && this.level() instanceof ServerLevel server && this.tickCount % 5 == 0) {
                server.sendParticles(ParticleTypes.ELECTRIC_SPARK, getX(), getY() + 0.25, getZ(), 1, 0.2, 0.1, 0.2, 0);
            }
        } else {
            if (!hasNavigationTarget) setAvoidanceState(controllerId == null ? 0 : 1);
            this.setDeltaMovement(this.getDeltaMovement().scale(0.78));
        }
    }

    private void drainFlightBattery() {
        if (controllerId == null && !hasNavigationTarget) return;
        int ticksPerPercent = Math.max(20, flightTime * 20 / 100);
        if (++batteryAccumulator >= ticksPerPercent) {
            batteryAccumulator = 0;
            setBatteryLevel(getBatteryLevel() - 1);
        }
    }

    private void spawnClientEffects() {
        if (!isCrashed() && getAvoidanceState() == 3 && this.tickCount % 4 == 0) {
            this.level().addParticle(ParticleTypes.ELECTRIC_SPARK, getX(), getY() + 0.2, getZ(), 0, 0.02, 0);
        }
        if (getDamageLevel() > 30 && this.random.nextInt(100) < getDamageLevel() / 10) {
            this.level().addParticle(ParticleTypes.SMOKE, getX(), getY(), getZ(), 0, 0.04, 0);
        }
    }

    @Override
    public void travel(Vec3 travelVector) {
        if (isCrashed()) {
            super.travel(travelVector);
        } else if (this.isEffectiveAi() || this.level().isClientSide) {
            Vec3 before = this.getDeltaMovement();
            this.move(MoverType.SELF, before);
            if (!this.level().isClientSide && this.horizontalCollision && before.horizontalDistance() > 0.08) {
                applyCollisionDamage((float) (before.length() * 45), this.blockPosition());
                this.setDeltaMovement(0, before.y * 0.3, 0);
                stopFlying();
            }
        }
        this.calculateEntityAnimation(false);
    }

    public void setController(UUID pilot, int mask, float yaw) {
        if (isCrashed() || getBatteryLevel() <= 0) return;
        this.controllerId = pilot;
        this.inputMask = mask & 63;
        this.controlYaw = yaw;
        this.lastControlTick = this.tickCount;
        if (mask != 0 || !this.hasNavigationTarget) this.hasNavigationTarget = false;
        if (this.level() instanceof ServerLevel server) DroneChunkLoader.update(server, this);
    }

    public void stopFlying() {
        this.controllerId = null;
        this.inputMask = 0;
        this.hasNavigationTarget = false;
        this.setAvoidanceState(0);
        releaseChunkTicket();
    }

    public boolean isUnderControl() { return controllerId != null; }

    /** Published DJI O4/O4+ FCC range scaled to Minecraft blocks (1 km = 32 blocks). */
    public double defaultO4Range() {
        return switch (getSeries()) {
            case SPARROW_MINI -> Config.O4_MINI_KM * Config.O4_BLOCKS_PER_KM;
            case KESTREL_AIR -> Config.O4_AIR_KM * Config.O4_BLOCKS_PER_KM;
            case EAGLE_MAVIC -> Config.O4_MAVIC_KM * Config.O4_BLOCKS_PER_KM;
        };
    }

    /** Server-configured O4 range for this series (0 config = built-in default). */
    public double getO4Range() {
        return switch (getSeries()) {
            case SPARROW_MINI -> Config.o4MiniRange();
            case KESTREL_AIR -> Config.o4AirRange();
            case EAGLE_MAVIC -> Config.o4MavicRange();
        };
    }

    /** O4 is a horizontal radio/gameplay range; height must not consume the distance budget. */
    public double horizontalDistanceToSqr(Entity entity) {
        double dx = this.getX() - entity.getX();
        double dz = this.getZ() - entity.getZ();
        return dx * dx + dz * dz;
    }

    /** Effective remote-control / link distance: series O4 range, optionally capped by config. */
    public double getControlRange() {
        double range = getO4Range();
        double cap = Config.controlRangeCap();
        return cap > 0 ? Math.min(range, cap) : range;
    }

    /** Effective range as seen by the client (synced from the server). */
    public double getLinkRange() {
        return this.entityData.get(LINK_RANGE);
    }

    public void syncLinkRange() {
        if (!this.level().isClientSide) this.entityData.set(LINK_RANGE, (float) getControlRange());
    }

    public int chunkTicketRadius() { return chunkTicketRadius; }
    public long chunkTicketChunk() { return chunkTicketChunk; }
    public void setChunkTicket(int radius, long chunk) {
        this.chunkTicketRadius = radius;
        this.chunkTicketChunk = chunk;
    }

    private void releaseChunkTicket() {
        if (!this.level().isClientSide && this.level() instanceof ServerLevel server && chunkTicketRadius > 0) {
            DroneChunkLoader.release(server, this);
        }
    }

    public void setFlightTarget(double x, double y, double z) {
        if (isCrashed()) return;
        this.controllerId = null;
        this.inputMask = 0;
        this.navigationTarget = new Vec3(x, y, z);
        this.hasNavigationTarget = true;
    }

    public void returnTo(Vec3 target) {
        if (!isCrashed() && getBatteryLevel() > 0) {
            setFlightTarget(target.x, target.y, target.z);
            this.level().playSound(null, this, SoundEvents.NOTE_BLOCK_PLING.value(), SoundSource.NEUTRAL, 0.5f, 1.5f);
        }
    }

    public void returnHome() {
        if (homePos != null) returnTo(Vec3.atCenterOf(homePos).add(0, 2.5, 0));
    }

    public void setHomePos(BlockPos pos) { this.homePos = pos.immutable(); }
    public boolean isReturningHome() { return hasNavigationTarget; }
    public boolean isFollowing() { return hasNavigationTarget; }
    public void stopFollowing() { stopFlying(); }

    public Vec3 getApasDirection() { return apasDirection; }
    public void setApasDirection(Vec3 direction) { this.apasDirection = direction; }

    public double getObstacleDetectionRange() {
        return switch (getSeries()) {
            case SPARROW_MINI -> 2.8;
            case KESTREL_AIR -> 5.0;
            case EAGLE_MAVIC -> 6.5;
        };
    }

    public void applyCollisionDamage(float impactForce, BlockPos collisionPos) {
        if (isCrashed() || this.level().isClientSide) return;
        float resistance = hasObstacleAvoidance ? 0.55f : 1.0f;
        setDamageLevel(getDamageLevel() + Math.max(1, Math.round(impactForce * resistance)));
        if (this.level() instanceof ServerLevel server) {
            server.sendParticles(ParticleTypes.SMOKE, getX(), getY(), getZ(), 5, 0.15, 0.1, 0.15, 0.02);
        }
    }

    protected void crashDrone() {
        if (isCrashed()) return;
        setCrashed(true);
        if (this.level() instanceof ServerLevel server) {
            server.sendParticles(ParticleTypes.POOF, getX(), getY(), getZ(), 20, 0.25, 0.15, 0.25, 0.04);
            server.playSound(null, this, SoundEvents.ITEM_BREAK, SoundSource.NEUTRAL, 0.8f, 0.8f);
        }
    }

    protected void crashDueToBattery() { crashDrone(); }

    @Override
    protected InteractionResult mobInteract(Player player, InteractionHand hand) {
        if (hand != InteractionHand.MAIN_HAND) return InteractionResult.PASS;
        ItemStack stack = player.getItemInHand(hand);
        if (stack.getItem() instanceof DroneRemoteControl remote) {
            if (!this.level().isClientSide) {
                if (!canControl(player)) {
                    player.displayClientMessage(Component.translatable("message.bigchickendrone.not_owner"), true);
                    return InteractionResult.FAIL;
                }
                remote.pairWithDrone(stack, this);
                player.displayClientMessage(Component.translatable("message.bigchickendrone.paired",
                        Component.translatable(this.getType().getDescriptionId())), true);
            }
            return InteractionResult.sidedSuccess(this.level().isClientSide);
        }
        if (this.level().isClientSide) return InteractionResult.SUCCESS;

        if (stack.is(ModItems.DRONE_REPAIR_KIT.get()) || stack.is(ModItems.ADVANCED_REPAIR_KIT.get())) {
            int amount = stack.is(ModItems.ADVANCED_REPAIR_KIT.get()) ? 70 : 30;
            repair(amount);
            if (!player.isCreative()) stack.shrink(1);
            player.displayClientMessage(Component.translatable("message.bigchickendrone.repaired", getDamageLevel()), true);
            return InteractionResult.SUCCESS;
        }
        if (stack.is(ModItems.DRONE_BATTERY.get()) || stack.is(ModItems.ADVANCED_BATTERY.get())) {
            int amount = stack.is(ModItems.ADVANCED_BATTERY.get()) ? 100 : 50;
            chargeBattery(amount);
            if (!player.isCreative()) stack.shrink(1);
            player.displayClientMessage(Component.translatable("message.bigchickendrone.charged", getBatteryLevel()), true);
            return InteractionResult.SUCCESS;
        }
        if (stack.isEmpty() && canControl(player) && (player.isShiftKeyDown()
                || (isCrashed() && this.level().getGameTime() - crashTime >= 40))) {
            ItemStack droneItem = getDroneItemStack();
            if (player.getInventory().add(droneItem)) {
                this.discard();
                player.displayClientMessage(Component.translatable("message.bigchickendrone.recovered"), true);
            } else {
                player.displayClientMessage(Component.translatable("message.bigchickendrone.inventory_full"), true);
            }
            return InteractionResult.SUCCESS;
        }
        return InteractionResult.PASS;
    }

    public boolean canControl(Player player) {
        return ownerId == null || ownerId.equals(player.getUUID()) || player.hasPermissions(2);
    }

    public void setOwner(@Nullable UUID owner) { this.ownerId = owner; }
    @Nullable public UUID getOwner() { return ownerId; }

    public CompoundTag writeStateToStack(ItemStack stack) {
        CompoundTag tag = stack.getOrCreateTag();
        tag.putInt("DamageLevel", getDamageLevel());
        tag.putBoolean("IsCrashed", isCrashed());
        tag.putInt("BatteryLevel", getBatteryLevel());
        tag.putString("Series", getSeries().name());
        tag.putUUID("DroneUUID", getUUID());
        if (ownerId != null) tag.putUUID("Owner", ownerId);
        if (homePos != null) tag.putLong("HomePos", homePos.asLong());
        return tag;
    }

    public void restoreStateFromStack(CompoundTag tag) {
        setBatteryLevel(tag.contains("BatteryLevel") ? tag.getInt("BatteryLevel") : 100);
        setDamageLevel(tag.getInt("DamageLevel"));
        if (tag.hasUUID("DroneUUID")) setUUID(tag.getUUID("DroneUUID"));
        if (tag.hasUUID("Owner")) ownerId = tag.getUUID("Owner");
        if (tag.contains("HomePos")) homePos = BlockPos.of(tag.getLong("HomePos"));
        setCrashed(tag.getBoolean("IsCrashed") || getBatteryLevel() <= 0 || getDamageLevel() >= 100);
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putInt("DamageLevel", getDamageLevel());
        tag.putBoolean("IsCrashed", isCrashed());
        tag.putLong("CrashTime", crashTime);
        tag.putInt("BatteryLevel", getBatteryLevel());
        if (ownerId != null) tag.putUUID("Owner", ownerId);
        if (homePos != null) tag.putLong("HomePos", homePos.asLong());
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        setBatteryLevel(tag.contains("BatteryLevel") ? tag.getInt("BatteryLevel") : 100);
        setDamageLevel(tag.getInt("DamageLevel"));
        setCrashed(tag.getBoolean("IsCrashed") || getBatteryLevel() <= 0 || getDamageLevel() >= 100);
        crashTime = tag.getLong("CrashTime");
        if (tag.hasUUID("Owner")) ownerId = tag.getUUID("Owner");
        if (tag.contains("HomePos")) homePos = BlockPos.of(tag.getLong("HomePos"));
        stopFlying();
        syncLinkRange();
    }

    public void setDamageLevel(int value) {
        this.entityData.set(DAMAGE, Mth.clamp(value, 0, 100));
        if (value >= 100) crashDrone();
    }

    public void setCrashed(boolean value) {
        this.entityData.set(CRASHED, value);
        this.setNoGravity(!value);
        if (value) {
            crashTime = this.level().getGameTime();
            stopFlying();
        }
    }

    public void setBatteryLevel(int value) {
        this.entityData.set(BATTERY, Mth.clamp(value, 0, 100));
        if (value <= 0 && !this.level().isClientSide) crashDueToBattery();
    }

    public void repair(int amount) {
        setDamageLevel(getDamageLevel() - amount);
        setHealth(getMaxHealth() * (1 - getDamageLevel() / 100.0f));
        if (getDamageLevel() < 100 && getBatteryLevel() > 0 && isCrashed()) setCrashed(false);
        if (this.level() instanceof ServerLevel server) {
            server.sendParticles(ParticleTypes.HAPPY_VILLAGER, getX(), getY() + 0.2, getZ(), 10, 0.2, 0.2, 0.2, 0.1);
        }
    }

    public void chargeBattery(int amount) {
        setBatteryLevel(getBatteryLevel() + amount);
        if (getBatteryLevel() > 0 && getDamageLevel() < 100 && isCrashed()) setCrashed(false);
    }

    public int getDamageLevel() { return this.entityData.get(DAMAGE); }
    public boolean isCrashed() { return this.entityData.get(CRASHED); }
    public int getBatteryLevel() { return this.entityData.get(BATTERY); }
    public int getAvoidanceState() { return this.entityData.get(AVOIDANCE); }
    public void setAvoidanceState(int state) { this.entityData.set(AVOIDANCE, state); }
    public int getFlightTime() { return flightTime; }
    public float getMaxSpeed() { return maxSpeed; }
    public int getCameraQuality() { return cameraQuality; }
    public boolean hasObstacleAvoidance() { return true; }

    @Override public boolean isNoGravity() { return !isCrashed(); }
    @Override public boolean isFlying() { return !this.onGround() && !isCrashed(); }
    @Override public boolean causeFallDamage(float distance, float multiplier, DamageSource source) { return isCrashed() && super.causeFallDamage(distance, multiplier, source); }
    @Override public boolean isPushable() { return false; }
    @Override public void push(Entity entity) { }
    @Override public boolean canCollideWith(Entity entity) { return false; }
    @Override public boolean isPickable() { return true; }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        boolean hurt = super.hurt(source, amount);
        if (hurt && !this.level().isClientSide) {
            setDamageLevel(Math.round((1 - getHealth() / getMaxHealth()) * 100));
        }
        return hurt;
    }

    @Override
    protected void dropAllDeathLoot(DamageSource source) {
        if (!this.level().isClientSide) this.spawnAtLocation(getDroneItemStack());
    }

    @Override
    public void remove(net.minecraft.world.entity.Entity.RemovalReason reason) {
        releaseChunkTicket();
        super.remove(reason);
    }

    @Override
    protected PathNavigation createNavigation(Level level) {
        FlyingPathNavigation navigation = new FlyingPathNavigation(this, level);
        navigation.setCanOpenDoors(false);
        navigation.setCanFloat(true);
        navigation.setCanPassDoors(true);
        return navigation;
    }

    @Override
    public Packet<ClientGamePacketListener> getAddEntityPacket() { return NetworkHooks.getEntitySpawningPacket(this); }
}
