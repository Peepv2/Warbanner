package com.warbanner.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.warbanner.WarBanner;
import com.warbanner.entity.SoldierEntity;
import net.minecraft.client.model.ZombieModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.HumanoidMobRenderer;
import net.minecraft.client.renderer.entity.layers.HumanoidArmorLayer;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

public class SoldierRenderer extends HumanoidMobRenderer<SoldierEntity, ZombieModel<SoldierEntity>> {
    private static final ResourceLocation TEX =
            ResourceLocation.fromNamespaceAndPath("minecraft", "textures/entity/player/wide/steve.png");

    public SoldierRenderer(EntityRendererProvider.Context ctx) {
        super(ctx, new ZombieModel<>(ctx.bakeLayer(ModelLayers.ZOMBIE)), 0.5f);
        addLayer(new HumanoidArmorLayer<>(this,
                new ZombieModel<>(ctx.bakeLayer(ModelLayers.ZOMBIE_INNER_ARMOR)),
                new ZombieModel<>(ctx.bakeLayer(ModelLayers.ZOMBIE_OUTER_ARMOR)),
                ctx.getModelManager()));
    }

    @Override
    public void render(SoldierEntity s, float yaw, float partialTick, PoseStack pose, MultiBufferSource buffers, int light) {
        model.leftArmPose = s.isBlocking() ? ZombieModel.ArmPose.BLOCK : ZombieModel.ArmPose.EMPTY;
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
    }
}
