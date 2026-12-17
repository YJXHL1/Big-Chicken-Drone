/*
 * Big Chicken Drone (大鸡无人机) — original mod source code.
 * Copyright (C) 2026 YJXHL
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.yjxhl.bigchickendrone.entity;

/**
 * Pure body-frame geometry used by the client radar to place the pilot marker.
 * Kept free of client classes so the same math can be verified by server GameTests.
 */
public final class RadarGeometry {
    /**
     * Pilot position relative to the drone in the drone body frame. {@code distance} is horizontal;
     * {@code forward} is along the nose and {@code right} is to the right of the nose.
     */
    public record PilotMarker(float forward, float right, float distance) {
        public boolean visible() { return distance >= 0f; }
        public boolean inRange(float range) { return visible() && distance <= range; }
        public float dirForward() { return visible() && distance > 1.0E-4f ? forward / distance : 0f; }
        public float dirRight() { return visible() && distance > 1.0E-4f ? right / distance : 0f; }
    }

    /** Minecraft yaw 0 looks toward +Z, yaw 90 toward -X; body right follows from that. */
    public static PilotMarker pilotMarker(float yawDeg, double droneX, double droneZ,
                                          double pilotX, double pilotZ) {
        double radians = Math.toRadians(yawDeg);
        double forwardX = -Math.sin(radians), forwardZ = Math.cos(radians);
        double rightX = -Math.cos(radians), rightZ = -Math.sin(radians);
        double dx = pilotX - droneX, dz = pilotZ - droneZ;
        float forward = (float) (dx * forwardX + dz * forwardZ);
        float right = (float) (dx * rightX + dz * rightZ);
        float distance = (float) Math.sqrt(dx * dx + dz * dz);
        return new PilotMarker(forward, right, distance);
    }

    private RadarGeometry() { }
}
