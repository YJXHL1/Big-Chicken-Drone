/*
 * Big Chicken Drone (大鸡无人机) — original mod source code.
 * Copyright (C) 2026 YJXHL
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.yjxhl.bigchickendrone.entity;

import com.yjxhl.bigchickendrone.Config;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * Predictive, collision-shape based local navigation inspired by APAS.
 * It evaluates safe corridors instead of waiting for a collision and supports
 * horizontal bypass, vertical bypass and emergency braking by airframe type.
 *
 * <p>The pilot can choose per drone between OFF (no assistance, real collisions happen),
 * BRAKE (stop in front of an obstacle) and BYPASS (predictive bypass, the default).</p>
 */
public final class ApasNavigator {
    private ApasNavigator() {
    }

    public static Vec3 steer(AbstractDroneEntity drone, Vec3 requested, Vec3 targetDirection) {
        AbstractDroneEntity.ApasMode mode = drone.getApasMode();
        if (!Config.APAS_ENABLED.get() || mode == AbstractDroneEntity.ApasMode.OFF
                || requested.lengthSqr() < 1.0E-5) {
            drone.setAvoidanceState(0);
            return requested;
        }
        // A pure descent is a landing approach: the surface below is the landing target, not an
        // obstacle to bypass. Treating normal ground as an obstacle here would brake the drone or
        // push it back upward, so vertical descent is handed to the landing evaluator / collision.
        if (requested.x * requested.x + requested.z * requested.z < 1.0E-6 && requested.y < 0) {
            drone.setAvoidanceState(1);
            return requested;
        }

        double sensingRange = drone.getObstacleDetectionRange() * Config.APAS_RANGE_MULTIPLIER.get();
        double minimumRange = 1.0 + requested.length() * 25.0;
        double directClearance = clearance(drone, requested.normalize(), sensingRange);
        if (directClearance >= Math.min(sensingRange, minimumRange)) {
            drone.setAvoidanceState(1);
            return requested;
        }

        if (mode == AbstractDroneEntity.ApasMode.BRAKE) {
            // Brake-only: never route sideways, simply hold position in front of the obstacle.
            drone.setAvoidanceState(2);
            return Vec3.ZERO;
        }

        Vec3 forward = horizontalUnit(requested);
        List<Vec3> candidates = new ArrayList<>();
        if (forward.lengthSqr() > 0.01) {
            // Wider candidates are selected when the direct corridor is very short.
            int preferredAngle = directClearance < 2.0 ? 90 : 60;
            for (int angle : new int[]{preferredAngle, -preferredAngle, 90, -90, 135, -135}) {
                candidates.add(rotateY(forward, angle));
            }
        }
        if (drone.getSeries() != AbstractDroneEntity.DroneSeries.SPARROW_MINI) {
            candidates.add(new Vec3(0, 1, 0));
            candidates.add(new Vec3(0, -1, 0));
        }
        if (drone.getSeries() == AbstractDroneEntity.DroneSeries.EAGLE_MAVIC && forward.lengthSqr() > 0.01) {
            candidates.add(rotateY(forward, 135));
            candidates.add(rotateY(forward, -135));
        }

        Vec3 best = Vec3.ZERO;
        double bestScore = Double.NEGATIVE_INFINITY;
        double bestClearance = 0;
        for (Vec3 direction : candidates) {
            double free = clearance(drone, direction, sensingRange);
            if (free < 0.65) continue;
            double alignment = direction.dot(targetDirection.normalize());
            // Commit to the chosen side until the corridor is clear to avoid oscillation.
            double persistence = direction.dot(drone.getApasDirection()) * 5.0;
            double score = free * 2.0 + alignment * 2.0 + persistence - Math.abs(direction.y) * 0.35;
            if (score > bestScore) {
                best = direction;
                bestScore = score;
                bestClearance = free;
            }
        }

        if (bestScore == Double.NEGATIVE_INFINITY || bestClearance < 1.2 || directClearance < 0.6) {
            drone.setAvoidanceState(2);
            return Vec3.ZERO;
        }

        drone.setApasDirection(best);
        // The fastest airframe must shed speed before approaching a wall.
        double speedLimit = Math.min(requested.length(), 0.05 + directClearance * 0.04);
        double throttle = Math.min(1.0, Math.max(0.3, (bestClearance - 0.4) / 1.5));
        drone.setAvoidanceState(3);
        return best.scale(speedLimit * throttle);
    }

    /** Measures usable space with the actual drone collision box at several future positions. */
    private static double clearance(AbstractDroneEntity drone, Vec3 direction, double range) {
        AABB collisionBox = drone.getBoundingBox().inflate(0.08);
        for (double distance = 0.3; distance <= range; distance += 0.35) {
            if (!drone.level().noCollision(drone, collisionBox.move(direction.scale(distance)))) {
                return Math.max(0, distance - 0.35);
            }
        }
        return range;
    }

    private static Vec3 horizontalUnit(Vec3 vector) {
        Vec3 horizontal = new Vec3(vector.x, 0, vector.z);
        return horizontal.lengthSqr() < 1.0E-5 ? Vec3.ZERO : horizontal.normalize();
    }

    private static Vec3 rotateY(Vec3 vector, double degrees) {
        double radians = Math.toRadians(degrees);
        double sin = Math.sin(radians);
        double cos = Math.cos(radians);
        return new Vec3(vector.x * cos - vector.z * sin, 0, vector.x * sin + vector.z * cos);
    }
}
