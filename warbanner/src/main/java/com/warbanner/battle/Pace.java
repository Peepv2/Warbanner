package com.warbanner.battle;

/**
 * Movement orders. Every number lives here so pacing can be tuned in one place.
 * The same record drives movement speed, stamina cost, how fast the formation anchor advances and how loose the
 * ranks are allowed to become once the men reach the enemy. Nothing here depends on squad size.
 */
public enum Pace {
    //     label     speedMod drain/tick anchor/tick engageStep leash closeSpeed freeFraction assistRadius
    WALK  ("Walk",   0.80,    0.00,      0.10,       0.45,      1.4,  0.11,      0.25,        7.0),
    RUN   ("Run",    1.20,    0.22,      0.16,       0.75,      1.8,  0.18,      0.45,        10.0),
    CHARGE("Charge", 1.50,    0.85,      0.22,       1.10,      2.6,  0.25,      0.75,        13.0);

    public final String label;
    /** Multiplier on the soldier's movement speed attribute (navigation / move control). */
    public final double speedMod;
    /** Stamina drained per tick while actually moving (stamina is 0-100). */
    public final double drain;
    /** Blocks per tick the formation anchor may advance (it is tethered to the slowest men, so this is a ceiling). */
    public final double anchorStep;
    /** Blocks per squad update (5 ticks) the front rank may close on a foe. */
    public final double engageStep;
    /** How far a man may leave his slot to strike. Bigger = looser formation in melee. */
    public final double leash;
    /** Blocks per tick when shuffling into the last couple of blocks of his slot. */
    public final double closeSpeed;
    /** Share of the squad allowed to peel off the line to assist (before the stamina scaling). */
    public final double freeFraction;
    /** How far a idle soldier looks for a friend to help / an exposed enemy. */
    public final double assistRadius;

    Pace(String label, double speedMod, double drain, double anchorStep, double engageStep, double leash,
         double closeSpeed, double freeFraction, double assistRadius) {
        this.label = label; this.speedMod = speedMod; this.drain = drain; this.anchorStep = anchorStep;
        this.engageStep = engageStep; this.leash = leash; this.closeSpeed = closeSpeed;
        this.freeFraction = freeFraction; this.assistRadius = assistRadius;
    }

    public static Pace of(int ordinal) {
        Pace[] v = values();
        return ordinal < 0 || ordinal >= v.length ? WALK : v[ordinal];
    }

    public static Pace parse(String s) {
        for (Pace p : values()) if (p.name().equalsIgnoreCase(s)) return p;
        return WALK;
    }
}
