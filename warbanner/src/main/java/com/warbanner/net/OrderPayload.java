package com.warbanner.net;

import com.warbanner.WarBanner;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;

/** kind 0 = move (start/end define the order line), 1 = formation, 2 = width, 3 = attack, 4 = halt, 5 = hold, 6 = pace (formation field = Pace ordinal). */
public record OrderPayload(int kind, List<Integer> ids, double sx, double sy, double sz,
                           double ex, double ey, double ez, int formation) implements CustomPacketPayload {
    public static final Type<OrderPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(WarBanner.MODID, "order"));
    public static final StreamCodec<FriendlyByteBuf, OrderPayload> CODEC =
            StreamCodec.ofMember(OrderPayload::write, OrderPayload::read);

    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }

    private void write(FriendlyByteBuf b) {
        b.writeByte(kind);
        b.writeVarInt(ids.size());
        for (int id : ids) b.writeVarInt(id);
        b.writeDouble(sx); b.writeDouble(sy); b.writeDouble(sz);
        b.writeDouble(ex); b.writeDouble(ey); b.writeDouble(ez);
        b.writeByte(formation);
    }
    private static OrderPayload read(FriendlyByteBuf b) {
        int type = b.readByte();
        int n = Math.min(b.readVarInt(), 64);
        List<Integer> ids = new ArrayList<>(n);
        for (int i = 0; i < n; i++) ids.add(b.readVarInt());
        return new OrderPayload(type, ids, b.readDouble(), b.readDouble(), b.readDouble(),
                b.readDouble(), b.readDouble(), b.readDouble(), b.readByte());
    }
}
