package com.example.examplemod.client.model;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.entity.AbstractDroneEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;

/** Renders the original Blender airframe and independently animated rotors. */
public final class BlenderDroneRenderer extends EntityRenderer<AbstractDroneEntity> {
    public BlenderDroneRenderer(EntityRendererProvider.Context context) {
        super(context);
        this.shadowRadius = .35f;
    }

    @Override
    public void render(AbstractDroneEntity drone, float yaw, float partialTick, PoseStack pose,
                       MultiBufferSource buffers, int light) {
        String modelName = switch (drone.getSeries()) {
            case SPARROW_MINI -> "mini";
            case KESTREL_AIR -> "air";
            case EAGLE_MAVIC -> "mavic";
        };
        ObjMesh mesh = ObjMesh.get(modelName);
        float scale = switch (drone.getSeries()) {
            case SPARROW_MINI -> .43f;
            case KESTREL_AIR -> .52f;
            case EAGLE_MAVIC -> .59f;
        };
        float alpha = drone.getSeries() == AbstractDroneEntity.DroneSeries.EAGLE_MAVIC
                && drone instanceof com.example.examplemod.entity.MavicSeriesDrone mavic
                && mavic.isStealthModeActive() ? .28f : 1;
        pose.pushPose();
        pose.translate(0, -.12, 0);
        pose.scale(scale, scale, scale);
        pose.mulPose(Axis.YP.rotationDegrees(180 - Mth.rotLerp(partialTick, drone.yRotO, drone.getYRot())));
        mesh.render(pose, light, OverlayTexture.NO_OVERLAY, alpha);
        float rotation = (drone.tickCount + partialTick) * (drone.isCrashed() ? 0 : 1.65f);
        for (ObjMesh.Propeller rotor : mesh.propellers()) {
            pose.pushPose();
            pose.translate(rotor.x(), rotor.y(), rotor.z());
            pose.mulPose(Axis.YP.rotationDegrees(rotation * rotor.direction()));
            rotor.mesh().render(pose, light, OverlayTexture.NO_OVERLAY, alpha);
            pose.popPose();
        }
        pose.popPose();
        super.render(drone, yaw, partialTick, pose, buffers, light);
    }

    @Override public ResourceLocation getTextureLocation(AbstractDroneEntity entity) {
        return ResourceLocation.fromNamespaceAndPath(ExampleMod.MODID, "textures/entity/drone.png");
    }
}
