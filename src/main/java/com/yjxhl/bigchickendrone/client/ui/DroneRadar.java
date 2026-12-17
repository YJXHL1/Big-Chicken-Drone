/*
 * Big Chicken Drone (大鸡无人机) — original mod source code.
 * Copyright (C) 2026 YJXHL
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.yjxhl.bigchickendrone.client.ui;

import com.yjxhl.bigchickendrone.entity.AbstractDroneEntity;
import com.yjxhl.bigchickendrone.entity.RadarGeometry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * Client-side, low-frequency collision sensing for the remote's situational
 * display. This never moves the drone and never replaces server-side APAS.
 * The pilot's position is tracked in the drone body frame so the radar can show
 * the pilot or an edge arrow when the pilot is outside the radar range.
 */
public final class DroneRadar {
    public static final int SECTORS = 16;
    private static final float[] distances = new float[SECTORS];
    private static final float[] targetDistances = new float[SECTORS];
    private static final List<Contact> contacts = new ArrayList<>();
    private static float upDistance;
    private static float downDistance;
    private static int ticks;
    private static int lastDroneHash;
    private static Snapshot lastSnapshot = new Snapshot(0, new float[SECTORS], 0, 0, List.of(), -1, 0, 0, 0, -1);

    public record Contact(float forward, float right, float distance, boolean player) { }
    public record Snapshot(float range, float[] sectors, float up, float down,
                           List<Contact> contacts, int nearestSector, float nearestDistance,
                           float pilotForward, float pilotRight, float pilotDistance) {
        public float nearest(int sector) { return sectors[(sector + SECTORS) % SECTORS]; }
        public boolean hasObstacle() { return nearestDistance < range; }
        public boolean warning() { return nearestDistance <= Math.min(5, range * .35f); }
        public boolean critical() { return nearestDistance <= 2; }
        public boolean hasPilot() { return pilotDistance >= 0; }
        public boolean pilotInRange() { return hasPilot() && pilotDistance <= range; }
    }

    public static Snapshot snapshot(AbstractDroneEntity drone) {
        if (drone == null) return lastSnapshot;
        int hash = System.identityHashCode(drone);
        if (hash != lastDroneHash) {
            lastDroneHash = hash;
            ticks = 0;
        }
        if (ticks++ % 4 == 0) scan(drone);
        return lastSnapshot;
    }

    private static void scan(AbstractDroneEntity drone) {
        float range = sensingRange(drone);
        float min = range;
        int minSector = -1;
        for (int i = 0; i < SECTORS; i++) {
            double angle = Math.PI * 2 * i / SECTORS;
            Vec3 direction = bodyDirection(drone.getYRot(), angle);
            targetDistances[i] = (float) clearance(drone, direction, range);
            distances[i] += (targetDistances[i] - distances[i]) * .65f;
            if (targetDistances[i] < min) {
                min = targetDistances[i];
                minSector = i;
            }
        }
        upDistance = (float) clearance(drone, new Vec3(0, 1, 0), Math.min(range, 20));
        downDistance = (float) clearance(drone, new Vec3(0, -1, 0), Math.min(range, 30));
        contacts.clear();
        double radians = Math.toRadians(drone.getYRot());
        Vec3 forward = new Vec3(-Math.sin(radians), 0, Math.cos(radians));
        Vec3 right = new Vec3(-Math.cos(radians), 0, -Math.sin(radians));

        float pilotForward = 0, pilotRight = 0, pilotDistance = -1;
        LocalPlayer localPlayer = Minecraft.getInstance().player;
        if (localPlayer != null) {
            // Same body-frame projection as the radar contacts, shared with server-side tests.
            RadarGeometry.PilotMarker marker = RadarGeometry.pilotMarker(drone.getYRot(),
                    drone.getX(), drone.getZ(), localPlayer.getX(), localPlayer.getZ());
            pilotForward = marker.forward();
            pilotRight = marker.right();
            pilotDistance = marker.distance();
        }

        AABB area = drone.getBoundingBox().inflate(range, Math.min(12, range), range);
        for (Entity entity : drone.level().getEntities(drone, area)) {
            if (!(entity instanceof LivingEntity) || entity.isSpectator()) continue;
            if (entity == localPlayer) continue; // the pilot has a dedicated marker / edge arrow
            Vec3 offset = entity.position().subtract(drone.position());
            double f = offset.dot(forward), r = offset.dot(right);
            double distance = Math.sqrt(f * f + r * r);
            if (distance <= range && distance > .1) {
                contacts.add(new Contact((float) f, (float) r, (float) distance,
                        entity instanceof net.minecraft.world.entity.player.Player));
            }
        }
        contacts.sort((a, b) -> Float.compare(a.distance(), b.distance()));
        if (contacts.size() > 8) contacts.subList(8, contacts.size()).clear();
        lastSnapshot = new Snapshot(range, distances.clone(), upDistance, downDistance,
                List.copyOf(contacts), minSector, min, pilotForward, pilotRight, pilotDistance);
    }

    public static float sensingRange(AbstractDroneEntity drone) {
        return switch (drone.getSeries()) {
            case SPARROW_MINI -> 15;
            case KESTREL_AIR -> 24;
            case EAGLE_MAVIC -> 32;
        };
    }

    /** Sector zero is drone-forward, then clockwise as seen from above. */
    private static Vec3 bodyDirection(float yaw, double angle) {
        double radians = Math.toRadians(yaw);
        Vec3 forward = new Vec3(-Math.sin(radians), 0, Math.cos(radians));
        Vec3 right = new Vec3(-Math.cos(radians), 0, -Math.sin(radians));
        return forward.scale(Math.cos(angle)).add(right.scale(Math.sin(angle)));
    }

    private static double clearance(AbstractDroneEntity drone, Vec3 direction, double range) {
        // Use the collision shape only, excluding the drone itself and non-solid
        // vegetation. Radar should see terrain and obstacles, not its own body.
        AABB box = drone.getBoundingBox().inflate(.12);
        for (double distance = .25; distance <= range; distance += .25) {
            if (!drone.level().getBlockCollisions(null, box.move(direction.scale(distance)))
                    .iterator().hasNext()) {
                continue;
            }
            return distance;
        }
        return range;
    }

    public static void reset() {
        ticks = 0;
        lastDroneHash = 0;
    }

    private DroneRadar() { }
}
