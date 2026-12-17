/*
 * Big Chicken Drone (大鸡无人机) — original mod source code.
 * Copyright (C) 2026 YJXHL
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.yjxhl.bigchickendrone.entity;

import com.yjxhl.bigchickendrone.ModNetwork;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.network.PacketDistributor;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Server-side DJI-style intelligent flight behaviours and automatic return-to-home.
 *
 * <p>All motion is expressed as a requested velocity for the drone's normal flight step, so the
 * collision-aware movement, APAS steering and chunk loading keep working unchanged.</p>
 */
public final class FlightAutomation {
    /** Metres above home used as the RTH cruise altitude when the drone is lower. */
    public static final double RTH_CLEARANCE = 12.0;
    /** Clearance kept above an unsuitable landing surface while waiting for the pilot. */
    public static final double LANDING_HOLD_CLEARANCE = 2.6;
    public static final int MAX_WAYPOINTS = 16;

    private final AbstractDroneEntity drone;

    // --- Return to home ---
    private boolean rthActive;
    private AbstractDroneEntity.RthReason rthReason = AbstractDroneEntity.RthReason.NONE;
    private AbstractDroneEntity.RthPhase rthPhase = AbstractDroneEntity.RthPhase.NONE;
    private double rthAltitude;
    /** Horizontal point the DESCEND / LANDING_HOLD phases fly down onto: home for RTH, current position for hold-descend landing. */
    private double landingX, landingZ;
    private int rthTicks;
    private int landHoldTicks;
    private AbstractDroneEntity.LandingProtection landingProtection = AbstractDroneEntity.LandingProtection.NONE;

    // --- Intelligent flight modes ---
    private AbstractDroneEntity.AutoMode autoMode = AbstractDroneEntity.AutoMode.NONE;
    private int autoTicks;
    @Nullable private UUID trackTargetId;
    private double orbitCenterX, orbitCenterY, orbitCenterZ;
    private double orbitRadius = 6.0;
    private double orbitHeight = 3.0;
    private double orbitAngle;
    private int orbitDirection = 1;
    private int quickDuration = 1;
    private double quickSubjectX, quickSubjectY, quickSubjectZ;

    // --- Cruise ---
    private Vec3 cruiseVelocity = Vec3.ZERO;
    private float cruiseYaw;

    // --- Waypoints ---
    private final List<Vec3> waypoints = new ArrayList<>();
    private int waypointIndex;
    private int waypointHover;
    private int waypointTravelTicks;
    private boolean waypointPhotoPending;

    public FlightAutomation(AbstractDroneEntity drone) {
        this.drone = drone;
    }

    // ------------------------------------------------------------------ queries

    public boolean isRthActive() { return rthActive; }
    public AbstractDroneEntity.RthReason rthReason() { return rthReason; }
    public AbstractDroneEntity.RthPhase rthPhase() { return rthPhase; }
    public boolean isLanded() { return rthPhase == AbstractDroneEntity.RthPhase.LANDED; }
    public boolean isWaitingForLandingDecision() { return rthActive && rthPhase == AbstractDroneEntity.RthPhase.LANDING_HOLD; }
    public AbstractDroneEntity.LandingProtection landingProtection() { return landingProtection; }
    public double rthAltitude() { return rthAltitude; }
    public boolean isAutoActive() { return autoMode != AbstractDroneEntity.AutoMode.NONE; }
    public AbstractDroneEntity.AutoMode autoMode() { return autoMode; }
    public int waypointCount() { return waypoints.size(); }
    public int waypointIndex() { return waypointIndex; }
    public boolean isAnyActive() { return rthActive || autoMode != AbstractDroneEntity.AutoMode.NONE || rthPhase == AbstractDroneEntity.RthPhase.LANDED; }
    public boolean isFlyingAutomation() { return rthActive || (autoMode != AbstractDroneEntity.AutoMode.NONE); }

    // ------------------------------------------------------------------ RTH

    public boolean startRth(AbstractDroneEntity.RthReason reason) {
        if (drone.isCrashed() || rthActive) return false;
        stopAutoInternal();
        rthReason = reason;
        rthActive = true;
        rthPhase = AbstractDroneEntity.RthPhase.ASCEND;
        rthTicks = 0;
        landHoldTicks = 0;
        landingProtection = AbstractDroneEntity.LandingProtection.NONE;
        BlockPos home = homePos();
        double homeY = home.getY();
        double top = drone.level().getMaxBuildHeight() - 8.0;
        rthAltitude = Math.min(top, Math.max(drone.getY() + 2.5, homeY + RTH_CLEARANCE));
        if (rthAltitude < drone.getY()) rthAltitude = Math.min(top, drone.getY());
        landingX = home.getX() + 0.5;
        landingZ = home.getZ() + 0.5;
        drone.setRthReason(reason);
        drone.setRthPhase(AbstractDroneEntity.RthPhase.ASCEND);
        drone.setRthAltitude((float) rthAltitude);
        drone.setRthSurfaceY((float) homeY);
        drone.setLandingProtect(AbstractDroneEntity.LandingProtection.NONE);
        drone.setAutoMode(AbstractDroneEntity.AutoMode.NONE);
        drone.setAutoProgress(0);
        drone.setAutoPitch(-20f);
        drone.playAutomationSound(SoundEvents.NOTE_BLOCK_PLING, 0.6f, 1.4f);
        return true;
    }

