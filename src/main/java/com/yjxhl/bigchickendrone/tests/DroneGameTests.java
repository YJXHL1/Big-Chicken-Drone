/*
 * Big Chicken Drone (大鸡无人机) — original mod source code.
 * Copyright (C) 2026 YJXHL
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.yjxhl.bigchickendrone.tests;

import com.yjxhl.bigchickendrone.BigChickenDroneMod;
import com.yjxhl.bigchickendrone.ModEntities;
import com.yjxhl.bigchickendrone.ModNetwork;
import com.yjxhl.bigchickendrone.entity.AbstractDroneEntity;
import com.yjxhl.bigchickendrone.client.ui.HudLayout;
import com.yjxhl.bigchickendrone.entity.AirSeriesDrone;
import com.yjxhl.bigchickendrone.entity.ApasNavigator;
import com.yjxhl.bigchickendrone.entity.DroneChunkLoader;
import com.yjxhl.bigchickendrone.entity.FlightAutomation;
import com.yjxhl.bigchickendrone.entity.GimbalLimits;
import com.yjxhl.bigchickendrone.entity.RadarGeometry;
import com.yjxhl.bigchickendrone.entity.RadioLink;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/** Real-world APAS tests run with gradlew runGameTestServer, not mocked collision checks. */
@GameTestHolder(BigChickenDroneMod.MODID)
@PrefixGameTestTemplate(false)
public final class DroneGameTests {
    private static final String TEMPLATE = "empty";

