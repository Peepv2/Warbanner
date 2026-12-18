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
        // Movement poses are added on top of whatever the base model (or another animation mod such as Fresh Action)
        // already produced, and only while moving; attacks and blocks stay with Kingdom Come Combat / the phases below.
        int mode = s.moveMode();
        if (mode > 0 && limbSwingAmount > 0.1f) {
            float k = mode == 3 ? 1.1f : mode == 2 ? 0.9f : 0.45f;
            float c = Mth.cos(limbSwing * 0.6662f) * limbSwingAmount * k;
            rightArm.xRot -= c; leftArm.xRot += c;
            rightLeg.xRot += c * 0.5f; leftLeg.xRot -= c * 0.5f;
            float lean = mode == 3 ? 0.35f : mode == 2 ? 0.3f : 0.14f;
            body.xRot += lean; head.xRot -= lean * 0.8f;
            if (mode == 3) { rightArm.zRot += 0.25f; leftArm.zRot -= 0.25f; }   // arms flung out, running for his life
        }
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
        int sv = s.shoveTicks();                      // shield push: left arm drives the shield forward
        if (sv > 0) {
            float k = Mth.sin(Math.min(1f, sv / 8f) * Mth.PI);
            leftArm.xRot = Mth.lerp(k, leftArm.xRot, -1.45f);
            leftArm.yRot = Mth.lerp(k, leftArm.yRot, 0.25f);
            body.xRot += 0.25f * k;
        }
        hat.copyFrom(head);
    }
}
