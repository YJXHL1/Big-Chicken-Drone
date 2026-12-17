package com.example.examplemod.entity;

import com.example.examplemod.ModItems;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

public class AirSeriesDrone extends AbstractDroneEntity {
    private static final EntityDataAccessor<Integer> SCAN_TICKS = SynchedEntityData.defineId(AirSeriesDrone.class, EntityDataSerializers.INT);

    public AirSeriesDrone(EntityType<? extends Mob> entityType, Level level) {
        super(entityType, level);
        this.flightTime = 1800;
        this.maxSpeed = 0.6f;
        this.cameraQuality = 2000;
        this.hasObstacleAvoidance = true;
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Mob.createMobAttributes().add(Attributes.MAX_HEALTH, 25)
                .add(Attributes.FLYING_SPEED, 0.6).add(Attributes.MOVEMENT_SPEED, 0.4).add(Attributes.ARMOR, 4);
    }

    @Override
    protected void defineSynchedData() {
        super.defineSynchedData();
        this.entityData.define(SCAN_TICKS, 0);
    }

    @Override public DroneSeries getSeries() { return DroneSeries.KESTREL_AIR; }

    @Override
    public ItemStack getDroneItemStack() {
        ItemStack stack = new ItemStack(ModItems.AIR_DRONE_ITEM.get());
        writeStateToStack(stack);
        return stack;
    }

    @Override
    public void performSpecialAbility() {
        if (isCrashed() || getBatteryLevel() < 20 || this.level().isClientSide) return;
        chargeBattery(-20);
        this.entityData.set(SCAN_TICKS, 400);
        for (LivingEntity entity : this.level().getEntitiesOfClass(LivingEntity.class, getBoundingBox().inflate(24),
                entity -> entity != this)) {
            entity.addEffect(new MobEffectInstance(MobEffects.GLOWING, 300));
        }
        for (Player player : this.level().getEntitiesOfClass(Player.class, getBoundingBox().inflate(24))) {
            player.addEffect(new MobEffectInstance(MobEffects.NIGHT_VISION, 400, 0, false, false));
        }
        this.playSound(SoundEvents.BEACON_ACTIVATE, 1, 1);
    }

    @Override
    public void tick() {
        super.tick();
        int remaining = this.entityData.get(SCAN_TICKS);
        if (remaining <= 0) return;
        if (!this.level().isClientSide) {
            this.entityData.set(SCAN_TICKS, Math.max(0, remaining - 1));
        }
        if (this.level().isClientSide && this.tickCount % 4 == 0) {
            double angle = Math.toRadians(this.tickCount * 12);
            this.level().addParticle(ParticleTypes.ELECTRIC_SPARK, getX() + Math.cos(angle) * 3,
                    getY() + 0.3, getZ() + Math.sin(angle) * 3, 0, 0.05, 0);
        }
    }

    public boolean isScanning() { return this.entityData.get(SCAN_TICKS) > 0; }

    @Override public void addAdditionalSaveData(CompoundTag tag) { super.addAdditionalSaveData(tag); tag.putInt("ScanTicks", this.entityData.get(SCAN_TICKS)); }
    @Override public void readAdditionalSaveData(CompoundTag tag) { super.readAdditionalSaveData(tag); this.entityData.set(SCAN_TICKS, tag.getInt("ScanTicks")); }
}
