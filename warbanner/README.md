# War Banner (NeoForge 1.21.1) — Stage 1

Build the jar:   ./gradlew build        (needs JDK 21; run `gradle wrapper` first if gradlew is missing)
Jar appears at:  build/libs/warbanner-0.1.0.jar  -> drop in .minecraft/mods
Dev client:      ./gradlew runClient

In game (needs OP / cheats):
  /battle spawn 0 40            red squad, 40 men, line, 8 blocks ahead of you
  /battle spawn 1 40 wedge      blue squad facing the other way
  /battle formation <id> column | /battle move <id> ~ ~ ~20 | /battle list | /battle clear
  /give @s warbanner:command_baton
    right-click a soldier = select squad, right-click block = move there,
    sneak + right-click air = cycle formation

## Stage 2: RTS command view
Press R in game (rebindable: Controls > War Banner) to float above the battlefield. Your body stays put.
  WASD pan (Shift = fast), middle-mouse drag or Z/X rotate/tilt, scroll = height
  Left click = select squad (banner or bottom card), left drag = box select, Shift = add
  Right click = move, right drag = draw a battle line (selected squads spread along it, facing away from the camera side)
  1/2/3 = line / column / wedge, R or Esc = leave
Squads you spawn with /battle are yours; ops can command any squad.

Line length now sets formation width: drag a longer line and each squad gets more soldiers per rank (fewer ranks deep).
The line is capped at what the selected squads can fill in a single rank. [ and ] widen/narrow selected squads (Shift = 5).

## Stage 2.5
HUD scales itself to the window. All commands are rebindable keys (Options > Controls > War Banner):
1-9 select squad N (Shift adds), F/G/H line/column/wedge, [ ] width, M minimap (hidden by default), Z/X rotate, R toggle view. WASD follows your normal movement keys.
To add a command: add a KeyMapping in RtsKeys (+ lang entry) and one line in RtsScreen.buildCommands().

## Stage 3a: units and combat
/battle spawn <team 0|1> <count> [formation] [swordsman|shieldman|spearman|pikeman]
Select a squad, right-click an enemy banner to attack (C = halt). Idle squads auto-engage enemies within ~18 blocks.
Soldiers fight as real entities. Damage is direction-aware (rear x1.5, flank x1.2), shields cut frontal damage,
spear/pike carry an anti-cavalry multiplier (used once cavalry exists). Weapon/armor stats come from the items.

Stage 3b: targeting is load-balanced (distance + attackers already on the enemy, flank/rear preferred, shields avoided).
V = hold position stance: squad never auto-engages and never leaves its slots; only fights what comes within reach.
An attack order cancels hold.

## Stage 4: coordinated combat, movement orders, stamina

**Movement orders** (RTS bar buttons, or keys B / N / T, rebindable; `/battle pace <id> walk|run|charge`)
- Walk: controlled pace, tight ranks, no stamina cost.
- Run: faster, drains stamina while moving, ranks looser.
- Charge: fastest, drains stamina quickly, ranks open up on contact so men can surround. Issuing a charge with no
  target picks the nearest enemy squad within 80 blocks. Right-click an enemy banner to attack at the current pace.
- Move orders now march the formation's anchor at the squad's pace (it waits if a quarter of the men are >3 blocks
  behind) instead of teleporting the anchor to the destination. Facing is taken up on arrival.
- Stamina is Kingdom Come Combat's own pool (no second pool). A squad that burns below 10% walks until it is back to 40%;
  a charge drops to a run under 30% average. Tired men (<20%) stop peeling off the line to assist.
- Cards show W/R/C and a blue stamina bar above the health bar.

**Coordinated engagement** (server side, all relative to squad ratio, never to a fixed squad size)
- Men with a foe in reach fight him. Men with nothing to hit may leave the line to help a friend with 2+ enemies on him,
  or to hit an enemy who is busy with someone else, standing on a free side (rear/flank first, 1.5 blocks apart).
- Per-enemy attacker cap: 2 (even numbers), 3 (1.5x), 4 (2.5x); +1 if the enemy is occupied, +1 if shielded.
- Share of the squad allowed off the line: walk 25%, run 45%, charge 75% (scaled down by tiredness), max 6 new per update.
- Men out assisting leave the slot list, so the ranks close up; they rejoin when their foe dies. Slots are sticky so men do not swap places.
- A man who stands at his post but cannot reach his foe for 2 seconds picks another one.
- A squad hit mostly on the flank/rear wheels toward the attackers (not while holding or marching).
- `KccBridge` removes KCC's one-attacker-per-target "attack turn" for soldiers only (reflection, logs once if it fails).
- `/battle debug` shows whether KCC and the bridge are active, plus each squad's ordered/actual pace and stamina.