    @GameTest(template = TEMPLATE, timeoutTicks = 160)
    public static void apas_clear_path(GameTestHelper helper) {
        AirSeriesDrone drone = helper.spawn(ModEntities.AIR_DRONE.get(), 5, 2, 1);
        drone.setFlightTarget(drone.getX(), drone.getY(), drone.getZ() + 6);
        helper.runAtTickTime(75, () -> {
            helper.assertTrue(relZ(helper, drone) > 5, "Drone did not fly through the clear corridor");
            helper.assertTrue(!drone.isCrashed(), "Drone crashed on a clear path");
            helper.succeed();
        });
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 180)
    public static void apas_bypasses_wall(GameTestHelper helper) {
        for (int x = 3; x <= 7; x++) {
            for (int y = 1; y <= 5; y++) helper.setBlock(new BlockPos(x, y, 4), Blocks.STONE.defaultBlockState());
        }
        AirSeriesDrone drone = helper.spawn(ModEntities.AIR_DRONE.get(), 5, 2, 1);
        drone.setFlightTarget(drone.getX(), drone.getY(), drone.getZ() + 7);
        helper.runAtTickTime(150, () -> {
            helper.assertTrue(relZ(helper, drone) > 5, "APAS did not route around the wall");
            helper.assertTrue(!drone.isCrashed(), "APAS hit the wall instead of routing around it");
            helper.assertTrue(drone.getDamageLevel() < 10, "Bypass caused unnecessary collision damage");
            helper.succeed();
        });
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 180)
    public static void mini_apas_bypasses_wall(GameTestHelper helper) {
        testWallBypass(helper, helper.spawn(ModEntities.MINI_DRONE.get(), 5, 2, 1));
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 180)
    public static void mavic_apas_bypasses_wall(GameTestHelper helper) {
        testWallBypass(helper, helper.spawn(ModEntities.MAVIC_DRONE.get(), 5, 2, 1));
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 80)
    public static void state_round_trip_preserves_identity(GameTestHelper helper) {
        AbstractDroneEntity original = helper.spawn(ModEntities.AIR_DRONE.get(), 5, 2, 1);
        original.chargeBattery(-37);
        original.setDamageLevel(20);
        ItemStack recovered = original.getDroneItemStack();
        AbstractDroneEntity restored = helper.spawn(ModEntities.AIR_DRONE.get(), 7, 2, 1);
        restored.restoreStateFromStack(recovered.getTag());
        helper.assertTrue(restored.getUUID().equals(original.getUUID()), "Drone UUID was not preserved");
        helper.assertTrue(restored.getBatteryLevel() == 63, "Battery was not preserved");
        helper.assertTrue(restored.getDamageLevel() == 20, "Damage was not preserved");
        helper.succeed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 60)
    public static void o4_ranges_match_series(GameTestHelper helper) {
        AbstractDroneEntity mini = helper.spawn(ModEntities.MINI_DRONE.get(), 3, 2, 1);
        AbstractDroneEntity air = helper.spawn(ModEntities.AIR_DRONE.get(), 5, 2, 1);
        AbstractDroneEntity mavic = helper.spawn(ModEntities.MAVIC_DRONE.get(), 7, 2, 1);
        helper.assertTrue(mini.getControlRange() == 640, "Mini O4 range must be 640 blocks");
        helper.assertTrue(air.getControlRange() == 640, "Air O4 range must be 640 blocks");
        helper.assertTrue(mavic.getControlRange() == 960, "Mavic O4+ range must be 960 blocks");
        helper.succeed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 60)
    public static void gimbal_envelope_is_finite(GameTestHelper helper) {
        for (AbstractDroneEntity.DroneSeries series : AbstractDroneEntity.DroneSeries.values()) {
            GimbalLimits limits = GimbalLimits.forSeries(series);
            helper.assertTrue(limits.clampPitch(-1000) == limits.minPitch(), series + " pitch lower limit");
            helper.assertTrue(limits.clampPitch(1000) == limits.maxPitch(), series + " pitch upper limit");
            // Horizontal look turns the aircraft heading directly; the gimbal has no yaw axis.
            GimbalLimits.LookResult turned = GimbalLimits.applyLook(10f, 12f, 25f, 0f, false, limits);
            helper.assertTrue(turned.yaw() == 35f, series + " horizontal look must rotate the heading directly");
            helper.assertTrue(turned.pitch() == 12f, series + " horizontal look must not change gimbal pitch");
            GimbalLimits.LookResult up = GimbalLimits.applyLook(0f, 0f, 0f, -1000f, false, limits);
            helper.assertTrue(up.pitch() == limits.maxPitch() && up.yaw() == 0f,
                    series + " gimbal pitch must clamp up without turning the heading");
            GimbalLimits.LookResult down = GimbalLimits.applyLook(0f, 0f, 0f, 1000f, false, limits);
            helper.assertTrue(down.pitch() == limits.minPitch(), series + " gimbal pitch must clamp down");
            GimbalLimits.LookResult inverted = GimbalLimits.applyLook(0f, 0f, 0f, 10f, true, limits);
            helper.assertTrue(inverted.pitch() == 10f, series + " inverted mouse Y must raise the gimbal pitch");
        }
        helper.assertTrue(GimbalLimits.forSeries(AbstractDroneEntity.DroneSeries.SPARROW_MINI).maxPitch() == 55,
                "Mini controllable pitch must end at +55 degrees");
        helper.assertTrue(GimbalLimits.forSeries(AbstractDroneEntity.DroneSeries.KESTREL_AIR).maxPitch() == 60,
                "Air controllable pitch must end at +60 degrees");
        helper.assertTrue(GimbalLimits.forSeries(AbstractDroneEntity.DroneSeries.EAGLE_MAVIC).maxPitch() == 70,
                "Mavic controllable pitch must end at +70 degrees");
        helper.succeed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 60)
    public static void flight_acquires_and_releases_chunk_ticket(GameTestHelper helper) {
        AbstractDroneEntity drone = helper.spawn(ModEntities.MAVIC_DRONE.get(), 5, 2, 1);
        drone.setFlightTarget(drone.getX(), drone.getY(), drone.getZ() + 2);
        helper.runAtTickTime(12, () -> {
            helper.assertTrue(drone.chunkTicketRadius() == Math.max(2, DroneChunkLoader.baseRadius(drone)),
                    "Flying drone must hold an entity-ticking chunk ticket");
            helper.assertTrue(helper.getLevel().hasChunkAt(drone.blockPosition()),
                    "Drone chunk was not loaded");
            drone.stopFlying();
            drone.setCrashed(true);
            helper.assertTrue(drone.chunkTicketRadius() == -1,
                    "Stopping or crashing must release the non-persistent chunk ticket");
            helper.succeed();
        });
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 60)
    public static void drones_do_not_use_mob_distance_despawn(GameTestHelper helper) {
        AbstractDroneEntity drone = helper.spawn(ModEntities.MAVIC_DRONE.get(), 5, 2, 1);
        helper.assertTrue(!drone.removeWhenFarAway(650.0 * 650.0),
                "Drone must not be discarded by Mob's 128-block distance rule");
        drone.checkDespawn();
        helper.assertTrue(!drone.isRemoved(), "Drone was removed by vanilla mob despawn");
        helper.succeed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 120)
    public static void collision_with_apas_off_damages_drone(GameTestHelper helper) {
        for (int x = 3; x <= 7; x++) {
            for (int y = 1; y <= 5; y++) helper.setBlock(new BlockPos(x, y, 4), Blocks.STONE.defaultBlockState());
        }
        AirSeriesDrone drone = helper.spawn(ModEntities.AIR_DRONE.get(), 5, 2, 1);
        drone.setApasMode(AbstractDroneEntity.ApasMode.OFF);
        drone.setFlightTarget(drone.getX(), drone.getY(), drone.getZ() + 7);
        helper.runAtTickTime(70, () -> {
            helper.assertTrue(drone.getZ() < helper.absolutePos(new BlockPos(5, 2, 4)).getZ(), "Drone passed through a solid wall instead of colliding");
            helper.assertTrue(drone.getDamageLevel() > 0 || drone.isCrashed(), "Collision with APAS off did not damage the drone");
            helper.succeed();
        });
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 100)
    public static void apas_brake_mode_stops_before_wall(GameTestHelper helper) {
        for (int x = 3; x <= 7; x++) {
            for (int y = 1; y <= 5; y++) helper.setBlock(new BlockPos(x, y, 4), Blocks.STONE.defaultBlockState());
        }
        AirSeriesDrone drone = helper.spawn(ModEntities.AIR_DRONE.get(), 5, 2, 1);
        drone.setApasMode(AbstractDroneEntity.ApasMode.BRAKE);
        drone.setFlightTarget(drone.getX(), drone.getY(), drone.getZ() + 7);
        helper.runAtTickTime(60, () -> {
            helper.assertTrue(drone.getZ() < helper.absolutePos(new BlockPos(5, 2, 4)).getZ(), "Brake mode allowed the drone to touch the wall");
            helper.assertTrue(drone.getAvoidanceState() == 2 || drone.getDeltaMovement().length() < 0.01, "Brake mode did not stop the drone");
            helper.assertTrue(drone.getDamageLevel() == 0, "Brake mode should avoid contact damage");
            helper.succeed();
        });
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 100)
    public static void water_entry_crashes_drone(GameTestHelper helper) {
        for (int x = 3; x <= 7; x++) {
            for (int y = 1; y <= 4; y++) {
                for (int z = 3; z <= 7; z++) helper.setBlock(new BlockPos(x, y, z), Blocks.WATER.defaultBlockState());
            }
        }
        AirSeriesDrone drone = helper.spawn(ModEntities.AIR_DRONE.get(), 5, 2, 1);
        drone.setApasMode(AbstractDroneEntity.ApasMode.OFF);
        drone.setFlightTarget(drone.getX(), drone.getY(), drone.getZ() + 8);
        helper.runAtTickTime(70, () -> {
            helper.assertTrue(drone.isCrashed(), "Drone entered water without being destroyed");
            helper.assertTrue(drone.getDamageLevel() >= 100 || !drone.hasActiveFlight(), "Water contact must end flight");
            helper.succeed();
        });
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 40)
    public static void flight_modes_scale_speed_and_cycle(GameTestHelper helper) {
        AbstractDroneEntity drone = helper.spawn(ModEntities.AIR_DRONE.get(), 5, 2, 1);
        helper.assertTrue(AbstractDroneEntity.FlightMode.CINE.speedMultiplier() < AbstractDroneEntity.FlightMode.NORMAL.speedMultiplier(),
                "Cine mode must be slower than Normal");
        helper.assertTrue(AbstractDroneEntity.FlightMode.NORMAL.speedMultiplier() < AbstractDroneEntity.FlightMode.SPORT.speedMultiplier(),
                "Sport mode must be faster than Normal");
        helper.assertTrue(AbstractDroneEntity.FlightMode.CINE.speedMultiplier() == 0.5f, "Cine multiplier");
        helper.assertTrue(AbstractDroneEntity.FlightMode.SPORT.speedMultiplier() == 1.4f, "Sport multiplier");
        drone.setFlightMode(AbstractDroneEntity.FlightMode.NORMAL);
        helper.assertTrue(drone.cycleFlightMode() == AbstractDroneEntity.FlightMode.SPORT, "Cycle Normal -> Sport");
        helper.assertTrue(drone.cycleFlightMode() == AbstractDroneEntity.FlightMode.CINE, "Cycle Sport -> Cine");
        helper.assertTrue(drone.cycleFlightMode() == AbstractDroneEntity.FlightMode.NORMAL, "Cycle Cine -> Normal");
        helper.succeed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 40)
    public static void flight_mode_and_apas_persist_in_item(GameTestHelper helper) {
        AbstractDroneEntity original = helper.spawn(ModEntities.AIR_DRONE.get(), 5, 2, 1);
        original.setFlightMode(AbstractDroneEntity.FlightMode.SPORT);
        original.setApasMode(AbstractDroneEntity.ApasMode.BRAKE);
        ItemStack recovered = original.getDroneItemStack();
        AbstractDroneEntity restored = helper.spawn(ModEntities.AIR_DRONE.get(), 7, 2, 1);
        restored.restoreStateFromStack(recovered.getTag());
        helper.assertTrue(restored.getFlightMode() == AbstractDroneEntity.FlightMode.SPORT, "Flight mode was not preserved");
        helper.assertTrue(restored.getApasMode() == AbstractDroneEntity.ApasMode.BRAKE, "APAS mode was not preserved");
        helper.succeed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 40)
    public static void radio_link_static_model_responds_to_distance_occlusion_and_band(GameTestHelper helper) {
        RadioLink.LandingHint near = RadioLink.sampleStatic(RadioLink.BAND_24, 0.1, 0, 0, 0);
        RadioLink.LandingHint far = RadioLink.sampleStatic(RadioLink.BAND_24, 0.8, 0, 0, 0);
        helper.assertTrue(near.quality() > far.quality(), "Signal must decay with distance");
        RadioLink.LandingHint blocked = RadioLink.sampleStatic(RadioLink.BAND_24, 0.1, 8, 0, 0);
        helper.assertTrue(blocked.quality() < near.quality(), "Solid occlusion must attenuate the link");
        helper.assertTrue(blocked.occlusion() > 0, "Occlusion metric must be positive");
        RadioLink.LandingHint clear24 = RadioLink.sampleStatic(RadioLink.BAND_24, 0.1, 0, 0, 0);
        RadioLink.LandingHint clear58 = RadioLink.sampleStatic(RadioLink.BAND_58, 0.1, 0, 0, 0);
        helper.assertTrue(clear58.quality() > clear24.quality(), "5.8 GHz should win in clear close-range line of sight");
        RadioLink.LandingHint wet24 = RadioLink.sampleStatic(RadioLink.BAND_24, 0.1, 0, 6, 0);
        RadioLink.LandingHint wet58 = RadioLink.sampleStatic(RadioLink.BAND_58, 0.1, 0, 6, 0);
        helper.assertTrue(wet24.quality() < clear24.quality() && wet58.quality() < clear58.quality(), "Water must attenuate both bands");
        RadioLink.LandingHint solid58 = RadioLink.sampleStatic(RadioLink.BAND_58, 0.1, 8, 0, 0);
        helper.assertTrue(solid58.quality() < blocked.quality(), "Lower band should penetrate solid obstacles better than 5.8 GHz");
        RadioLink.LandingHint jammed = RadioLink.sampleStatic(RadioLink.BAND_24, 0.1, 0, 0, 0.6);
        helper.assertTrue(jammed.quality() < near.quality(), "Interference must reduce link quality");
        helper.succeed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 40)
    public static void landing_evaluation_detects_safe_water_and_uneven(GameTestHelper helper) {
        for (int x = 1; x <= 7; x++) {
            for (int z = 1; z <= 7; z++) helper.setBlock(new BlockPos(x, 6, z), Blocks.STONE.defaultBlockState());
        }
        BlockPos center = helper.absolutePos(new BlockPos(4, 6, 4));
        double fromY = center.getY() + 4.0;
        FlightAutomation.LandingInfo safe = FlightAutomation.evaluateLanding(helper.getLevel(), center.getX() + 0.5, center.getZ() + 0.5, fromY, 8);
        helper.assertTrue(safe.protection() == AbstractDroneEntity.LandingProtection.NONE, "Flat stone platform should be safe to land");
        helper.assertTrue(Math.abs(safe.surfaceY() - (center.getY() + 1.0)) < 0.01, "Surface height mismatch");

        helper.setBlock(new BlockPos(4, 6, 4), Blocks.WATER.defaultBlockState());
        FlightAutomation.LandingInfo water = FlightAutomation.evaluateLanding(helper.getLevel(), center.getX() + 0.5, center.getZ() + 0.5, fromY, 8);
        helper.assertTrue(water.protection() == AbstractDroneEntity.LandingProtection.WATER, "Water below must trigger landing protection");

        helper.setBlock(new BlockPos(4, 6, 4), Blocks.STONE.defaultBlockState());
        helper.setBlock(new BlockPos(3, 6, 4), Blocks.STONE.defaultBlockState());
        helper.setBlock(new BlockPos(3, 7, 4), Blocks.STONE.defaultBlockState());
        helper.setBlock(new BlockPos(3, 8, 4), Blocks.STONE.defaultBlockState());
        FlightAutomation.LandingInfo uneven = FlightAutomation.evaluateLanding(helper.getLevel(), center.getX() + 0.5, center.getZ() + 0.5, fromY, 8);
        helper.assertTrue(uneven.protection() == AbstractDroneEntity.LandingProtection.UNEVEN, "Steep height difference must trigger uneven protection");
        helper.succeed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 140)
    public static void user_rth_ascends_and_can_be_cancelled(GameTestHelper helper) {
        AirSeriesDrone drone = helper.spawn(ModEntities.AIR_DRONE.get(), 5, 2, 5);
        drone.setHomePos(helper.absolutePos(new BlockPos(5, 2, 5)));
        helper.runAtTickTime(2, () -> {
            helper.assertTrue(drone.startReturnHome(AbstractDroneEntity.RthReason.USER, null), "RTH failed to start");
            helper.assertTrue(drone.isReturningHome(), "Drone is not returning home");
            helper.assertTrue(drone.getRthReason() == AbstractDroneEntity.RthReason.USER, "Wrong RTH reason");
            helper.assertTrue(drone.getRthPhase() == AbstractDroneEntity.RthPhase.ASCEND, "RTH must start by ascending");
        });
        helper.runAtTickTime(60, () -> {
            helper.assertTrue(drone.getY() > helper.absolutePos(BlockPos.ZERO).getY() + 4.0, "RTH did not climb toward clearance altitude");
            drone.returnHome();
            helper.assertTrue(!drone.isReturningHome(), "User RTH should cancel on a second return-home command");
            helper.succeed();
        });
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 360)
    public static void rth_holds_hover_over_water(GameTestHelper helper) {
        for (int x = 3; x <= 7; x++) {
            for (int z = 3; z <= 7; z++) helper.setBlock(new BlockPos(x, 1, z), Blocks.WATER.defaultBlockState());
        }
        AirSeriesDrone drone = helper.spawn(ModEntities.AIR_DRONE.get(), 5, 10, 5);
        drone.setHomePos(helper.absolutePos(new BlockPos(5, 1, 5)));
        helper.runAtTickTime(2, () -> helper.assertTrue(
                drone.startReturnHome(AbstractDroneEntity.RthReason.LOW_BATTERY, null), "RTH failed to start"));
        helper.runAtTickTime(300, () -> {
            BigChickenDroneMod.LOGGER.info("RTH over water at {} phase {} protection {} crashed {}",
                    drone.position(), drone.getRthPhase(), drone.getLandingProtection(), drone.isCrashed());
            helper.assertTrue(drone.getLandingProtection() == AbstractDroneEntity.LandingProtection.WATER,
                    "Water landing protection was not detected");
            helper.assertTrue(drone.getRthPhase() == AbstractDroneEntity.RthPhase.LANDING_HOLD,
                    "Drone should hover waiting for the pilot over water");
            helper.assertTrue(drone.getY() > helper.absolutePos(new BlockPos(5, 3, 5)).getY() && !drone.isCrashed(), "Drone must not descend into water");
            helper.succeed();
        });
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 60)
    public static void battery_forecast_tracks_endurance_and_dji_tiers(GameTestHelper helper) {
        for (int x = 2; x <= 8; x++) {
            for (int z = 2; z <= 8; z++) helper.setBlock(new BlockPos(x, 6, z), Blocks.STONE.defaultBlockState());
        }
        AbstractDroneEntity drone = helper.spawn(ModEntities.AIR_DRONE.get(), 5, 8, 5);
        drone.setHomePos(helper.absolutePos(new BlockPos(5, 7, 5)));
        drone.setBatteryLevel(80);
        helper.runAtTickTime(3, () -> {
            int remaining = drone.getPredictedFlightSeconds();
            helper.assertTrue(drone.getFlightTime() == 1800, "Air endurance seconds");
            helper.assertTrue(remaining > 1300 && remaining <= 1440,
                    "Remaining flight time must follow battery percentage, got " + remaining);
            helper.assertTrue(drone.getRthNeedSeconds() > drone.getLandNeedSeconds(),
                    "Returning home must need more energy than landing in place");
            helper.assertTrue(drone.getRthNeedSeconds() > 0 && drone.getLandNeedSeconds() > 0,
                    "Forecast budgets must be positive");
            helper.assertTrue(drone.getBatteryTier() == AbstractDroneEntity.BatteryTier.GREEN,
                    "80% near home should be green");

            int nearRthNeed = drone.getRthNeedSeconds();
            drone.setHomePos(drone.blockPosition().offset(120, 0, 0));
            helper.assertTrue(drone.getRthNeedSeconds() > nearRthNeed + 20,
                    "A distant home point must increase the return budget");
            helper.assertTrue(drone.getBatteryTier() == AbstractDroneEntity.BatteryTier.GREEN,
                    "80% is still green even with a distant home point");

            drone.setBatteryLevel(20);
            helper.assertTrue(drone.getPredictedFlightSeconds() == 360, "20% of 1800s must predict 360s");
            helper.assertTrue(drone.getBatteryTier() == AbstractDroneEntity.BatteryTier.YELLOW,
                    "20% is the return-only warning tier");

            drone.setBatteryLevel(2);
            helper.assertTrue(drone.getBatteryTier() == AbstractDroneEntity.BatteryTier.RED,
                    "2% is only enough to land");

            drone.setHomePos(helper.absolutePos(new BlockPos(5, 7, 5)));
            drone.setBatteryLevel(80);
            drone.setFlightMode(AbstractDroneEntity.FlightMode.SPORT);
            helper.assertTrue(drone.getPredictedFlightSeconds() < 900,
                    "Sport mode doubles drain and must shorten predicted endurance");
            drone.setFlightMode(AbstractDroneEntity.FlightMode.NORMAL);
            helper.assertTrue(drone.getPredictedFlightSeconds() > 1300,
                    "Returning to Normal mode restores normal endurance prediction");
            helper.succeed();
        });
    }