    /**
     * Starts an automatic landing at the drone's current horizontal position (hold-descend flow).
     * Starts directly in the descent phase; the same landing-surface evaluation and protection
     * hold as RTH decide whether the ground is a safe landing surface or an obstacle below.
     */
    public boolean startLanding() {
        if (drone.isCrashed() || rthActive) return false;
        stopAutoInternal();
        rthReason = AbstractDroneEntity.RthReason.LANDING;
        rthActive = true;
        rthPhase = AbstractDroneEntity.RthPhase.DESCEND;
        rthTicks = 0;
        landHoldTicks = 0;
        landingProtection = AbstractDroneEntity.LandingProtection.NONE;
        Vec3 pos = drone.position();
        landingX = pos.x;
        landingZ = pos.z;
        rthAltitude = pos.y;
        drone.setRthReason(rthReason);
        drone.setRthPhase(rthPhase);
        drone.setRthAltitude((float) pos.y);
        drone.setRthSurfaceY((float) pos.y);
        drone.setLandingProtect(AbstractDroneEntity.LandingProtection.NONE);
        drone.setAutoMode(AbstractDroneEntity.AutoMode.NONE);
        drone.setAutoProgress(0);
        drone.setAutoPitch(-90f);
        drone.playAutomationSound(SoundEvents.NOTE_BLOCK_PLING, 0.6f, 1.7f);
        return true;
    }

    public void cancelRth() {
        if (!rthActive && rthPhase == AbstractDroneEntity.RthPhase.NONE) return;
        rthActive = false;
        rthReason = AbstractDroneEntity.RthReason.NONE;
        rthPhase = AbstractDroneEntity.RthPhase.NONE;
        rthTicks = 0;
        landHoldTicks = 0;
        landingX = 0;
        landingZ = 0;
        landingProtection = AbstractDroneEntity.LandingProtection.NONE;
        drone.setRthReason(AbstractDroneEntity.RthReason.NONE);
        drone.setRthPhase(AbstractDroneEntity.RthPhase.NONE);
        drone.setLandingProtect(AbstractDroneEntity.LandingProtection.NONE);
        drone.setAutoPitch(999f);
    }

    public void clearLanded() {
        if (rthPhase != AbstractDroneEntity.RthPhase.LANDED) return;
        rthPhase = AbstractDroneEntity.RthPhase.NONE;
        drone.setRthPhase(AbstractDroneEntity.RthPhase.NONE);
        drone.setRthReason(AbstractDroneEntity.RthReason.NONE);
    }

    /** Cancels every automatic behaviour; keeps recorded waypoints. */
    public void resetAll() {
        cancelRth();
        stopAutoInternal();
        clearLanded();
        drone.setAutoPitch(999f);
    }

    private void setRthPhase(AbstractDroneEntity.RthPhase phase) {
        rthPhase = phase;
        drone.setRthPhase(phase);
    }

