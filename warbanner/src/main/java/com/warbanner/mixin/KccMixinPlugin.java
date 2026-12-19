package com.warbanner.mixin;

import net.neoforged.fml.ModList;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.util.List;
import java.util.Set;

/** Loads each optional compatibility patch only when its target mod is present. */
public final class KccMixinPlugin implements IMixinConfigPlugin {
    @Override public void onLoad(String mixinPackage) {}
    @Override public String getRefMapperConfig() { return null; }
    @Override public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        if (mixinClassName.endsWith("KccCombatModeMixin")
                || mixinClassName.endsWith("KccCombatInputMixin")
                || mixinClassName.endsWith("KccCombatAnimationMixin"))
            return ModList.get().isLoaded("kingdom_come_combat");
        if (mixinClassName.endsWith("FreshActionCombatPoseMixin"))
            return ModList.get().isLoaded("kingdom_come_combat") && ModList.get().isLoaded("freshaction");
        if (mixinClassName.endsWith("FreshActionFirstPersonContextMixin")
                || mixinClassName.endsWith("FreshActionIdleWalkMixin"))
            return ModList.get().isLoaded("freshaction");
        return false;
    }
    @Override public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {}
    @Override public List<String> getMixins() { return null; }
    @Override public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {}
    @Override public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {}
}
