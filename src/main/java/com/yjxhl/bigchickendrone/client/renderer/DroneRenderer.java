/*
 * Big Chicken Drone (大鸡无人机) — original mod source code.
 * Copyright (C) 2026 YJXHL
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.yjxhl.bigchickendrone.client.renderer;

import com.yjxhl.bigchickendrone.BigChickenDroneMod;
import com.yjxhl.bigchickendrone.client.model.DroneModel;
import com.yjxhl.bigchickendrone.entity.AbstractDroneEntity;
import com.yjxhl.bigchickendrone.entity.MavicSeriesDrone;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;

public class DroneRenderer extends EntityRenderer<AbstractDroneEntity> {
    private static final ResourceLocation TEXTURE = ResourceLocation.fromNamespaceAndPath(BigChickenDroneMod.MODID, "textures/entity/drone.png");
    private final DroneModel model;

    public DroneRenderer(EntityRendererProvider.Context context) {
        super(context);
        this.model = new DroneModel(context.bakeLayer(DroneModel.LAYER_LOCATION));
        this.shadowRadius = 0.35f;
    }

    @Override
    public void render(AbstractDroneEntity drone, float yaw, float partialTick, PoseStack poseStack,
                       MultiBufferSource buffers, int light) {
        float scale = switch (drone.getSeries()) {
            case SPARROW_MINI -> 0.65f;
            case KESTREL_AIR -> 0.85f;
            case EAGLE_MAVIC -> 1.0f;
        };
        float alpha = 1;
        poseStack.pushPose();
        poseStack.scale(scale, scale, scale);
        poseStack.mulPose(Axis.YP.rotationDegrees(180 - Mth.rotLerp(partialTick, drone.yRotO, drone.getYRot())));
        this.model.setupAnim(drone, 0, 0, drone.tickCount + partialTick, 0, 0);
        VertexConsumer buffer = buffers.getBuffer(this.model.renderType(getTextureLocation(drone)));
        this.model.renderToBuffer(poseStack, buffer, light, OverlayTexture.NO_OVERLAY, 1, 1, 1, alpha);
        poseStack.popPose();
        super.render(drone, yaw, partialTick, poseStack, buffers, light);
    }

    @Override public ResourceLocation getTextureLocation(AbstractDroneEntity entity) { return TEXTURE; }
}