    /** Called from the drone flight step while RTH is active. Returns the requested velocity. */
    public Vec3 tickRth(ServerPlayer pilot) {
        rthTicks++;
        Vec3 pos = drone.position();
        BlockPos home = homePos();
        double hx = home.getX() + 0.5, hz = home.getZ() + 0.5, homeY = home.getY();

        if (rthPhase == AbstractDroneEntity.RthPhase.LANDED || rthPhase == AbstractDroneEntity.RthPhase.NONE) {
            return Vec3.ZERO;
        }
        if (rthPhase == AbstractDroneEntity.RthPhase.ASCEND) {
            if (pos.y < rthAltitude - 0.35 && rthTicks < 500) {
                double dx = hx - pos.x, dz = hz - pos.z;
                if (Math.hypot(dx, dz) > 0.25) drone.setAutoYaw(yawToward(dx, dz));
                double vy = Math.min(drone.autoSpeed() * 0.9, Math.max(0.03, (rthAltitude - pos.y) * 0.12));
                drone.setAutoPitch(-15f);
                return new Vec3(0, vy, 0);
            }
            rthTicks = 0;
            setRthPhase(AbstractDroneEntity.RthPhase.CRUISE);
        }
        if (rthPhase == AbstractDroneEntity.RthPhase.CRUISE) {
            double dx = hx - pos.x, dz = hz - pos.z;
            double hd = Math.sqrt(dx * dx + dz * dz);
            if (hd <= 0.75 || rthTicks > 1600) {
                rthTicks = 0;
                landHoldTicks = 0;
                setRthPhase(AbstractDroneEntity.RthPhase.DESCEND);
            } else {
                drone.setAutoYaw(yawToward(dx, dz));
                drone.setAutoPitch(-30f);
                double speed = Math.min(drone.autoSpeed(), Math.max(0.035, hd * 0.09));
                double vy = Mth.clamp((rthAltitude - pos.y) * 0.12, -0.05, 0.05);
                return new Vec3(dx / hd * speed, vy, dz / hd * speed);
            }
        }

        // DESCEND or LANDING_HOLD: evaluate the surface below the landing point before every descent step.
        // Scan the full build height so a drone high in the sky still sees the real ground instead of
        // running out of scan depth and misreporting "no ground" as an obstacle.
        int scanDepth = Math.max(64, drone.level().getMaxBuildHeight() - drone.level().getMinBuildHeight());
        LandingInfo info = evaluateLanding(drone.level(), landingX, landingZ, pos.y + 0.2, scanDepth);
        double surfaceY = info.surfaceY();
        landingProtection = info.protection();
        drone.setRthSurfaceY((float) surfaceY);
        drone.setLandingProtect(info.protection());
        drone.setAutoPitch(-90f);
        double centerDx = landingX - pos.x, centerDz = landingZ - pos.z;
        if (Math.hypot(centerDx, centerDz) > 0.08) drone.setAutoYaw(yawToward(centerDx, centerDz));

        if (info.protection() != AbstractDroneEntity.LandingProtection.NONE) {
            double hoverY = surfaceY + LANDING_HOLD_CLEARANCE;
            if (pos.y > hoverY + 0.12) {
                double vy = -Math.min(drone.autoSpeed() * 0.65, Math.max(0.025, (pos.y - hoverY) * 0.15));
                return new Vec3(centerDx * 0.05, vy, centerDz * 0.05);
            }
            if (rthPhase != AbstractDroneEntity.RthPhase.LANDING_HOLD) {
                rthTicks = 0;
                landHoldTicks = 0;
                setRthPhase(AbstractDroneEntity.RthPhase.LANDING_HOLD);
                drone.playAutomationSound(SoundEvents.NOTE_BLOCK_BASS, 0.8f, 0.7f);
                if (pilot != null) {
                    String key;
                    if (rthReason == AbstractDroneEntity.RthReason.LANDING) {
                        key = "message.bigchickendrone.landing_obstructed";
                    } else {
                        key = info.protection() == AbstractDroneEntity.LandingProtection.WATER
                                ? "message.bigchickendrone.landing_hold_water"
                                : "message.bigchickendrone.landing_hold_uneven";
                    }
                    pilot.displayClientMessage(Component.translatable(key), false);
                }
            }
            landHoldTicks++;
            return new Vec3(centerDx * 0.04, Mth.clamp((hoverY - pos.y) * 0.1, -0.02, 0.02), centerDz * 0.04);
        }

        if (rthPhase == AbstractDroneEntity.RthPhase.LANDING_HOLD) {
            rthTicks = 0;
            setRthPhase(AbstractDroneEntity.RthPhase.DESCEND);
        }
        double targetY = surfaceY + 0.25;
        if (pos.y <= targetY + 0.03 || (rthTicks > 30 && drone.onGround()) || rthTicks > 1400) {
            completeLanding(pilot);
            return Vec3.ZERO;
        }
        double vy = -Math.min(0.04, Math.max(0.012, (pos.y - targetY) * 0.16));
        return new Vec3(centerDx * 0.05, vy, centerDz * 0.05);
    }

    private void completeLanding(@Nullable ServerPlayer pilot) {
        rthActive = false;
        rthReason = AbstractDroneEntity.RthReason.NONE;
        rthPhase = AbstractDroneEntity.RthPhase.LANDED;
        landHoldTicks = 0;
        landingProtection = AbstractDroneEntity.LandingProtection.NONE;
        drone.setRthReason(AbstractDroneEntity.RthReason.NONE);
        drone.setRthPhase(AbstractDroneEntity.RthPhase.LANDED);
        drone.setLandingProtect(AbstractDroneEntity.LandingProtection.NONE);
        drone.setAutoPitch(999f);
        drone.setAutoMode(AbstractDroneEntity.AutoMode.NONE);
        drone.setAutoProgress(0);
        drone.setDeltaMovement(Vec3.ZERO);
        drone.onAutomationLanded();
        drone.playAutomationSound(SoundEvents.NOTE_BLOCK_PLING, 0.7f, 0.7f);
        if (pilot != null) pilot.displayClientMessage(Component.translatable("message.bigchickendrone.landed"), false);
    }

    // ------------------------------------------------------------------ Landing safety

    public record LandingInfo(double surfaceY, AbstractDroneEntity.LandingProtection protection) { }

    private record Column(double surfaceY, AbstractDroneEntity.LandingProtection protection, BlockState topState, boolean none) { }

