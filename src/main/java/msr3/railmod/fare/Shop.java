package msr3.railmod.fare;

import msr3.railmod.RailMod;
import msr3.railmod.permission.RailPermissions;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.List;
import java.util.Optional;

/** Server side of the two machines. Every request is checked again here. */
public final class Shop {
	private static final List<Integer> CHARGES = List.of(100, 500, 1000, 5000, 10000);

	private Shop() {
	}

	public static void register() {
		PayloadTypeRegistry.playS2C().register(ShopPayload.TYPE, ShopPayload.CODEC);
		PayloadTypeRegistry.playC2S().register(ShopActionPayload.TYPE, ShopActionPayload.CODEC);
		ServerPlayNetworking.registerGlobalReceiver(ShopActionPayload.TYPE,
				(payload, context) -> handle(context.player(), payload));
	}

	private static ItemStack heldCard(ServerPlayer player) {
		for (InteractionHand hand : InteractionHand.values()) {
			if (player.getItemInHand(hand).is(FareItems.IC_CARD)) {
				return player.getItemInHand(hand);
			}
		}
		return null;
	}

	private static int owned(ServerPlayer player, Item item) {
		return player.getInventory().countItem(item);
	}

	private static Item item(String id) {
		ResourceLocation location = ResourceLocation.tryParse(id);
		return location == null ? null : BuiltInRegistries.ITEM.getOptional(location).orElse(null);
	}

	static void send(ServerPlayer player, BlockPos pos, boolean open) {
		if (!(player.serverLevel().getBlockState(pos).getBlock() instanceof MachineBlock machine)) {
			return;
		}
		var config = RailMod.config().fare;
		ItemStack card = heldCard(player);
		ItemStack held = player.getMainHandItem();
		List<ShopPayload.Offer> offers = !machine.exchange() ? List.of()
				: ExchangeData.get(player.server).offers().entrySet().stream().map(e -> {
					Item item = item(e.getKey());
					return new ShopPayload.Offer(e.getKey(), e.getValue(), item == null ? 0 : owned(player, item));
				}).toList();
		ServerPlayNetworking.send(player, new ShopPayload(open, machine.exchange(), pos, Wallet.total(player),
				card == null ? -1 : PassItem.read(card).yen(), config.firstFare, config.stepYen, config.icCardPrice,
				RailPermissions.can(player, RailPermissions.ADMIN),
				held.isEmpty() ? "" : BuiltInRegistries.ITEM.getKey(held.getItem()).toString(), offers));
	}

	private static void handle(ServerPlayer player, ShopActionPayload request) {
		BlockPos pos = request.pos();
		// only the machine in front of the player, and only what that machine does
		if (!player.serverLevel().isLoaded(pos) || player.distanceToSqr(pos.getCenter()) > 64
				|| !(player.serverLevel().getBlockState(pos).getBlock() instanceof MachineBlock machine)) {
			return;
		}
		boolean forExchange = switch (request.action()) {
			case BUY_TICKET, BUY_CARD, CHARGE -> false;
			case SELL_ONE, SELL_ALL, REGISTER, UNREGISTER -> true;
		};
		if (forExchange != machine.exchange()) {
			return;
		}
		String error = switch (request.action()) {
			case BUY_TICKET -> buyTicket(player, request.amount());
			case BUY_CARD -> buyCard(player);
			case CHARGE -> charge(player, request.amount());
			case SELL_ONE -> sell(player, request.item(), 1);
			case SELL_ALL -> sell(player, request.item(), Integer.MAX_VALUE);
			case REGISTER -> registerOffer(player, request.amount());
			case UNREGISTER -> unregister(player, request.item());
		};
		if (error != null) {
			player.displayClientMessage(Component.translatable("msr3railmod.shop.error." + error), true);
		}
		player.inventoryMenu.broadcastChanges();
		send(player, pos, false);
	}

	private static String buyTicket(ServerPlayer player, int yen) {
		if (yen < RailMod.config().fare.firstFare || yen > 100_000) {
			return "invalid";
		}
		if (!Wallet.pay(player, yen)) {
			return "money";
		}
		ItemStack ticket = new ItemStack(FareItems.TICKET);
		ticket.set(FareItems.PASS, new Pass(yen, Optional.empty()));
		Wallet.hand(player, ticket);
		return null;
	}

	private static String buyCard(ServerPlayer player) {
		if (!Wallet.pay(player, RailMod.config().fare.icCardPrice)) {
			return "money";
		}
		ItemStack card = new ItemStack(FareItems.IC_CARD);
		card.set(FareItems.PASS, new Pass(0, Optional.empty()));
		Wallet.hand(player, card);
		return null;
	}

	private static String charge(ServerPlayer player, int yen) {
		ItemStack card = heldCard(player);
		if (card == null) {
			return "no_card";
		}
		if (!CHARGES.contains(yen)) {
			return "invalid";
		}
		Pass pass = PassItem.read(card);
		if (pass.yen() + yen > RailMod.config().fare.maxBalance) {
			return "full";
		}
		if (!Wallet.pay(player, yen)) {
			return "money";
		}
		card.set(FareItems.PASS, new Pass(pass.yen() + yen, pass.trip()));
		return null;
	}

	private static String sell(ServerPlayer player, String id, int wanted) {
		Integer price = ExchangeData.get(player.server).offers().get(id);
		Item item = item(id);
		if (price == null || item == null) {
			return "invalid";
		}
		var inventory = player.getInventory();
		int left = Math.min(wanted, 2304);
		int sold = 0;
		for (int slot = 0; slot < inventory.getContainerSize() && left > 0; slot++) {
			ItemStack stack = inventory.getItem(slot);
			// only plain items: enchanted or renamed ones are not given away by accident
			if (stack.is(item) && stack.getComponentsPatch().isEmpty()) {
				int used = Math.min(left, stack.getCount());
				stack.shrink(used);
				left -= used;
				sold += used;
			}
		}
		if (sold == 0) {
			return "none";
		}
		Wallet.give(player, (int) Math.min(Integer.MAX_VALUE, (long) price * sold));
		player.displayClientMessage(Component.translatable("msr3railmod.shop.sold", sold, (long) price * sold), true);
		return null;
	}

	private static String registerOffer(ServerPlayer player, int price) {
		if (!RailPermissions.can(player, RailPermissions.ADMIN)) {
			return "permission";
		}
		ItemStack held = player.getMainHandItem();
		if (held.isEmpty() || FareItems.MONEY.contains(held.getItem()) || held.getItem() instanceof PassItem) {
			return "item";
		}
		var data = ExchangeData.get(player.server);
		String id = BuiltInRegistries.ITEM.getKey(held.getItem()).toString();
		if (price < 1 || price > ExchangeData.MAX_PRICE
				|| !data.offers().containsKey(id) && data.offers().size() >= ExchangeData.MAX_OFFERS) {
			return "invalid";
		}
		data.offers().put(id, price);
		data.setDirty();
		return null;
	}

	private static String unregister(ServerPlayer player, String id) {
		if (!RailPermissions.can(player, RailPermissions.ADMIN)) {
			return "permission";
		}
		var data = ExchangeData.get(player.server);
		if (data.offers().remove(id) != null) {
			data.setDirty();
		}
		return null;
	}
}
