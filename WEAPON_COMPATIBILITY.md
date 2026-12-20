# WarBanner weapon compatibility

WarBanner uses Kingdom Come Combat (KCC) as its combat engine. Weapon compatibility is data-driven: KCC item tags determine weapon families and KCC weapon definitions provide damage-panel weighting and handling modifiers. This preserves KCC's existing directional attacks, NPC combat AI, stamina, blocking, hit detection, and animations.

## Included compatibility

### Medieval Arms (optional, NeoForge 1.21.1)

When installed, the `MEDIEVAL_ARMS` kit equips each WarBanner troop role with a fitting weapon:

| WarBanner role | Weapon |
| --- | --- |
| Swordsman | Longsword |
| Shieldman | Mace + vanilla shield |
| Spearman | Spear |
| Pikeman | Halberd |

All six Medieval Arms weapons receive weapon-specific KCC damage and handling profiles. Longsword, spear/halberd, and mace/warhammer are mapped to KCC's existing longsword, polearm, and fighting-mace move families. The swords and battleaxe are also added to Minecraft's standard sword/axe tags and KCC's `vanilla_swords` / `vanilla_axes` fallback families. Every external item tag entry is marked optional, so missing weapon mods do not cause tag reload failures. Battleaxe receives its own damage profile; its directional behavior uses KCC's existing axe handling rather than a custom move family. WarBanner does not require Medieval Arms; if it is absent, the kit is unavailable and vanilla equipment remains in place.

### Epic Knights

Existing Epic Knights troop kits remain available. Their swords and polearms are also registered with the corresponding KCC item categories so KCC can identify their weapon families.

## Adding another weapon mod

Do not hard-code a third-party mod as a required dependency. Add its registry IDs to the appropriate KCC item tag under:

```
data/kingdom_come_combat/tags/item/
```

Use KCC's actual existing families, such as `longswords`, `polearms`, and `fighting_maces`, plus Minecraft's standard `minecraft:swords` and `minecraft:axes` tags for general weapon recognition. Do not invent a category by creating a tag file: KCC must already recognize the family in its combat code. Keep `"replace": false` so the compatibility tag extends KCC's built-in entries rather than replacing them. For optional third-party items, use `{ "id": "modid:item", "required": false }` so packs without that mod still load cleanly.

For weapon-specific damage and handling, add an entry to a JSON file under:

```
data/warbanner/kingdom_come_combat/weapons/
```

Use the item's exact registry ID as the key in `items`. KCC supports `damage_panel` values for `thrust`, `strike`, and `slash`, plus optional attack-speed, impact, blocking, durability, movement, and hitbox settings. Exact item definitions take priority over tag-based fallback definitions.

A new semantic weapon family (for example, a genuinely new rapier category) requires KCC Java-side category support; simply adding an arbitrary tag file does not create a new category. Prefer mapping a weapon to an existing family unless its behavior truly needs a distinct category.

## Animation compatibility

KCC remains responsible for the combat animation and NPC combat state. This update does not replace WarBanner's current NPC animation pipeline. A third-party weapon's own PlayerAnimator swing animation is a separate system and may conflict visually with KCC if both attempt to animate the same attack; test those resource-pack/mod animations separately rather than assuming they are automatically inherited by NPCs.

## Verification

With Medieval Arms installed, test each kit in a fresh world and confirm:
- The soldier receives the expected weapon and shield.
- KCC recognizes the weapon family (combos/category checks).
- Directional attacks, hit detection, blocking, stamina, and durability continue to behave normally.
- A world without Medieval Arms still loads and WarBanner's vanilla/Epic Knights kits remain usable.
