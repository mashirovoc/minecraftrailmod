package msr3.railmod.signal;

import msr3.railmod.RailMod;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.List;

/**
 * Client to server: the screen's result. aliases are the links' names in the order they were
 * sent, "" to take a link away; rules replace all the rules.
 */
public record SignalBlockEditPayload(BlockPos pos, List<String> aliases, List<SignalControlEntity.Rule> rules)
		implements CustomPacketPayload {
	public static final Type<SignalBlockEditPayload> TYPE =
			new Type<>(ResourceLocation.fromNamespaceAndPath(RailMod.MOD_ID, "signal_block_edit"));
	public static final StreamCodec<RegistryFriendlyByteBuf, SignalBlockEditPayload> CODEC =
			CustomPacketPayload.codec(SignalBlockEditPayload::write, SignalBlockEditPayload::new);

	private SignalBlockEditPayload(RegistryFriendlyByteBuf buf) {
		this(buf.readBlockPos(), buf.readList(b -> b.readUtf(16)),
				buf.readList(b -> new SignalControlEntity.Rule(b.readUtf(200), b.readVarInt(), b.readVarInt())));
	}

	private void write(RegistryFriendlyByteBuf buf) {
		buf.writeBlockPos(pos);
		buf.writeCollection(aliases, (b, a) -> b.writeUtf(a, 16));
		buf.writeCollection(rules, (b, r) -> {
			b.writeUtf(r.expr(), 200);
			b.writeVarInt(r.cap());
			b.writeVarInt(r.power());
		});
	}

	@Override
	public Type<SignalBlockEditPayload> type() {
		return TYPE;
	}
}
