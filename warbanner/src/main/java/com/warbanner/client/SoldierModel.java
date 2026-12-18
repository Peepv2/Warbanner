package com.warbanner.client;

import com.warbanner.entity.SoldierEntity;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.util.Mth;

/** Humanoid model with readable attack poses in place of the vanilla arm flick. */
public class SoldierModel extends HumanoidModel<SoldierEntity> {

    // per style: {xRot, yRot} of the weapon arm when cocked, then at the end of the blow
    private static final float[][] COCKED = { {-2.9f, -0.2f}, {-1.7f, 1.1f}, {-1.5f, -1.0f}, {-0.5f, 0.3f} };
    private static final float[][] STRUCK = { {-0.3f, -0.1f}, {-1.2f, -0.9f}, {-1.2f, 0.7f}, {-1.6f, -0.1f} };

    private static final float[][] GUARD = { {-2.5f, -0.9f}, {-1.4f, -0.9f}, {-1.5f, 0.5f}, {-1.1f, -0.7f} };

    public SoldierModel(ModelPart root) { super(root); }

    @Override
    public void setupAnim(SoldierEntity s, float limbSwing, float limbSwingAmount, float age, float netHeadYaw, float headPitch) {
        super.setupAnim(s, limbSwing, limbSwingAmount, age, netHeadYaw, headPitch);
        float p = s.phaseProgress(age);
        int style = Mth.clamp(s.attackStyle(), 0, COCKED.length - 1);
        float restX = rightArm.xRot, restY = rightArm.yRot;

        switch (s.phase()) {
            case WINDUP -> {                      // draw back slowly, twisting the torso
                float k = Mth.sin(p * Mth.HALF_PI);
                rightArm.xRot = Mth.lerp(k, restX, COCKED[style][0]);
                rightArm.yRot = Mth.lerp(k, restY, COCKED[style][1]);
                body.yRot = 0.35f * k;
            }
            case ACTIVE -> {                      // fast release
                float k = Math.min(1f, p * 1.5f);
                rightArm.xRot = Mth.lerp(k, COCKED[style][0], STRUCK[style][0]);
                rightArm.yRot = Mth.lerp(k, COCKED[style][1], STRUCK[style][1]);
                body.yRot = Mth.lerp(k, 0.35f, -0.35f);
            }
            case RECOVERY -> {                    // heavy return to guard
                rightArm.xRot = Mth.lerp(p, STRUCK[style][0], restX);
                rightArm.yRot = Mth.lerp(p, STRUCK[style][1], restY);
                body.yRot = -0.35f * (1f - p);
            }
            case STAGGERED -> {                   // knocked off balance
                float k = Mth.sin(p * Mth.PI);
                rightArm.zRot += 0.9f * k;
                leftArm.zRot -= 0.9f * k;
                head.xRot -= 0.4f * k;
                body.yRot = 0.25f * k;
            }
            case GUARD -> {                       // weapon across the body, matched to the incoming blow
                float k = Math.min(1f, p * 3f);
                rightArm.xRot = Mth.lerp(k, restX, GUARD[style][0]);
                rightArm.yRot = Mth.lerp(k, restY, GUARD[style][1]);
                body.yRot = -0.2f * k;
            }
            default -> {}
        }
        hat.copyFrom(head);
    }
}
