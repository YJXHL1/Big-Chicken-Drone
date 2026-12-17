/*
 * Big Chicken Drone (大鸡无人机) — original mod source code.
 * Copyright (C) 2026 YJXHL
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.yjxhl.bigchickendrone.entity;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * Predicts drone endurance and the energy needed to return home or land safely.
 *
 * <p>The model mirrors the server-side battery drain, RTH flight profile and landing speeds so the
 * HUD can show a DJI-style battery readout: remaining flight time, and whether the remaining
 * charge is sufficient for normal flight (green), only enough to return home (yellow), or only
 * enough to land right where the drone is (red).</p>
 */
public final class BatteryForecast {
    /** Fraction of full endurance kept as an extra safety margin for return-to-home. */
    public static final double RTH_RESERVE_FRACTION = 0.06;
    public static final int RTH_RESERVE_MIN_SECONDS = 10;
    /** Fraction of full endurance kept as reserve for a safe local landing. */
    public static final double LAND_RESERVE_FRACTION = 0.03;
    public static final int LAND_RESERVE_MIN_SECONDS = 5;
    /** Extra hover time budgeted when the home point cannot be landed on directly. */
    public static final int LANDING_HOLD_PAD_SECONDS = 30;
    private static final double TICKS_PER_SECOND = 20.0;

    private BatteryForecast() { }

    /**
     * @param flightSeconds remaining flight time at the current flight mode
     * @param rthSeconds    time budget needed to return home and land, including reserves
     * @param landSeconds   time budget needed to descend and land at the current position, including reserves
     */
    public record Estimate(int flightSeconds, int rthSeconds, int landSeconds) { }

    /**
     * @param autoSpeed current automated movement speed in blocks per tick (see {@code AbstractDroneEntity#autoSpeed()})
     */
    public static Estimate estimate(Level level, Vec3 position, BlockPos home, int flightTimeSeconds,
                                    double autoSpeed, AbstractDroneEntity.FlightMode mode, int batteryPercent) {
        boolean sport = mode == AbstractDroneEntity.FlightMode.SPORT;
        double effectiveFull = Math.max(1.0, flightTimeSeconds / (sport ? 2.0 : 1.0));
        int remaining = (int) Math.max(0, Math.round(Math.max(0, batteryPercent) * effectiveFull / 100.0));

        double reserveRth = Math.max(RTH_RESERVE_MIN_SECONDS, Math.ceil(effectiveFull * RTH_RESERVE_FRACTION));
        double reserveLand = Math.max(LAND_RESERVE_MIN_SECONDS, Math.ceil(effectiveFull * LAND_RESERVE_FRACTION));

        double land = descendSeconds(level, position.x, position.y, position.z) + reserveLand;
        double rth = rthTransitSeconds(level, position, home, autoSpeed) + reserveRth;
        return new Estimate(remaining, (int) Math.ceil(rth), (int) Math.ceil(land));
    }

    /** Seconds needed to descend straight down from the current position to a safe landing surface. */
    public static double descendSeconds(Level level, double x, double y, double z) {
        FlightAutomation.LandingInfo info = FlightAutomation.evaluateLanding(level, x, z, y + 0.2, 80);
        double surfaceY = info.surfaceY();
        boolean protectedGround = info.protection() != AbstractDroneEntity.LandingProtection.NONE;
        double stopY = protectedGround ? surfaceY + FlightAutomation.LANDING_HOLD_CLEARANCE : surfaceY + 0.25;
        if (stopY >= y) return 2.0 + (protectedGround ? 10 : 0);
        int ticks = 0;
        double curY = y;
        while (curY > stopY && ticks < 2400) {
            double vy = Math.min(0.04, Math.max(0.012, (curY - stopY) * 0.16));
            curY -= vy;
            ticks++;
        }
        ticks += 40; // settle / spool-down allowance
        return ticks / TICKS_PER_SECOND + (protectedGround ? 10 : 0);
    }

    /** Seconds needed for the automated ascend -> cruise -> descend and land RTH profile. */
    public static double rthTransitSeconds(Level level, Vec3 position, BlockPos home, double autoSpeed) {
        double top = level.getMaxBuildHeight() - 8.0;
        double homeY = home.getY();
        double rthAltitude = Math.min(top, Math.max(position.y + 2.5, homeY + FlightAutomation.RTH_CLEARANCE));
        if (rthAltitude < position.y) rthAltitude = Math.min(top, position.y);

        int ticks = 0;
        // Ascend to clearance altitude.
        double curY = position.y;
        for (int t = 0; t < 500 && curY < rthAltitude - 0.35; t++) {
            double vy = Math.min(autoSpeed * 0.9, Math.max(0.03, (rthAltitude - curY) * 0.12));
            curY += vy;
            ticks++;
        }
        // Cruise horizontally back over the home point.
        double hx = home.getX() + 0.5, hz = home.getZ() + 0.5;
        double dx = hx - position.x, dz = hz - position.z;
        double hd = Math.sqrt(dx * dx + dz * dz);
        for (int t = 0; t < 1600 && hd > 0.75; t++) {
            double speed = Math.min(autoSpeed, Math.max(0.035, hd * 0.09));
            hd -= speed;
            ticks++;
        }
        // Descend at home.
        FlightAutomation.LandingInfo info = FlightAutomation.evaluateLanding(level, hx, hz, Math.max(curY, rthAltitude) + 0.2, 80);
        double surfaceY = info.surfaceY();
        boolean protectedGround = info.protection() != AbstractDroneEntity.LandingProtection.NONE;
        double targetY = protectedGround ? surfaceY + FlightAutomation.LANDING_HOLD_CLEARANCE : surfaceY + 0.25;
        curY = Math.max(curY, rthAltitude);
        for (int t = 0; t < 1400 && curY > targetY; t++) {
            double vy = Math.min(0.04, Math.max(0.012, (curY - targetY) * 0.16));
            curY -= vy;
            ticks++;
        }
        ticks += 40; // yaw / settle allowance
        double seconds = ticks / TICKS_PER_SECOND;
        if (protectedGround) seconds += LANDING_HOLD_PAD_SECONDS;
        return seconds;
    }
}
