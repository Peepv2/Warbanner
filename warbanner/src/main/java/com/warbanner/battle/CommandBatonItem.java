package com.warbanner.battle;

import com.warbanner.entity.SoldierEntity;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import java.util.UUID;

/**
 * Right-click a soldier: select its squad.
 * Right-click a block: order selected squad there (faces the direction of travel).
 * Sneak + right-click (air): cycle formation of selected squad.
 */
public class CommandBatonItem extends Item {
    public CommandBatonItem(Properties props) { super(props); }

    private static boolean canCommand(Player player, Squad squad) {
        return player instanceof ServerPlayer serverPlayer && SquadManager.canCommand(serverPlayer, squad);
    }

    private static void deny(Player player) {
        player.displayClientMessage(Component.literal("You do not command that squad"), true);
    }

    @Override
    public InteractionResult interactLivingEntity(ItemStack stack, Player player, LivingEntity target, InteractionHand hand) {
        if (player.level().isClientSide) return InteractionResult.SUCCESS;
        if (target instanceof SoldierEntity s) {
            Squad sq = SquadManager.squadOf(s.getUUID());
            if (sq != null) {
                if (!canCommand(player, sq)) { deny(player); return InteractionResult.SUCCESS; }
                SquadManager.select(player.getUUID(), sq.id);
                player.displayClientMessage(Component.literal("Selected squad #" + sq.id + " ("
                        + sq.members.size() + " men, " + sq.formation.name().toLowerCase() + ")"), true);
                return InteractionResult.SUCCESS;
            }
        }
        return InteractionResult.PASS;
    }

    @Override
    public InteractionResult useOn(UseOnContext ctx) {
        Player p = ctx.getPlayer();
        if (p == null || ctx.getLevel().isClientSide) return InteractionResult.SUCCESS;
        Squad sq = SquadManager.selected(p.getUUID());
        if (sq == null) { p.displayClientMessage(Component.literal("No squad selected"), true); return InteractionResult.FAIL; }
        if (!canCommand(p, sq)) { deny(p); return InteractionResult.FAIL; }
        if (sq.dimension != p.level().dimension()) {
            p.displayClientMessage(Component.literal("That squad is in another dimension"), true);
            return InteractionResult.FAIL;
        }
        Vec3 target = Vec3.atBottomCenterOf(ctx.getClickedPos().above());
        double dx = target.x - sq.anchor.x, dz = target.z - sq.anchor.z;
        if (dx * dx + dz * dz > 1.0) sq.yaw = (float) (Mth.atan2(-dx, dz) * Mth.RAD_TO_DEG);

        // A baton move is a fresh positional order. Do not let an older attack, regroup, or
        // path goal pull the squad away again on the next manager update.
        if (sq.regrouping) sq.pace = sq.regroupPace;
        sq.regrouping = false;
        sq.attackTarget = 0;
        sq.hold = false;
        sq.goal = null;
        sq.goalYaw = Float.NaN;
        sq.moveOrderActive = true;
        sq.engaged = false;
        sq.engagedTarget = 0;
        sq.yielding = false;
        sq.anchor = target;
        sq.settled = false;
        SquadManager.clearFormationRoute(sq);
        sq.travelWidth = 0;
        sq.travelWidthCandidate = 0;
        sq.travelWidthCandidateTicks = 0;
        if (p instanceof ServerPlayer serverPlayer) {
            for (UUID id : sq.members) {
                if (serverPlayer.serverLevel().getEntity(id) instanceof SoldierEntity soldier)
                    soldier.slotIndex = -1;
            }
        }
        p.displayClientMessage(Component.literal("Squad #" + sq.id + " moving"), true);
        return InteractionResult.SUCCESS;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (!level.isClientSide && player.isShiftKeyDown()) {
            Squad sq = SquadManager.selected(player.getUUID());
            if (sq != null) {
                if (!canCommand(player, sq)) { deny(player); return InteractionResultHolder.success(stack); }
                if (sq.dimension != level.dimension()) {
                    player.displayClientMessage(Component.literal("That squad is in another dimension"), true);
                    return InteractionResultHolder.success(stack);
                }
                sq.formation = sq.formation.next();
                sq.width = 0;
                SquadManager.clearFormationRoute(sq);
                sq.travelWidth = 0;
                sq.travelWidthCandidate = 0;
                sq.travelWidthCandidateTicks = 0;
                if (player instanceof ServerPlayer serverPlayer) {
                    for (UUID id : sq.members) {
                        if (serverPlayer.serverLevel().getEntity(id) instanceof SoldierEntity soldier) soldier.slotIndex = -1;
                    }
                }
                player.displayClientMessage(Component.literal("Squad #" + sq.id + ": " + sq.formation.name().toLowerCase()), true);
                return InteractionResultHolder.success(stack);
            }
        }
        return InteractionResultHolder.pass(stack);
    }
}
