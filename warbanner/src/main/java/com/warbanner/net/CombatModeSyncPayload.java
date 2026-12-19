package com.warbanner.net;

import com.warbanner.WarBanner;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.UUID;

/** Replicates a player's KCC mode so Fresh Action yields combat poses on every client. */
public record CombatModeSyncPayload(UUID playerId, boolean enabled) implements CustomPacketPayload {
    public static final Type<CombatModeSyncPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(WarBanner.MODID, "combat_mode_sync"));
    public static final StreamCodec<FriendlyByteBuf, CombatModeSyncPayload> CODEC =
            StreamCodec.of((buffer, payload) -> payload.write(buffer), CombatModeSyncPayload::read);

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }

    private void write(FriendlyByteBuf buffer) {
        buffer.writeUUID(playerId);
        buffer.writeBoolean(enabled);
    }
    private static CombatModeSyncPayload read(FriendlyByteBuf buffer) {
        return new CombatModeSyncPayload(buffer.readUUID(), buffer.readBoolean());
    }
}