    // ------------------------------------------------------------------ 2.5.1 coverage additions

    @GameTest(template = TEMPLATE, timeoutTicks = 20)
    public static void radar_pilot_geometry_uses_body_frame_and_range(GameTestHelper helper) {
        RadarGeometry.PilotMarker ahead = RadarGeometry.pilotMarker(0f, 10, 10, 10, 16);
        helper.assertTrue(ahead.visible(), "Pilot marker must be visible");
        helper.assertTrue(ahead.forward() > 5.9 && Math.abs(ahead.right()) < 0.01,
                "Yaw 0 must put a pilot on +Z straight ahead, got f=" + ahead.forward() + " r=" + ahead.right());
        helper.assertTrue(ahead.inRange(8f) && !ahead.inRange(4f),
                "Pilot range clamp must follow the radar sensing range");

        RadarGeometry.PilotMarker west = RadarGeometry.pilotMarker(0f, 10, 10, 4, 10);
        helper.assertTrue(west.right() > 5.9 && Math.abs(west.forward()) < 0.01,
                "Yaw 0 looking +Z has its right side toward -X");

        RadarGeometry.PilotMarker westAt90 = RadarGeometry.pilotMarker(90f, 10, 10, 4, 10);
        helper.assertTrue(westAt90.forward() > 5.9 && Math.abs(westAt90.right()) < 0.01,
                "Yaw 90 must look toward -X");

        RadarGeometry.PilotMarker far = RadarGeometry.pilotMarker(0f, 10, 10, 10, 50);
        helper.assertTrue(!far.inRange(15f), "Out-of-range pilot must be flagged for the edge arrow");
        helper.assertTrue(far.dirForward() > 0.999f && Math.abs(far.dirRight()) < 0.001f,
                "Out-of-range pilot must keep a unit direction for the edge arrow");
        helper.succeed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 120)
    public static void intelligent_track_requires_target_and_closes_in(GameTestHelper helper) {
        AirSeriesDrone drone = helper.spawn(ModEntities.AIR_DRONE.get(), 2, 5, 3);
        var noTarget = drone.handleCommand(null, ModNetwork.CMD_TRACK_ZOOM_IN, 0, 0, 0);
        helper.assertTrue(drone.getAutoMode() == AbstractDroneEntity.AutoMode.NONE,
                "Tracking must not start without a living target");
        helper.assertTrue(noTarget != null, "Tracking command must report a status message");

        var cow = helper.spawnWithNoFreeWill(EntityType.COW, 6, 5, 4);
        double initial = horizontalDistance(drone.position(), cow.position());
        helper.runAtTickTime(2, () -> {
            drone.handleCommand(null, ModNetwork.CMD_TRACK_ZOOM_IN, 0, 0, 0);
            helper.assertTrue(drone.getAutoMode() == AbstractDroneEntity.AutoMode.TRACK_ZOOM_IN,
                    "Zoom-in ActiveTrack did not start with a nearby target");
            helper.assertTrue(drone.hasAutoCamera(), "Tracking must drive the gimbal automatically");
        });
        helper.runAtTickTime(90, () -> {
            double now = horizontalDistance(drone.position(), cow.position());
            BigChickenDroneMod.LOGGER.info("Track zoom-in horizontal distance {} -> {}", initial, now);
            helper.assertTrue(now < initial - 0.6,
                    "Zoom-in tracking should close the distance, was " + initial + " now " + now);
            helper.assertTrue(drone.getAutoPitch() != AbstractDroneEntity.AUTO_PITCH_MANUAL,
                    "Tracking should aim the gimbal at the target");
            drone.handleCommand(null, ModNetwork.CMD_STOP_AUTO, 0, 0, 0);
            helper.assertTrue(drone.getAutoMode() == AbstractDroneEntity.AutoMode.NONE,
                    "Stop automation must return to idle");
            helper.assertTrue(drone.getAutoPitch() == AbstractDroneEntity.AUTO_PITCH_MANUAL,
                    "Stopping automation must release the gimbal");
            helper.succeed();
        });
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 100)
    public static void poi_orbit_aims_camera_and_moves(GameTestHelper helper) {
        AirSeriesDrone drone = helper.spawn(ModEntities.AIR_DRONE.get(), 5, 8, 5);
        BlockPos centerBlock = helper.absolutePos(new BlockPos(5, 6, 9));
        double cx = centerBlock.getX() + 0.5, cy = centerBlock.getY(), cz = centerBlock.getZ() + 0.5;
        Vec3 start = drone.position();
        helper.runAtTickTime(2, () -> {
            drone.handleCommand(null, ModNetwork.CMD_POI_ORBIT, cx, cy, cz);
            helper.assertTrue(drone.getAutoMode() == AbstractDroneEntity.AutoMode.POI_ORBIT,
                    "POI orbit did not start");
        });
        helper.runAtTickTime(75, () -> {
            Vec3 now = drone.position();
            helper.assertTrue(now.distanceTo(start) > 0.25, "POI orbit must move the aircraft around the point");
            helper.assertTrue(drone.hasAutoCamera(), "POI orbit must aim the gimbal");
            helper.assertTrue(drone.getAutoPitch() != AbstractDroneEntity.AUTO_PITCH_MANUAL,
                    "POI orbit must sync an automatic gimbal pitch");
            helper.assertTrue(drone.getAutoPitch() >= -90f && drone.getAutoPitch() <= 70f,
                    "Automatic gimbal pitch must stay within the gimbal envelope, got " + drone.getAutoPitch());
            drone.handleCommand(null, ModNetwork.CMD_STOP_AUTO, 0, 0, 0);
            helper.assertTrue(drone.getAutoMode() == AbstractDroneEntity.AutoMode.NONE,
                    "Stop automation must end POI orbit");
            helper.assertTrue(drone.getAutoPitch() == AbstractDroneEntity.AUTO_PITCH_MANUAL,
                    "Stopping automation must release the gimbal");
            helper.succeed();
        });
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 90)
    public static void cruise_holds_heading_until_toggled(GameTestHelper helper) {
        AirSeriesDrone drone = helper.spawn(ModEntities.AIR_DRONE.get(), 5, 8, 3);
        Vec3 start = drone.position();
        float[] yaw = {0f};
        helper.runAtTickTime(2, () -> {
            yaw[0] = drone.getYRot();
            drone.handleCommand(null, ModNetwork.CMD_CRUISE_TOGGLE, 0, 0, 0);
            helper.assertTrue(drone.getAutoMode() == AbstractDroneEntity.AutoMode.CRUISE,
                    "Cruise control did not start");
        });
        helper.runAtTickTime(55, () -> {
            Vec3 delta = drone.position().subtract(start);
            double radians = Math.toRadians(yaw[0]);
            double along = delta.x * -Math.sin(radians) + delta.z * Math.cos(radians);
            helper.assertTrue(along > 0.4, "Cruise should travel forward, moved " + along);
            helper.assertTrue(Math.abs(drone.getY() - start.y) < 0.3, "Level cruise must hold altitude");
            helper.assertTrue(drone.getAutoMode() == AbstractDroneEntity.AutoMode.CRUISE,
                    "Cruise ended before it was toggled off");
            drone.handleCommand(null, ModNetwork.CMD_CRUISE_TOGGLE, 0, 0, 0);
            helper.assertTrue(drone.getAutoMode() == AbstractDroneEntity.AutoMode.NONE,
                    "Second cruise toggle must stop cruise control");
            helper.succeed();
        });
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 300)
    public static void waypoint_mission_records_and_completes(GameTestHelper helper) {
        AirSeriesDrone drone = helper.spawn(ModEntities.AIR_DRONE.get(), 5, 4, 3);
        Vec3 first = drone.position();
        drone.handleCommand(null, ModNetwork.CMD_WAYPOINT_ADD, 0, 0, 0);
        drone.setPos(first.x, first.y, first.z + 4.0);
        drone.handleCommand(null, ModNetwork.CMD_WAYPOINT_ADD, 0, 0, 0);
        drone.setPos(first.x, first.y, first.z);
        helper.assertTrue(drone.getWaypointCount() == 2, "Two waypoints should be recorded");
        helper.assertTrue(drone.getAutomation().save().getList("Waypoints", 10).size() == 2,
                "Waypoints must be stored in the automation tag");
        helper.runAtTickTime(2, () -> {
            drone.handleCommand(null, ModNetwork.CMD_WAYPOINT_START, 0, 0, 0);
            helper.assertTrue(drone.getAutoMode() == AbstractDroneEntity.AutoMode.WAYPOINT_MISSION,
                    "Waypoint mission did not start");
        });
        helper.runAtTickTime(55, () -> {
            helper.assertTrue(drone.getAutoProgress() >= 1, "First waypoint should be marked as reached");
            helper.assertTrue(drone.getAutoMode() == AbstractDroneEntity.AutoMode.WAYPOINT_MISSION,
                    "Mission must continue to the second waypoint");
            helper.assertTrue(drone.getAutoPitch() != AbstractDroneEntity.AUTO_PITCH_MANUAL,
                    "Waypoint mission must control the gimbal");
        });
        helper.runAtTickTime(260, () -> {
            BigChickenDroneMod.LOGGER.info("Waypoint mission finished mode {} progress {} pos {}",
                    drone.getAutoMode(), drone.getAutoProgress(), drone.position());
            helper.assertTrue(drone.getAutoMode() == AbstractDroneEntity.AutoMode.NONE,
                    "Waypoint mission did not finish");
            helper.assertTrue(drone.getWaypointCount() == 2, "Waypoints should remain for a repeat flight");
            Vec3 secondPoint = new Vec3(first.x, first.y, first.z + 4.0);
            helper.assertTrue(drone.position().distanceTo(secondPoint) < 1.6,
                    "Drone should finish above the last waypoint, at " + drone.position());
            helper.succeed();
        });
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 230)
    public static void quick_shot_progresses_and_finishes(GameTestHelper helper) {
        AirSeriesDrone drone = helper.spawn(ModEntities.AIR_DRONE.get(), 5, 4, 5);
        helper.runAtTickTime(2, () -> {
            drone.handleCommand(null, ModNetwork.CMD_QUICK_DRONIE, 0, 0, 0);
            helper.assertTrue(drone.getAutoMode() == AbstractDroneEntity.AutoMode.QUICK_DRONIE,
                    "QuickShot Dronie did not start");
            helper.assertTrue(drone.hasAutoCamera(), "QuickShot must drive the camera");
        });
        helper.runAtTickTime(70, () -> {
            helper.assertTrue(drone.getAutoProgress() > 10 && drone.getAutoProgress() < 100,
                    "QuickShot should report intermediate progress, got " + drone.getAutoProgress());
            helper.assertTrue(drone.getAutoPitch() != AbstractDroneEntity.AUTO_PITCH_MANUAL,
                    "QuickShot must aim the gimbal at the subject");
        });
        helper.runAtTickTime(210, () -> {
            helper.assertTrue(drone.getAutoMode() == AbstractDroneEntity.AutoMode.NONE,
                    "QuickShot Dronie should finish after its duration");
            helper.assertTrue(drone.getAutoProgress() == 0, "Finished QuickShot must reset progress");
            helper.assertTrue(drone.getAutoPitch() == AbstractDroneEntity.AUTO_PITCH_MANUAL,
                    "Finished QuickShot must release the gimbal");
            helper.succeed();
        });
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 30)
    public static void low_battery_triggers_return_home(GameTestHelper helper) {
        AirSeriesDrone drone = helper.spawn(ModEntities.AIR_DRONE.get(), 5, 8, 5);
        Vec3 p = drone.position();
        drone.setHomePos(helper.absolutePos(new BlockPos(5, 5, 5)));
        drone.setFlightTarget(p.x, p.y, p.z + 6.0);
        drone.setBatteryLevel(AbstractDroneEntity.LOW_BATTERY_RTH);
        helper.runAtTickTime(4, () -> {
            helper.assertTrue(drone.isReturningHome(), "Low battery must trigger automatic return home");
            helper.assertTrue(drone.getRthReason() == AbstractDroneEntity.RthReason.LOW_BATTERY,
                    "RTH reason must be LOW_BATTERY, got " + drone.getRthReason());
            helper.assertTrue(drone.getRthPhase() == AbstractDroneEntity.RthPhase.ASCEND,
                    "Low battery RTH must start by ascending");
            helper.succeed();
        });
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 90)
    public static void signal_loss_triggers_failsafe_return_home(GameTestHelper helper) {
        AirSeriesDrone drone = helper.spawn(ModEntities.AIR_DRONE.get(), 5, 8, 5);
        helper.setBlock(new BlockPos(5, 1, 5), Blocks.STONE.defaultBlockState());
        helper.runAtTickTime(2, () -> {
            drone.setHomePos(helper.absolutePos(new BlockPos(5, 2, 5)));
            // A controller UUID with no reachable pilot in the level simulates a lost remote link.
            drone.setController(java.util.UUID.randomUUID(), 0, 0f);
            helper.assertTrue(drone.isUnderControl(), "Controller should be registered before the link drops");
        });
        helper.runAtTickTime(30, () -> {
            helper.assertTrue(!drone.isReturningHome(),
                    "Failsafe must wait for the full 40-tick loss window before returning");
            helper.assertTrue(drone.isUnderControl(), "Control should still be registered while loss is being timed");
        });
        helper.runAtTickTime(58, () -> {
            helper.assertTrue(drone.isReturningHome(), "Lost pilot must trigger failsafe RTH");
            helper.assertTrue(drone.getRthReason() == AbstractDroneEntity.RthReason.SIGNAL_LOST,
                    "RTH reason must be SIGNAL_LOST, got " + drone.getRthReason());
            helper.assertTrue(!drone.isUnderControl(), "Failsafe RTH must release manual control");
            helper.succeed();
        });
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 20)
    public static void control_watchdog_prioritizes_failsafe_rth_over_stale_hover(GameTestHelper helper) {
        helper.assertTrue(AbstractDroneEntity.evaluateControlWatchdog(true, false, 60, 0)
                        == AbstractDroneEntity.ControlWatchdog.NONE,
                "A healthy link with recent control input must do nothing");
        helper.assertTrue(AbstractDroneEntity.evaluateControlWatchdog(true, false, 61, 0)
                        == AbstractDroneEntity.ControlWatchdog.HOVER,
                "A healthy link with 61 ticks of stale input must hover, not return home");
        helper.assertTrue(AbstractDroneEntity.evaluateControlWatchdog(false, false, 61, 39)
                        == AbstractDroneEntity.ControlWatchdog.NONE,
                "Unreachable pilot must wait for the 40th lost tick");
        helper.assertTrue(AbstractDroneEntity.evaluateControlWatchdog(false, false, 61, 40)
                        == AbstractDroneEntity.ControlWatchdog.RETURN_HOME,
                "Unreachable pilot must trigger failsafe RTH at 40 ticks even when input is stale");
        helper.assertTrue(AbstractDroneEntity.evaluateControlWatchdog(true, true, 61, 39)
                        == AbstractDroneEntity.ControlWatchdog.NONE,
                "Lost link must be counted before triggering RTH");
        helper.assertTrue(AbstractDroneEntity.evaluateControlWatchdog(true, true, 10, 40)
                        == AbstractDroneEntity.ControlWatchdog.RETURN_HOME,
                "Lost link must trigger RTH at 40 ticks regardless of control staleness");
        helper.assertTrue(AbstractDroneEntity.evaluateControlWatchdog(true, false, 10, 40)
                        == AbstractDroneEntity.ControlWatchdog.NONE,
                "Once the link recovers the loss counter must no longer trigger a return");
        helper.succeed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 60)
    public static void radio_link_tick_tracks_pilot_distance_and_loss(GameTestHelper helper) {
        AirSeriesDrone drone = helper.spawn(ModEntities.AIR_DRONE.get(), 5, 8, 5);
        Player pilot = helper.makeMockPlayer();
        Vec3 p = drone.position();
        pilot.setPos(p.x + 3.0, p.y, p.z);
        RadioLink radio = drone.getRadio();
        for (long step = 0; step < 12; step++) radio.tick(drone, pilot, step);
        int nearSignal = drone.getLinkSignal();
        helper.assertTrue(nearSignal > 55, "Close pilot should give a strong link, got " + nearSignal);
        helper.assertTrue(drone.getLinkStatus() == RadioLink.STATUS_NORMAL,
                "Close link must be normal, got " + drone.getLinkStatus());
        helper.assertTrue(radio.signal() == nearSignal, "Radio state must be synced to the entity");

        BlockPos far = helper.absolutePos(new BlockPos(5, 8, 5));
        pilot.setPos(far.getX() + 1200.0, far.getY(), far.getZ());
        for (long step = 12; step < 60; step++) radio.tick(drone, pilot, step);
        int farSignal = drone.getLinkSignal();
        BigChickenDroneMod.LOGGER.info("Radio near {} -> far {} status {}", nearSignal, farSignal, drone.getLinkStatus());
        helper.assertTrue(farSignal < nearSignal - 35,
                "Distance beyond range must weaken the link: " + nearSignal + " -> " + farSignal);
        helper.assertTrue(drone.isVideoLinkLost(),
                "Link 1200 blocks away should be lost, status " + drone.getLinkStatus());

        radio.tick(drone, null, 61);
        helper.assertTrue(drone.isVideoLinkLost() && drone.getLinkSignal() == 0,
                "Missing pilot must drop the video link immediately");
        helper.assertTrue(drone.getLinkInterference() >= 0, "Interference readout must stay valid");
        helper.succeed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 580)
    public static void rth_lands_on_safe_ground(GameTestHelper helper) {
        for (int x = 3; x <= 7; x++) {
            for (int z = 3; z <= 7; z++) helper.setBlock(new BlockPos(x, 1, z), Blocks.STONE.defaultBlockState());
        }
        AirSeriesDrone drone = helper.spawn(ModEntities.AIR_DRONE.get(), 5, 4, 5);
        BlockPos home = helper.absolutePos(new BlockPos(5, 2, 5));
        drone.setHomePos(home);
        drone.setBatteryLevel(80);
        helper.runAtTickTime(2, () -> helper.assertTrue(
                drone.startReturnHome(AbstractDroneEntity.RthReason.USER, null), "RTH failed to start"));
        helper.runAtTickTime(220, () -> {
            helper.assertTrue(drone.isReturningHome(), "RTH should still be descending at tick 220");
            helper.assertTrue(drone.getRthPhase() == AbstractDroneEntity.RthPhase.DESCEND
                            || drone.getRthPhase() == AbstractDroneEntity.RthPhase.LANDING_HOLD,
                    "RTH should be descending or protecting at tick 220, phase " + drone.getRthPhase());
            helper.assertTrue(drone.getLandingProtection() == AbstractDroneEntity.LandingProtection.NONE,
                    "Flat stone platform must not trigger landing protection");
            helper.assertTrue(drone.getAutoPitch() <= -80f,
                    "Gimbal should point down while descending, pitch " + drone.getAutoPitch());
            helper.assertTrue(drone.getRthSurfaceY() > home.getY() - 0.5,
                    "RTH should track the ground surface height, got " + drone.getRthSurfaceY());
        });
        helper.runAtTickTime(540, () -> {
            BigChickenDroneMod.LOGGER.info("RTH landing at {}, phase {}, protection {}, crashed {}",
                    drone.position(), drone.getRthPhase(), drone.getLandingProtection(), drone.isCrashed());
            helper.assertTrue(drone.getRthPhase() == AbstractDroneEntity.RthPhase.LANDED,
                    "RTH should land on a safe platform, phase " + drone.getRthPhase());
            helper.assertTrue(!drone.isReturningHome() && !drone.hasActiveFlight(),
                    "Landed drone must stop automatic flight");
            helper.assertTrue(!drone.isCrashed(), "Safe landing must not damage the drone");
            helper.assertTrue(drone.getAutoPitch() == AbstractDroneEntity.AUTO_PITCH_MANUAL,
                    "Landed drone must release the gimbal");
            helper.assertTrue(Math.abs(drone.getY() - (home.getY() + 0.25)) < 0.6,
                    "Drone should settle just above the platform, at " + drone.getY());
            helper.succeed();
        });
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 20)
    public static void descend_hold_trigger_requires_fresh_input_above_ground(GameTestHelper helper) {
        int threshold = AbstractDroneEntity.LAND_HOLD_TRIGGER_TICKS;
        double nearGround = 1.2;
        double maxAgl = AbstractDroneEntity.LANDING_TRIGGER_MAX_AGL;
        helper.assertTrue(!AbstractDroneEntity.shouldStartDescendLanding(true, true, true, nearGround, threshold - 1),
                "Landing must wait for the full descend hold window");
        helper.assertTrue(AbstractDroneEntity.shouldStartDescendLanding(true, true, true, nearGround, threshold),
                "Holding only descend within 2 blocks above ground should start landing at the threshold");
        helper.assertTrue(AbstractDroneEntity.shouldStartDescendLanding(true, true, true, maxAgl, threshold),
                "Exactly 2 blocks above the surface is still inside the landing trigger window");
        helper.assertTrue(!AbstractDroneEntity.shouldStartDescendLanding(true, true, true, maxAgl + 0.5, threshold + 5),
                "Holding descend higher than 2 blocks above ground must stay manual descent");
        helper.assertTrue(!AbstractDroneEntity.shouldStartDescendLanding(true, true, true, 0.0, threshold + 5),
                "A drone resting on the surface must not start auto landing");
        helper.assertTrue(!AbstractDroneEntity.shouldStartDescendLanding(false, true, true, nearGround, threshold + 5),
                "Other stick input must not start auto landing");
        helper.assertTrue(!AbstractDroneEntity.shouldStartDescendLanding(true, false, true, nearGround, threshold + 5),
                "A drone already landed / in an automatic task must not start auto landing");
        helper.assertTrue(!AbstractDroneEntity.shouldStartDescendLanding(true, true, false, nearGround, threshold + 5),
                "An unreachable pilot must not start auto landing");
        helper.succeed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 40)
    public static void hold_descend_landing_requires_two_block_agl_window(GameTestHelper helper) {
        for (int x = 3; x <= 7; x++) {
            for (int z = 3; z <= 7; z++) helper.setBlock(new BlockPos(x, 1, z), Blocks.STONE.defaultBlockState());
        }
        AirSeriesDrone drone = helper.spawn(ModEntities.AIR_DRONE.get(), 5, 8, 5);
        BlockPos base = helper.absolutePos(BlockPos.ZERO);
        helper.runAtTickTime(2, () -> {
            double high = drone.heightAboveLandingSurface();
            BigChickenDroneMod.LOGGER.info("Hold-descend AGL high {}", high);
            helper.assertTrue(high > AbstractDroneEntity.LANDING_TRIGGER_MAX_AGL + 3.0,
                    "Drone 6 blocks above the platform must measure a high AGL, got " + high);
            helper.assertTrue(!AbstractDroneEntity.isInLandingTriggerWindow(high),
                    "Holding descend 6 blocks up must not arm auto landing");
            helper.assertTrue(!AbstractDroneEntity.shouldStartDescendLanding(true, true, true, high, 200),
                    "No amount of holding descend high in the air may start auto landing");
            drone.setPos(drone.getX(), base.getY() + 2.0 + 1.5, drone.getZ());
            double low = drone.heightAboveLandingSurface();
            helper.assertTrue(Math.abs(low - 1.5) < 0.2,
                    "Drone 1.5 blocks above the platform should measure about 1.5, got " + low);
            helper.assertTrue(AbstractDroneEntity.isInLandingTriggerWindow(low),
                    "1.5 blocks above ground must be inside the landing trigger window");
            helper.assertTrue(AbstractDroneEntity.shouldStartDescendLanding(true, true, true, low,
                            AbstractDroneEntity.LAND_HOLD_TRIGGER_TICKS),
                    "1.5 blocks above ground after a full 1-second hold must start auto landing");
            helper.succeed();
        });
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 420)
    public static void hold_descend_landing_lands_on_normal_ground(GameTestHelper helper) {
        for (int x = 3; x <= 7; x++) {
            for (int z = 3; z <= 7; z++) helper.setBlock(new BlockPos(x, 1, z), Blocks.STONE.defaultBlockState());
        }
        AirSeriesDrone drone = helper.spawn(ModEntities.AIR_DRONE.get(), 5, 8, 5);
        BlockPos base = helper.absolutePos(BlockPos.ZERO);
        double platformY = base.getY() + 2.0;
        helper.runAtTickTime(2, () -> {
            helper.assertTrue(drone.startLanding(null), "Landing at current position failed to start");
            helper.assertTrue(!drone.startLanding(null), "A second landing request must not restart the landing");
            helper.assertTrue(drone.isReturningHome(), "Landing must reuse the automated descent state");
            helper.assertTrue(drone.getRthReason() == AbstractDroneEntity.RthReason.LANDING,
                    "Landing reason must be LANDING, got " + drone.getRthReason());
            helper.assertTrue(drone.getRthPhase() == AbstractDroneEntity.RthPhase.DESCEND,
                    "Landing must start directly in the descent phase");
        });
        helper.runAtTickTime(100, () -> {
            helper.assertTrue(drone.getLandingProtection() == AbstractDroneEntity.LandingProtection.NONE,
                    "Normal ground must be treated as a landing surface, not an obstacle");
            helper.assertTrue(drone.getRthPhase() == AbstractDroneEntity.RthPhase.DESCEND,
                    "Landing should still be descending at tick 100, phase " + drone.getRthPhase());
            helper.assertTrue(drone.getAutoPitch() <= -80f, "Gimbal should point down while landing");
            helper.assertTrue(!drone.isCrashed(), "Landing must not crash the drone");
        });
        helper.runAtTickTime(400, () -> {
            BigChickenDroneMod.LOGGER.info("Hold-descend landing at {}, phase {}, protection {}, crashed {}",
                    drone.position(), drone.getRthPhase(), drone.getLandingProtection(), drone.isCrashed());
            helper.assertTrue(drone.getRthPhase() == AbstractDroneEntity.RthPhase.LANDED,
                    "Landing should finish on normal ground, phase " + drone.getRthPhase());
            helper.assertTrue(!drone.isReturningHome() && !drone.hasActiveFlight(),
                    "Landed drone must stop automatic flight");
            helper.assertTrue(!drone.isCrashed(), "Safe landing must not damage the drone");
            helper.assertTrue(drone.getAutoPitch() == AbstractDroneEntity.AUTO_PITCH_MANUAL,
                    "Landed drone must release the gimbal");
            helper.assertTrue(Math.abs(drone.getY() - (platformY + 0.25)) < 0.7,
                    "Drone should settle just above the platform, at " + drone.getY() + " (surface " + platformY + ")");
            helper.succeed();
        });
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 240)
    public static void hold_descend_landing_holds_over_obstacle(GameTestHelper helper) {
        for (int x = 3; x <= 7; x++) {
            for (int z = 3; z <= 7; z++) helper.setBlock(new BlockPos(x, 1, z), Blocks.WATER.defaultBlockState());
        }
        AirSeriesDrone drone = helper.spawn(ModEntities.AIR_DRONE.get(), 5, 6, 5);
        BlockPos base = helper.absolutePos(BlockPos.ZERO);
        helper.runAtTickTime(2, () -> helper.assertTrue(drone.startLanding(null), "Landing over water failed to start"));
        helper.runAtTickTime(200, () -> {
            BigChickenDroneMod.LOGGER.info("Hold-descend obstacle hold at {}, phase {}, protection {}, crashed {}",
                    drone.position(), drone.getRthPhase(), drone.getLandingProtection(), drone.isCrashed());
            helper.assertTrue(drone.getRthPhase() == AbstractDroneEntity.RthPhase.LANDING_HOLD,
                    "Water below must stop the descent and hover, phase " + drone.getRthPhase());
            helper.assertTrue(drone.getLandingProtection() == AbstractDroneEntity.LandingProtection.WATER,
                    "Water below must be reported as a landing obstacle / protection");
            helper.assertTrue(drone.getRthReason() == AbstractDroneEntity.RthReason.LANDING,
                    "Reason must stay LANDING during the obstacle hold");
            helper.assertTrue(drone.isReturningHome(), "Obstacle hold must keep the landing flow active");
            helper.assertTrue(drone.getY() > base.getY() + 4.0 && !drone.isCrashed(),
                    "Drone must hover above the water instead of landing in it, at " + drone.getY());
            helper.succeed();
        });
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 40)
    public static void pure_descend_does_not_treat_ground_as_apas_obstacle(GameTestHelper helper) {
        for (int x = 3; x <= 7; x++) {
            for (int z = 3; z <= 7; z++) helper.setBlock(new BlockPos(x, 1, z), Blocks.STONE.defaultBlockState());
        }
        AirSeriesDrone drone = helper.spawn(ModEntities.AIR_DRONE.get(), 5, 3, 5);
        Vec3 request = new Vec3(0, -0.05, 0);
        drone.setApasMode(AbstractDroneEntity.ApasMode.BYPASS);
        Vec3 steered = ApasNavigator.steer(drone, request, new Vec3(0, -1, 0));
        helper.assertTrue(steered.y < 0 && Math.abs(steered.y - request.y) < 1.0E-6 && steered.x == 0 && steered.z == 0,
                "Pure descent must not be bypassed upward by APAS, got " + steered);
        helper.assertTrue(drone.getAvoidanceState() != 2, "Normal ground below must not trigger APAS braking");
        drone.setApasMode(AbstractDroneEntity.ApasMode.BRAKE);
        Vec3 braked = ApasNavigator.steer(drone, request, new Vec3(0, -1, 0));
        helper.assertTrue(Math.abs(braked.y - request.y) < 1.0E-6 && braked.x == 0 && braked.z == 0,
                "Brake mode must not block a pure descent over normal ground, got " + braked);
        helper.succeed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 20)
    public static void hud_layout_keeps_panels_from_overlapping(GameTestHelper helper) {
        int[][] sizes = {{495, 240}, {480, 240}, {540, 240}, {640, 360}, {960, 540}, {400, 220}, {360, 200}, {360, 160}};
        for (int[] size : sizes) {
            int w = size[0], h = size[1];
            helper.assertTrue(HudLayout.hasRightPanels(w), "Screens >= 360 gui px should show the right column, got " + w);
            HudLayout.Rect link = HudLayout.linkPanel(w);
            HudLayout.Rect battery = HudLayout.batteryPanel(w);
            helper.assertTrue(link.right() == w - 6 && link.left() == w - 178,
                    "Right column must hug the right screen edge at width " + w + ": " + link);
            helper.assertTrue(!link.intersects(battery), "Link panel and battery card must not overlap at width " + w);
            helper.assertTrue(HudLayout.topBandRight(w, true) <= link.left(),
                    "Top-left strip bound must stay left of the right column at width " + w);
            int rightBound = HudLayout.freeRightBound(w, true);
            HudLayout.Rect banner = HudLayout.banner(w, rightBound);
            helper.assertTrue(!banner.intersects(link) && !banner.intersects(battery),
                    "Status banner must not overlap the right column at " + w + "x" + h + ": " + banner);
            helper.assertTrue(banner.left() >= 4 && banner.right() <= w - 4,
                    "Status banner must stay on screen at width " + w + ": " + banner);

            // Telemetry parameter bar: always docked to the very bottom of the screen.
            int radius = h <= HudLayout.COMPACT_MAX_HEIGHT ? 34 : 48;
            int radarX = 15 + radius;
            int radarY = h - radius - 24;
            HudLayout.Rect radarRect = new HudLayout.Rect(15, radarY - radius, radarX + radius, radarY + radius);
            HudLayout.Telemetry telemetry = HudLayout.bottomTelemetry(w, h, radarX + radius + 8);
            HudLayout.Rect bar = telemetry.panel();
            HudLayout.Rect card = HudLayout.cameraCard(w, h, bar);
            helper.assertTrue(bar.bottom() == h - HudLayout.TELEMETRY_BOTTOM_MARGIN,
                    "Parameter bar must sit on the bottom edge at " + w + "x" + h + ": " + bar);
            helper.assertTrue(bar.top() >= 60, "Parameter bar must not climb into the top band at " + w + "x" + h + ": " + bar);
            helper.assertTrue(bar.left() >= 5 && bar.right() <= w - 5,
                    "Parameter bar must stay on screen at width " + w + ": " + bar);
            helper.assertTrue(!bar.intersects(link) && !bar.intersects(battery),
                    "Parameter bar must not overlap the right column at " + w + "x" + h + ": " + bar);
            helper.assertTrue(!bar.intersects(banner),
                    "Parameter bar must not overlap the status banner at " + w + "x" + h);
            helper.assertTrue(!bar.intersects(radarRect),
                    "Parameter bar must not overlap the radar at " + w + "x" + h + ": " + bar + " vs " + radarRect);
            helper.assertTrue(!bar.intersects(card),
                    "Parameter bar must not overlap the camera card at " + w + "x" + h + ": " + bar + " vs " + card);
            helper.assertTrue(card.left() >= 0 && card.right() == w - 6 && card.bottom() <= h - 4,
                    "Camera card must stay on screen at " + w + "x" + h + ": " + card);
            helper.assertTrue(card.top() >= 60, "Camera card must not climb into the top band at " + w + "x" + h + ": " + card);
            int lastCellRight = telemetry.twoRows()
                    ? telemetry.firstX() + telemetry.spacing() + 20
                    : telemetry.firstX() + telemetry.spacing() * 3 + 20;
            helper.assertTrue(lastCellRight <= bar.right(),
                    "Telemetry cells must fit inside their panel at " + w + "x" + h + ", cells end at " + lastCellRight);
        }
        HudLayout.Telemetry narrow = HudLayout.bottomTelemetry(300, 240, 91);
        helper.assertTrue(narrow.twoRows() && narrow.panel().left() >= 5 && narrow.panel().right() <= 300 - 4,
                "Narrow telemetry must fall back to two rows on screen, got " + narrow.panel());
        helper.succeed();
    }

