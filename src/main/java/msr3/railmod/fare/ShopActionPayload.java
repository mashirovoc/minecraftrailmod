package msr3.railmod.fare;

import msr3.railmod.RailMod;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Client to server: a button of a machine's screen. */
public record ShopActionPayload(BlockPos pos, Action action, int amount, String item) implements CustomPacketPayload {
	public enum Action {
		BUY_TICKET, BUY_CARD, CHARGE, SELL_ONE, SELL_ALL, REGISTER, UNREGISTER
	}

	public static final Type<ShopActionPayload> TYPE =
			new Type<>(ResourceLocation.fromNamespaceAndPath(RailMod.MOD_ID, "shop_action"));
	public static final StreamCodec<RegistryFriendlyByteBuf, ShopActionPayload> CODEC =
			CustomPacketPayload.codec(ShopActionPayload::write, ShopActionPayload::new);

	private ShopActionPayload(RegistryFriendlyByteBuf buf) {
		this(buf.readBlockPos(), buf.readEnum(Action.class), buf.readVarInt(), buf.readUtf(128));
	}

	private void write(RegistryFriendlyByteBuf buf) {
		buf.writeBlockPos(pos);
		buf.writeEnum(action);
		buf.writeVarInt(amount);
		buf.writeUtf(item, 128);
	}

	@Override
	public Type<ShopActionPayload> type() {
		return TYPE;
	}
}
