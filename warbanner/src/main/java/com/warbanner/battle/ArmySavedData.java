package com.warbanner.battle;

import com.warbanner.entity.SoldierEntity;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Persistent roster data. Entity equipment, health and UUIDs remain owned by Minecraft's entity saves. */
public final class ArmySavedData extends SavedData {
    private static final String DATA_NAME = "warbanner_armies";
    private static final SavedData.Factory<ArmySavedData> FACTORY =
            new SavedData.Factory<>(ArmySavedData::new, ArmySavedData::load, DataFixTypes.LEVEL);

    private List<ArmyRecord> records = new ArrayList<>();

    private ArmySavedData() {}

    public static ArmySavedData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(FACTORY, DATA_NAME);
    }

    private static ArmySavedData load(CompoundTag tag, net.minecraft.core.HolderLookup.Provider registries) {
        ArmySavedData data = new ArmySavedData();
        ListTag squads = tag.getList("Squads", Tag.TAG_COMPOUND);
        for (int i = 0; i < squads.size(); i++) {
            CompoundTag squad = squads.getCompound(i);
            ResourceLocation dimensionId = ResourceLocation.tryParse(squad.getString("Dimension"));
            if (dimensionId == null) continue;
            Formation formation = Formation.parse(squad.getString("Formation"));
            UnitType unit = UnitType.parse(squad.getString("Unit"));
            Kit kit = Kit.parse(squad.getString("Kit"));
            // Existing squads used VANILLA before the KCC Levy baseline was introduced.
            if (kit == Kit.VANILLA && Kit.KCC_LEVY.available()) kit = Kit.KCC_LEVY;
            List<UUID> members = new ArrayList<>();
            ListTag memberTags = squad.getList("Members", Tag.TAG_COMPOUND);
            for (int j = 0; j < memberTags.size(); j++) {
                CompoundTag member = memberTags.getCompound(j);
                if (member.hasUUID("Id")) members.add(member.getUUID("Id"));
            }
            data.records.add(new ArmyRecord(
                    squad.getInt("Id"), squad.getInt("Team"),
                    ResourceKey.create(Registries.DIMENSION, dimensionId),
                    new Vec3(squad.getDouble("X"), squad.getDouble("Y"), squad.getDouble("Z")),
                    squad.getFloat("Yaw"), formation, unit, kit,
                    squad.contains("Owner") ? squad.getUUID("Owner") : null,
                    members, squad.getInt("Width"), squad.getBoolean("Hold"),
                    Pace.parse(squad.getString("Pace"))
            ));
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, net.minecraft.core.HolderLookup.Provider registries) {
        ListTag squads = new ListTag();
        for (ArmyRecord record : records) {
            CompoundTag squad = new CompoundTag();
            squad.putInt("Id", record.id());
            squad.putInt("Team", record.team());
            squad.putString("Dimension", record.dimension().location().toString());
            squad.putDouble("X", record.anchor().x);
            squad.putDouble("Y", record.anchor().y);
            squad.putDouble("Z", record.anchor().z);
            squad.putFloat("Yaw", record.yaw());
            squad.putString("Formation", record.formation().name());
            squad.putString("Unit", record.unit().name());
            squad.putString("Kit", record.kit().name());
            if (record.owner() != null) squad.putUUID("Owner", record.owner());
            squad.putInt("Width", record.width());
            squad.putBoolean("Hold", record.hold());
            squad.putString("Pace", record.pace().name());
            ListTag members = new ListTag();
            for (UUID id : record.members()) {
                CompoundTag member = new CompoundTag();
                member.putUUID("Id", id);
                members.add(member);
            }
            squad.put("Members", members);
            squads.add(squad);
        }
        tag.put("Squads", squads);
        return tag;
    }

    /** Rebuilds the in-memory tactical roster after a world has loaded. */
    public static int restore(MinecraftServer server, Map<Integer, Squad> squads, Set<UUID> soldiers) {
        ArmySavedData data = get(server);
        int nextId = 1;
        for (ArmyRecord record : data.records.stream().sorted(Comparator.comparingInt(ArmyRecord::id)).toList()) {
            ServerLevel level = server.getLevel(record.dimension());
            if (level == null) continue;
            Squad squad = new Squad(record.id(), record.team(), record.dimension(),
                    record.anchor(), record.yaw(), record.formation());
            squad.owner = record.owner();
            squad.unit = record.unit();
            squad.kit = record.kit();
            squad.width = record.width();
            squad.hold = record.hold();
            squad.pace = record.pace();
            squad.members.addAll(record.members());
            squads.put(squad.id, squad);
            soldiers.addAll(squad.members);
            nextId = Math.max(nextId, squad.id + 1);
        }
        applyLoadedSoldiers(server, squads.values());
        return nextId;
    }

    /** Reapply roster-owned fields when a saved soldier entity is loaded into a level. */
    public static void applyLoadedSoldiers(MinecraftServer server, Collection<Squad> squads) {
        for (Squad squad : squads) {
            ServerLevel level = server.getLevel(squad.dimension);
            if (level == null) continue;
            for (UUID id : squad.members) {
                if (level.getEntity(id) instanceof SoldierEntity soldier) {
                    float health = soldier.getHealth();
                    float stamina = soldier.stamina;
                    int morale = soldier.morale;
                    soldier.applyUnit(squad.unit, squad.team);
                    squad.kit.apply(soldier, squad.unit);
                    soldier.setHealth(Math.min(health, soldier.getMaxHealth()));
                    soldier.stamina = stamina;
                    soldier.morale = morale;
                    soldier.squadId = squad.id;
                    soldier.hold = squad.hold;
                    soldier.pace = squad.pace;
                    if (!soldier.profileApplied) SoldierProfiles.attach(server, soldier);
                }
            }
        }
    }

    /** Snapshot current roster ownership and membership; tactical combat state stays live in memory. */
    public static void capture(MinecraftServer server, Collection<Squad> squads) {
        ArmySavedData data = get(server);
        List<ArmyRecord> next = new ArrayList<>(squads.size());
        for (Squad squad : squads) {
            next.add(new ArmyRecord(squad.id, squad.team, squad.dimension, squad.anchor, squad.yaw,
                    squad.formation, squad.unit, squad.kit, squad.owner, List.copyOf(squad.members),
                    squad.width, squad.hold, squad.pace));
        }
        data.records = next;
        data.setDirty();
    }

    private record ArmyRecord(int id, int team, ResourceKey<Level> dimension, Vec3 anchor, float yaw,
                              Formation formation, UnitType unit, Kit kit, UUID owner, List<UUID> members,
                              int width, boolean hold, Pace pace) {}
}
