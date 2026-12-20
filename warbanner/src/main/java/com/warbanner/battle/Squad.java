package com.warbanner.battle;

import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Authoritative squad state. Later stages hang morale/stamina/posture/etc. here. */
public class Squad {
    public final int id;
    public final int team;
    public final ResourceKey<Level> dimension;
    public final List<UUID> members = new ArrayList<>();
    public Vec3 anchor;
    public float yaw;
    public Formation formation;
    public int healthPct = 100;  // average soldier health, 0-100
    public int morale = 50;     // average morale, 0-100 (50 = neutral)
    public boolean routed = false; // most of the squad has broken (derived each update from the individual men)
    public UUID leader;            // squad leader: steadies men near him; his death shakes everyone
    public int confidentN, worriedN, shakenN, routingN;   // individual morale stage counts, for the HUD
    public UnitType unit = UnitType.SWORDSMAN;
    public int attackTarget;     // squad id being attacked, 0 = none
    public boolean settled = true;
    public boolean engaged;      // fighting in formation
    public int engagedTarget;    // enemy squad whose bearing is locked for this engagement
    public final java.util.Map<String, Integer> idleWhy = new java.util.HashMap<>();   // debug: why idle men are idle
    public int fightN, idleN, assistN; // last update: men with a foe / without / out of the line assisting (debug)
    public boolean yielding;     // losing the contact-line push; do not advance into the enemy
    public boolean regrouping;  // broken squad has disengaged and is reforming at a safer position
    public Pace regroupPace = Pace.WALK; // pace to restore after the regroup run
    public boolean hold;         // hold position: never auto-engage, fight only what comes within reach
    public int width;           // soldiers per rank; 0 = formation default
    public UUID owner;          // commanding player (null = ops only)
    public Vec3 centroid;       // average soldier position, updated by SquadManager

    // ---- movement orders (see Pace)
    public Pace pace = Pace.WALK;       // ordered pace
    public Pace effPace = Pace.WALK;    // what the squad can actually sustain right now (stamina)
    public boolean winded;              // squad is spent: walks until it has recovered
    public int staminaPct = 100;        // average soldier stamina 0-100, for the HUD
    public Kit kit = Kit.KCC_LEVY;    // lowest-tier KCC loadout; falls back to UnitType gear if KCC is absent
    public long shoveUntil;            // game time until which a Shove order is active
    public int shieldCount, shoveReady;// shield-bearers / how many can push right now (HUD)
    public Vec3 goal;                   // where the anchor is marching to (null = arrived)
    public float goalYaw = Float.NaN;   // facing to take up on arrival (NaN = keep heading)
    public boolean moveOrderActive;     // explicit player move: reach the new slots before resuming normal engagement
    public Path formationPath;           // shared route for the formation anchor, not an individual soldier
    public BlockPos formationPathTarget;
    public int formationPathNode;
    public int formationPathRefreshAt;
    public Vec3 formationProgressPosition;
    public int formationProgressTick;
    public int formationProgressNode = -1;
    public int travelWidth;             // temporary frontage while marching through a narrow passage; 0 = normal
    public int travelWidthCandidate;
    public int travelWidthCandidateTicks;

    public int effectiveWidth() { return width > 0 ? width : formation.defaultWidth(); }

    /** Morale stage label for UI. */
    public String moraleStage() {
        if (routed) return "Broken";
        if (morale >= 80) return "Confident";
        if (morale >= 60) return "Steady";
        if (morale >= 40) return "Worried";
        if (morale >= 20) return "Shaken";
        return "Wavering";
    }

    public Squad(int id, int team, ResourceKey<Level> dim, Vec3 anchor, float yaw, Formation f) {
        this.id = id; this.team = team; this.dimension = dim;
        this.anchor = anchor; this.yaw = yaw; this.formation = f;
    }
}