Tuning knobs: Pace.java (speeds, drain, leash, free fraction, assist radius), TacticalAI.java (caps, scoring weights).

## Stage 4.1: formation stability + ratio-aware assists (UNTESTED - see notes)
- Marching (goal set, no contact yet): every man keeps his last formation slot instead of being re-assigned by proximity each update, so ranks stop swapping places. In contact, or after casualties, slots go to the nearest man again so gaps fill.
- Formation turn rate is limited by the pace and the width of the line (`SquadManager.turnRate`), so the man on the outside of a wide line is never asked to out-run the squad while wheeling. Replaces the old fixed 12 deg per update.
- Numerical edge now scales assists (`TacticalAI.startAssists`): at 2:1 or better, the share of the squad allowed off the line rises by half the gap to 100% (walk 25% -> ~63%, charge 75% -> ~88%), and the assist search radius grows by up to 60%, so rear ranks join instead of watching. Per-update cap on new assists is max(6, squad/6).
Not changed: anchor still steps once per squad update (4 Hz), charge still pauses if a third of the men lag, no flank wings, no charge impact bonus.

## Stage 4.2: fatigue, morale, flank routing (UNTESTED - see notes)
- Stamina pool: KCC profile `stamina_max` 100 -> 150, regen 0.3 -> 0.35 per tick (warbanner.json). Running/charging drain is unchanged, so men last longer.
- `Fatigue`: below 50% stamina a man's damage falls to 65% at empty and his attack speed (ATTACK_SPEED attribute modifier) by up to 35%. Morale <30 = x0.9 damage, >=70 = x1.05. Damage is applied in `CombatEvents` through LivingIncomingDamageEvent. UNVERIFIED: whether KCC's attack timing reads the ATTACK_SPEED attribute; if not, the slowdown does nothing and only the damage scaling works.
- Flank / rear damage bonus (x1.2 / x1.5) now also applies when KCC is loaded (it was skipped before). KCC's own blocking/stamina/stagger are untouched.
- `Morale` (new, previously nothing ever changed morale): ally dies nearby -3 (same squad) / -1 (other); killing an enemy +3 and +1 for neighbours; every 2 s morale drifts toward a baseline of 60 (outnumbering 1.5:1), 50, or 40 (outnumbered); -2 if two or more enemies are on a man, -1 if stamina < 15%. Squad routs at average <= 20 and now rallies at >= 40. Men under 30 morale will not leave the line to assist.
- Flank routing: when outnumbering (edge >= 0.25) an assister whose target spot is behind his foe walks to a waypoint just past the end of the enemy rank on his own side, then closes in (TacticalAI.flankWaypoint). Gives up after 10 s.
Tuning: Fatigue.java, Morale.java, warbanner.json.

## Stage 4.3: holders hit back (UNTESTED)
- Under KCC a holding man could pick a foe out to ~2.8 blocks but KCC only attacks within 2.2 and hold let him step 0.2, so foes at 2.3-2.8 were "targets" nobody could hit. Target choice now only counts foes reachable from where he may stand.
- A holder with an enemy on him gets a 1.1-block counter-step (`SoldierEntity.HOLD_COUNTER_LEASH`), then falls back into his slot; `underAttack` is refreshed every squad update. Foes who are attacking the man are preferred targets (-1.5 score).
- Not changed: KCC's own block/attack odds (warbanner.json block_chance 0.6-0.8, attack_desire 0.4-0.55). If shieldmen still turtle, that profile is the next knob; it is shared by all unit types.

## Stage 4.4: morale on the squad cards (UNTESTED)
- Each card in the RTS bottom bar has a morale bar above stamina (green >= 60, amber >= 40, orange >= 20, red below), and a routed squad gets a red wash with "ROUT". Cards are 6 px taller.
- SquadInfo now carries morale + routed (network format changed: client and server must run the same build).
- The squad's owner gets a chat line when it starts routing and when it rallies. `/battle debug` prints morale, stage and ROUTING per squad.
- Not done: a bar above each soldier's head (needs morale synced as entity data plus renderer work).

