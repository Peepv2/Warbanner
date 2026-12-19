package com.warbanner.mixin;

import org.objectweb.asm.tree.ClassNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.util.List;
import java.util.Set;

/**
 * Loads the KCC compatibility patches.
 *
 * Previously this asked ModList.get().isLoaded("kingdom_come_combat"). Mixin evaluates this while classes are being
 * transformed, which can be before FML has built the ModList (null) or before it can answer, and a failed answer makes
 * every patch below silently not apply (the config is "required": false). KCC ships inside this mod, so the check is
 * unnecessary: if a target class does not exist the mixin is simply skipped.
 *
 * Every successful application is logged, so latest.log shows exactly which KCC patches are live:
 *   grep "warbanner/mixin" run/logs/latest.log
 */
public final class KccMixinPlugin implements IMixinConfigPlugin {
    private static final Logger LOG = LoggerFactory.getLogger("warbanner/mixin");

    @Override public void onLoad(String mixinPackage) { LOG.info("WarBanner KCC mixin config loaded ({})", mixinPackage); }
    @Override public String getRefMapperConfig() { return null; }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        return true;
    }

    @Override public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {}
    @Override public List<String> getMixins() { return null; }
    @Override public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {}

    @Override
    public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
        LOG.info("applied {} -> {}", mixinClassName.substring(mixinClassName.lastIndexOf('.') + 1), targetClassName);
    }
}
