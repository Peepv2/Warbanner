package com.warbanner.battle;

/**
 * Combat state machine for realistic melee combat (KCD2 / Bannerlord Realistic Battle style).
 * Replaces simple cooldown-based swinging with distinct phases:
 *   IDLE      - not attacking, ready to wind up
 *   WINDUP    - winding up the swing (telegraphed, can be interrupted by stagger)
 *   ACTIVE    - the hit window (damage applied here)
 *   RECOVERY  - after the swing, vulnerable to counter-attack
 *   STAGGERED - flinched by a heavy hit, cannot attack for a duration
 */
public enum CombatState {
    IDLE,
    WINDUP,
    ACTIVE,
    RECOVERY,
    STAGGERED,
    GUARD
}
