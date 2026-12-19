package com.warbanner.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.warbanner.WarBanner;
import com.warbanner.entity.SoldierEntity;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelLayerLocation;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.HumanoidMobRenderer;
import net.minecraft.client.renderer.entity.layers.HumanoidArmorLayer;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

public class SoldierRenderer extends HumanoidMobRenderer<SoldierEntity, HumanoidModel<SoldierEntity>> {
    private static final ResourceLocation TEX =
            ResourceLocation.fromNamespaceAndPath("minecraft", "textures/entity/player/wide/steve.png");
    private static final ModelLayerLocation SOLDIER =
            new ModelLayerLocation(ResourceLocation.fromNamespaceAndPath(WarBanner.MODID, "soldier"), "main");
    private static final ModelLayerLocation INNER_ARMOR =
            new ModelLayerLocation(ResourceLocation.fromNamespaceAndPath(WarBanner.MODID, "soldier_inner_armor"), "main");
    private static final ModelLayerLocation OUTER_ARMOR =
            new ModelLayerLocation(ResourceLocation.fromNamespaceAndPath(WarBanner.MODID, "soldier_outer_armor"), "main");

    public SoldierRenderer(EntityRendererProvider.Context ctx) {
        super(ctx, new SoldierModel(ctx.bakeLayer(SOLDIER)), 0.5f);
        addLayer(new HumanoidArmorLayer<>(this,
                new HumanoidModel<>(ctx.bakeLayer(INNER_ARMOR)),
                new HumanoidModel<>(ctx.bakeLayer(OUTER_ARMOR)),
                ctx.getModelManager()));
    }

    @Override
    public void render(SoldierEntity s, float yaw, float partialTick, PoseStack pose, MultiBufferSource buffers, int light) {
        model.leftArmPose = s.isBlocking() ? HumanoidModel.ArmPose.BLOCK : HumanoidModel.ArmPose.EMPTY;
        super.render(s, yaw, partialTick, pose, buffers, light);
    }

    @Override
    public ResourceLocation getTextureLocation(SoldierEntity entity) { return TEX; }

    @EventBusSubscriber(modid = WarBanner.MODID, bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
    public static class Registration {
        @SubscribeEvent
        public static void onRegister(EntityRenderersEvent.RegisterRenderers e) {
            e.registerEntityRenderer(WarBanner.SOLDIER.get(), SoldierRenderer::new);
        }

        @SubscribeEvent
        public static void onRegisterLayers(EntityRenderersEvent.RegisterLayerDefinitions e) {
            e.registerLayerDefinition(SOLDIER,
                    () -> LayerDefinition.create(HumanoidModel.createMesh(CubeDeformation.NONE, 0.0f), 64, 64));
            e.registerLayerDefinition(INNER_ARMOR,
                    () -> LayerDefinition.create(HumanoidModel.createMesh(new CubeDeformation(0.5f), 0.0f), 64, 64));
            e.registerLayerDefinition(OUTER_ARMOR,
                    () -> LayerDefinition.create(HumanoidModel.createMesh(new CubeDeformation(1.0f), 0.0f), 64, 64));
        }
    }
}