## Stage 4.5: individual morale, panic and routing (UNTESTED)
- Morale is per soldier (SoldierEntity.morale). Squad morale on the card is only the average. Each man breaks on his own at morale <= 20 (Morale.ROUT_AT); stages 80/60/40/20 are constants in Morale.java.
- Inputs: friends dying nearby (squad mates -3, others -1, scaled by susceptibility), enemies dying nearby (+1), his own kill (+3), squad leader dying (-6 to the whole squad), a man breaking nearby (panic up to -7, falls off over 10 blocks), hit from behind/side (-2/-1, at most every 2 s), two or more enemies on him, isolation, exhaustion, men running around him; drift every 2 s toward 60/50/40 by the odds. Squad leader (first living man, re-picked when he falls) steadies men within 14 blocks.
- Susceptibility = (1 - 0.5*veterancy) * (1 - 0.4*leader influence). SoldierEntity.veterancy (0..1) is a hook: nothing awards it yet, so every man is a recruit for now.
- Routing (Rout.java): the man drops target/slot/formation, glows (outline) and kicks up dust, picks a reachable spot 16-28 blocks away from the enemy and runs. Speed: 1.9x for 8 s (adrenaline, ignores stamina), then 1.5x while he has stamina, 1.15x when spent (charge is 1.5x). Costs 0.5 stamina/tick through the normal SoldierStamina pool (charge costs 0.85). Goal is only revised if the danger swings >70 degrees, he arrives, or he is stuck.
- Rallying: after at least 5 s, with morale >= 40 and no enemy within 24 blocks (or morale >= 60), he stops, gets orders back, cannot be routed again for 30 s (unless morale < 5), and for 12 s only fights what is on him, will not assist or charge. He walks/runs back into a free formation slot (no teleport). Fleeing men regain +4 morale per 2 s when safe, +3 more near the leader.
- Squad "broken" (chat message) = half or more of the men running. Men running no longer count as threats and do not drag the squad centroid.
- HUD: each card has a 1 px average-morale line and a segmented bar (confident+steady / worried / shaken / routing counts), "R<n>" when men are running, red wash if half have broken. /battle debug prints the same counts.
Not done: manual Rally order, commander rank/experience (leader influence uses veterancy only), a config file for the thresholds, morale persistence in saved soldier data (morale was never saved), per-soldier bars above heads (the glow outline marks routers instead).

## Stage 4.5b: no more circling, calmer repositioning (UNTESTED)
- Circling: the flank/assist spot was measured from the foe's facing, and a foe fighting his attacker turns to face him, so each man chased a "behind him" spot that kept moving (two men orbiting). The spot is now a fixed world bearing picked once when the man joins the fight (TacticalAI.ringWorld, SoldierEntity.assistBearing).
- Spinning while repositioning: out of contact, men now keep their formation slot unless a gap opens (before, they were re-dealt by proximity every update and swapped places); in contact the hold-your-place margin is wider (3.5 blocks); a man at his post turns to the formation's facing at 12 deg/tick instead of snapping.

## Stage 4.6: kits, shield push, run poses, march/rally fixes

- Kits (`/battle kit <id> <kit>`): vanilla, knights, knights_helm, dark_ages(_helm), slavic(_helm). Item ids are looked up
  by registry id at runtime; anything not installed is skipped. Weapons/shields are ones KCC already has data for.
  Without the `_helm` variant the team-coloured cap stays so sides are readable.
- Shield push (J, or the Shove button): shoves the foe, drains his stamina, slows him 1.25 s, shakes his morale. 8 s
  cooldown, costs the pusher stamina. Also used automatically against shielded/tired foes.
- Soldier model adds run/charge/rout lean and arm swing on top of the base pose; attacks stay with KCC.
- Marching: formation no longer re-aims continuously (25 degree deadband); turn rate at post lowered; charge/run wait far
  less for stragglers; a run/charge order releases Hold.
- Rallied men get their stamina floored to 45% so KCC lets them attack again.
- Men stuck inside blocks are lifted out (checked every 0.5 s).
- UI: icon scaled down (sword+shield for shieldmen), bars spaced, selected-squad detail panel.


## Contact line and formation stability

- Engaged squads establish a shared contact boundary. Front-rank soldiers can attack across a narrow overlap, but their movement goals and velocity are constrained so they do not walk through the opposing line.
- The line advances slowly according to nearby front-rank numbers, stamina, morale, and health. The losing squad yields ground; Hold prevents the line from pushing that squad backward.
- A decisive local advantage increases the winning squad's existing flank-assist budget. Men already on assist missions are not trapped by the contact boundary.
- Engagement facing is locked to the selected enemy squad until that engagement ends or the target changes. Automatic threat-facing no longer wheels an engaged formation away from its front.
- Slot holders remain assigned to their positions during both marching and contact; replacements occur only when a holder leaves the formed ranks or dies.
- Use `/battle debug` to see active contact lines.

