package msr3.railmod.net;

import msr3.railmod.RailMod;
import msr3.railmod.track.Anchor;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.Optional;

/** The track tool's pending start point, for the client preview. */
public record ToolStatePayload(Optional<Anchor> start) implements CustomPacketPayload {
	public static final Type<ToolStatePayload> TYPE =
			new Type<>(ResourceLocation.fromNamespaceAndPath(RailMod.MOD_ID, "tool_state"));
	public static final StreamCodec<RegistryFriendlyByteBuf, ToolStatePayload> CODEC =
			CustomPacketPayload.codec(ToolStatePayload::write, ToolStatePayload::new);

	private ToolStatePayload(RegistryFriendlyByteBuf buf) {
		this(buf.readOptional(b -> new Anchor(b.readEnum(Anchor.Kind.class), NetworkSyncPayload.readVec(buf),
				NetworkSyncPayload.readVec(buf), b.readBoolean() ? b.readUUID() : null)));
	}

	private void write(RegistryFriendlyByteBuf buf) {
		buf.writeBoolean(start.isPresent());
		start.ifPresent(a -> {
			buf.writeEnum(a.kind());
			NetworkSyncPayload.writeVec(buf, a.position());
			NetworkSyncPayload.writeVec(buf, a.direction());
			buf.writeBoolean(a.target() != null);
			if (a.target() != null) {
				buf.writeUUID(a.target());
			}
		});
	}

	@Override
	public Type<ToolStatePayload> type() {
		return TYPE;
	}
}
