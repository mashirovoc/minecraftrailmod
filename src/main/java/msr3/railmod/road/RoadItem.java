package msr3.railmod.road;

import msr3.railmod.item.RailToolItem;
import msr3.railmod.permission.RailPermissions;
import msr3.railmod.track.TrackException;
import msr3.railmod.track.Vec;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;

import java.util.Locale;

/** Right-click handling shared by the road tools. */
public abstract class RoadItem extends Item {
	protected RoadItem(Properties properties) {
		super(properties);
	}

	@Override
	public InteractionResult useOn(UseOnContext context) {
		Player player = context.getPlayer();
		if (player == null) {
			return InteractionResult.PASS;
		}
		if (player instanceof ServerPlayer server && allowed(server)) {
			act(server, context);
		}
		return InteractionResult.SUCCESS;
	}

	@Override
	public InteractionResult use(Level level, Player player, InteractionHand hand) {
		if (player instanceof ServerPlayer server && allowed(server)) {
			act(server, null);
		}
		return InteractionResult.SUCCESS;
	}

	private static boolean allowed(ServerPlayer player) {
		if (RailPermissions.can(player, RailPermissions.TRACK_EDIT)) {
			return true;
		}
		message(player, "msr3railmod.tool.no_permission");
		return false;
	}

	private void act(ServerPlayer player, UseOnContext clicked) {
		RoadData data = RoadData.get(player.serverLevel());
		try {
			if (onUse(player, data, RailToolItem.aim(player), clicked)) {
				data.setDirty();
				RoadTraffic.sync(player.serverLevel());
			}
		} catch (TrackException e) {
			message(player, "msr3railmod.error." + e.error().name().toLowerCase(Locale.ROOT));
		}
	}

	/** aim is null when looking at the sky, clicked when no block is within arm's reach. True if roads changed. */
	protected abstract boolean onUse(ServerPlayer player, RoadData data, Vec aim, UseOnContext clicked) throws TrackException;

	protected static void message(ServerPlayer player, String key, Object... args) {
		player.displayClientMessage(Component.translatable(key, args), true);
	}
}
