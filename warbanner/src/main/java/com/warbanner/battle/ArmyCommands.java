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
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

import java.util.Arrays;

/** Development command adapter for the shared recruitment service. */
@EventBusSubscriber(modid = WarBanner.MODID)
public final class ArmyCommands {
    private ArmyCommands() {}

    @SubscribeEvent
    public static void register(RegisterCommandsEvent event) {
        CommandDispatcher<CommandSourceStack> dispatcher = event.getDispatcher();
        var unitArgument = Commands.argument("unit", StringArgumentType.word())
                .suggests((context, builder) -> SharedSuggestionProvider.suggest(
                        Arrays.stream(UnitType.values()).map(u -> u.name().toLowerCase()), builder))
                .executes(context -> recruit(context,
                        Formation.parse(StringArgumentType.getString(context, "formation")),
                        UnitType.parse(StringArgumentType.getString(context, "unit"))));
        var formationArgument = Commands.argument("formation", StringArgumentType.word())
                .suggests((context, builder) -> SharedSuggestionProvider.suggest(
                        Arrays.stream(Formation.values()).map(f -> f.name().toLowerCase()), builder))
                .executes(context -> recruit(context,
                        Formation.parse(StringArgumentType.getString(context, "formation")), UnitType.SWORDSMAN))
                .then(unitArgument);
        var countArgument = Commands.argument("count",
                        IntegerArgumentType.integer(1, RecruitmentService.MAX_RECRUITS_PER_ORDER))
                .executes(context -> recruit(context, Formation.LINE, UnitType.SWORDSMAN))
                .then(formationArgument);
        var recruit = Commands.literal("recruit").then(countArgument);
        dispatcher.register(Commands.literal("army")
                .requires(source -> source.getEntity() instanceof ServerPlayer)
                .then(recruit)
                .then(Commands.literal("kit")
                        .then(Commands.argument("squad", IntegerArgumentType.integer(1))
                                .then(Commands.argument("kit", StringArgumentType.word())
                                        .suggests((context, builder) -> SharedSuggestionProvider.suggest(
                                                Arrays.stream(Kit.values()).filter(Kit::available)
                                                        .map(k -> k.name().toLowerCase()), builder))
                                        .executes(ArmyCommands::setKit))))
                .then(Commands.literal("list").executes(ArmyCommands::list))
                .then(Commands.literal("roster").executes(ArmyCommands::roster)));
    }

    private static int recruit(CommandContext<CommandSourceStack> context, Formation formation, UnitType unit) {
        ServerPlayer player = (ServerPlayer) context.getSource().getEntity();
        int requested = IntegerArgumentType.getInteger(context, "count");
        RecruitmentService.Result result = RecruitmentService.recruit(player, requested, formation, unit);
        if (!result.successful()) {
            player.sendSystemMessage(Component.literal("Your army is full ("
                    + result.capacity() + " soldiers)."));
            return 0;
        }

        int recruited = result.recruited();
        String unitName = recruited == 1 ? unit.label : switch (unit) {
            case SWORDSMAN -> "Swordsmen";
            case SHIELDMAN -> "Shieldmen";
            case SPEARMAN -> "Spearmen";
            case PIKEMAN -> "Pikemen";
        };
        player.sendSystemMessage(Component.literal("Recruited " + recruited + " " + unitName
                + " into Squad #" + result.squad().id + ". Press R to open the RTS command view."));
        return recruited;
    }

    private static int setKit(CommandContext<CommandSourceStack> context) {
        ServerPlayer player = (ServerPlayer) context.getSource().getEntity();
        int squadId = IntegerArgumentType.getInteger(context, "squad");
        Squad squad = SquadManager.get(squadId);
        if (squad == null || !SquadManager.canCommand(player, squad)) {
            player.sendSystemMessage(Component.literal("You cannot manage that squad."));
            return 0;
        }
        Kit kit = Kit.parse(StringArgumentType.getString(context, "kit"));
        if (kit == Kit.VANILLA && !StringArgumentType.getString(context, "kit").equalsIgnoreCase("vanilla")) {
            player.sendSystemMessage(Component.literal("Unknown kit."));
            return 0;
        }
        if (!kit.available()) {
            player.sendSystemMessage(Component.literal(kit.label + " is not installed."));
            return 0;
        }
        SquadManager.setKit(player.getServer(), squad, kit);
        ArmySavedData.capture(player.getServer(), SquadManager.all());
        player.sendSystemMessage(Component.literal("Squad #" + squadId + " equipped with " + kit.label + "."));
        return 1;
    }

    /** Names, tiers, experience and kills of the player's soldiers (read-only for now). */
    private static int roster(CommandContext<CommandSourceStack> context) {
        ServerPlayer player = (ServerPlayer) context.getSource().getEntity();
        var profiles = ProfileSavedData.get(player.getServer()).ownedBy(player.getUUID());
        if (profiles.isEmpty()) {
            player.sendSystemMessage(Component.literal("You have no recruited soldiers yet."));
            return 0;
        }
        java.util.Set<java.util.UUID> activeIds = new java.util.HashSet<>();
        for (Squad squad : SquadManager.all())
            if (player.getUUID().equals(squad.owner)) activeIds.addAll(squad.members);

        int serving = 0, fallen = 0, archived = 0, shown = 0;
        for (SoldierProfile p : profiles) {
            if (!p.alive) fallen++;
            else if (activeIds.contains(p.id)) serving++;
            else archived++;
        }
        for (SoldierProfile p : profiles) {
            if (!p.alive || !activeIds.contains(p.id) || shown >= 25) continue;
            int squadId = 0;
            for (Squad s : SquadManager.all())
                if (player.getUUID().equals(s.owner) && s.members.contains(p.id)) { squadId = s.id; break; }
            player.sendSystemMessage(Component.literal(p.name + " — " + p.title() + ", " + p.xp + " xp, "
                    + p.kills + " kills" + (squadId > 0 ? ", squad #" + squadId : "")));
            shown++;
        }
        if (serving > shown) player.sendSystemMessage(Component.literal("... and " + (serving - shown) + " more."));
        player.sendSystemMessage(Component.literal("Roster: " + serving + " serving, " + fallen
                + " fallen, " + archived + " archived (deserted/removed)."));
        return serving;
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
        else player.sendSystemMessage(Component.literal("Army total: " + soldiers + "/"
                + RecruitmentService.MAX_ARMY_SIZE + " soldiers across " + squads + " squads."));
        return squads;
    }
}
