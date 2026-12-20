package com.warbanner.battle;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.warbanner.WarBanner;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

import java.util.Arrays;

/** Player-facing recruitment. Army ownership is assigned on the server, never trusted from a client payload. */
@EventBusSubscriber(modid = WarBanner.MODID)
public final class ArmyCommands {
    private static final int MAX_ARMY_SIZE = 64;
    private static final int MAX_RECRUITS_PER_ORDER = 16;

    private ArmyCommands() {}

    @SubscribeEvent
    public static void register(RegisterCommandsEvent event) {
        CommandDispatcher<CommandSourceStack> dispatcher = event.getDispatcher();
        var recruit = Commands.literal("recruit")
                .then(Commands.argument("count", IntegerArgumentType.integer(1, MAX_RECRUITS_PER_ORDER))
                        .executes(context -> recruit(context, Formation.LINE, UnitType.SWORDSMAN))
                        .then(Commands.argument("formation", StringArgumentType.word())
                                .suggests((context, builder) -> SharedSuggestionProvider.suggest(
                                        Arrays.stream(Formation.values()).map(f -> f.name().toLowerCase()), builder))
                                .executes(context -> recruit(context,
                                        Formation.parse(StringArgumentType.getString(context, "formation")),
                                        UnitType.SWORDSMAN))
                                .then(Commands.argument("unit", StringArgumentType.word())
                                        .suggests((context, builder) -> SharedSuggestionProvider.suggest(
                                                Arrays.stream(UnitType.values()).map(u -> u.name().toLowerCase()), builder))
                                        .executes(context -> recruit(context,
                                                Formation.parse(StringArgumentType.getString(context, "formation")),
                                                UnitType.parse(StringArgumentType.getString(context, "unit"))))));
        dispatcher.register(Commands.literal("army")
                .requires(source -> source.getEntity() instanceof ServerPlayer)
                .then(recruit)
                .then(Commands.literal("list").executes(ArmyCommands::list)));
    }

    private static int recruit(CommandContext<CommandSourceStack> context, Formation formation, UnitType unit) {
        ServerPlayer player = (ServerPlayer) context.getSource().getEntity();
        int count = IntegerArgumentType.getInteger(context, "count");
        int current = SquadManager.all().stream()
                .filter(squad -> player.getUUID().equals(squad.owner))
                .mapToInt(squad -> squad.members.size())
                .sum();
        int available = MAX_ARMY_SIZE - current;
        if (available <= 0) {
            player.sendSystemMessage(Component.literal("Your army is full (" + MAX_ARMY_SIZE + " soldiers)."));
            return 0;
        }
        count = Math.min(count, available);

        float yaw = player.getYRot();
        double forwardX = -Math.sin(yaw * Mth.DEG_TO_RAD);
        double forwardZ = Math.cos(yaw * Mth.DEG_TO_RAD);
        Vec3 anchor = player.position().add(forwardX * 8.0, 0.0, forwardZ * 8.0);
        int team = player.getUUID().hashCode() & 0x7fffffff;

        Squad squad = SquadManager.create(player.serverLevel(), team, count, anchor, yaw,
                formation, player.getUUID(), unit);
        ArmySavedData.capture(player.getServer(), SquadManager.all());
        int recruited = squad.members.size();
        String unitName = recruited == 1 ? unit.label : switch (unit) {
            case SWORDSMAN -> "Swordsmen";
            case SHIELDMAN -> "Shieldmen";
            case SPEARMAN -> "Spearmen";
            case PIKEMAN -> "Pikemen";
        };
        player.sendSystemMessage(Component.literal("Recruited " + recruited + " " + unitName
                + " into Squad #" + squad.id + ". Right-click one with the Command Baton to select the squad."));
        return recruited;
    }

    private static int list(CommandContext<CommandSourceStack> context) {
        ServerPlayer player = (ServerPlayer) context.getSource().getEntity();
        int squads = 0;
        int soldiers = 0;
        for (Squad squad : SquadManager.all()) {
            if (!player.getUUID().equals(squad.owner)) continue;
            squads++;
            soldiers += squad.members.size();
            player.sendSystemMessage(Component.literal("Squad #" + squad.id + " — " + squad.members.size()
                    + " soldiers, " + squad.formation.name().toLowerCase() + ", " + squad.unit.label));
        }
        if (squads == 0) player.sendSystemMessage(Component.literal("You have no recruited soldiers yet."));
        else player.sendSystemMessage(Component.literal("Army total: " + soldiers + "/" + MAX_ARMY_SIZE
                + " soldiers across " + squads + " squads."));
        return squads;
    }
}
