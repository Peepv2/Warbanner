package com.warbanner;

import com.warbanner.battle.CommandBatonItem;
import com.warbanner.entity.SoldierEntity;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

@Mod(WarBanner.MODID)
public class WarBanner {
    public static final String MODID = "warbanner";

    /** When Kingdom Come Combat is loaded it does the fighting; Warbanner keeps squads and formations. */
    public static boolean kingdomCombat() { return ModList.get().isLoaded("kingdom_come_combat"); }

    public static final DeferredRegister<EntityType<?>> ENTITIES =
            DeferredRegister.create(Registries.ENTITY_TYPE, MODID);
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(MODID);

    public static final DeferredHolder<EntityType<?>, EntityType<SoldierEntity>> SOLDIER =
            ENTITIES.register("soldier", () -> EntityType.Builder.of(SoldierEntity::new, MobCategory.MISC)
                    .sized(0.6f, 1.95f).clientTrackingRange(10).build("soldier"));

    public static final DeferredItem<CommandBatonItem> BATON =
            ITEMS.register("command_baton", () -> new CommandBatonItem(new Item.Properties().stacksTo(1)));

    public WarBanner(IEventBus modBus) {
        ENTITIES.register(modBus);
        ITEMS.register(modBus);
        modBus.addListener(WarBanner::attributes);
        modBus.addListener(WarBanner::tabs);
    }

    private static void attributes(EntityAttributeCreationEvent e) {
        e.put(SOLDIER.get(), SoldierEntity.createAttributes().build());
    }

    private static void tabs(BuildCreativeModeTabContentsEvent e) {
        if (e.getTabKey() == CreativeModeTabs.TOOLS_AND_UTILITIES) e.accept(BATON.get());
    }
}
