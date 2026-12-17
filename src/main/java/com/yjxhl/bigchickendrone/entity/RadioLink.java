/*
 * Big Chicken Drone (大鸡无人机) — original mod source code.
 * Copyright (C) 2026 YJXHL
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.yjxhl.bigchickendrone.entity;

import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;

/**
 * Gameplay radio-link ("O4") simulation. It is not a real radio implementation, but it replaces the
 * old flat "distance / range" percentage with a small link budget:
 *
 * <ul>
 *   <li>distance path loss scaled to the configured series range;</li>
 *   <li>line-of-sight occlusion: solid thickness and water attenuate the signal, with 5.8 GHz suffering
 *       far more than 2.4 GHz;</li>
 *   <li>time-varying interference from weather, nearby fire/lava and random fading/bursts;</li>
 *   <li>automatic dual-band switching (5.8 GHz for clean close links, 2.4 GHz for obstructed/far links)
 *       with hysteresis and a short retune dip;</li>
 *   <li>anti-interference channel hopping: strong interference is briefly suppressed at the cost of a
 *       short link-quality dip.</li>
 * </ul>
 *
 * The resulting video-link signal is synced through the drone entity for the HUD, the grayscale
 * "no video" screen and the control-loss failsafe.
 */
public final class RadioLink {
    public static final int BAND_24 = 0;
    public static final int BAND_58 = 1;
    public static final int STATUS_NORMAL = 0;
    public static final int STATUS_WEAK = 1;
    public static final int STATUS_LOST = 2;
    public static final int FLAG_HOPPING = 1;
    public static final int FLAG_SWITCHING = 2;

    private int band = BAND_58;
    private int signal = 100;
    private int status = STATUS_NORMAL;
    private int interferencePercent;
    private float rawInterference;
    private int hopSteps;
    private int hopCooldown;
    private int switchSteps;
    private int bandHoldSteps;
    private long burstUntilStep = Long.MIN_VALUE;
    private float burstStrength;
    private long nextBurstStep = -1;
    private int lastSignal = 100;

    public int band() { return band; }
    public int signal() { return signal; }
    public int status() { return status; }
    public int interference() { return interferencePercent; }
    public boolean videoLost() { return status == STATUS_LOST; }
    public int flags() {
        int flags = 0;
        if (hopSteps > 0) flags |= FLAG_HOPPING;
        if (switchSteps > 0) flags |= FLAG_SWITCHING;
        return flags;
    }

    public void reset() {
        signal = 0;
        interferencePercent = 0;
        rawInterference = 0;
        status = STATUS_LOST;
        hopSteps = 0;
        switchSteps = 0;
    }

