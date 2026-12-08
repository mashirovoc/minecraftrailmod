package msr3.railmod.fare;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

/** The money in a player's inventory. */
public final class Wallet {
	private Wallet() {
	}

	private static int[] count(ServerPlayer player) {
		int[] have = new int[Cash.VALUES.length];
		var inventory = player.getInventory();
		for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
			ItemStack stack = inventory.getItem(slot);
			int kind = FareItems.MONEY.indexOf(stack.getItem());
			if (kind >= 0) {
				have[kind] += stack.getCount();
			}
		}
		return have;
	}

	public static int total(ServerPlayer player) {
		return Cash.total(count(player));
	}

	/** Takes the amount and gives change; false (nothing taken) if there is not enough. */
	public static boolean pay(ServerPlayer player, int amount) {
		Cash.Payment payment = Cash.pay(count(player), amount);
		if (payment == null) {
			return false;
		}
		int[] left = payment.taken().clone();
		var inventory = player.getInventory();
		for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
			ItemStack stack = inventory.getItem(slot);
			int kind = FareItems.MONEY.indexOf(stack.getItem());
			if (kind >= 0 && left[kind] > 0) {
				int used = Math.min(left[kind], stack.getCount());
				stack.shrink(used);
				left[kind] -= used;
			}
		}
		give(player, payment.change());
		return true;
	}

	public static void give(ServerPlayer player, int amount) {
		give(player, Cash.split(amount));
	}

	private static void give(ServerPlayer player, int[] pieces) {
		for (int kind = 0; kind < pieces.length; kind++) {
			for (int left = pieces[kind]; left > 0; left -= 64) {
				hand(player, new ItemStack(FareItems.MONEY.get(kind), Math.min(64, left)));
			}
		}
	}

	/** Into the inventory, or dropped at the player's feet if it is full. */
	static void hand(ServerPlayer player, ItemStack stack) {
		if (!player.getInventory().add(stack) && !stack.isEmpty()) {
			player.drop(stack, false);
		}
	}
}
