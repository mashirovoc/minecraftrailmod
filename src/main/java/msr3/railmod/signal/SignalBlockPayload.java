package msr3.railmod.signal;

import msr3.railmod.RailMod;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.List;

/** Server to client: a signal block's links with what they read now, and its rules. */
public record SignalBlockPayload(BlockPos pos, boolean open, List<LinkInfo> links, List<RuleInfo> rules, int power)
		implements CustomPacketPayload {
	/** kind: 0 spot, 1 station or stabling, 2 signal marker, 3 signal block, 4 gone. */
	public record LinkInfo(String alias, int kind, String label, String reading) {
	}

	public record RuleInfo(String expr, int cap, int power, String error) {
	}

	public static final Type<SignalBlockPayload> TYPE =
			new Type<>(ResourceLocation.fromNamespaceAndPath(RailMod.MOD_ID, "signal_block"));
	public static final StreamCodec<RegistryFriendlyByteBuf, SignalBlockPayload> CODEC =
			CustomPacketPayload.codec(SignalBlockPayload::write, SignalBlockPayload::new);

	private SignalBlockPayload(RegistryFriendlyByteBuf buf) {
		this(buf.readBlockPos(), buf.readBoolean(),
				buf.readList(b -> new LinkInfo(b.readUtf(16), b.readVarInt(), b.readUtf(64), b.readUtf(64))),
				buf.readList(b -> new RuleInfo(b.readUtf(200), b.readVarInt(), b.readVarInt(), b.readUtf(80))),
				buf.readVarInt());
	}

	private void write(RegistryFriendlyByteBuf buf) {
		buf.writeBlockPos(pos);
		buf.writeBoolean(open);
		buf.writeCollection(links, (b, l) -> {
			b.writeUtf(l.alias(), 16);
			b.writeVarInt(l.kind());
			b.writeUtf(l.label(), 64);
			b.writeUtf(l.reading(), 64);
		});
		buf.writeCollection(rules, (b, r) -> {
			b.writeUtf(r.expr(), 200);
			b.writeVarInt(r.cap());
			b.writeVarInt(r.power());
			b.writeUtf(r.error(), 80);
		});
		buf.writeVarInt(power);
	}

	@Override
	public Type<SignalBlockPayload> type() {
		return TYPE;
	}
}
