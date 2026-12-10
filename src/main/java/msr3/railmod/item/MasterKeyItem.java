package msr3.railmod.item;

import msr3.railmod.net.DriveInputPayload;
import msr3.railmod.sim.TrainManager;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.Level;

/** The master controller key: used in the leading car to take over the train, and again to hand it back. */
public class MasterKeyItem extends Item {
	public MasterKeyItem(Properties properties) {
		super(properties);
	}

	@Override
	public InteractionResult use(Level level, Player player, InteractionHand hand) {
		if (player instanceof ServerPlayer server) {
			TrainManager.input(server, DriveInputPayload.Action.TOGGLE);
		}
		return InteractionResult.SUCCESS;
	}
}