    /**
     * Inspects the 3x3 column block around a landing point. Water or lava below triggers the "water"
     * protection; missing ground, steep height differences (more than one block) or hazardous blocks
     * trigger the "uneven" protection.
     */
    public static LandingInfo evaluateLanding(Level level, double x, double z, double fromY, int maxDepth) {
        int bx = Mth.floor(x), bz = Mth.floor(z);
        Column center = column(level, bx, bz, fromY, maxDepth);
        if (center.none()) return new LandingInfo(fromY - 6.0, AbstractDroneEntity.LandingProtection.UNEVEN);
        if (center.protection() == AbstractDroneEntity.LandingProtection.WATER) return new LandingInfo(center.surfaceY(), AbstractDroneEntity.LandingProtection.WATER);
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (dx == 0 && dz == 0) continue;
                Column c = column(level, bx + dx, bz + dz, fromY, maxDepth);
                if (c.none()) return new LandingInfo(center.surfaceY(), AbstractDroneEntity.LandingProtection.UNEVEN);
                if (c.protection() == AbstractDroneEntity.LandingProtection.WATER) return new LandingInfo(center.surfaceY(), AbstractDroneEntity.LandingProtection.WATER);
                if (Math.abs(c.surfaceY() - center.surfaceY()) > 1.01) {
                    return new LandingInfo(center.surfaceY(), AbstractDroneEntity.LandingProtection.UNEVEN);
                }
                if (isHazardous(c.topState())) {
                    return new LandingInfo(center.surfaceY(), AbstractDroneEntity.LandingProtection.UNEVEN);
                }
            }
        }
        if (isHazardous(center.topState())) {
            return new LandingInfo(center.surfaceY(), AbstractDroneEntity.LandingProtection.UNEVEN);
        }
        return new LandingInfo(center.surfaceY(), AbstractDroneEntity.LandingProtection.NONE);
    }

    private static Column column(Level level, int bx, int bz, double fromY, int maxDepth) {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos(bx, 0, bz);
        int start = Mth.floor(fromY);
        int minY = Math.max(level.getMinBuildHeight(), start - maxDepth);
        for (int y = start; y >= minY; y--) {
            pos.setY(y);
            BlockState state = level.getBlockState(pos);
            if (!state.getFluidState().isEmpty()) {
                double top = y + Math.max(0.2, state.getFluidState().getOwnHeight());
                return new Column(top, AbstractDroneEntity.LandingProtection.WATER, state, false);
            }
            if (!state.getCollisionShape(level, pos).isEmpty() || state.blocksMotion()) {
                return new Column(y + 1.0, AbstractDroneEntity.LandingProtection.NONE, state, false);
            }
        }
        return new Column(fromY - 6.0, AbstractDroneEntity.LandingProtection.NONE, Blocks.AIR.defaultBlockState(), true);
    }

    private static boolean isHazardous(BlockState state) {
        if (state.is(BlockTags.FIRE) || state.is(BlockTags.LEAVES)) return true;
        return state.is(Blocks.CACTUS) || state.is(Blocks.MAGMA_BLOCK) || state.is(Blocks.CAMPFIRE)
                || state.is(Blocks.SOUL_CAMPFIRE) || state.is(Blocks.SWEET_BERRY_BUSH)
                || state.is(Blocks.POWDER_SNOW) || state.is(Blocks.WITHER_ROSE) || state.is(Blocks.LAVA)
                || state.is(Blocks.WATER);
    }

    // ------------------------------------------------------------------ Commands

    @Nullable
    public Component handleCommand(ServerPlayer pilot, int command, double x, double y, double z) {
        if (drone.isCrashed()) return Component.translatable("message.bigchickendrone.unavailable");
        if (command == ModNetwork.CMD_SET_APAS) {
            AbstractDroneEntity.ApasMode mode = AbstractDroneEntity.ApasMode.byId((int) x);
            drone.setApasMode(mode);
            return Component.translatable("message.bigchickendrone.apas_set", Component.translatable(mode.translationKey()));
        }
        if (command == ModNetwork.CMD_SET_FLIGHT_MODE) {
            AbstractDroneEntity.FlightMode mode = AbstractDroneEntity.FlightMode.byId((int) x);
            drone.setFlightMode(mode);
            return Component.translatable("message.bigchickendrone.flight_mode_set", Component.translatable(mode.translationKey()));
        }
        boolean automation = command >= ModNetwork.CMD_TRACK_FOLLOW && command <= ModNetwork.CMD_CRUISE_TOGGLE;
        if (automation && rthActive) return Component.translatable("message.bigchickendrone.rth_busy");
        switch (command) {
            case ModNetwork.CMD_STOP_AUTO -> {
                stopAutoInternal();
                return Component.translatable("message.bigchickendrone.auto_stopped");
            }
            case ModNetwork.CMD_TRACK_FOLLOW, ModNetwork.CMD_TRACK_ORBIT, ModNetwork.CMD_TRACK_ZOOM_IN,
                 ModNetwork.CMD_TRACK_ZOOM_OUT -> {
                AbstractDroneEntity.AutoMode mode = switch (command) {
                    case ModNetwork.CMD_TRACK_FOLLOW -> AbstractDroneEntity.AutoMode.TRACK_FOLLOW;
                    case ModNetwork.CMD_TRACK_ORBIT -> AbstractDroneEntity.AutoMode.TRACK_ORBIT;
                    case ModNetwork.CMD_TRACK_ZOOM_IN -> AbstractDroneEntity.AutoMode.TRACK_ZOOM_IN;
                    default -> AbstractDroneEntity.AutoMode.TRACK_ZOOM_OUT;
                };
                if (!startTrack(mode, pilot)) return Component.translatable("message.bigchickendrone.no_target");
                return Component.translatable("message.bigchickendrone.auto_started", Component.translatable(mode.translationKey()));
            }
            case ModNetwork.CMD_POI_ORBIT -> {
                if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)) return Component.translatable("message.bigchickendrone.failed");
                startPoi(x, y, z);
                return Component.translatable("message.bigchickendrone.auto_started", Component.translatable(AbstractDroneEntity.AutoMode.POI_ORBIT.translationKey()));
            }
            case ModNetwork.CMD_WAYPOINT_ADD -> {
                if (waypoints.size() >= MAX_WAYPOINTS) return Component.translatable("message.bigchickendrone.waypoint_full", MAX_WAYPOINTS);
                Vec3 pos = drone.position();
                waypoints.add(pos);
                drone.setWaypointCount(waypoints.size());
                return Component.translatable("message.bigchickendrone.waypoint_added", waypoints.size(),
                        String.format(Locale.ROOT, "%.1f", pos.x), String.format(Locale.ROOT, "%.1f", pos.y),
                        String.format(Locale.ROOT, "%.1f", pos.z));
            }
            case ModNetwork.CMD_WAYPOINT_START -> {
                if (waypoints.isEmpty()) return Component.translatable("message.bigchickendrone.waypoint_empty");
                startWaypointMission();
                return Component.translatable("message.bigchickendrone.waypoint_started", waypoints.size());
            }
            case ModNetwork.CMD_WAYPOINT_CLEAR -> {
                waypoints.clear();
                drone.setWaypointCount(0);
                if (autoMode == AbstractDroneEntity.AutoMode.WAYPOINT_MISSION) stopAutoInternal();
                return Component.translatable("message.bigchickendrone.waypoint_cleared");
            }
            case ModNetwork.CMD_QUICK_DRONIE, ModNetwork.CMD_QUICK_PULLBACK,
                 ModNetwork.CMD_QUICK_ORBIT, ModNetwork.CMD_QUICK_HELIX -> {
                AbstractDroneEntity.AutoMode mode = switch (command) {
                    case ModNetwork.CMD_QUICK_DRONIE -> AbstractDroneEntity.AutoMode.QUICK_DRONIE;
                    case ModNetwork.CMD_QUICK_PULLBACK -> AbstractDroneEntity.AutoMode.QUICK_PULLBACK;
                    case ModNetwork.CMD_QUICK_ORBIT -> AbstractDroneEntity.AutoMode.QUICK_ORBIT;
                    default -> AbstractDroneEntity.AutoMode.QUICK_HELIX;
                };
                startQuickShot(mode, pilot);
                return Component.translatable("message.bigchickendrone.auto_started", Component.translatable(mode.translationKey()));
            }
            case ModNetwork.CMD_CRUISE_TOGGLE -> {
                boolean enabled = toggleCruise();
                return Component.translatable(enabled ? "message.bigchickendrone.cruise_on" : "message.bigchickendrone.cruise_off");
            }
            default -> {
                return Component.translatable("message.bigchickendrone.failed");
            }
        }
    }

    // ------------------------------------------------------------------ Intelligent flight modes

    private boolean startTrack(AbstractDroneEntity.AutoMode mode, @Nullable ServerPlayer pilot) {
        LivingEntity target = findTrackTarget(pilot);
        if (target == null) return false;
        stopAutoInternal();
        trackTargetId = target.getUUID();
        Vec3 tp = target.position();
        Vec3 dp = drone.position();
        double dx = dp.x - tp.x, dz = dp.z - tp.z;
        orbitRadius = Mth.clamp(Math.sqrt(dx * dx + dz * dz), 3.5, 24.0);
        if (orbitRadius < 0.01) orbitRadius = 6.0;
        orbitAngle = Math.atan2(dz, dx);
        orbitHeight = Mth.clamp(dp.y - tp.y, 1.5, 18.0);
        orbitDirection = 1;
        autoMode = mode;
        autoTicks = 0;
        drone.setAutoMode(mode);
        drone.setAutoProgress(0);
        drone.playAutomationSound(SoundEvents.NOTE_BLOCK_PLING, 0.5f, 1.8f);
        return true;
    }

    @Nullable
    private LivingEntity findTrackTarget(@Nullable ServerPlayer pilot) {
        AABB area = drone.getBoundingBox().inflate(48.0, 30.0, 48.0);
        List<LivingEntity> candidates = drone.level().getEntitiesOfClass(LivingEntity.class, area,
                e -> e != drone && e.isAlive() && !e.isSpectator() && !(e instanceof AbstractDroneEntity));
        LivingEntity best = null;
        double bestScore = Double.MAX_VALUE;
        for (LivingEntity candidate : candidates) {
            double score = candidate.distanceToSqr(drone);
            if (candidate == pilot) score += 36.0; // prefer another visible subject over the pilot
            if (score < bestScore) {
                bestScore = score;
                best = candidate;
            }
        }
        return best;
    }

    private void startPoi(double x, double y, double z) {
        stopAutoInternal();
        Vec3 dp = drone.position();
        orbitCenterX = x;
        orbitCenterY = y;
        orbitCenterZ = z;
        double dx = dp.x - x, dz = dp.z - z;
        double radius = Math.sqrt(dx * dx + dz * dz);
        orbitRadius = radius < 2.5 ? 6.0 : Math.min(radius, 80.0);
        orbitHeight = dp.y - y;
        orbitAngle = radius < 0.01 ? 0.0 : Math.atan2(dz, dx);
        orbitDirection = 1;
        autoMode = AbstractDroneEntity.AutoMode.POI_ORBIT;
        autoTicks = 0;
        drone.setAutoMode(autoMode);
        drone.setAutoProgress(0);
        drone.playAutomationSound(SoundEvents.NOTE_BLOCK_PLING, 0.5f, 1.8f);
    }

    private void startWaypointMission() {
        stopAutoInternal();
        waypointIndex = 0;
        waypointHover = 0;
        waypointTravelTicks = 0;
        waypointPhotoPending = false;
        autoMode = AbstractDroneEntity.AutoMode.WAYPOINT_MISSION;
        autoTicks = 0;
        drone.setAutoMode(autoMode);
        drone.setAutoProgress(0);
        drone.playAutomationSound(SoundEvents.NOTE_BLOCK_PLING, 0.5f, 1.8f);
    }

    private void startQuickShot(AbstractDroneEntity.AutoMode mode, @Nullable ServerPlayer pilot) {
        stopAutoInternal();
        Vec3 dp = drone.position();
        Vec3 subject = pilot != null && pilot.level() == drone.level()
                ? pilot.position().add(0, 1.0, 0)
                : dp.add(lookForward().scale(8.0));
        quickSubjectX = subject.x;
        quickSubjectY = subject.y;
        quickSubjectZ = subject.z;
        double dx = dp.x - subject.x, dz = dp.z - subject.z;
        orbitRadius = Math.max(4.0, Math.min(24.0, Math.sqrt(dx * dx + dz * dz)));
        orbitAngle = Math.atan2(dz, dx);
        orbitHeight = dp.y;
        orbitCenterX = subject.x;
        orbitCenterZ = subject.z;
        autoMode = mode;
        autoTicks = 0;
        quickDuration = switch (mode) {
            case QUICK_DRONIE -> 160;
            case QUICK_PULLBACK -> 150;
            case QUICK_ORBIT -> 170;
            case QUICK_HELIX -> 190;
            default -> 140;
        };
        drone.setAutoMode(mode);
        drone.setAutoProgress(0);
        drone.playAutomationSound(SoundEvents.NOTE_BLOCK_PLING, 0.5f, 1.8f);
    }

    private boolean toggleCruise() {
        if (autoMode == AbstractDroneEntity.AutoMode.CRUISE) {
            stopAutoInternal();
            return false;
        }
        stopAutoInternal();
        Vec3 delta = drone.getDeltaMovement();
        Vec3 horizontal = new Vec3(delta.x, 0, delta.z);
        double speed = Math.max(0.04, drone.autoSpeed());
        Vec3 direction = horizontal.length() > 0.015 ? horizontal.normalize() : lookForward();
        double vy = Math.abs(delta.y) > 0.012 ? Mth.clamp(delta.y, -speed * 0.5, speed * 0.5) : 0.0;
        cruiseVelocity = new Vec3(direction.x * speed, vy, direction.z * speed);
        cruiseYaw = yawToward(direction.x, direction.z);
        autoMode = AbstractDroneEntity.AutoMode.CRUISE;
        autoTicks = 0;
        drone.setAutoMode(autoMode);
        drone.setAutoPitch(999f);
        drone.playAutomationSound(SoundEvents.NOTE_BLOCK_PLING, 0.5f, 1.6f);
        return true;
    }

    private Vec3 lookForward() {
        double radians = Math.toRadians(drone.getYRot());
        return new Vec3(-Math.sin(radians), 0, Math.cos(radians));
    }

    /** Called from the drone flight step while an intelligent mode is active. */
    public Vec3 tickAuto(@Nullable ServerPlayer pilot) {
        autoTicks++;
        return switch (autoMode) {
            case CRUISE -> {
                drone.setAutoYaw(cruiseYaw);
                yield cruiseVelocity;
            }
            case TRACK_FOLLOW, TRACK_ORBIT, TRACK_ZOOM_IN, TRACK_ZOOM_OUT -> tickTrack(pilot);
            case POI_ORBIT -> tickPoi();
            case WAYPOINT_MISSION -> tickWaypoint(pilot);
            case QUICK_DRONIE, QUICK_PULLBACK, QUICK_ORBIT, QUICK_HELIX -> tickQuickShot(pilot);
            default -> Vec3.ZERO;
        };
    }

    private Vec3 tickTrack(@Nullable ServerPlayer pilot) {
        LivingEntity target = null;
        if (trackTargetId != null && drone.level() instanceof ServerLevel server) {
            Entity entity = server.getEntity(trackTargetId);
            if (entity instanceof LivingEntity living) target = living;
        }
        if (target == null || !target.isAlive() || target.level() != drone.level()
                || target.distanceToSqr(drone) > 64.0 * 64.0) {
            finishAuto(pilot, Component.translatable("message.bigchickendrone.target_lost"));
            return Vec3.ZERO;
        }
        Vec3 pos = drone.position();
        Vec3 tp = target.position();
        orbitCenterX = tp.x;
        orbitCenterZ = tp.z;
        double desiredY = Mth.clamp(tp.y + orbitHeight, drone.level().getMinBuildHeight() + 2.0, drone.level().getMaxBuildHeight() - 4.0);
        switch (autoMode) {
            case TRACK_FOLLOW -> { /* hold the current bearing and radius relative to the target */ }
            case TRACK_ORBIT -> orbitAngle += 0.012 * orbitDirection;
            case TRACK_ZOOM_IN -> orbitRadius = Math.max(2.8, orbitRadius - 0.032);
            case TRACK_ZOOM_OUT -> orbitRadius = Math.min(20.0, orbitRadius + 0.042);
            default -> { }
        }
        double desiredX = orbitCenterX + Math.cos(orbitAngle) * orbitRadius;
        double desiredZ = orbitCenterZ + Math.sin(orbitAngle) * orbitRadius;
        Vec3 velocity = servo(pos, desiredX, desiredY, desiredZ, drone.autoSpeed());
        aimAt(new Vec3(tp.x, tp.y + target.getBbHeight() * 0.6, tp.z));
        return velocity;
    }

    private Vec3 tickPoi() {
        orbitAngle += 0.011 * orbitDirection;
        double desiredX = orbitCenterX + Math.cos(orbitAngle) * orbitRadius;
        double desiredZ = orbitCenterZ + Math.sin(orbitAngle) * orbitRadius;
        double desiredY = orbitCenterY + orbitHeight;
        Vec3 velocity = servo(drone.position(), desiredX, desiredY, desiredZ, drone.autoSpeed());
        aimAt(new Vec3(orbitCenterX, orbitCenterY + 0.5, orbitCenterZ));
        return velocity;
    }

    private Vec3 tickQuickShot(@Nullable ServerPlayer pilot) {
        double progress = Math.min(1.0, autoTicks / (double) quickDuration);
        Vec3 subject;
        if (pilot != null && pilot.level() == drone.level()) {
            subject = pilot.position().add(0, 1.0, 0);
            quickSubjectX = subject.x;
            quickSubjectY = subject.y;
            quickSubjectZ = subject.z;
        } else {
            subject = new Vec3(quickSubjectX, quickSubjectY, quickSubjectZ);
        }
        double angle = orbitAngle;
        double radius = orbitRadius;
        double targetY = orbitHeight;
        switch (autoMode) {
            case QUICK_DRONIE -> {
                radius = orbitRadius + 6.5 * progress;
                targetY = orbitHeight + 8.0 * progress;
            }
            case QUICK_PULLBACK -> {
                radius = orbitRadius + 11.0 * progress;
                targetY = orbitHeight + 1.5 * progress;
            }
            case QUICK_ORBIT -> angle = orbitAngle + Math.PI * progress;
            case QUICK_HELIX -> {
                angle = orbitAngle + Math.PI * 2.0 * progress;
                targetY = orbitHeight + 6.5 * progress;
            }
            default -> { }
        }
        double desiredX = subject.x + Math.cos(angle) * radius;
        double desiredZ = subject.z + Math.sin(angle) * radius;
        Vec3 velocity = servo(drone.position(), desiredX, targetY, desiredZ, drone.autoSpeed() * 1.35);
        aimAt(subject);
        int percent = (int) Math.round(progress * 100.0);
        if (percent != drone.getAutoProgress()) drone.setAutoProgress(percent);
        if (progress >= 1.0) {
            finishAuto(pilot, Component.translatable("message.bigchickendrone.quickshot_complete"));
            return Vec3.ZERO;
        }
        return velocity;
    }

    private Vec3 tickWaypoint(@Nullable ServerPlayer pilot) {
        if (autoMode != AbstractDroneEntity.AutoMode.WAYPOINT_MISSION) return Vec3.ZERO;
        Vec3 pos = drone.position();
        if (waypointHover > 0) {
            waypointHover--;
            if (waypointPhotoPending && waypointHover == 14) {
                waypointPhotoPending = false;
                sendAutoPhoto(pilot);
            }
            drone.setAutoPitch(-40f);
            return Vec3.ZERO;
        }
        if (waypointIndex >= waypoints.size()) {
            finishAuto(pilot, Component.translatable("message.bigchickendrone.waypoint_complete"));
            return Vec3.ZERO;
        }
        Vec3 wp = waypoints.get(waypointIndex);
        double distance = pos.distanceTo(wp);
        if (distance < 1.1 || waypointTravelTicks > 900) {
            waypointIndex++;
            waypointTravelTicks = 0;
            waypointHover = 28;
            waypointPhotoPending = true;
            drone.setAutoProgress(waypointIndex);
            drone.setAutoPitch(-40f);
            return Vec3.ZERO;
        }
        waypointTravelTicks++;
        double speed = Math.min(drone.autoSpeed(), Math.max(0.035, distance * 0.12));
        Vec3 delta = wp.subtract(pos);
        if (Math.hypot(delta.x, delta.z) > 0.05) drone.setAutoYaw(yawToward(delta.x, delta.z));
        drone.setAutoPitch(-40f);
        return new Vec3(delta.x / distance * speed, delta.y / distance * speed, delta.z / distance * speed);
    }

    private void sendAutoPhoto(@Nullable ServerPlayer pilot) {
        if (pilot == null || pilot.level() != drone.level()) return;
        try {
            ModNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> pilot),
                    new ModNetwork.ClientCommandPacket(drone.getUUID(), ModNetwork.CLIENT_AUTO_PHOTO));
        } catch (RuntimeException ignored) {
        }
    }

    private void finishAuto(@Nullable ServerPlayer pilot, @Nullable Component message) {
        stopAutoInternal();
        if (pilot != null && message != null) pilot.displayClientMessage(message, true);
    }

    /** Cancels cruise / intelligent modes and resets the auto gimbal. */
    public void stopAutoInternal() {
        boolean wasActive = autoMode != AbstractDroneEntity.AutoMode.NONE;
        autoMode = AbstractDroneEntity.AutoMode.NONE;
        autoTicks = 0;
        trackTargetId = null;
        waypointHover = 0;
        waypointPhotoPending = false;
        waypointTravelTicks = 0;
        cruiseVelocity = Vec3.ZERO;
        if (wasActive) drone.setAutoMode(AbstractDroneEntity.AutoMode.NONE);
        drone.setAutoPitch(999f);
        if (wasActive) drone.setAutoProgress(0);
    }

    /** Manual stick input takes over from any intelligent mode / user RTH. Called by the drone. */
    public void onManualTakeover() {
        stopAutoInternal();
        cancelRth();
        clearLanded();
    }

    public void onCollision() {
        if (autoMode == AbstractDroneEntity.AutoMode.CRUISE) stopAutoInternal();
    }

    private Vec3 servo(Vec3 pos, double tx, double ty, double tz, double maxSpeed) {
        double dx = tx - pos.x, dy = ty - pos.y, dz = tz - pos.z;
        double length = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (length < 0.04) return Vec3.ZERO;
        double speed = Math.min(maxSpeed, length * 0.14);
        return new Vec3(dx / length * speed, dy / length * speed, dz / length * speed);
    }

    private void aimAt(Vec3 target) {
        Vec3 pos = drone.position();
        double dx = target.x - pos.x, dy = target.y - pos.y, dz = target.z - pos.z;
        double horizontal = Math.sqrt(dx * dx + dz * dz);
        if (horizontal > 0.05) drone.setAutoYaw(yawToward(dx, dz));
        float pitch = (float) Math.toDegrees(Math.atan2(dy, Math.max(0.05, horizontal)));
        drone.setAutoPitch(GimbalLimits.forSeries(drone.getSeries()).clampPitch(pitch));
    }

    /**
     * Points the aircraft nose along its actual RTH travel direction. This runs after APAS steering
     * so bypass detours do not make the drone fly backwards or sideways while facing the home point.
     */
    public void faceTravelPath(Vec3 velocity) {
        double horizontalSqr = velocity.x * velocity.x + velocity.z * velocity.z;
        if (horizontalSqr > 1.0E-4) drone.setAutoYaw(yawToward(velocity.x, velocity.z));
    }

    private static float yawToward(double dx, double dz) {
        return (float) Math.toDegrees(Math.atan2(-dx, dz));
    }

    private BlockPos homePos() {
        BlockPos home = drone.getHomePos();
        return home != null ? home : drone.blockPosition();
    }

    // ------------------------------------------------------------------ Persistence

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        ListTag list = new ListTag();
        for (Vec3 point : waypoints) {
            CompoundTag entry = new CompoundTag();
            entry.putDouble("X", point.x);
            entry.putDouble("Y", point.y);
            entry.putDouble("Z", point.z);
            list.add(entry);
        }
        tag.put("Waypoints", list);
        return tag;
    }

    public void load(CompoundTag tag) {
        waypoints.clear();
        ListTag list = tag.getList("Waypoints", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size() && waypoints.size() < MAX_WAYPOINTS; i++) {
            CompoundTag entry = list.getCompound(i);
            waypoints.add(new Vec3(entry.getDouble("X"), entry.getDouble("Y"), entry.getDouble("Z")));
        }
        drone.setWaypointCount(waypoints.size());
    }
}
