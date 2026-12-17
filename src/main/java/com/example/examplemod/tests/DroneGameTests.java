package com.example.examplemod.tests;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.ModEntities;
import com.example.examplemod.entity.AbstractDroneEntity;
import com.example.examplemod.entity.AirSeriesDrone;
import com.example.examplemod.entity.DroneChunkLoader;
import com.example.examplemod.entity.GimbalLimits;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/** Real-world APAS tests run with gradlew runGameTestServer, not mocked collision checks. */
@GameTestHolder(ExampleMod.MODID)
@PrefixGameTestTemplate(false)
public final class DroneGameTests {
    private static final String TEMPLATE = "empty";

    @GameTest(template = TEMPLATE, timeoutTicks = 160)
    public static void apas_clear_path(GameTestHelper helper) {
        AirSeriesDrone drone = helper.spawn(ModEntities.AIR_DRONE.get(), 5, 2, 1);
        drone.setFlightTarget(drone.getX(), drone.getY(), drone.getZ() + 6);
        helper.runAtTickTime(75, () -> {
            helper.assertTrue(drone.getZ() > 5.0, "Drone did not fly through the clear corridor");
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
            helper.assertTrue(drone.getZ() > 5.0, "APAS did not route around the wall");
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
            helper.assertTrue(limits.clampYaw(-1000) == limits.minYaw(), series + " yaw lower limit");
            helper.assertTrue(limits.clampYaw(1000) == limits.maxYaw(), series + " yaw upper limit");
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

    private static void testWallBypass(GameTestHelper helper, AbstractDroneEntity drone) {
        for (int x = 3; x <= 7; x++) {
            for (int y = 1; y <= 5; y++) helper.setBlock(new BlockPos(x, y, 4), Blocks.STONE.defaultBlockState());
        }
        drone.setFlightTarget(drone.getX(), drone.getY(), drone.getZ() + 7);
        helper.runAtTickTime(150, () -> {
            ExampleMod.LOGGER.info("APAS {} finished at {}, state {}, damage {}",
                    drone.getSeries(), drone.position(), drone.getAvoidanceState(), drone.getDamageLevel());
            helper.assertTrue(drone.getZ() > 5.0, "APAS did not route this series around the wall");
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
            ExampleMod.LOGGER.info("Enclosed APAS finished at {}, state {}, damage {}, returning {}",
                    drone.position(), drone.getAvoidanceState(), drone.getDamageLevel(), drone.isReturningHome());
            helper.assertTrue(drone.getZ() < 2.7, "Drone penetrated a sealed obstacle");
            helper.assertTrue(drone.getAvoidanceState() == 2, "APAS did not enter braking state");
            helper.assertTrue(drone.getDamageLevel() == 0, "Braking should prevent collision damage");
            helper.succeed();
        });
    }
}
