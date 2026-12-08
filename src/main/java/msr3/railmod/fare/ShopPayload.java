package msr3.railmod.fare;

import msr3.railmod.RailMod;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.List;

/**
 * Server to client: a machine's screen. card is the balance of the held IC card or -1,
 * held the item in hand (for registering), offers only on the exchange machine.
 */
public record ShopPayload(boolean open, boolean exchange, BlockPos pos, int money, int card, int firstFare,
		int stepYen, int cardPrice, boolean admin, String held, List<Offer> offers) implements CustomPacketPayload {
	public record Offer(String item, int price, int owned) {
	}

	public static final Type<ShopPayload> TYPE =
			new Type<>(ResourceLocation.fromNamespaceAndPath(RailMod.MOD_ID, "shop"));
	public static final StreamCodec<RegistryFriendlyByteBuf, ShopPayload> CODEC =
			CustomPacketPayload.codec(ShopPayload::write, ShopPayload::new);

	private ShopPayload(RegistryFriendlyByteBuf buf) {
		this(buf.readBoolean(), buf.readBoolean(), buf.readBlockPos(), buf.readVarInt(), buf.readInt(), buf.readVarInt(),
				buf.readVarInt(), buf.readVarInt(), buf.readBoolean(), buf.readUtf(),
				buf.readList(b -> new Offer(b.readUtf(), b.readVarInt(), b.readVarInt())));
	}

	private void write(RegistryFriendlyByteBuf buf) {
		buf.writeBoolean(open);
		buf.writeBoolean(exchange);
		buf.writeBlockPos(pos);
		buf.writeVarInt(money);
		buf.writeInt(card);
		buf.writeVarInt(firstFare);
		buf.writeVarInt(stepYen);
		buf.writeVarInt(cardPrice);
		buf.writeBoolean(admin);
		buf.writeUtf(held);
		buf.writeCollection(offers, (b, o) -> {
			b.writeUtf(o.item());
			b.writeVarInt(o.price());
			b.writeVarInt(o.owned());
		});
	}

	@Override
	public Type<ShopPayload> type() {
		return TYPE;
	}
}
