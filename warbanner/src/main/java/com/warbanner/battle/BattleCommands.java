package com.warbanner.battle;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.warbanner.WarBanner;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.coordinates.Vec3Argument;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

import java.util.Arrays;

/**
 * /battle spawn <team 0|1> <count> [formation]  - spawn a squad 8 blocks ahead of you
 * /battle list | clear | remove <id>
 * /battle formation <id> <line|column|wedge>
 * /battle move <id> <x y z>
 * /battle pace <id> <walk|run|charge>
 * /battle debug
 */
@EventBusSubscriber(modid = WarBanner.MODID)
public class BattleCommands {
    @SubscribeEvent
    public static void register(RegisterCommandsEvent e) {
        CommandDispatcher<CommandSourceStack> d = e.getDispatcher();
        d.register(Commands.literal("battle").requires(s -> s.hasPermission(2))
            .then(Commands.literal("spawn")
                .then(Commands.argument("team", IntegerArgumentType.integer(0, 1))
                    .then(Commands.argument("count", IntegerArgumentType.integer(1, 200))
                        .executes(c -> spawn(c, Formation.LINE, UnitType.SWORDSMAN))
                        .then(Commands.argument("formation", StringArgumentType.word())
                            .suggests((c, b) -> SharedSuggestionProvider.suggest(
                                Arrays.stream(Formation.values()).map(f -> f.name().toLowerCase()), b))
                            .executes(c -> spawn(c, Formation.parse(StringArgumentType.getString(c, "formation")), UnitType.SWORDSMAN))
                            .then(Commands.argument("unit", StringArgumentType.word())
                                .suggests((c, b) -> SharedSuggestionProvider.suggest(
                                    Arrays.stream(UnitType.values()).map(u -> u.name().toLowerCase()), b))
                                .executes(c -> spawn(c, Formation.parse(StringArgumentType.getString(c, "formation")),
                                    UnitType.parse(StringArgumentType.getString(c, "unit")))))))))
            .then(Commands.literal("list").executes(BattleCommands::list))
            .then(Commands.literal("attackdebug").executes(BattleCommands::attackDebug))
            .then(Commands.literal("clear").executes(c -> {
                SquadManager.clearAll(c.getSource().getServer());
                c.getSource().sendSuccess(() -> Component.literal("All squads removed"), true);
                return 1;
            }))
            .then(Commands.literal("remove").then(Commands.argument("id", IntegerArgumentType.integer(1))
                .executes(c -> {
                    SquadManager.remove(c.getSource().getServer(), IntegerArgumentType.getInteger(c, "id"));
                    return 1;
                })))
            .then(Commands.literal("formation").then(Commands.argument("id", IntegerArgumentType.integer(1))
                .then(Commands.argument("type", StringArgumentType.word())
                    .suggests((c, b) -> SharedSuggestionProvider.suggest(
                        Arrays.stream(Formation.values()).map(f -> f.name().toLowerCase()), b))
                    .executes(c -> {
                        Squad s = SquadManager.get(IntegerArgumentType.getInteger(c, "id"));
                        if (s == null) { c.getSource().sendFailure(Component.literal("No such squad")); return 0; }
                        s.formation = Formation.parse(StringArgumentType.getString(c, "type"));
                        s.width = 0;
                        return 1;
                    }))))
            .then(Commands.literal("move").then(Commands.argument("id", IntegerArgumentType.integer(1))
                .then(Commands.argument("pos", Vec3Argument.vec3()).executes(c -> {
                    Squad s = SquadManager.get(IntegerArgumentType.getInteger(c, "id"));
                    if (s == null) { c.getSource().sendFailure(Component.literal("No such squad")); return 0; }
                    Vec3 t = Vec3Argument.getVec3(c, "pos");
                    double dx = t.x - s.anchor.x, dz = t.z - s.anchor.z;
                    s.goalYaw = dx * dx + dz * dz > 1.0 ? (float) (Mth.atan2(-dx, dz) * Mth.RAD_TO_DEG) : s.yaw;
                    s.goal = t;
                    s.attackTarget = 0; s.settled = false; s.engaged = false;
                    return 1;
                }))))
            .then(Commands.literal("pace").then(Commands.argument("id", IntegerArgumentType.integer(1))
                .then(Commands.argument("pace", StringArgumentType.word())
                    .suggests((c, b) -> SharedSuggestionProvider.suggest(
                        Arrays.stream(Pace.values()).map(p -> p.name().toLowerCase()), b))
                    .executes(c -> {
                        Squad s = SquadManager.get(IntegerArgumentType.getInteger(c, "id"));
                        if (s == null) { c.getSource().sendFailure(Component.literal("No such squad")); return 0; }
                        s.pace = Pace.parse(StringArgumentType.getString(c, "pace"));
                        c.getSource().sendSuccess(() -> Component.literal("Squad #" + s.id + " ordered to " + s.pace.label.toLowerCase()), false);
                        return 1;
                    }))))
            .then(Commands.literal("kit").then(Commands.argument("id", IntegerArgumentType.integer(1))
                .then(Commands.argument("kit", StringArgumentType.word())
                    .suggests((c, b) -> SharedSuggestionProvider.suggest(
                        Arrays.stream(Kit.values()).filter(Kit::available).map(k -> k.name().toLowerCase()), b))
                    .executes(c -> {
                        Squad s = SquadManager.get(IntegerArgumentType.getInteger(c, "id"));
                        if (s == null) { c.getSource().sendFailure(Component.literal("No such squad")); return 0; }
                        Kit k = Kit.parse(StringArgumentType.getString(c, "kit"));
                        if (!k.available()) { c.getSource().sendFailure(Component.literal(k.label + " needs the mod '" + k.modId + "'")); return 0; }
                        SquadManager.setKit(c.getSource().getServer(), s, k);
                        c.getSource().sendSuccess(() -> Component.literal("Squad #" + s.id + " now equipped: " + k.label), false);
                        return 1;
                    }))))
            .then(Commands.literal("debug").executes(BattleCommands::debug)));
    }

