package msr3.railmod.people;

import msr3.railmod.item.RailToolItem;
import msr3.railmod.permission.RailPermissions;
import msr3.railmod.track.Vec;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * The walking-line tool (kind null) and the entrance and waiting-place markers. With the line tool, each click adds
 * a point joined to the last; sneak and use ends the line, or on a point removes it. The markers turn the point
 * clicked into an entrance (sneak and use at the sky: how many a minute) or a place to wait.
 */
public final class WalkItem extends Item {
	private static final int[] RATES = {2, 6, 12, 30};
	private static final Map<UUID, UUID> LAST = new HashMap<>();
	private static final Map<UUID, Integer> RATE = new HashMap<>();
	private final WalkGraph.Kind kind;

	public WalkItem(Properties properties, WalkGraph.Kind kind) {
		super(properties);
		this.kind = kind;
	}

	@Override
	public InteractionResult useOn(UseOnContext context) {
		Player player = context.getPlayer();
		return player == null ? InteractionResult.PASS : use(context.getLevel(), player, context.getHand());
	}

	@Override
	public InteractionResult use(Level level, Player player, InteractionHand hand) {
		if (player instanceof ServerPlayer server) {
			if (RailPermissions.can(server, RailPermissions.TRACK_EDIT)) {
				act(server, RailToolItem.aim(server));
			} else {
				say(server, "msr3railmod.tool.no_permission");
			}
		}
		return InteractionResult.SUCCESS;
	}

	private void act(ServerPlayer player, Vec aim) {
		WalkData data = WalkData.get(player.serverLevel());
		WalkGraph graph = data.graph();
		WalkGraph.Node there = aim == null ? null : graph.nearest(aim, 1.2);
		if (kind == null) {
			if (player.isShiftKeyDown()) {
				if (LAST.remove(player.getUUID()) != null) {
					say(player, "msr3railmod.walk.ended");
				} else if (there != null) {
					graph.remove(there.id());
					data.setDirty();
					say(player, "msr3railmod.walk.removed");
				}
				return;
			}
			if (aim == null) {
				return;
			}
			WalkGraph.Node next = there != null ? there : new WalkGraph.Node(UUID.randomUUID(), aim, WalkGraph.Kind.PATH, 0);
			UUID last = LAST.get(player.getUUID());
			WalkGraph.Node from = last == null ? null : graph.nodes().get(last);
			if (from != null && !Floor.walkable(player.serverLevel(), from.position(), next.position())) {
				say(player, "msr3railmod.walk.step");
				return;
			}
			graph.put(next);
			if (from != null) {
				graph.join(from.id(), next.id());
			}
			LAST.put(player.getUUID(), next.id());
			data.setDirty();
			say(player, "msr3railmod.walk.point");
			return;
		}
		if (player.isShiftKeyDown() && there == null) {
			if (kind == WalkGraph.Kind.ENTRANCE) {
				int next = (RATE.getOrDefault(player.getUUID(), 1) + 1) % RATES.length;
				RATE.put(player.getUUID(), next);
				say(player, "msr3railmod.walk.rate", RATES[next]);
			}
			return;
		}
		if (there == null) {
			say(player, "msr3railmod.walk.no_point");
			return;
		}
		WalkGraph.Kind next = player.isShiftKeyDown() ? WalkGraph.Kind.PATH : kind;
		graph.put(new WalkGraph.Node(there.id(), there.position(), next,
				next == WalkGraph.Kind.ENTRANCE ? RATES[RATE.getOrDefault(player.getUUID(), 1)] : 0));
		data.setDirty();
		say(player, next == WalkGraph.Kind.PATH ? "msr3railmod.walk.removed" : "msr3railmod.walk.marked");
	}

	private static void say(ServerPlayer player, String key, Object... args) {
		player.displayClientMessage(Component.translatable(key, args), true);
	}
}