    /** Called every 5 server ticks. {@code step} is the monotonic 5-tick counter. */
    public void tick(AbstractDroneEntity drone, @Nullable Player pilot, long step) {
        // A crash does not cut the video feed: as long as the battery has power the pilot keeps
        // receiving video from a falling or crashed drone. Only a dead battery drops the link.
        if (drone.getBatteryLevel() <= 0) {
            reset();
            drone.setLinkState(0, band, 0, STATUS_LOST, 0);
            return;
        }
        if (pilot == null || pilot.level() != drone.level() || !pilot.isAlive() || pilot.isSpectator()) {
            reset();
            drone.setLinkState(0, band, 0, STATUS_LOST, 0);
            return;
        }
        Level level = drone.level();
        if (nextBurstStep < 0) nextBurstStep = 24 + (long) (hash01(step, drone.getId() + 0.5) * 40);

        Vec3 dronePos = drone.position().add(0.0, 0.1, 0.0);
        Vec3 pilotPos = pilot.getEyePosition();
        double range = Math.max(16.0, drone.getControlRange());
        double distance = dronePos.distanceTo(pilotPos);
        double dNorm = Math.min(1.5, distance / range);

        // --- Interference floor: weather, nearby heat sources, random fading and occasional bursts ---
        double weather = level.isThundering() ? 0.45 : level.isRaining() ? 0.16 : 0.0;
        double environment = nearbyHeatInterference(level, drone.blockPosition());
        double fading = smoothNoise(step * 0.05 + drone.getId() * 0.37, drone.getX() * 0.03 + drone.getZ() * 0.05) * 0.26;
        if (step >= nextBurstStep) {
            burstStrength = 0.32f + 0.42f * (float) hash01(step * 3 + 1, drone.getId());
            burstUntilStep = step + 8 + (long) (hash01(step + 7, drone.getId()) * 14);
            nextBurstStep = step + 55 + (long) (hash01(step + 13, drone.getId()) * 95);
        }
        double burst = step <= burstUntilStep
                ? burstStrength * (0.55 + 0.45 * smoothNoise(step * 0.55, drone.getId() + 1.7)) : 0.0;
        rawInterference = (float) clamp01(fading + weather + environment + burst);

        // --- Anti-interference: hop to a cleaner channel while strong interference is present ---
        if (hopSteps > 0) hopSteps--;
        else if (hopCooldown > 0) hopCooldown--;
        float effectiveJam;
        if (hopSteps > 0) {
            effectiveJam = rawInterference * 0.20f;
        } else {
            effectiveJam = rawInterference;
            if (rawInterference > 0.42f && hopCooldown <= 0) {
                hopSteps = 5;      // 25 ticks of suppressed interference
                hopCooldown = 34;  // hopped channel is usable again after ~9 seconds
            }
        }

        // --- Occlusion: march the line of sight and estimate solid / water thickness ---
        Occlusion occlusion = occlusion(level, pilotPos, dronePos);
        double occ58 = occlusionQuality(occlusion.solid(), occlusion.water(), BAND_58);
        double occ24 = occlusionQuality(occlusion.solid(), occlusion.water(), BAND_24);

        double baseDistance = distanceQuality(dNorm);
        // 5.8 GHz has more bandwidth / cleaner noise floor close in, 2.4 GHz penetrates obstacles better.
        double predicted58 = Math.min(100.0, baseDistance * (band == BAND_58 ? 1.10 : 1.06)) * (1.0 - occ58) * (1.0 - effectiveJam * 0.65);
        double predicted24 = baseDistance * 0.94 * (1.0 - occ24) * (1.0 - effectiveJam * 0.55);

        // --- Automatic dual-band selection with hysteresis ---
        if (switchSteps > 0) switchSteps--;
        bandHoldSteps++;
        if (bandHoldSteps >= 8) {
            boolean switched = false;
            if (band == BAND_58) {
                if (predicted58 < 46.0 && predicted24 > predicted58 + 5.0) {
                    band = BAND_24;
                    switched = true;
                }
            } else {
                if (predicted58 > predicted24 + 10.0 && predicted58 > 62.0) {
                    band = BAND_58;
                    switched = true;
                } else if (predicted24 < 18.0 && predicted58 > predicted24 + 5.0) {
                    band = BAND_58;
                    switched = true;
                }
            }
            if (switched) {
                switchSteps = 3; // 15 ticks retune transient
                bandHoldSteps = 0;
            }
        }

        double quality = band == BAND_58 ? predicted58 : predicted24;
        if (switchSteps > 0) quality -= 16.0;
        if (hopSteps > 0) quality -= 11.0;
        quality = Mth.clamp(quality, 0.0, 100.0);
        lastSignal = (int) Math.round(signal + (quality - signal) * 0.55);
        signal = Mth.clamp(lastSignal, 0, 100);

        // --- Hysteresis on the video-link state to avoid flickering at the threshold ---
        if (signal < 10) status = STATUS_LOST;
        else if (status == STATUS_LOST && signal < 18) status = STATUS_LOST;
        else if (signal < 34) status = STATUS_WEAK;
        else if (signal > 42) status = STATUS_NORMAL;
        else if (status == STATUS_LOST) status = STATUS_WEAK;

        interferencePercent = Math.round(effectiveJam * 100f);
        drone.setLinkState(signal, band, interferencePercent, status, flags());
    }