    private static int spawn(CommandContext<CommandSourceStack> c, Formation f, UnitType u) {
        CommandSourceStack src = c.getSource();
        int team = IntegerArgumentType.getInteger(c, "team");
        int count = IntegerArgumentType.getInteger(c, "count");
        Vec2 rot = src.getRotation();
        float yaw = rot.y;
        double fx = -Math.sin(yaw * Mth.DEG_TO_RAD), fz = Math.cos(yaw * Mth.DEG_TO_RAD);
        Vec3 anchor = src.getPosition().add(fx * 8, 0, fz * 8);
        float squadYaw = team == 0 ? yaw : yaw + 180f;
        Squad sq = SquadManager.create(src.getLevel(), team, count, anchor, squadYaw, f,
                null, u); // Battle spawns are neutral test/AI armies, never player-commandable.
        src.sendSuccess(() -> Component.literal("Spawned squad #" + sq.id + " (team " + team + ", " + count + " " + u.label + ")"), true);
        return sq.id;
    }

    /** Routers: how many are actually moving, and what the ones standing still are doing. */
    private static String routerReport(net.minecraft.server.MinecraftServer server, Squad sq) {
        var level = server.getLevel(sq.dimension);
        if (level == null) return "";
        int moving = 0, standing = 0, navDone = 0, hit = 0, staggered = 0;
        for (java.util.UUID id : sq.members) {
            if (!(level.getEntity(id) instanceof com.warbanner.entity.SoldierEntity so) || !so.routing) continue;
            double step = Math.hypot(so.getX() - so.xo, so.getZ() - so.zo);
            if (step > 0.05) { moving++; continue; }
            standing++;
            if (so.getNavigation().isDone()) navDone++;
            if (so.hurtTime > 0) hit++;
            if (so.phase() == CombatState.STAGGERED) staggered++;
        }
        if (moving + standing == 0) return "";
        return " | routers: moving " + moving + ", standing " + standing
                + (standing > 0 ? " (nav idle " + navDone + ", just hit " + hit + ", staggered " + staggered + ")" : "");
    }

    private static int debug(CommandContext<CommandSourceStack> c) {
        boolean combatMode = c.getSource().getEntity() instanceof ServerPlayer player
                && CombatModeState.isActive(player.getUUID());
        c.getSource().sendSuccess(() -> Component.literal("Warbanner build 4.22 (reviewed infantry lanes, overflow holding, ally separation) | Kingdom Come Combat loaded: " + WarBanner.kingdomCombat()
                + " | player combat mode: " + combatMode
                + " | KCC attack-turn bridge active: " + KccBridge.active() + " | contact lines: " + ContactLine.active()), false);
        for (Squad s : SquadManager.all())
            c.getSource().sendSuccess(() -> Component.literal("#" + s.id + " ordered " + s.pace.label + " / holding "
                    + s.effPace.label + (s.winded ? " (winded)" : "") + " stamina " + s.staminaPct + "%"
                    + " avg morale " + s.morale + " (" + s.moraleStage() + ") confident/worried/shaken/routing "
                    + s.confidentN + "/" + s.worriedN + "/" + s.shakenN + "/" + s.routingN
                    + (s.engaged ? " engaged" : "") + (s.yielding ? " yielding" : "")
                    + " | in line: fighting " + s.fightN + ", idle " + s.idleN + ", assisting " + s.assistN
                    + (s.idleWhy.isEmpty() ? "" : " | idle because: " + s.idleWhy)
                    + routerReport(c.getSource().getServer(), s)), false);
        return 1;
    }

    private static int list(CommandContext<CommandSourceStack> c) {
        if (SquadManager.all().isEmpty()) {
            c.getSource().sendSuccess(() -> Component.literal("No squads"), false);
            return 0;
        }
        for (Squad s : SquadManager.all()) {
            c.getSource().sendSuccess(() -> Component.literal("#" + s.id + " team " + s.team + " "
                    + s.members.size() + " men " + s.formation.name().toLowerCase()), false);
        }
        return SquadManager.all().size();
    }

    /** Why are the nearest soldiers not swinging? Lists KCC's first blocking gate for up to 8 men within 24 blocks. */
    private static int attackDebug(com.mojang.brigadier.context.CommandContext<CommandSourceStack> c) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        var player = c.getSource().getPlayerOrException();
        if (!WarBanner.kingdomCombat()) {
            c.getSource().sendFailure(Component.literal("Kingdom Come Combat is not loaded"));
            return 0;
        }
        var men = player.level().getEntitiesOfClass(com.warbanner.entity.SoldierEntity.class,
                player.getBoundingBox().inflate(24.0), s -> s.isAlive());
        men.sort(java.util.Comparator.comparingDouble(s -> s.distanceToSqr(player)));
        int shown = 0;
        for (var s : men) {
            if (shown++ >= 8) break;
            for (String line : KccAttackDebug.explain(s)) c.getSource().sendSuccess(() -> Component.literal(line), false);
        }
        if (men.isEmpty()) c.getSource().sendSuccess(() -> Component.literal("No soldiers within 24 blocks"), false);
        return men.size();
    }
}
