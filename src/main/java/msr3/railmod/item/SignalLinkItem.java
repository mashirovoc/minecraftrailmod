package msr3.railmod.item;

import msr3.railmod.permission.RailPermissions;
import msr3.railmod.signal.SignalControlBlock;
import msr3.railmod.signal.SignalControlEntity;
import msr3.railmod.station.StationBlock;
import msr3.railmod.track.Marker;
import msr3.railmod.track.MarkerDirection;
import msr3.railmod.track.NetworkData;
import msr3.railmod.track.SignalMarker;
import msr3.railmod.track.SpotMarker;
import msr3.railmod.track.StationMarker;
import msr3.railmod.track.Vec;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Joins a signal block to the things it reads. Click the signal block first, then signal
 * heads (blocks) or markers (station, stabling, spot, signal) to link them or, if already
 * linked, to unlink them. Sneak to forget the signal block chosen.
 */
public final class SignalLinkItem extends RailToolItem {
	private record Chosen(ResourceKey<Level> dimension, BlockPos pos) {
	}

	private static final Map<UUID, Chosen> CHOSEN = new HashMap<>();

	public SignalLinkItem(Properties properties) {
		super(properties);
	}

	public static void forget(ServerPlayer player) {
		CHOSEN.remove(player.getUUID());
	}

	private static SignalControlEntity chosen(ServerPlayer player) {
		Chosen chosen = CHOSEN.get(player.getUUID());
		if (chosen == null || !chosen.dimension().equals(player.serverLevel().dimension())
				|| !(player.serverLevel().getBlockEntity(chosen.pos()) instanceof SignalControlEntity entity)) {
			return null;
		}
		return entity;
	}

	@Override
	public InteractionResult useOn(UseOnContext context) {
		BlockPos pos = context.getClickedPos();
		BlockState state = context.getLevel().getBlockState(pos);
		boolean control = state.getBlock() instanceof SignalControlBlock;
		boolean head = state.getBlock() instanceof StationBlock block && block.type() == StationBlock.Type.SIGNAL;
		if (!control && !head) {
			return super.useOn(context);
		}
		if (context.getPlayer() instanceof ServerPlayer player && context.getLevel() instanceof ServerLevel level) {
			if (!RailPermissions.can(player, RailPermissions.TRACK_EDIT)) {
				message(player, "msr3railmod.tool.no_permission");
			} else if (control) {
				CHOSEN.put(player.getUUID(), new Chosen(level.dimension(), pos.immutable()));
				message(player, "msr3railmod.link.chosen");
			} else {
				SignalControlEntity entity = chosen(player);
				if (entity == null) {
					message(player, "msr3railmod.link.choose_first");
				} else {
					boolean added = entity.toggle(null, pos, "signal");
					message(player, added ? "msr3railmod.link.added" : "msr3railmod.link.removed");
				}
			}
		}
		return InteractionResult.SUCCESS;
	}

	@Override
	protected boolean onServerUse(ServerPlayer player, NetworkData data, Vec aim) {
		if (player.isShiftKeyDown()) {
			forget(player);
			message(player, "msr3railmod.link.forgotten");
			return false;
		}
		SignalControlEntity entity = chosen(player);
		if (entity == null) {
			message(player, "msr3railmod.link.choose_first");
			return false;
		}
		if (aim == null) {
			return false;
		}
		var network = data.network();
		Vec look = Vec.fromYaw(player.getYRot());
		Marker best = null;
		double bestScore = 3;
		for (Marker marker : network.markers()) {
			if (!(marker instanceof StationMarker || marker instanceof SpotMarker || marker instanceof SignalMarker)) {
				continue;
			}
			var curve = network.curve(marker.segment());
			double distance = curve.position(marker.s()).distance(aim);
			boolean along = curve.tangent(marker.s()).dot(look) >= 0;
			double score = distance + (marker.direction() == MarkerDirection.BOTH
					|| (marker.direction() == MarkerDirection.FORWARD) == along ? 0 : 0.5);
			if (distance <= 2.5 && score < bestScore) {
				best = marker;
				bestScore = score;
			}
		}
		if (best == null) {
			message(player, "msr3railmod.tool.no_marker");
			return false;
		}
		String name = switch (best) {
			case SpotMarker m -> m.name();
			case StationMarker m -> m.station() + m.platform();
			default -> "signal";
		};
		boolean added = entity.toggle(best.id(), null, name);
		message(player, added ? "msr3railmod.link.added" : "msr3railmod.link.removed");
		return false;
	}
}
