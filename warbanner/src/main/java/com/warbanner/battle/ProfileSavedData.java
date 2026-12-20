package com.warbanner.battle;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Persistent soldier profiles. Kept separate from {@link ArmySavedData} (which stores squads) so identity does not
 * depend on any squad or entity surviving. Versioned so the format can grow.
 */
public final class ProfileSavedData extends SavedData {
    private static final String DATA_NAME = "warbanner_profiles";
    private static final int VERSION = 1;
    private static final SavedData.Factory<ProfileSavedData> FACTORY =
            new SavedData.Factory<>(ProfileSavedData::new, ProfileSavedData::load, DataFixTypes.LEVEL);

    private final Map<UUID, SoldierProfile> profiles = new LinkedHashMap<>();

    private ProfileSavedData() {}

    public static ProfileSavedData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(FACTORY, DATA_NAME);
    }

    private static ProfileSavedData load(CompoundTag tag, HolderLookup.Provider registries) {
        ProfileSavedData data = new ProfileSavedData();
        ListTag list = tag.getList("Profiles", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            SoldierProfile p = SoldierProfile.fromTag(list.getCompound(i));
            if (p != null) data.profiles.put(p.id, p);
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putInt("Version", VERSION);
        ListTag list = new ListTag();
        for (SoldierProfile p : profiles.values()) list.add(p.toTag());
        tag.put("Profiles", list);
        return tag;
    }

    public SoldierProfile find(UUID id) { return profiles.get(id); }

    void add(SoldierProfile p) { profiles.put(p.id, p); setDirty(); }

    void remove(UUID id) { if (profiles.remove(id) != null) setDirty(); }

    public Collection<SoldierProfile> all() { return profiles.values(); }

    public List<SoldierProfile> ownedBy(UUID owner) {
        List<SoldierProfile> out = new ArrayList<>();
        for (SoldierProfile p : profiles.values()) if (owner.equals(p.owner)) out.add(p);
        return out;
    }
}