## Audit branch status (claude/warbanner-ai-audit, from 991b4fd)

Compiles (syntax-checked only), **not tested in-game**:
- Rear-threat response: a soldier hit in the last 1.5 s by an enemy outside his front arc turns his body to that enemy
  (SoldierEntity.rearThreat). Slot, target choice and squad facing are untouched.
- Router stuck fallback: a router "escaping" who has moved < 0.5 block over ~10 ticks is pushed along the open lane.
- Diagnostics in `/battle debug` (build 4.8): "idle because: {reason=count}" per squad (no-enemy, avoiding-target,
  behind-enemy-formation, ally-in-lane, too-far, attacker-cap, other) and "routers: moving/standing (nav idle, just hit,
  staggered)". Use these to find the real cause before changing targeting or routing rules again.

Known / open: idle men and standing routers are not yet explained by data; contact line is still a global boundary;
no spatial grid yet (profile first).

## Foundation baseline: build 4.8

Build 4.8 (tag `foundation-4.8`) is the reference build from here on. In-game feedback on it: formation placement and
turning are good, blue formed cleanly, soldiers path around obstacles. Later work must not regress these; compare against
the tag before changing formation, slot, movement-order or targeting code:

- Formation placement and the walk-in to new slots (no wheeling, nearest-slot matching, keep-facing walk).
- Smooth individual turning; rear-threat facing without moving the soldier or the formation.
- Target distribution (attacker caps, self-defence, support), KCC combat/animations/stamina untouched.
- Morale, routing, rally, pace orders and stamina.

## Build 4.9 (on top of the foundation, not yet tested in-game)

- Shield push is automatic and only for men who carry a shield (no order, no key). Chance per update rises when he is
  attacked, the foe guards behind a shield, the foe is tired, or he has just charged. 8 s cooldown, costs stamina.
- Small human touches: each man reacts to a new order after 0 to 8 ticks, walks at his own pace (+/-6 percent), and
  idle men glance around now and then. All tunable in SoldierEntity / OrderHandler.

## Soldier profiles (milestone: persistent identity, step 1)

Status: compiles in CI only if the branch builds; **not tested in-game**.

- Every soldier recruited by a player gets a persistent `SoldierProfile` (name, role, tier, xp, kills, alive/dead) stored in
  its own saved data (`warbanner_profiles`, versioned), keyed by the soldier entity's UUID. Test spawns (`/battle spawn`,
  no owner) get none.
- The soldier's custom name is set from the profile (Minecraft saves it with the entity). A soldier loaded from disk is
  reconnected to his profile in `ArmySavedData.applyLoadedSoldiers`.
- Experience: +12 xp per kill. Tiers by xp: Levy (0), Trained (40), Professional (120), Veteran (300); the role never changes.
  xp feeds the existing `veterancy` value (0..1, reaches 1.0 at 400 xp) that Morale already reads for panic resistance and
  leadership. No combat numbers change.
- Deaths are recorded (`alive=false`, time of death); the profile is kept.
- `/army roster` lists serving soldiers (name, tier, xp, kills, squad) and counts the fallen.

Known gaps: profiles of soldiers that desert or are removed by `/battle clear` are not pruned; names are code constants
(not data-driven yet); no UI beyond the command; the persistence bridge into SquadManager is still a mixin.

## Build 4.22: reviewed infantry lanes and crowd separation

- Direct attackers reserve a distinct world-space bearing around their current target; reservations are rebuilt from live soldiers each squad update.
- Physical occupancy is checked independently of target assignment, so a friendly soldier cannot be ignored merely because he is assigned to the same enemy.
- If all legal lane positions are occupied, a soldier holds his formation post instead of falling back to his original bearing and joining a pile-up.
- Reservations are released when a soldier changes target, loses a target, becomes an assist/support soldier, or leaves the active fight. Dead or unloaded soldiers do not persist in the per-update reservation context.
- Rear-rank polearms bypass the friendly-lane filter only when the target is within both 92% of weapon reach and the soldier profile's 2.2-block KCC attack-start distance. Actual strike-through behavior still requires in-game validation.
- Ally-only separation is collision-checked and capped at 0.045 blocks per tick to avoid pushing soldiers through walls or other entities.
- KCC player combat and its global configuration are unchanged. Not tested in-game.