    public static LandingHint sampleStatic(int band, double dNorm, double solidThickness, double waterThickness,
                                           double interference) {
        double base = distanceQuality(Math.min(1.5, dNorm));
        double occ = occlusionQuality(solidThickness, waterThickness, band);
        double quality = base * (band == BAND_58 ? 1.10 : 0.94) * (1.0 - occ)
                * (1.0 - clamp01((float) interference) * (band == BAND_58 ? 0.65 : 0.55));
        return new LandingHint(Mth.clamp(quality, 0, 100), occ);
    }

    public record LandingHint(double quality, double occlusion) { }

    private static double distanceQuality(double dNorm) {
        double d = Math.min(1.0, Math.max(0.0, dNorm));
        return 100.0 * clamp01(1.0 - Math.pow(d, 2.6));
    }

    private static double occlusionQuality(double solid, double water, int band) {
        double solidScale = band == BAND_58 ? 3.2 : 7.5;
        double waterScale = band == BAND_58 ? 1.8 : 4.5;
        double occSolid = 1.0 - Math.exp(-solid / solidScale);
        double occWater = 1.0 - Math.exp(-water / waterScale);
        return clamp01(1.0 - (1.0 - occSolid) * (1.0 - occWater));
    }

    private record Occlusion(double solid, double water) { }

    private static Occlusion occlusion(Level level, Vec3 from, Vec3 to) {
        double dist = from.distanceTo(to);
        if (dist < 2.0) return new Occlusion(0, 0);
        int samples = (int) Math.min(160, Math.max(12, dist / 1.2));
        double stepLen = dist / samples;
        double solid = 0, water = 0;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        long lastKey = Long.MIN_VALUE;
        for (int i = 1; i < samples; i++) {
            double t = (double) i / samples;
            int x = Mth.floor(Mth.lerp(t, from.x, to.x));
            int y = Mth.floor(Mth.lerp(t, from.y, to.y));
            int z = Mth.floor(Mth.lerp(t, from.z, to.z));
            long key = BlockPos.asLong(x, y, z);
            if (key == lastKey) continue;
            lastKey = key;
            pos.set(x, y, z);
            BlockState state = level.getBlockState(pos);
            if (!state.getFluidState().isEmpty()) {
                water += stepLen;
            } else if (state.blocksMotion()) {
                solid += stepLen;
            }
        }
        return new Occlusion(solid, water);
    }

    private static double nearbyHeatInterference(Level level, BlockPos center) {
        double found = 0;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int dx = -2; dx <= 2; dx++) {
            for (int dy = -2; dy <= 2; dy++) {
                for (int dz = -2; dz <= 2; dz++) {
                    pos.set(center.getX() + dx, center.getY() + dy, center.getZ() + dz);
                    BlockState state = level.getBlockState(pos);
                    if (state.is(Blocks.LAVA) || state.is(Blocks.FIRE) || state.is(Blocks.SOUL_FIRE)
                            || state.is(Blocks.CAMPFIRE) || state.is(Blocks.SOUL_CAMPFIRE)) {
                        found += 0.16;
                        if (found >= 0.5) return 0.5;
                    }
                }
            }
        }
        return found;
    }

    private static double clamp01(double value) {
        return value < 0 ? 0 : Math.min(value, 1);
    }

    private static double smoothNoise(double x, double seed) {
        double i = Math.floor(x);
        double f = x - i;
        double u = f * f * (3.0 - 2.0 * f);
        double a = hash01((long) i, seed);
        double b = hash01((long) i + 1, seed);
        return a + (b - a) * u;
    }

    private static double hash01(long a, double seed) {
        long h = a * 0x9E3779B97F4A7C15L + Double.doubleToLongBits(seed) * 0xBF58476D1CE4E5B9L;
        h ^= (h >>> 30);
        h *= 0xBF58476D1CE4E5B9L;
        h ^= (h >>> 27);
        h *= 0x94D049BB133111EBL;
        h ^= (h >>> 31);
        return (h >>> 11) * 0x1.0p-53;
    }
}
