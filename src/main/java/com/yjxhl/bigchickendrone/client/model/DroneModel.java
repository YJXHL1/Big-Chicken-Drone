/*
 * Big Chicken Drone (大鸡无人机) — original mod source code.
 * Copyright (C) 2026 YJXHL
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.yjxhl.bigchickendrone.client.model;

import com.yjxhl.bigchickendrone.BigChickenDroneMod;
import com.yjxhl.bigchickendrone.entity.AbstractDroneEntity;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.geom.ModelLayerLocation;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import net.minecraft.client.model.geom.builders.PartDefinition;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;

import java.util.List;

/** Lightweight built-in model; no GeckoLib installation is required. */
public class DroneModel extends EntityModel<AbstractDroneEntity> {
    public static final ModelLayerLocation LAYER_LOCATION = new ModelLayerLocation(
            ResourceLocation.fromNamespaceAndPath(BigChickenDroneMod.MODID, "drone"), "main");
    private final ModelPart root;
    private final List<ModelPart> propellers;

    public DroneModel(ModelPart root) {
        super(RenderType::entityTranslucent);
        this.root = root.getChild("drone");
        ModelPart rotors = this.root.getChild("rotors");
        this.propellers = List.of(rotors.getChild("front_left"), rotors.getChild("front_right"),
                rotors.getChild("back_left"), rotors.getChild("back_right"));
    }

    public static LayerDefinition createBodyLayer() {
        MeshDefinition mesh = new MeshDefinition();
        PartDefinition drone = mesh.getRoot().addOrReplaceChild("drone", CubeListBuilder.create(),
                PartPose.offset(0, 19, 0));
        drone.addOrReplaceChild("body", CubeListBuilder.create().texOffs(0, 0)
                        .addBox(-3, -1, -2.5f, 6, 2, 5)
                        .texOffs(0, 7).addBox(-2, -2, -1.5f, 4, 1, 3),
                PartPose.ZERO);
        drone.addOrReplaceChild("camera", CubeListBuilder.create().texOffs(0, 12)
                        .addBox(-1, -2, -1, 2, 2, 2)
                        .texOffs(8, 12).addBox(-0.5f, -1.5f, -1.2f, 1, 1, 0.3f),
                PartPose.offset(0, 0, -2.5f));
        drone.addOrReplaceChild("arms", CubeListBuilder.create().texOffs(0, 16)
                        .addBox(-6, -0.5f, -6.5f, 12, 0.5f, 1)
                        .addBox(-6, -0.5f, 5.5f, 12, 0.5f, 1)
                        .texOffs(0, 18).addBox(-6.5f, -0.5f, -6, 1, 0.5f, 12)
                        .addBox(5.5f, -0.5f, -6, 1, 0.5f, 12),
                PartPose.ZERO);
        PartDefinition rotors = drone.addOrReplaceChild("rotors", CubeListBuilder.create(), PartPose.ZERO);
        addRotor(rotors, "front_left", -6, -6);
        addRotor(rotors, "front_right", 6, -6);
        addRotor(rotors, "back_left", -6, 6);
        addRotor(rotors, "back_right", 6, 6);
        return LayerDefinition.create(mesh, 64, 32);
    }

    private static void addRotor(PartDefinition root, String name, float x, float z) {
        root.addOrReplaceChild(name, CubeListBuilder.create().texOffs(0, 20)
                        .addBox(-0.5f, -1, -0.5f, 1, 1, 1)
                        .texOffs(0, 23).addBox(-3, -0.8f, -0.2f, 6, 0.15f, 0.4f)
                        .addBox(-0.2f, -0.8f, -3, 0.4f, 0.15f, 6),
                PartPose.offset(x, 0, z));
    }

    @Override
    public void setupAnim(AbstractDroneEntity drone, float limbSwing, float limbSwingAmount,
                          float ageInTicks, float netHeadYaw, float headPitch) {
        float speed = drone.isCrashed() ? 0 : 0.8f;
        for (int i = 0; i < propellers.size(); i++) {
            propellers.get(i).yRot = ageInTicks * speed * (i % 2 == 0 ? 1 : -1);
        }
        this.root.zRot = drone.isCrashed() ? 0.35f : 0;
        this.root.xRot = drone.isCrashed() ? 0.15f : (float) (-drone.getDeltaMovement().horizontalDistance() * 0.12);
    }

    @Override
    public void renderToBuffer(com.mojang.blaze3d.vertex.PoseStack poseStack,
                               com.mojang.blaze3d.vertex.VertexConsumer buffer, int light, int overlay,
                               float red, float green, float blue, float alpha) {
        this.root.render(poseStack, buffer, light, overlay, red, green, blue, alpha);
    }
}
