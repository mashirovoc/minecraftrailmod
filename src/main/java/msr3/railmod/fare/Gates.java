package msr3.railmod.fare;

import msr3.railmod.RailMod;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

import java.util.Optional;

/** Entering and leaving: the fare is charged on the way out. */
public final class Gates {
	private Gates() {
	}

	/** Handles a ticket or card at a gate; true if the gate should open. */
	public static boolean pass(ServerPlayer player, ItemStack stack, BlockPos gate, GateBlock.Mode mode) {
		boolean open = check(player, stack, gate, mode);
		if (!open) {
			GateSoundPayload.send(player.serverLevel(), gate, true);
		}
		return open;
	}

	private static boolean check(ServerPlayer player, ItemStack stack, BlockPos gate, GateBlock.Mode mode) {
		PassItem item = (PassItem) stack.getItem();
		Pass pass = PassItem.read(stack);
		boolean exit = mode == GateBlock.Mode.EXIT || mode == GateBlock.Mode.BOTH && pass.trip().isPresent();
		String dimension = player.serverLevel().dimension().location().toString();
		var config = RailMod.config().fare;

		if (!exit) {
			if (pass.trip().isPresent()) {
				return refuse(player, "msr3railmod.gate.already_in");
			}
			if (pass.yen() < config.firstFare) {
				return refuse(player, "msr3railmod.gate.too_little", config.firstFare - pass.yen());
			}
			stack.set(FareItems.PASS, new Pass(pass.yen(), Optional.of(new Trip(gate.immutable(), dimension))));
			tell(player, Component.translatable("msr3railmod.gate.entered", pass.yen()));
			return true;
		}

		if (pass.trip().isEmpty()) {
			return refuse(player, "msr3railmod.gate.not_in");
		}
		Trip trip = pass.trip().get();
		// straight distance between the two gates; between dimensions only the first fare
		double metres = trip.dimension().equals(dimension) ? Math.sqrt(trip.from().distSqr(gate)) : 0;
		int fare = Fares.fare(metres, config.firstFare, config.stepYen, config.stepMeters);

		if (item.card()) {
			if (pass.yen() < fare) {
				return refuse(player, "msr3railmod.gate.short", fare, fare - pass.yen());
			}
			stack.set(FareItems.PASS, new Pass(pass.yen() - fare, Optional.empty()));
			tell(player, Component.translatable("msr3railmod.gate.paid", fare, pass.yen() - fare));
		} else {
			// a ticket that does not cover the fare is made up from the player's money
			int missing = fare - pass.yen();
			if (missing > 0 && !Wallet.pay(player, missing)) {
				return refuse(player, "msr3railmod.gate.short", fare, missing);
			}
			stack.shrink(1);
			tell(player, Component.translatable("msr3railmod.gate.ticket_used", fare, Math.max(0, missing)));
		}
		return true;
	}

	private static void tell(ServerPlayer player, Component message) {
		player.displayClientMessage(message, true);
	}

	private static boolean refuse(ServerPlayer player, String key, Object... args) {
		tell(player, Component.translatable(key, args));
		return false;
	}
}