    private static double horizontalDistance(Vec3 a, Vec3 b) {
        return Math.hypot(a.x - b.x, a.z - b.z);
    }

    private static int relZ(GameTestHelper helper, AbstractDroneEntity drone) {
        return drone.blockPosition().getZ() - helper.absolutePos(BlockPos.ZERO).getZ();
    }

    private static void testWallBypass(GameTestHelper helper, AbstractDroneEntity drone) {
        for (int x = 3; x <= 7; x++) {
            for (int y = 1; y <= 5; y++) helper.setBlock(new BlockPos(x, y, 4), Blocks.STONE.defaultBlockState());
        }
        drone.setFlightTarget(drone.getX(), drone.getY(), drone.getZ() + 7);
        helper.runAtTickTime(150, () -> {
            BigChickenDroneMod.LOGGER.info("APAS {} finished at {}, relZ {}, state {}, damage {}",
                    drone.getSeries(), drone.position(), relZ(helper, drone), drone.getAvoidanceState(), drone.getDamageLevel());
            helper.assertTrue(relZ(helper, drone) > 5, "APAS did not route this series around the wall");
            helper.assertTrue(!drone.isCrashed(), "Drone crashed while bypassing the wall");
            helper.assertTrue(drone.getDamageLevel() < 10, "Bypass caused unnecessary collision damage");
            helper.succeed();
        });
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 150)
    public static void apas_brakes_when_boxed_in(GameTestHelper helper) {
        for (int x = 2; x <= 8; x++) {
            for (int z = 1; z <= 8; z++) {
                helper.setBlock(new BlockPos(x, 3, z), Blocks.STONE.defaultBlockState());
            }
            for (int y = 1; y <= 2; y++) {
                helper.setBlock(new BlockPos(x, y, 3), Blocks.STONE.defaultBlockState());
                helper.setBlock(new BlockPos(x, y, 6), Blocks.STONE.defaultBlockState());
            }
        }
        for (int z = 1; z <= 6; z++) {
            for (int y = 1; y <= 2; y++) {
                helper.setBlock(new BlockPos(4, y, z), Blocks.STONE.defaultBlockState());
                helper.setBlock(new BlockPos(6, y, z), Blocks.STONE.defaultBlockState());
            }
        }
        AirSeriesDrone drone = helper.spawn(ModEntities.AIR_DRONE.get(), 5, 2, 2);
        drone.setFlightTarget(drone.getX(), drone.getY(), drone.getZ() + 6);
        helper.runAtTickTime(70, () -> {
            BigChickenDroneMod.LOGGER.info("Enclosed APAS finished at {}, state {}, damage {}, returning {}",
                    drone.position(), drone.getAvoidanceState(), drone.getDamageLevel(), drone.isReturningHome());
            helper.assertTrue(relZ(helper, drone) < 2.7, "Drone penetrated a sealed obstacle");
            helper.assertTrue(drone.getAvoidanceState() == 2, "APAS did not enter braking state");
            helper.assertTrue(drone.getDamageLevel() == 0, "Braking should prevent collision damage");
            helper.succeed();
        });
    }

