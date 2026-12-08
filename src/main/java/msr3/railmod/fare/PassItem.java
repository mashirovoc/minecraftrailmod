package msr3.railmod.fare;

import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;

import java.util.List;
import java.util.Optional;

/** A ticket or an IC card. */
public final class PassItem extends Item {
	private final boolean card;

	public PassItem(Properties properties, boolean card) {
		super(properties);
		this.card = card;
	}

	public boolean card() {
		return card;
	}

	public static Pass read(ItemStack stack) {
		Pass pass = stack.get(FareItems.PASS);
		return pass == null ? new Pass(0, Optional.empty()) : pass;
	}

	@Override
	public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> lines, TooltipFlag flag) {
		Pass pass = read(stack);
		lines.add(Component.translatable(card ? "msr3railmod.card.balance" : "msr3railmod.ticket.value", pass.yen()));
		pass.trip().ifPresent(trip -> lines.add(Component.translatable("msr3railmod.pass.riding",
				trip.from().getX(), trip.from().getZ())));
	}
}
