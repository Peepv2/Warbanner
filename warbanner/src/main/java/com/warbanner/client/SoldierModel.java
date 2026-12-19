package com.warbanner.client;

import com.warbanner.entity.SoldierEntity;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.util.Mth;

/** Original procedural infantry animation: weighted locomotion, breathing, and readable combat phases. */
public class SoldierModel extends HumanoidModel<SoldierEntity> {

    private static final float[][] COCKED = {
            {-2.9f, -0.2f}, {-1.7f, 1.1f}, {-1.5f, -1.0f}, {-0.5f, 0.3f}
    };
    private static final float[][] STRUCK = {
            {-0.3f, -0.1f}, {-1.2f, -0.9f}, {-1.2f, 0.7f}, {-1.6f, -0.1f}
    };
    private static final float[][] GUARD = {
            {-2.5f, -0.9f}, {-1.4f, -0.9f}, {-1.5f, 0.5f}, {-1.1f, -0.7f}
    };

    public SoldierModel(ModelPart root) { super(root); }

    @Override
    public void setupAnim(SoldierEntity s, float limbSwing, float limbSwingAmount, float age, float netHeadYaw, float headPitch) {
        super.setupAnim(s, limbSwing, limbSwingAmount, age, netHeadYaw, headPitch);

        float movement = Mth.clamp(limbSwingAmount, 0f, 1f);
        float idle = 1f - movement;
        float breath = Mth.sin(age * 0.085f + s.getId() * 0.37f);
        float sway = Mth.sin(age * 0.045f + s.getId() * 0.19f);
        int mode = s.moveMode();
        boolean shield = s.hasShield();
        boolean braced = shield && s.isUsingItem();

        body.xRot += breath * 0.025f * idle;
        body.yRot += sway * 0.018f * idle;
        body.zRot += sway * 0.012f * idle;
        head.zRot += sway * 0.012f * idle;
        rightArm.xRot += breath * 0.035f * idle;
        leftArm.xRot -= breath * 0.025f * idle;

        if (movement > 0.01f) {
            float speed = mode == 3 ? 1.28f : mode == 2 ? 1.12f : mode == 1 ? 0.92f : 0.62f;
            float stride = limbSwing * 0.6662f;
            float cycle = Mth.cos(stride);
            float opposite = Mth.cos(stride + Mth.PI);
            float amplitude = movement * speed;

            rightLeg.xRot = cycle * amplitude;
            leftLeg.xRot = opposite * amplitude;
            rightArm.xRot += opposite * amplitude * (shield ? 0.42f : 0.72f);
            leftArm.xRot += cycle * amplitude * (shield ? 0.25f : 0.72f);

            float bounce = Math.abs(Mth.sin(stride)) * movement;
            body.y += bounce * (mode >= 2 ? -0.045f : -0.025f);
            body.xRot += mode == 3 ? 0.32f : mode == 2 ? 0.22f : 0.10f;
            body.zRot += Mth.sin(stride) * movement * (mode >= 2 ? 0.045f : 0.025f);
            head.xRot -= mode == 3 ? 0.12f : 0.035f;
            if (mode == 3) {
                rightArm.zRot += 0.20f;
                leftArm.zRot -= 0.20f;
            }
        }

        if (braced) {
            leftArm.xRot = Mth.lerp(0.72f, leftArm.xRot, -1.25f);
            leftArm.yRot = Mth.lerp(0.72f, leftArm.yRot, 0.18f);
            leftArm.zRot = Mth.lerp(0.72f, leftArm.zRot, -0.08f);
            body.xRot -= 0.035f;
        }

        float p = s.phaseProgress(age);
        int style = Mth.clamp(s.attackStyle(), 0, COCKED.length - 1);
        float restX = rightArm.xRot;
        float restY = rightArm.yRot;
        float restBodyY = body.yRot;

        switch (s.phase()) {
            case WINDUP -> {
                float k = p * p * (3f - 2f * p);
                rightArm.xRot = Mth.lerp(k, restX, COCKED[style][0]);
                rightArm.yRot = Mth.lerp(k, restY, COCKED[style][1]);
                rightArm.zRot = Mth.lerp(k, rightArm.zRot, style == SoldierEntity.OVERHEAD ? -0.12f : 0.08f);
                body.yRot = restBodyY + 0.42f * k;
                body.xRot -= 0.10f * k;
                head.yRot -= 0.08f * k;
                leftArm.xRot -= shield ? 0.12f * k : 0.04f * k;
            }
            case ACTIVE -> {
                float k = Mth.clamp(p * 1.7f, 0f, 1f);
                rightArm.xRot = Mth.lerp(k, COCKED[style][0], STRUCK[style][0]);
                rightArm.yRot = Mth.lerp(k, COCKED[style][1], STRUCK[style][1]);
                body.yRot = Mth.lerp(k, 0.42f, -0.38f);
                body.xRot += 0.12f * k;
                leftArm.xRot -= shield ? 0.18f * k : 0.06f * k;
            }
            case RECOVERY -> {
                float k = p * p * (3f - 2f * p);
                rightArm.xRot = Mth.lerp(k, STRUCK[style][0], restX);
                rightArm.yRot = Mth.lerp(k, STRUCK[style][1], restY);
                body.yRot = Mth.lerp(k, -0.38f, restBodyY);
                body.xRot += 0.07f * (1f - k);
            }
            case STAGGERED -> {
                float k = Mth.sin(p * Mth.PI);
                body.xRot += 0.16f * k;
                body.yRot += 0.30f * k;
                body.zRot += 0.10f * k;
                rightArm.zRot += 0.75f * k;
                leftArm.zRot -= 0.75f * k;
                rightArm.xRot -= 0.35f * k;
                leftArm.xRot -= 0.18f * k;
                head.xRot -= 0.32f * k;
            }
            case GUARD -> {
                float k = Mth.clamp(p * 3f, 0f, 1f);
                rightArm.xRot = Mth.lerp(k, restX, GUARD[style][0]);
                rightArm.yRot = Mth.lerp(k, restY, GUARD[style][1]);
                body.yRot = restBodyY - 0.22f * k;
                body.xRot -= 0.06f * k;
                if (shield) {
                    leftArm.xRot = Mth.lerp(k, leftArm.xRot, -1.35f);
                    leftArm.yRot = Mth.lerp(k, leftArm.yRot, 0.22f);
                }
            }
            default -> { }
        }

        int shove = s.shoveTicks();
        if (shove > 0) {
            float k = Mth.sin(Mth.clamp(shove / 8f, 0f, 1f) * Mth.PI);
            leftArm.xRot = Mth.lerp(k, leftArm.xRot, -1.45f);
            leftArm.yRot = Mth.lerp(k, leftArm.yRot, 0.25f);
            body.xRot += 0.25f * k;
            body.yRot -= 0.08f * k;
        }
        hat.copyFrom(head);
    }
}
