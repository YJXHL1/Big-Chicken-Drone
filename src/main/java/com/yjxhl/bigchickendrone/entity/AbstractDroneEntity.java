/*
 * Big Chicken Drone (大鸡无人机) — original mod source code.
 * Copyright (C) 2026 YJXHL
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.yjxhl.bigchickendrone.entity;

import com.yjxhl.bigchickendrone.Config;
import com.yjxhl.bigchickendrone.ModItems;
import com.yjxhl.bigchickendrone.item.DroneRemoteControl;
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
import net.minecraft.sounds.SoundEvent;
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
import java.util.Arrays;
import java.util.Locale;
import java.util.UUID;

public abstract class AbstractDroneEntity extends Mob implements FlyingAnimal {
    // --- Synched state (client HUD / camera reads these) ---
    private static final EntityDataAccessor<Integer> DAMAGE = SynchedEntityData.defineId(AbstractDroneEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> BATTERY = SynchedEntityData.defineId(AbstractDroneEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> CRASHED = SynchedEntityData.defineId(AbstractDroneEntity.class, EntityDataSerializers.BOOLEAN);
    /** True after a solid collision cut power: the drone falls under gravity until impact. */
    private static final EntityDataAccessor<Boolean> FALLING = SynchedEntityData.defineId(AbstractDroneEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Integer> AVOIDANCE = SynchedEntityData.defineId(AbstractDroneEntity.class, EntityDataSerializers.INT);
    /** Effective O4 link range in blocks, synced so the client HUD shows the server's value. */
    private static final EntityDataAccessor<Float> LINK_RANGE = SynchedEntityData.defineId(AbstractDroneEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Integer> FLIGHT_MODE = SynchedEntityData.defineId(AbstractDroneEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> APAS_MODE = SynchedEntityData.defineId(AbstractDroneEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> LINK_SIGNAL = SynchedEntityData.defineId(AbstractDroneEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> LINK_BAND = SynchedEntityData.defineId(AbstractDroneEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> LINK_INTERFERENCE = SynchedEntityData.defineId(AbstractDroneEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> LINK_STATUS = SynchedEntityData.defineId(AbstractDroneEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> LINK_FLAGS = SynchedEntityData.defineId(AbstractDroneEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> RTH_REASON = SynchedEntityData.defineId(AbstractDroneEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> RTH_PHASE = SynchedEntityData.defineId(AbstractDroneEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Float> RTH_ALTITUDE = SynchedEntityData.defineId(AbstractDroneEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> RTH_SURFACE_Y = SynchedEntityData.defineId(AbstractDroneEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Integer> LANDING_PROTECT = SynchedEntityData.defineId(AbstractDroneEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> AUTO_MODE = SynchedEntityData.defineId(AbstractDroneEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Float> AUTO_PITCH = SynchedEntityData.defineId(AbstractDroneEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Integer> AUTO_PROGRESS = SynchedEntityData.defineId(AbstractDroneEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> WAYPOINT_COUNT = SynchedEntityData.defineId(AbstractDroneEntity.class, EntityDataSerializers.INT);
    /** Predicted remaining flight time in seconds at the current flight mode. */
    private static final EntityDataAccessor<Integer> PREDICTED_FLIGHT_SECONDS = SynchedEntityData.defineId(AbstractDroneEntity.class, EntityDataSerializers.INT);
    /** Seconds of battery budget needed to return home and land (with reserves). */
    private static final EntityDataAccessor<Integer> PREDICTED_RTH_SECONDS = SynchedEntityData.defineId(AbstractDroneEntity.class, EntityDataSerializers.INT);
    /** Seconds of battery budget needed to descend and land at the current position (with reserves). */
    private static final EntityDataAccessor<Integer> PREDICTED_LAND_SECONDS = SynchedEntityData.defineId(AbstractDroneEntity.class, EntityDataSerializers.INT);

    public static final float AUTO_PITCH_MANUAL = 999f;
    /** Consecutive ticks of lost control signal before the failsafe return-to-home triggers. */
    public static final int FAILSAFE_LOST_TICKS = 40;
    /** Healthy link but no valid control update for this many ticks degrades to hover, not RTH. */
    public static final int CONTROL_STALE_TICKS = 60;
    /** Battery percentage at or below which auto return-to-home starts. */
    public static final int LOW_BATTERY_RTH = 20;
    /** Consecutive ticks of holding only the descend key before automatic landing starts. */
    public static final int LAND_HOLD_TRIGGER_TICKS = 20;
    /**
     * Hold-descend landing only arms when the drone is within this many blocks above the
     * landing surface below. Higher up, holding descend is ordinary manual descent.
     */
    public static final double LANDING_TRIGGER_MAX_AGL = 2.0;
    /** Descent assist speed (blocks per tick) while the hold-descend trigger is charging near the ground. */
    public static final double LANDING_CHARGE_DESCENT_SPEED = 0.01;
    /** Damage applied on touchdown after a collision-triggered fall: base plus height-scaled damage. */
    public static final int FALL_MIN_DAMAGE = 10;
    public static final double FALL_DAMAGE_PER_BLOCK = 12.0;
    /** Gravity (blocks/tick^2) and terminal speed for an uncontrolled collision fall. */
    public static final double FALL_GRAVITY = 0.05;
    public static final double FALL_TERMINAL_VELOCITY = 1.0;

    protected int flightTime;
    protected float maxSpeed;
    protected int cameraQuality;
    /** All series have APAS; this flag selects the more capable envelope. */
    protected boolean hasObstacleAvoidance = true;

    private final RadioLink radio = new RadioLink();
    private final FlightAutomation automation = new FlightAutomation(this);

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
    private boolean predictionReady;
    private Vec3 apasDirection = Vec3.ZERO;
    private int controlLossTicks;
    private int descendHoldTicks;
    private boolean lowBatteryRthTriggered;
    private int waterContactTicks;
    private double fallStartY;
    /** Non-persistent chunk ticket state (see {@link DroneChunkLoader}). */
    private int chunkTicketRadius = -1;
    private long chunkTicketChunk = Long.MIN_VALUE;

    public enum FlightMode {
        CINE(0.5f), NORMAL(1.0f), SPORT(1.4f);
        private final float speedMultiplier;
        FlightMode(float speedMultiplier) { this.speedMultiplier = speedMultiplier; }
        public float speedMultiplier() { return speedMultiplier; }
        public String translationKey() { return "flightmode.bigchickendrone." + name().toLowerCase(Locale.ROOT); }
        public static FlightMode byId(int id) {
            FlightMode[] values = values();
            return values[Mth.clamp(id, 0, values.length - 1)];
        }
    }

    public enum ApasMode {
        OFF, BRAKE, BYPASS;
        public String translationKey() { return "apasmode.bigchickendrone." + name().toLowerCase(Locale.ROOT); }
        public static ApasMode byId(int id) {
            ApasMode[] values = values();
            return values[Mth.clamp(id, 0, values.length - 1)];
        }
    }

    public enum RthReason {
        NONE, USER, LOW_BATTERY, SIGNAL_LOST, LANDING;
        public String translationKey() { return "rthreason.bigchickendrone." + name().toLowerCase(Locale.ROOT); }
        public static RthReason byId(int id) {
            RthReason[] values = values();
            return values[Mth.clamp(id, 0, values.length - 1)];
        }
    }

    public enum RthPhase {
        NONE, ASCEND, CRUISE, DESCEND, LANDING_HOLD, LANDED;
        public static RthPhase byId(int id) {
            RthPhase[] values = values();
            return values[Mth.clamp(id, 0, values.length - 1)];
        }
    }

    public enum LandingProtection {
        NONE, WATER, UNEVEN;
        public static LandingProtection byId(int id) {
            LandingProtection[] values = values();
            return values[Mth.clamp(id, 0, values.length - 1)];
        }
    }

    /** DJI-style battery colour zones derived from the endurance forecast. */
    public enum BatteryTier {
        GREEN, YELLOW, RED;
        public String translationKey() { return "hud.bigchickendrone.battery_tier_" + name().toLowerCase(Locale.ROOT); }
    }

    public enum AutoMode {
        NONE, TRACK_FOLLOW, TRACK_ORBIT, TRACK_ZOOM_IN, TRACK_ZOOM_OUT,
        POI_ORBIT, WAYPOINT_MISSION, QUICK_DRONIE, QUICK_PULLBACK, QUICK_ORBIT, QUICK_HELIX, CRUISE;
        public String translationKey() { return "auto.bigchickendrone." + name().toLowerCase(Locale.ROOT); }
        public boolean isTrack() {
            return this == TRACK_FOLLOW || this == TRACK_ORBIT || this == TRACK_ZOOM_IN || this == TRACK_ZOOM_OUT;
        }
        public boolean isQuickShot() {
            return this == QUICK_DRONIE || this == QUICK_PULLBACK || this == QUICK_ORBIT || this == QUICK_HELIX;
        }
        public boolean usesAutoCamera() {
            return this != NONE && this != CRUISE;
        }
        public static AutoMode byId(int id) {
            AutoMode[] values = values();
            return values[Mth.clamp(id, 0, values.length - 1)];
        }
    }

    public abstract DroneSeries getSeries();
    public abstract ItemStack getDroneItemStack();

    public enum DroneSeries { SPARROW_MINI, KESTREL_AIR, EAGLE_MAVIC }

    public static AttributeSupplier.Builder createDroneAttributes() {
        return Mob.createMobAttributes().add(Attributes.MAX_HEALTH, 20)
                .add(Attributes.FLYING_SPEED, 0.4).add(Attributes.MOVEMENT_SPEED, 0.3);
    }

    protected AbstractDroneEntity(EntityType<? extends Mob> entityType, Level level) {
        super(entityType, level);
        this.moveControl = new FlyingMoveControl(this, 20, true);
        this.setNoGravity(true);
        this.homePos = this.blockPosition();
        // Mob lazily enables the 128-block wildlife despawn rule; drones are persistent equipment.
        this.setPersistenceRequired();
    }

    @Override
    protected void defineSynchedData() {
        super.defineSynchedData();
        this.entityData.define(DAMAGE, 0);
        this.entityData.define(BATTERY, 100);
        this.entityData.define(CRASHED, false);
        this.entityData.define(FALLING, false);
        this.entityData.define(AVOIDANCE, 0);
        this.entityData.define(LINK_RANGE, (float) defaultO4Range());
        this.entityData.define(FLIGHT_MODE, FlightMode.NORMAL.ordinal());
        this.entityData.define(APAS_MODE, ApasMode.BYPASS.ordinal());
        this.entityData.define(LINK_SIGNAL, 100);
        this.entityData.define(LINK_BAND, RadioLink.BAND_58);
        this.entityData.define(LINK_INTERFERENCE, 0);
        this.entityData.define(LINK_STATUS, RadioLink.STATUS_NORMAL);
        this.entityData.define(LINK_FLAGS, 0);
        this.entityData.define(RTH_REASON, RthReason.NONE.ordinal());
        this.entityData.define(RTH_PHASE, RthPhase.NONE.ordinal());
        this.entityData.define(RTH_ALTITUDE, 0f);
        this.entityData.define(RTH_SURFACE_Y, 0f);
        this.entityData.define(LANDING_PROTECT, LandingProtection.NONE.ordinal());
        this.entityData.define(AUTO_MODE, AutoMode.NONE.ordinal());
        this.entityData.define(AUTO_PITCH, AUTO_PITCH_MANUAL);
        this.entityData.define(AUTO_PROGRESS, 0);
        this.entityData.define(WAYPOINT_COUNT, 0);
        this.entityData.define(PREDICTED_FLIGHT_SECONDS, 0);
        this.entityData.define(PREDICTED_RTH_SECONDS, 0);
        this.entityData.define(PREDICTED_LAND_SECONDS, 0);
        // The drone is a real colliding entity (blocks stop it and cause damage). It still must not
        // push the pilot: canCollideWith / isPushable / push keep player interaction one-way.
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
            ServerPlayer pilot = findPilot();
            if (this.tickCount % 5 == 0) {
                radio.tick(this, pilot, this.tickCount / 5);
                syncLinkRange();
            }
            if (isCrashed()) {
                if (getDamageLevel() >= 100) setAvoidanceState(0);
            } else if (isFalling()) {
                // Uncontrolled descent after a solid contact. travel() applies gravity and settles
                // the landing impact; remote input, RTH and intelligent modes cannot intervene.
            } else {
                // Priority 1: lost remote link or unreachable pilot -> failsafe RTH after 40 ticks.
                // Priority 2: live link but no valid control updates for 60 ticks -> hover in place.
                tickFailsafe(pilot);
                if (!isCrashed()) {
                    tickDescendLanding(pilot);
                    updateFlightMotion(pilot);
                    drainFlightBattery();
                    checkLowBatteryRth(pilot);
                }
            }
            if (!predictionReady || this.tickCount % 10 == 0) {
                predictionReady = true;
                updateBatteryPrediction();
            }
            if (this.tickCount % 100 == 0) syncLinkRange();
            DroneChunkLoader.tick(this);
        } else {
            spawnClientEffects();
        }
    }

    @Nullable
    private ServerPlayer findPilot() {
        if (this.level().getServer() == null) return null;
        if (controllerId != null) {
            ServerPlayer controlled = this.level().getServer().getPlayerList().getPlayer(controllerId);
            if (controlled != null && controlled.level() == this.level() && !controlled.isSpectator()) return controlled;
        }
        for (ServerPlayer player : this.level().getServer().getPlayerList().getPlayers()) {
            if (player.level() != this.level()) continue;
            ItemStack remote = DroneRemoteControl.findHeldRemote(player);
            if (!remote.isEmpty() && this.getUUID().equals(DroneRemoteControl.getPairedDroneId(remote))) return player;
        }
        return null;
    }

    /** Outcome of the single flight-control watchdog that owns both failsafe RTH and stale-input hover. */
    public enum ControlWatchdog { NONE, HOVER, RETURN_HOME }

    /**
     * Single source of truth for the control lifecycle:
     * <ul>
     *   <li>pilot unreachable or video/control link lost: count ticks and trigger signal-loss RTH at
     *       {@link #FAILSAFE_LOST_TICKS}; this always wins over the stale-input hover below.</li>
     *   <li>link healthy but no valid control update for more than {@link #CONTROL_STALE_TICKS}:
     *       hover in place and release the sticks (don't trigger RTH).</li>
     * </ul>
     */
    public static ControlWatchdog evaluateControlWatchdog(boolean pilotReachable, boolean linkLost,
                                                          int ticksSinceControl, int lostTicks) {
        if (!pilotReachable || linkLost) {
            return lostTicks >= FAILSAFE_LOST_TICKS ? ControlWatchdog.RETURN_HOME : ControlWatchdog.NONE;
        }
        return ticksSinceControl > CONTROL_STALE_TICKS ? ControlWatchdog.HOVER : ControlWatchdog.NONE;
    }

    /** Control-loss failsafe: link loss or an unreachable pilot triggers RTH after 40 ticks. */
    private void tickFailsafe(@Nullable ServerPlayer pilot) {
        if (controllerId == null || automation.isRthActive()) {
            controlLossTicks = 0;
            return;
        }
        boolean reachable = pilot != null && pilot.level() == this.level() && !pilot.isSpectator() && pilot.isAlive()
                && horizontalDistanceToSqr(pilot) <= getControlRange() * getControlRange();
        boolean linkLost = getLinkStatus() == RadioLink.STATUS_LOST;
        if (reachable && !linkLost) {
            controlLossTicks = 0;
            if (evaluateControlWatchdog(true, false, this.tickCount - lastControlTick, 0)
                    == ControlWatchdog.HOVER) {
                stopFlying();
            }
            return;
        }
        controlLossTicks++;
        if (evaluateControlWatchdog(false, linkLost, this.tickCount - lastControlTick, controlLossTicks)
                == ControlWatchdog.RETURN_HOME) {
            startReturnHome(RthReason.SIGNAL_LOST, pilot);
        }
    }

    private void checkLowBatteryRth(@Nullable ServerPlayer pilot) {
        if (getBatteryLevel() > LOW_BATTERY_RTH) {
            lowBatteryRthTriggered = false;
            return;
        }
        if (lowBatteryRthTriggered || automation.isRthActive() || automation.isLanded()) return;
        boolean flying = controllerId != null || hasNavigationTarget || automation.isAutoActive();
        if (!flying) return;
        lowBatteryRthTriggered = true;
        startReturnHome(RthReason.LOW_BATTERY, pilot);
    }

    /** Starts return-to-home (user, low battery or signal-loss failsafe). */
    public boolean startReturnHome(RthReason reason, @Nullable ServerPlayer pilot) {
        if (isCrashed() || getBatteryLevel() <= 0) return false;
        controllerId = null;
        inputMask = 0;
        hasNavigationTarget = false;
        controlLossTicks = 0;
        descendHoldTicks = 0;
        if (!automation.startRth(reason)) return false;
        if (this.level() instanceof ServerLevel server) DroneChunkLoader.update(server, this);
        if (pilot != null) {
            String key = switch (reason) {
                case LOW_BATTERY -> "message.bigchickendrone.rth_low_battery";
                case SIGNAL_LOST -> "message.bigchickendrone.rth_signal_lost";
                case USER -> "message.bigchickendrone.returning";
                default -> "message.bigchickendrone.returning";
            };
            pilot.displayClientMessage(Component.translatable(key), false);
        }
        return true;
    }

    /**
     * Holding only the descend key starts an automatic landing at the current position, but
     * only inside the near-ground window: the drone must be airborne and at most
     * {@link #LANDING_TRIGGER_MAX_AGL} blocks above the landing surface below, and the key must
     * stay held for {@link #LAND_HOLD_TRIGGER_TICKS}. While charging, descent is slowed so the
     * 1-second hold does not slam the drone into the ground before the trigger fires. The landing
     * reuses the return-to-home descent/landing-protection state machine so normal ground is a
     * landing surface, not an obstacle.
     */
    private void tickDescendLanding(@Nullable ServerPlayer pilot) {
        boolean holdingDescendOnly = controllerId != null && (inputMask & 32) != 0 && (inputMask & ~32) == 0;
        if (!holdingDescendOnly) {
            descendHoldTicks = 0;
            return;
        }
        // "Above ground": not already in an automatic landing state and no automatic task running.
        boolean aboveGround = !automation.isLanded()
                && !automation.isRthActive() && !automation.isAutoActive();
        boolean pilotReady = canReceivePilotInput(pilot);
        if (!aboveGround || !pilotReady) {
            descendHoldTicks = 0;
            return;
        }
        double heightAboveGround = heightAboveLandingSurface();
        if (!isInLandingTriggerWindow(heightAboveGround)) {
            // Too high above the ground (or resting on it): holding descend stays manual descent.
            descendHoldTicks = 0;
            return;
        }
        descendHoldTicks++;
        if (shouldStartDescendLanding(holdingDescendOnly, aboveGround, pilotReady, heightAboveGround, descendHoldTicks)) {
            descendHoldTicks = 0;
            startLanding(pilot);
        }
    }

    /**
     * Height in blocks from the drone down to the landing surface directly below it (center column).
     * Only the few blocks under the drone are scanned; a surface farther away returns
     * {@link Double#POSITIVE_INFINITY} because it is well outside the 2-block trigger window.
     */
    public double heightAboveLandingSurface() {
        int start = Mth.floor(getY() + 0.2);
        int minY = Math.max(level().getMinBuildHeight(), start - 8);
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos(Mth.floor(getX()), 0, Mth.floor(getZ()));
        for (int y = start; y >= minY; y--) {
            cursor.setY(y);
            net.minecraft.world.level.block.state.BlockState state = level().getBlockState(cursor);
            if (!state.getFluidState().isEmpty()) {
                double top = y + Math.max(0.2, state.getFluidState().getOwnHeight());
                return getY() - top;
            }
            if (!state.getCollisionShape(level(), cursor).isEmpty() || state.blocksMotion()) {
                return getY() - (y + 1.0);
            }
        }
        return Double.POSITIVE_INFINITY;
    }

    /** True only inside the near-ground window: at or just above the surface, at most 2 blocks up. */
    public static boolean isInLandingTriggerWindow(double heightAboveGround) {
        return heightAboveGround > 0.05 && heightAboveGround <= LANDING_TRIGGER_MAX_AGL + 1.0E-3;
    }

    /** Pure decision rule for the hold-descend trigger, kept testable without a live client. */
    public static boolean shouldStartDescendLanding(boolean holdingDescendOnly, boolean aboveGround,
                                                    boolean pilotReady, double heightAboveGround, int holdTicks) {
        return holdingDescendOnly && aboveGround && pilotReady
                && isInLandingTriggerWindow(heightAboveGround)
                && holdTicks >= LAND_HOLD_TRIGGER_TICKS;
    }

    /** True when the pilot is alive, in this level, within control range and the radio link works. */
    private boolean canReceivePilotInput(@Nullable ServerPlayer pilot) {
        return pilot != null && pilot.level() == this.level() && !pilot.isSpectator() && pilot.isAlive()
                && horizontalDistanceToSqr(pilot) <= getControlRange() * getControlRange()
                && getLinkStatus() != RadioLink.STATUS_LOST;
    }

    /** Starts an automatic landing straight down at the drone's current position. */
    public boolean startLanding(@Nullable ServerPlayer pilot) {
        if (isCrashed() || getBatteryLevel() <= 0) return false;
        if (automation.isRthActive() || automation.isAutoActive()) return false;
        controllerId = null;
        inputMask = 0;
        hasNavigationTarget = false;
        controlLossTicks = 0;
        descendHoldTicks = 0;
        if (!automation.startLanding()) return false;
        if (this.level() instanceof ServerLevel server) DroneChunkLoader.update(server, this);
        if (pilot != null) {
            pilot.displayClientMessage(Component.translatable("message.bigchickendrone.landing_started"), true);
        }
        return true;
    }

    private void updateFlightMotion(@Nullable ServerPlayer pilot) {
        Vec3 requested = Vec3.ZERO;
        Vec3 targetDirection = Vec3.ZERO;
        boolean autonomous = false;
        boolean automationDriving = false;
        if (automation.isRthActive()) {
            requested = automation.tickRth(pilot);
            automationDriving = true;
        } else if (automation.isAutoActive()) {
            requested = automation.tickAuto(pilot);
            automationDriving = true;
        } else if (controllerId != null) {
            boolean reachable = canReceivePilotInput(pilot);
            if (reachable) {
                double radians = Math.toRadians(controlYaw);
                Vec3 forward = new Vec3(-Math.sin(radians), 0, Math.cos(radians));
                Vec3 right = new Vec3(-Math.cos(radians), 0, -Math.sin(radians));
                requested = forward.scale(((inputMask & 1) != 0 ? 1 : 0) - ((inputMask & 2) != 0 ? 1 : 0))
                        .add(right.scale(((inputMask & 8) != 0 ? 1 : 0) - ((inputMask & 4) != 0 ? 1 : 0)));
                requested = requested.add(0, ((inputMask & 16) != 0 ? 1 : 0) - ((inputMask & 32) != 0 ? 1 : 0), 0);
                if (requested.lengthSqr() > 1) requested = requested.normalize();
                requested = requested.scale(autoSpeed());
                if (descendHoldTicks > 0) {
                    // Hold-descend landing is charging within 2 blocks of the ground: slow the
                    // manual descent so the 1-second hold finishes above the surface, not in it.
                    requested = new Vec3(0, -LANDING_CHARGE_DESCENT_SPEED, 0);
                    Vec3 current = getDeltaMovement();
                    if (current.y < -LANDING_CHARGE_DESCENT_SPEED) {
                        setDeltaMovement(current.x * 0.5, -LANDING_CHARGE_DESCENT_SPEED, current.z * 0.5);
                    }
                }
                targetDirection = requested;
                this.setYRot(controlYaw);
                this.yBodyRot = controlYaw;
                this.yHeadRot = controlYaw;
            }
        } else if (hasNavigationTarget) {
            Vec3 offset = navigationTarget.subtract(this.position());
            double distance = offset.length();
            if (distance < 1.0) {
                hasNavigationTarget = false;
                setAvoidanceState(1);
            } else {
                targetDirection = offset.normalize();
                requested = targetDirection.scale(maxSpeed * 0.2 * Math.min(1, distance / 3)
                        * getFlightMode().speedMultiplier());
            }
        }
        if (automationDriving) {
            autonomous = true;
            if (requested.lengthSqr() > 1.0E-8) targetDirection = requested.normalize();
        }

        if (requested.lengthSqr() > 1.0E-6 && getBatteryLevel() > 0) {
            // During RTH descent/landing-hold the landing-protection evaluator already owns the
            // vertical profile. APAS would otherwise see the ground as an obstacle and steer the
            // descending drone back upward, preventing it from ever touching down.
            boolean landingAssist = automation.isRthActive()
                    && (automation.rthPhase() == RthPhase.DESCEND
                    || automation.rthPhase() == RthPhase.LANDING_HOLD);
            Vec3 steered = landingAssist ? requested : ApasNavigator.steer(this, requested, targetDirection);
            if (automation.isRthActive()) automation.faceTravelPath(steered);
            this.setDeltaMovement(this.getDeltaMovement().lerp(steered, autonomous ? 0.28 : 0.2));
            if (getAvoidanceState() == 3 && Config.APAS_PARTICLES.get()
                    && this.level() instanceof ServerLevel server && this.tickCount % 5 == 0) {
                server.sendParticles(ParticleTypes.ELECTRIC_SPARK, getX(), getY() + 0.25, getZ(), 1, 0.2, 0.1, 0.2, 0);
            }
        } else {
            if (!hasNavigationTarget && !automationDriving) setAvoidanceState(controllerId == null ? 0 : 1);
            else if (automationDriving && getAvoidanceState() == 3) setAvoidanceState(1);
            this.setDeltaMovement(this.getDeltaMovement().scale(0.78));
        }
    }

    private void drainFlightBattery() {
        if (!hasActiveFlight()) return;
        if (automation.isLanded()) return;
        int ticksPerPercent = Math.max(20, flightTime * 20 / 100);
        batteryAccumulator += getFlightMode() == FlightMode.SPORT ? 2 : 1;
        if (batteryAccumulator >= ticksPerPercent) {
            batteryAccumulator -= ticksPerPercent;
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
        } else if (isFalling()) {
            Vec3 before = this.getDeltaMovement();
            Vec3 fall = new Vec3(before.x * 0.98,
                    Math.max(before.y - FALL_GRAVITY, -FALL_TERMINAL_VELOCITY), before.z * 0.98);
            this.setDeltaMovement(fall);
            this.move(MoverType.SELF, fall);
            if (!this.level().isClientSide) handleFallingContact(fall);
        } else if (this.isEffectiveAi() || this.level().isClientSide) {
            Vec3 before = this.getDeltaMovement();
            boolean groundedBefore = this.onGround();
            this.move(MoverType.SELF, before);
            if (!this.level().isClientSide && !isCrashed()) handleBlockAndFluidContact(before, groundedBefore);
        }
        this.calculateEntityAnimation(false);
    }

    /**
     * Real block/water interaction. Any solid contact cuts thrust immediately and lets the drone
     * fall under gravity like a real aircraft; water or lava ends the flight at once. Controlled
     * automatic landings (RTH descent / hold-descend) are excluded because touching the ground
     * there is the intended touchdown, not a collision.
     */
    private void handleBlockAndFluidContact(Vec3 before, boolean groundedBefore) {
        if (isCrashed() || isFalling()) return;
        if (isInWater() || isInLava()) {
            if (++waterContactTicks >= 2) {
                applyCollisionDamage(100f, blockPosition());
                crashDrone();
                if (this.level() instanceof ServerLevel server) {
                    server.sendParticles(ParticleTypes.SPLASH, getX(), getY() + 0.15, getZ(), 14, 0.25, 0.1, 0.25, 0.06);
                }
                this.playSound(SoundEvents.GENERIC_SPLASH, 0.9f, 0.8f);
                return;
            }
        } else {
            waterContactTicks = 0;
        }
        boolean controlledLanding = automation.isRthActive()
                && (automation.rthPhase() == RthPhase.DESCEND || automation.rthPhase() == RthPhase.LANDING_HOLD);
        if (automation.isLanded() || controlledLanding) return;
        double horizontalSpeed = Math.hypot(before.x, before.z);
        boolean hitHorizontal = horizontalCollision && horizontalSpeed > 0.01;
        boolean hitCeiling = verticalCollision && before.y > 0.01;
        // Taking off from the ground must never count as a crash: only a floor hit while airborne does.
        boolean hitFloor = verticalCollision && before.y < -0.005 && !groundedBefore;
        if (hitHorizontal || hitCeiling || hitFloor) beginFall();
    }

    /** Solid contact cuts power and drops the aircraft; the final damage depends on fall height. */
    private void beginFall() {
        if (isCrashed() || isFalling()) return;
        controllerId = null;
        inputMask = 0;
        hasNavigationTarget = false;
        controlLossTicks = 0;
        descendHoldTicks = 0;
        automation.resetAll();
        setAvoidanceState(0);
        fallStartY = getY();
        setFalling(true);
        Vec3 velocity = getDeltaMovement();
        setDeltaMovement(velocity.x * 0.2, Math.min(velocity.y, 0.0), velocity.z * 0.2);
        if (this.level() instanceof ServerLevel server) {
            server.sendParticles(ParticleTypes.CRIT, getX(), getY(), getZ(), 6, 0.15, 0.1, 0.15, 0.03);
            server.playSound(null, this, SoundEvents.ANVIL_LAND, SoundSource.NEUTRAL, 0.45f, 1.8f);
        }
    }

    private void handleFallingContact(Vec3 before) {
        if (!isFalling()) return;
        if (isInWater() || isInLava()) {
            applyCollisionDamage(100f, blockPosition());
            crashDrone();
            if (this.level() instanceof ServerLevel server) {
                server.sendParticles(ParticleTypes.SPLASH, getX(), getY() + 0.15, getZ(), 14, 0.25, 0.1, 0.25, 0.06);
            }
            this.playSound(SoundEvents.GENERIC_SPLASH, 0.9f, 0.8f);
            return;
        }
        if (horizontalCollision) this.setDeltaMovement(0, Math.min(before.y, 0), 0);
        if (this.onGround() || (verticalCollision && before.y < 0)) completeFall();
    }

    /** Touchdown after a fall: set damage from the drop height, then leave the drone grounded. */
    private void completeFall() {
        if (!isFalling()) return;
        double dropHeight = Math.max(0.0, fallStartY - getY());
        setFalling(false);
        int fallDamage = fallDamageForHeight(dropHeight);
        setDamageLevel(Math.max(getDamageLevel(), fallDamage));
        if (!isCrashed()) setCrashed(true);
        if (this.level() instanceof ServerLevel server) {
            server.sendParticles(ParticleTypes.POOF, getX(), getY(), getZ(), 12, 0.25, 0.1, 0.25, 0.03);
            server.playSound(null, this, SoundEvents.ANVIL_LAND, SoundSource.NEUTRAL, 0.5f, 1.1f);
        }
    }

    /**
     * Damage percentage for a collision-triggered fall of the given height in blocks.
     * Low drops only dent the airframe; falls of about 8 blocks destroy it completely.
     */
    public static int fallDamageForHeight(double fallHeight) {
        double height = Math.max(0.0, fallHeight);
        return (int) Math.min(100, Math.round(FALL_MIN_DAMAGE + height * FALL_DAMAGE_PER_BLOCK));
    }

    public void setController(UUID pilot, int mask, float yaw) {
        if (isCrashed() || isFalling() || getBatteryLevel() <= 0) return;
        // While the radio link is fully lost, pilot packets cannot reach the aircraft.
        if (getLinkStatus() == RadioLink.STATUS_LOST && !automation.isRthActive()) return;
        if (automation.isRthActive()) {
            if (automation.rthReason() == RthReason.LANDING) {
                // Auto landing continues while the pilot keeps holding descend (or releases
                // everything); any other stick input cancels it and takes over manually.
                if ((mask & ~32) == 0) return;
                automation.cancelRth();
            } else {
                if (automation.rthReason() != RthReason.USER) return; // failsafe / low-battery RTH ignores sticks
                if (mask == 0) return;
                automation.cancelRth();
            }
        } else if (automation.isAutoActive()) {
            if (mask == 0) return;
            automation.stopAutoInternal();
        }
        if (automation.isLanded()) {
            // A landed drone ignores empty input and descend-only input; ascend or a direction lifts off.
            if ((mask & ~32) == 0) return;
            automation.clearLanded();
        }
        if ((mask & 32) == 0) this.descendHoldTicks = 0;
        if (mask != 0) hasNavigationTarget = false;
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
        this.controlLossTicks = 0;
        this.descendHoldTicks = 0;
        this.automation.resetAll();
        this.setAvoidanceState(0);
        releaseChunkTicket();
    }

    public boolean isUnderControl() { return controllerId != null; }
    /** True while the aircraft is flying under manual, legacy-target or intelligent control. */
    public boolean hasActiveFlight() {
        return controllerId != null || hasNavigationTarget || automation.isRthActive() || automation.isAutoActive()
                || isFalling();
    }
    public boolean isAutomationActive() { return automation.isAnyActive(); }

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

    /** Movement speed of the current flight mode (Cine / Normal / Sport). */
    public double autoSpeed() {
        return maxSpeed * 0.22 * getFlightMode().speedMultiplier();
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

    /** Legacy straight-line target used by tests and simple scripted flight. */
    public void setFlightTarget(double x, double y, double z) {
        if (isCrashed()) return;
        this.controllerId = null;
        this.inputMask = 0;
        this.automation.resetAll();
        this.navigationTarget = new Vec3(x, y, z);
        this.hasNavigationTarget = true;
    }

    public void returnTo(Vec3 target) {
        if (!isCrashed() && getBatteryLevel() > 0) {
            setFlightTarget(target.x, target.y, target.z);
            this.level().playSound(null, this, SoundEvents.NOTE_BLOCK_PLING.value(), SoundSource.NEUTRAL, 0.5f, 1.5f);
        }
    }

    /** User return-home key: start an automatic return, or cancel it when already returning. */
    public void returnHome() {
        if (isCrashed() || getBatteryLevel() <= 0) return;
        if (automation.isRthActive()) {
            automation.cancelRth();
            this.setDeltaMovement(this.getDeltaMovement().scale(0.4));
            this.level().playSound(null, this, SoundEvents.NOTE_BLOCK_PLING.value(), SoundSource.NEUTRAL, 0.5f, 0.7f);
            return;
        }
        startReturnHome(RthReason.USER, findPilot());
    }

    public void setHomePos(BlockPos pos) {
        this.homePos = pos;
        if (!this.level().isClientSide && this.isAddedToWorld()) updateBatteryPrediction();
    }
    @Nullable public BlockPos getHomePos() { return homePos; }
    /**
     * True while an RTH or hold-descend landing flow is active. The automated return itself runs on
     * the server, so the HUD and camera also accept the synced RTH phase: the client copy of the
     * entity never executes automation.startRth and would otherwise never see RTH at all.
     */
    public boolean isReturningHome() {
        RthPhase phase = getRthPhase();
        return automation.isRthActive() || phase == RthPhase.ASCEND || phase == RthPhase.CRUISE
                || phase == RthPhase.DESCEND || phase == RthPhase.LANDING_HOLD;
    }
    public boolean isLandingHold() { return automation.isWaitingForLandingDecision(); }
    public boolean isFollowing() { return automation.isAutoActive() || hasNavigationTarget; }
    public void stopFollowing() { stopFlying(); }

    // ------------------------------------------------------------------ Mode / settings / commands

    public FlightMode getFlightMode() { return FlightMode.byId(this.entityData.get(FLIGHT_MODE)); }
    public void setFlightMode(FlightMode mode) {
        this.entityData.set(FLIGHT_MODE, mode.ordinal());
        if (!this.level().isClientSide) {
            playAutomationSound(SoundEvents.NOTE_BLOCK_HAT, 0.6f, 1.4f);
            if (this.isAddedToWorld()) updateBatteryPrediction();
        }
    }
    public FlightMode cycleFlightMode() {
        FlightMode next = FlightMode.byId((getFlightMode().ordinal() + 1) % FlightMode.values().length);
        setFlightMode(next);
        return next;
    }

    public ApasMode getApasMode() { return ApasMode.byId(this.entityData.get(APAS_MODE)); }
    public void setApasMode(ApasMode mode) { this.entityData.set(APAS_MODE, mode.ordinal()); }

    public RadioLink getRadio() { return radio; }
    public FlightAutomation getAutomation() { return automation; }

    public void setLinkState(int signal, int band, int interference, int status, int flags) {
        this.entityData.set(LINK_SIGNAL, Mth.clamp(signal, 0, 100));
        this.entityData.set(LINK_BAND, band);
        this.entityData.set(LINK_INTERFERENCE, Mth.clamp(interference, 0, 100));
        this.entityData.set(LINK_STATUS, status);
        this.entityData.set(LINK_FLAGS, flags);
    }

    public int getLinkSignal() { return this.entityData.get(LINK_SIGNAL); }
    public int getLinkBand() { return this.entityData.get(LINK_BAND); }
    public int getLinkInterference() { return this.entityData.get(LINK_INTERFERENCE); }
    public int getLinkStatus() { return this.entityData.get(LINK_STATUS); }
    public int getLinkFlags() { return this.entityData.get(LINK_FLAGS); }
    public boolean isVideoLinkLost() { return getLinkStatus() == RadioLink.STATUS_LOST; }
    public boolean isLinkWeak() { return getLinkStatus() == RadioLink.STATUS_WEAK; }

    public RthReason getRthReason() { return RthReason.byId(this.entityData.get(RTH_REASON)); }
    public RthPhase getRthPhase() { return RthPhase.byId(this.entityData.get(RTH_PHASE)); }
    public float getRthAltitude() { return this.entityData.get(RTH_ALTITUDE); }
    public float getRthSurfaceY() { return this.entityData.get(RTH_SURFACE_Y); }
    public LandingProtection getLandingProtection() { return LandingProtection.byId(this.entityData.get(LANDING_PROTECT)); }
    public AutoMode getAutoMode() { return AutoMode.byId(this.entityData.get(AUTO_MODE)); }
    public float getAutoPitch() { return this.entityData.get(AUTO_PITCH); }
    public int getAutoProgress() { return this.entityData.get(AUTO_PROGRESS); }
    public int getWaypointCount() { return this.entityData.get(WAYPOINT_COUNT); }
    /** True when the gimbal/yaw is driven by RTH or an intelligent flight mode. */
    public boolean hasAutoCamera() {
        return isReturningHome() || getAutoMode().usesAutoCamera();
    }

    public void setRthReason(RthReason reason) { this.entityData.set(RTH_REASON, reason.ordinal()); }
    public void setRthPhase(RthPhase phase) { this.entityData.set(RTH_PHASE, phase.ordinal()); }
    public void setRthAltitude(float altitude) { this.entityData.set(RTH_ALTITUDE, altitude); }
    public void setRthSurfaceY(float y) { this.entityData.set(RTH_SURFACE_Y, y); }
    public void setLandingProtect(LandingProtection protection) { this.entityData.set(LANDING_PROTECT, protection.ordinal()); }
    public void setAutoMode(AutoMode mode) { this.entityData.set(AUTO_MODE, mode.ordinal()); }
    public void setAutoPitch(float pitch) { this.entityData.set(AUTO_PITCH, pitch); }
    public void setAutoProgress(int progress) { this.entityData.set(AUTO_PROGRESS, progress); }
    public void setWaypointCount(int count) { this.entityData.set(WAYPOINT_COUNT, count); }

    public void setAutoYaw(float yaw) {
        this.setYRot(yaw);
        this.yRotO = yaw;
        this.yBodyRot = yaw;
        this.yBodyRotO = yaw;
        this.yHeadRot = yaw;
        this.yHeadRotO = yaw;
    }

    public void playAutomationSound(net.minecraft.core.Holder<SoundEvent> sound, float volume, float pitch) {
        this.level().playSound(null, this, sound.value(), SoundSource.NEUTRAL, volume, pitch);
    }

    /** Called by the automation when the drone touches down gently at home. */
    public void onAutomationLanded() {
        this.controllerId = null;
        this.inputMask = 0;
        this.hasNavigationTarget = false;
        this.controlLossTicks = 0;
        this.descendHoldTicks = 0;
        releaseChunkTicket();
    }

    @Nullable
    public Component handleCommand(ServerPlayer pilot, int command, double x, double y, double z) {
        return automation.handleCommand(pilot, command, x, y, z);
    }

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
        float resistance = getApasMode() == ApasMode.OFF ? 1.0f : 0.7f;
        setDamageLevel(getDamageLevel() + Math.max(1, Math.round(impactForce * resistance)));
        if (this.level() instanceof ServerLevel server) {
            server.sendParticles(ParticleTypes.SMOKE, getX(), getY(), getZ(), 5, 0.15, 0.1, 0.15, 0.02);
            if (impactForce > 3.0f) {
                server.playSound(null, this, SoundEvents.ANVIL_LAND, SoundSource.NEUTRAL, 0.35f, 1.6f);
            }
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
        tag.putInt("FlightMode", getFlightMode().ordinal());
        tag.putInt("ApasMode", getApasMode().ordinal());
        tag.put("Automation", automation.save());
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
        if (tag.contains("FlightMode")) setFlightMode(FlightMode.byId(tag.getInt("FlightMode")));
        if (tag.contains("ApasMode")) setApasMode(ApasMode.byId(tag.getInt("ApasMode")));
        if (tag.contains("Automation")) automation.load(tag.getCompound("Automation"));
        setCrashed(tag.getBoolean("IsCrashed") || getBatteryLevel() <= 0 || getDamageLevel() >= 100);
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putInt("DamageLevel", getDamageLevel());
        tag.putBoolean("IsCrashed", isCrashed());
        tag.putBoolean("IsFalling", isFalling());
        tag.putDouble("FallStartY", fallStartY);
        tag.putLong("CrashTime", crashTime);
        tag.putInt("BatteryLevel", getBatteryLevel());
        tag.putInt("FlightMode", getFlightMode().ordinal());
        tag.putInt("ApasMode", getApasMode().ordinal());
        tag.put("Automation", automation.save());
        if (ownerId != null) tag.putUUID("Owner", ownerId);
        if (homePos != null) tag.putLong("HomePos", homePos.asLong());
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        setBatteryLevel(tag.contains("BatteryLevel") ? tag.getInt("BatteryLevel") : 100);
        setDamageLevel(tag.getInt("DamageLevel"));
        setCrashed(tag.getBoolean("IsCrashed") || getBatteryLevel() <= 0 || getDamageLevel() >= 100);
        fallStartY = tag.getDouble("FallStartY");
        if (tag.getBoolean("IsFalling") && !isCrashed()) setFalling(true);
        crashTime = tag.getLong("CrashTime");
        if (tag.contains("FlightMode")) setFlightMode(FlightMode.byId(tag.getInt("FlightMode")));
        if (tag.contains("ApasMode")) setApasMode(ApasMode.byId(tag.getInt("ApasMode")));
        if (tag.contains("Automation")) automation.load(tag.getCompound("Automation"));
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
        if (value) setFalling(false);
        this.setNoGravity(!value && !isFalling());
        if (value) {
            crashTime = this.level().getGameTime();
            stopFlying();
        } else {
            // Leaving the crashed state must drop the gravity residual left by the crashed fall.
            // Otherwise the very next flight tick sees a floor collision and drops the drone again,
            // so a repaired drone could never take off.
            this.setDeltaMovement(Vec3.ZERO);
            this.fallDistance = 0.0F;
            this.waterContactTicks = 0;
            this.fallStartY = getY();
        }
    }

    public void setBatteryLevel(int value) {
        this.entityData.set(BATTERY, Mth.clamp(value, 0, 100));
        if (!this.level().isClientSide) {
            if (value <= 0) crashDueToBattery();
            if (this.isAddedToWorld()) updateBatteryPrediction();
        }
    }

    /** Recomputes the DJI-style endurance forecast and syncs it to the client HUD. */
    public void updateBatteryPrediction() {
        if (this.level().isClientSide) return;
        if (isCrashed() || getBatteryLevel() <= 0) {
            this.entityData.set(PREDICTED_FLIGHT_SECONDS, 0);
            this.entityData.set(PREDICTED_RTH_SECONDS, 0);
            this.entityData.set(PREDICTED_LAND_SECONDS, 0);
            return;
        }
        BlockPos home = homePos != null ? homePos : blockPosition();
        BatteryForecast.Estimate estimate = BatteryForecast.estimate(this.level(), this.position(), home,
                flightTime, autoSpeed(), getFlightMode(), getBatteryLevel());
        this.entityData.set(PREDICTED_FLIGHT_SECONDS, estimate.flightSeconds());
        this.entityData.set(PREDICTED_RTH_SECONDS, estimate.rthSeconds());
        this.entityData.set(PREDICTED_LAND_SECONDS, estimate.landSeconds());
    }

    public int getPredictedFlightSeconds() { return this.entityData.get(PREDICTED_FLIGHT_SECONDS); }
    public int getRthNeedSeconds() { return this.entityData.get(PREDICTED_RTH_SECONDS); }
    public int getLandNeedSeconds() { return this.entityData.get(PREDICTED_LAND_SECONDS); }

    /** Green = ample endurance, yellow = only enough to return home, red = only enough to land now. */
    public BatteryTier getBatteryTier() {
        if (isCrashed() || getBatteryLevel() <= 0) return BatteryTier.RED;
        int remaining = getPredictedFlightSeconds();
        if (remaining <= 0) return BatteryTier.GREEN; // not predicted yet
        if (remaining <= getLandNeedSeconds()) return BatteryTier.RED;
        if (remaining <= getRthNeedSeconds() || getBatteryLevel() <= LOW_BATTERY_RTH) return BatteryTier.YELLOW;
        return BatteryTier.GREEN;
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
        if (amount > 0 && getBatteryLevel() > LOW_BATTERY_RTH + 5) lowBatteryRthTriggered = false;
        if (getBatteryLevel() > 0 && getDamageLevel() < 100 && isCrashed()) setCrashed(false);
    }

    public int getDamageLevel() { return this.entityData.get(DAMAGE); }
    public boolean isCrashed() { return this.entityData.get(CRASHED); }
    public boolean isFalling() { return this.entityData.get(FALLING); }
    public void setFalling(boolean value) { this.entityData.set(FALLING, value); }
    public int getBatteryLevel() { return this.entityData.get(BATTERY); }
    public int getAvoidanceState() { return this.entityData.get(AVOIDANCE); }
    public void setAvoidanceState(int state) { this.entityData.set(AVOIDANCE, state); }
    public int getFlightTime() { return flightTime; }
    public float getMaxSpeed() { return maxSpeed; }
    public int getCameraQuality() { return cameraQuality; }
    public boolean hasObstacleAvoidance() { return getApasMode() != ApasMode.OFF; }

    @Override public boolean isNoGravity() { return !isCrashed() && !isFalling(); }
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
