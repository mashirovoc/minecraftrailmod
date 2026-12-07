package msr3.railmod.item;

import me.lucko.fabric.api.permissions.v0.Permissions;
import msr3.railmod.net.RailNetworking;
import msr3.railmod.permission.RailPermissions;
import msr3.railmod.track.NetworkData;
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
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

import java.util.Locale;

/** Common right-click handling for the track tools, with a longer reach than vanilla. */
public abstract class RailToolItem extends Item {
	public static final double REACH = 64;

	protected RailToolItem(Properties properties) {
		super(properties);
	}

	@Override
	public InteractionResult useOn(UseOnContext context) {
		Player player = context.getPlayer();
		return player == null ? InteractionResult.PASS : use(context.getLevel(), player, context.getHand());
	}

	@Override
	public InteractionResult use(Level level, Player player, InteractionHand hand) {
		if (level.isClientSide) {
			onClientUse(player);
			return InteractionResult.SUCCESS;
		}
		ServerPlayer serverPlayer = (ServerPlayer) player;
		if (!Permissions.check(serverPlayer, RailPermissions.TRACK_EDIT, 2)) {
			message(serverPlayer, "msr3railmod.tool.no_permission");
			return InteractionResult.FAIL;
		}
		NetworkData data = NetworkData.get(serverPlayer.serverLevel());
		try {
			if (onServerUse(serverPlayer, data, aim(serverPlayer))) {
				data.setDirty();
				RailNetworking.syncAll(serverPlayer.serverLevel());
			}
		} catch (TrackException e) {
			message(serverPlayer, "msr3railmod.error." + e.error().name().toLowerCase(Locale.ROOT));
		}
		return InteractionResult.SUCCESS;
	}

	/** The block point the player looks at, or null. Used by both server and client preview. */
	public static Vec aim(Player player) {
		HitResult hit = player.pick(REACH, 1, false);
		if (!(hit instanceof BlockHitResult block) || hit.getType() == HitResult.Type.MISS) {
			return null;
		}
		var location = block.getLocation();
		// side faces count as the top of the clicked block
		double y = block.getDirection().getAxis().isVertical() ? location.y : block.getBlockPos().getY() + 1;
		return new Vec(location.x, y, location.z);
	}

	protected void onClientUse(Player player) {
	}

	/** Returns true if the network changed. aim is null when looking at the sky. */
	protected abstract boolean onServerUse(ServerPlayer player, NetworkData data, Vec aim) throws TrackException;

	protected static void message(ServerPlayer player, String key, Object... args) {
		player.displayClientMessage(Component.translatable(key, args), true);
	}
}