    // ------------------------------------------------------------------ 2.7.0 collision fall / RTH heading / gimbal pitch

    @GameTest(template = TEMPLATE, timeoutTicks = 160)
    public static void collision_cuts_power_and_falls(GameTestHelper helper) {
        for (int x = 2; x <= 8; x++) {
            for (int z = 1; z <= 8; z++) helper.setBlock(new BlockPos(x, 1, z), Blocks.STONE.defaultBlockState());
        }
        for (int x = 3; x <= 7; x++) {
            for (int y = 2; y <= 8; y++) helper.setBlock(new BlockPos(x, y, 4), Blocks.STONE.defaultBlockState());
        }
        AirSeriesDrone drone = helper.spawn(ModEntities.AIR_DRONE.get(), 5, 6, 1);
        drone.setApasMode(AbstractDroneEntity.ApasMode.OFF);
        drone.setFlightTarget(drone.getX(), drone.getY(), drone.getZ() + 7);
        double baseY = helper.absolutePos(BlockPos.ZERO).getY();
        helper.runAtTickTime(30, () -> {
            BigChickenDroneMod.LOGGER.info("Collision fall at {} falling {} crashed {} damage {} phase {}",
                    drone.position(), drone.isFalling(), drone.isCrashed(), drone.getDamageLevel(), drone.getRthPhase());
            helper.assertTrue(drone.isFalling() || drone.isCrashed(),
                    "Touching a wall must cut power and drop the drone instead of flying on");
            helper.assertTrue(drone.getDeltaMovement().y <= 0.01, "A falling drone must not keep climbing");
            helper.assertTrue(!drone.isReturningHome() && drone.getAutoMode() == AbstractDroneEntity.AutoMode.NONE,
                    "A collision fall must cancel navigation and automatic modes");
        });
        helper.runAtTickTime(150, () -> {
            BigChickenDroneMod.LOGGER.info("Fall impact at {} crashed {} damage {} falling {} drop {}",
                    drone.position(), drone.isCrashed(), drone.getDamageLevel(), drone.isFalling(),
                    (baseY + 8.0) - drone.getY());
            helper.assertTrue(!drone.isFalling(), "The drone must settle on the ground after the fall");
            helper.assertTrue(drone.isCrashed(), "A collision fall leaves the drone crashed on the ground");
            helper.assertTrue(drone.getDamageLevel() >= 30 && drone.getDamageLevel() <= 90,
                    "A short collision fall must cause height-based damage in between, got " + drone.getDamageLevel());
            helper.assertTrue(Math.abs(drone.getY() - (baseY + 2.0)) < 0.8,
                    "The drone must come to rest on the stone floor, at " + drone.getY());
            helper.succeed();
        });
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 20)
    public static void collision_fall_damage_scales_with_drop_height(GameTestHelper helper) {
        helper.assertTrue(AbstractDroneEntity.fallDamageForHeight(0) == AbstractDroneEntity.FALL_MIN_DAMAGE,
                "A zero-height drop must still cause the minimum damage");
        helper.assertTrue(AbstractDroneEntity.fallDamageForHeight(-4) == AbstractDroneEntity.FALL_MIN_DAMAGE,
                "Negative drop heights must clamp to the minimum damage");
        helper.assertTrue(AbstractDroneEntity.fallDamageForHeight(2) == 34,
                "A 2-block drop must be about 34%, got " + AbstractDroneEntity.fallDamageForHeight(2));
        helper.assertTrue(AbstractDroneEntity.fallDamageForHeight(5) == 70,
                "A 5-block drop must be about 70%, got " + AbstractDroneEntity.fallDamageForHeight(5));
        helper.assertTrue(AbstractDroneEntity.fallDamageForHeight(8) == 100,
                "An 8-block drop must destroy the drone, got " + AbstractDroneEntity.fallDamageForHeight(8));
        helper.assertTrue(AbstractDroneEntity.fallDamageForHeight(40) == 100,
                "Damage must never exceed 100%");
        helper.assertTrue(AbstractDroneEntity.fallDamageForHeight(6) > AbstractDroneEntity.fallDamageForHeight(3),
                "Higher drops must cause more damage");
        helper.succeed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 30)
    public static void face_travel_path_points_nose_along_velocity(GameTestHelper helper) {
        AirSeriesDrone drone = helper.spawn(ModEntities.AIR_DRONE.get(), 5, 3, 5);
        FlightAutomation automation = drone.getAutomation();
        automation.faceTravelPath(new Vec3(0, 0, 1));
        helper.assertTrue(Math.abs(net.minecraft.util.Mth.wrapDegrees(drone.getYRot())) < 0.01f,
                "Flying toward +Z must face yaw 0, got " + drone.getYRot());
        automation.faceTravelPath(new Vec3(1, 0, 0));
        helper.assertTrue(Math.abs(net.minecraft.util.Mth.wrapDegrees(drone.getYRot() + 90f)) < 0.01f,
                "Flying toward +X must face yaw -90, got " + drone.getYRot());
        automation.faceTravelPath(new Vec3(-1, 0, 0));
        helper.assertTrue(Math.abs(net.minecraft.util.Mth.wrapDegrees(drone.getYRot() - 90f)) < 0.01f,
                "Flying toward -X must face yaw 90, got " + drone.getYRot());
        automation.faceTravelPath(new Vec3(0, 0, -1));
        helper.assertTrue(Math.abs(net.minecraft.util.Mth.wrapDegrees(drone.getYRot() - 180f)) < 0.01f,
                "Flying toward -Z must face yaw 180, got " + drone.getYRot());
        automation.faceTravelPath(new Vec3(0, -0.3, 0));
        helper.assertTrue(Math.abs(net.minecraft.util.Mth.wrapDegrees(drone.getYRot() - 180f)) < 0.01f,
                "Pure vertical motion must not spin the nose");
        helper.assertTrue(drone.yBodyRot == drone.getYRot() && drone.yHeadRot == drone.getYRot(),
                "Body and head yaw must follow the automatic heading");
        helper.succeed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 200)
    public static void rth_cruise_faces_travel_direction(GameTestHelper helper) {
        for (int x = 6; x <= 12; x++) {
            for (int z = 3; z <= 7; z++) helper.setBlock(new BlockPos(x, 1, z), Blocks.STONE.defaultBlockState());
        }
        AirSeriesDrone drone = helper.spawn(ModEntities.AIR_DRONE.get(), 2, 6, 5);
        drone.setHomePos(helper.absolutePos(new BlockPos(9, 2, 5)));
        drone.setBatteryLevel(80);
        helper.runAtTickTime(2, () -> helper.assertTrue(
                drone.startReturnHome(AbstractDroneEntity.RthReason.USER, null), "RTH failed to start"));
        helper.runAtTickTime(100, () -> {
            BigChickenDroneMod.LOGGER.info("RTH facing check at {} phase {} yaw {} vel {}",
                    drone.position(), drone.getRthPhase(), drone.getYRot(), drone.getDeltaMovement());
            helper.assertTrue(drone.getRthPhase() == AbstractDroneEntity.RthPhase.CRUISE,
                    "RTH should be cruising home by tick 100, phase " + drone.getRthPhase());
            Vec3 velocity = drone.getDeltaMovement();
            double speed = Math.hypot(velocity.x, velocity.z);
            helper.assertTrue(speed > 0.02 && velocity.x > 0, "RTH cruise should move toward home on +X, got " + velocity);
            double yaw = Math.toRadians(drone.getYRot());
            Vec3 forward = new Vec3(-Math.sin(yaw), 0, Math.cos(yaw));
            double facing = (forward.x * velocity.x + forward.z * velocity.z) / speed;
            helper.assertTrue(facing > 0.95,
                    "RTH cruise must fly nose-first along its path, facing dot " + facing + " yaw " + drone.getYRot());
            helper.assertTrue(Math.abs(net.minecraft.util.Mth.wrapDegrees(drone.getYRot() + 90f)) < 15f,
                    "Home is due +X so the nose must point to yaw -90, got " + drone.getYRot());
        });
        helper.runAtTickTime(120, () -> {
            Vec3 velocity = drone.getDeltaMovement();
            double speed = Math.hypot(velocity.x, velocity.z);
            if (drone.getRthPhase() == AbstractDroneEntity.RthPhase.CRUISE && speed > 0.02) {
                double yaw = Math.toRadians(drone.getYRot());
                Vec3 forward = new Vec3(-Math.sin(yaw), 0, Math.cos(yaw));
                double facing = (forward.x * velocity.x + forward.z * velocity.z) / speed;
                helper.assertTrue(facing > 0.95, "RTH must never fly backwards or sideways, facing dot " + facing);
            }
            helper.succeed();
        });
    }

