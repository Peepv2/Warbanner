package com.warbanner.net;

import com.warbanner.WarBanner;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;

public record SquadSyncPayload(List<SquadInfo> squads) implements CustomPacketPayload {
    public static final Type<SquadSyncPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(WarBanner.MODID, "squad_sync"));
    public static final StreamCodec<FriendlyByteBuf, SquadSyncPayload> CODEC =
            StreamCodec.ofMember(SquadSyncPayload::write, SquadSyncPayload::read);

    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }

    private void write(FriendlyByteBuf b) {
        b.writeVarInt(squads.size());
        for (SquadInfo s : squads) s.write(b);
    }
    private static SquadSyncPayload read(FriendlyByteBuf b) {
        int n = b.readVarInt();
        List<SquadInfo> list = new ArrayList<>(n);
        for (int i = 0; i < n; i++) list.add(SquadInfo.read(b));
        return new SquadSyncPayload(list);
    }
}
