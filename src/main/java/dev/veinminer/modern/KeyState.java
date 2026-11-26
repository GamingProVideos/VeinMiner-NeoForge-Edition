package dev.veinminer.modern;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

public record KeyState(boolean down) implements CustomPacketPayload {
    public static final Type<KeyState> TYPE = new Type<>(Identifier.fromNamespaceAndPath(VeinMiner.ID,"key_state"));
    public static final StreamCodec<ByteBuf,KeyState> CODEC = StreamCodec.composite(ByteBufCodecs.BOOL,KeyState::down,KeyState::new);
    @Override public Type<KeyState> type() { return TYPE; }
}
