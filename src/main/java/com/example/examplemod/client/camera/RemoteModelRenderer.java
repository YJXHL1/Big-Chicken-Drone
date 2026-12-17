package com.example.examplemod.client.camera;

import com.example.examplemod.client.model.ObjMesh;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;

/** Uses the Blender mesh for the held remote, its GUI icon and dropped item. */
public final class RemoteModelRenderer extends BlockEntityWithoutLevelRenderer {
    public RemoteModelRenderer() {
        super(Minecraft.getInstance().getBlockEntityRenderDispatcher(), Minecraft.getInstance().getEntityModels());
    }
    @Override public void renderByItem(ItemStack stack, ItemDisplayContext context, PoseStack pose,
                                       MultiBufferSource buffers, int light, int overlay) {
        ObjMesh mesh = ObjMesh.get("remote_control");
        pose.pushPose();
        if (context == ItemDisplayContext.GUI) {
            pose.scale(.66f,.66f,.66f);
            pose.mulPose(Axis.XP.rotationDegrees(28));
            pose.mulPose(Axis.ZP.rotationDegrees(180));
        } else if (context.firstPerson()) {
            pose.scale(.55f,.55f,.55f);
            pose.mulPose(Axis.XP.rotationDegrees(15));
            pose.translate(0,-.5,0);
        } else {
            pose.scale(.7f,.7f,.7f);
            pose.translate(0,-.35,0);
        }
        mesh.render(pose,buffers.getBuffer(mesh.renderType()),light, OverlayTexture.NO_OVERLAY,1);
        pose.popPose();
    }
}
