package msr3.railmod.item;

import msr3.railmod.RailMod;
import msr3.railmod.track.Anchor;
import msr3.railmod.track.NetworkData;
import msr3.railmod.track.TrackException;
import msr3.railmod.track.TrackLimits;
import msr3.railmod.track.TrackPlanner;
import msr3.railmod.track.Vec;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;

import java.util.function.Consumer;

/** First click picks the start, the preview follows the view, second click confirms. */
public final class TrackToolItem extends RailToolItem {
	/** Set by the client: sneak-click with no start point chooses the rail. */
	public static Consumer<Player> chooseRail = player -> {
	};

	public TrackToolItem(Properties properties) {
		super(properties);
	}

	@Override
	protected void onClientUse(Player player) {
		if (player.isShiftKeyDown()) {
			chooseRail.accept(player);
		}
	}

	@Override
	protected boolean onServerUse(ServerPlayer player, NetworkData data, Vec aim) throws TrackException {
		if (player.isShiftKeyDown()) {
			ToolSessions.clearStart(player);
			if (ToolSessions.get(player).start == null) {
				return false;
			}
			message(player, "msr3railmod.tool.cancelled");
			return false;
		}
		if (aim == null) {
			return false;
		}
		Anchor anchor = TrackPlanner.anchor(data.network(), aim, player.getYRot());
		Anchor start = ToolSessions.get(player).start;
		if (start == null) {
			ToolSessions.setStart(player, anchor);
			message(player, "msr3railmod.tool.start_set");
			return false;
		}
		var track = RailMod.config().track;
		data.network().connect(start, anchor, new TrackLimits(track.minRadius, track.maxGradePermille),
				ToolSessions.get(player).rail);
		ToolSessions.clearStart(player);
		message(player, "msr3railmod.tool.track_placed");
		return true;
	}
}
