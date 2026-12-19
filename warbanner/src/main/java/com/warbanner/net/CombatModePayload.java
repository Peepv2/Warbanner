package com.warbanner.net;

import com.warbanner.WarBanner;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

public record CombatModePayload(boolean enabled) implements CustomPacketPayload {
    public static final Type<CombatModePayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(WarBanner.MODID, "combat_mode"));
    public static final StreamCodec<FriendlyByteBuf, CombatModePayload> CODEC =
            StreamCodec.of((buffer, payload) -> payload.write(buffer), CombatModePayload::read);

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }

    private void write(FriendlyByteBuf buffer) { buffer.writeBoolean(enabled); }
    private static CombatModePayload read(FriendlyByteBuf buffer) {
        return new CombatModePayload(buffer.readBoolean());
    }
}
