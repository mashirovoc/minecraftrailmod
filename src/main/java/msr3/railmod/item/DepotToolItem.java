package msr3.railmod.item;

import msr3.railmod.sim.DepotService;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.Level;

/** Right-click opens the depot screen. */
public final class DepotToolItem extends Item {
	public DepotToolItem(Properties properties) {
		super(properties);
	}

	@Override
	public InteractionResult use(Level level, Player player, InteractionHand hand) {
		if (player instanceof ServerPlayer serverPlayer) {
			DepotService.open(serverPlayer);
		}
		return InteractionResult.SUCCESS;
	}
}