    // ------------------------------------------------------------------ 2.7.1 repair takeoff / RTH camera sync / crash feed

    @GameTest(template = TEMPLATE, timeoutTicks = 60)
    public static void synced_rth_phase_drives_camera_and_hud(GameTestHelper helper) {
        AirSeriesDrone drone = helper.spawn(ModEntities.AIR_DRONE.get(), 5, 3, 5);
        helper.assertTrue(!drone.isReturningHome() && !drone.hasAutoCamera(),
                "An idle drone must not drive the camera automatically");
        // The client copy of the entity never runs FlightAutomation.startRth; it only receives the
        // synced RTH_PHASE entity data. The auto camera must follow that state.
        drone.setRthPhase(AbstractDroneEntity.RthPhase.CRUISE);
        drone.setAutoPitch(-30f);
        helper.assertTrue(drone.isReturningHome(), "Synced RTH phase must make the HUD/camera see RTH");
        helper.assertTrue(drone.hasAutoCamera(), "Synced RTH phase must drive the FPV camera automatically");
        drone.setRthPhase(AbstractDroneEntity.RthPhase.DESCEND);
        helper.assertTrue(drone.hasAutoCamera(), "RTH descent must keep the auto camera");
        drone.setRthPhase(AbstractDroneEntity.RthPhase.LANDED);
        helper.assertTrue(!drone.isReturningHome() && !drone.hasAutoCamera(),
                "A landed drone must release the automatic camera");
        helper.succeed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 240)
    public static void crashed_drone_can_take_off_after_repair(GameTestHelper helper) {
        for (int x = 2; x <= 8; x++) {
            for (int z = 1; z <= 8; z++) helper.setBlock(new BlockPos(x, 1, z), Blocks.STONE.defaultBlockState());
        }
        for (int x = 3; x <= 7; x++) {
            for (int y = 2; y <= 7; y++) helper.setBlock(new BlockPos(x, y, 4), Blocks.STONE.defaultBlockState());
        }
        AirSeriesDrone drone = helper.spawn(ModEntities.AIR_DRONE.get(), 5, 5, 1);
        drone.setApasMode(AbstractDroneEntity.ApasMode.OFF);
        drone.setFlightTarget(drone.getX(), drone.getY(), drone.getZ() + 7);
        double[] repairedAtY = new double[1];
        helper.runAtTickTime(100, () -> {
            helper.assertTrue(drone.isCrashed() && !drone.isFalling(),
                    "Collision fall should have crashed the drone by tick 100, falling=" + drone.isFalling()
                            + " crashed=" + drone.isCrashed() + " pos=" + drone.position());
            drone.repair(100);
            helper.assertTrue(!drone.isCrashed() && !drone.isFalling() && drone.getDamageLevel() == 0,
                    "Repair must clear the crashed state, damage=" + drone.getDamageLevel());
            repairedAtY[0] = drone.getY();
        });
        helper.runAtTickTime(108, () -> {
            BigChickenDroneMod.LOGGER.info("Repaired drone rest check pos={} crashed={} falling={} delta={} onGround={}",
                    drone.position(), drone.isCrashed(), drone.isFalling(), drone.getDeltaMovement(), drone.onGround());
            helper.assertTrue(!drone.isCrashed() && !drone.isFalling(),
                    "A repaired drone must stay flyable instead of crashing again from residual fall speed");
            helper.assertTrue(drone.getY() >= repairedAtY[0] - 0.05,
                    "A repaired drone must stay on the ground until takeoff, y " + drone.getY());
            drone.setFlightTarget(drone.getX(), drone.getY() + 5.0, drone.getZ());
        });
        helper.runAtTickTime(190, () -> {
            BigChickenDroneMod.LOGGER.info("Repaired takeoff pos={} crashed={} falling={} damage={}",
                    drone.position(), drone.isCrashed(), drone.isFalling(), drone.getDamageLevel());
            helper.assertTrue(!drone.isCrashed() && !drone.isFalling(),
                    "Repaired drone crashed again while taking off, damage=" + drone.getDamageLevel());
            helper.assertTrue(drone.getY() > repairedAtY[0] + 1.5,
                    "A repaired drone must be able to take off again, y " + drone.getY()
                            + " vs repaired at " + repairedAtY[0]);
            helper.succeed();
        });
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 30)
    public static void crashed_drone_keeps_video_feed(GameTestHelper helper) {
        AirSeriesDrone drone = helper.spawn(ModEntities.AIR_DRONE.get(), 5, 3, 5);
        Player pilot = helper.makeMockPlayer();
        Vec3 p = drone.position();
        pilot.setPos(p.x + 3.0, p.y, p.z);
        RadioLink radio = drone.getRadio();
        for (long step = 0; step < 12; step++) radio.tick(drone, pilot, step);
        helper.assertTrue(!drone.isVideoLinkLost(), "Link should be healthy before the crash");
        drone.setCrashed(true);
        for (long step = 12; step < 30; step++) radio.tick(drone, pilot, step);
        helper.assertTrue(!drone.isVideoLinkLost(),
                "A crashed drone with battery power must keep its video feed connected, status " + drone.getLinkStatus());
        helper.assertTrue(drone.getLinkSignal() > 40,
                "Video signal should stay usable after a crash, got " + drone.getLinkSignal());
        drone.setBatteryLevel(0);
        radio.tick(drone, pilot, 30);
        helper.assertTrue(drone.isVideoLinkLost(), "A dead battery must finally drop the video feed");
        helper.succeed();
    }
}
