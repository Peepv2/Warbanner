package com.warbanner.net;

import net.minecraft.network.FriendlyByteBuf;

/** Per-squad snapshot sent to clients for banners and cards. */
public record SquadInfo(int id, int team, double x, double y, double z, int count, int formation, int width, int health, int unit, float yaw, boolean mine, boolean hold, int pace, int stamina, int morale, int confident, int worried, int shaken, int routing, int kit, int shields, int shoveReady) {
    public void write(FriendlyByteBuf b) {
        b.writeVarInt(id); b.writeVarInt(team);
        b.writeDouble(x); b.writeDouble(y); b.writeDouble(z);
        b.writeVarInt(count); b.writeByte(formation); b.writeVarInt(width); b.writeVarInt(health); b.writeVarInt(unit); b.writeFloat(yaw); b.writeBoolean(mine); b.writeBoolean(hold); b.writeByte(pace); b.writeVarInt(stamina); b.writeVarInt(morale); b.writeVarInt(confident); b.writeVarInt(worried); b.writeVarInt(shaken); b.writeVarInt(routing); b.writeVarInt(kit); b.writeVarInt(shields); b.writeVarInt(shoveReady);
    }
    public static SquadInfo read(FriendlyByteBuf b) {
        return new SquadInfo(b.readVarInt(), b.readVarInt(), b.readDouble(), b.readDouble(), b.readDouble(),
                b.readVarInt(), b.readByte(), b.readVarInt(), b.readVarInt(), b.readVarInt(), b.readFloat(), b.readBoolean(), b.readBoolean(), b.readByte(), b.readVarInt(), b.readVarInt(), b.readVarInt(), b.readVarInt(), b.readVarInt(), b.readVarInt(), b.readVarInt(), b.readVarInt(), b.readVarInt());
    }
}
