package msr3.railmod.sim;

import msr3.railmod.RailMod;
import msr3.railmod.net.DriveInputPayload;
import msr3.railmod.net.RailNetworking;
import msr3.railmod.rtm.RtmPacks;
import msr3.railmod.track.Anchor;
import msr3.railmod.track.DepotMarker;
import msr3.railmod.track.DoorSide;
import msr3.railmod.track.MarkerDirection;
import msr3.railmod.track.NetworkData;
import msr3.railmod.track.RailStyle;
import msr3.railmod.track.SignalMarker;
import msr3.railmod.track.SpeedMarker;
import msr3.railmod.track.StationMarker;
import msr3.railmod.track.TrackException;
import msr3.railmod.track.TrackLimits;
import msr3.railmod.track.TrackNetwork;
import msr3.railmod.track.TrackSegment;
import msr3.railmod.track.Vec;
import msr3.railmod.vehicle.CarEntity;
import msr3.railmod.vehicle.Formation;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.level.GameType;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * "Just let me drive": lays a line with three stations, puts a train at the first one
 * and seats the player in its cab. Run with /rail demo, or automatically when the game
 * is started with -Dmsr3.demo=true.
 */
public final class Demo {
	private static final String NAME = "デモ";
	private static UUID pending;
	private static int waited;

	private Demo() {
	}

	public static void register() {
		if (Boolean.getBoolean("msr3.demo")) {
			ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> server.execute(
					() -> start(handler.getPlayer())));
		}
		ServerTickEvents.END_SERVER_TICK.register(server -> {
			if (pending != null) {
				ServerPlayer player = server.getPlayerList().getPlayer(pending);
				if (player == null || board(player) || ++waited > 600) {
					pending = null;
				}
			}
		});
	}

	public static void start(ServerPlayer player) {
		ServerLevel level = player.serverLevel();
		NetworkData data = NetworkData.get(level);
		if (data.network().segments().isEmpty()) {
			try {
				build(data, player);
			} catch (TrackException e) {
				RailMod.LOGGER.error("Demo track could not be laid", e);
				return;
			}
		}
		List<UUID> stations = data.network().markers().stream()
				.filter(StationMarker.class::isInstance).map(StationMarker.class::cast)
				.sorted((a, b) -> a.platform().compareTo(b.platform())).map(StationMarker::id).toList();
		Formation formation = data.formations().values().stream().filter(f -> f.name().equals(NAME))
				.findFirst().orElse(null);
		if (formation == null || stations.size() < 3) {
			player.sendSystemMessage(Component.literal("このワールドには別の線路があります。新しいワールドで使ってください"));
			return;
		}
		TrainManager.recall(level, formation.id());

		List<Train.Call> calls = new ArrayList<>(stations.stream().map(Train.Call::at).toList());
		calls.add(Train.Call.at(formation.depot()));
		Train train = Train.dispatch(data.network(), formation, calls, TrainManager.settings());
		if (train == null) {
			RailMod.LOGGER.error("Demo train has no route");
			return;
		}
		// skip the run from the depot: start already standing at the first station
		double now = TrainManager.now();
		for (int i = 0; i < 600 && train.reached() == 0; i++) {
			train.fastForward(data.network(), now + i, now + i + 1);
		}
		TrainManager.add(level, train);
		RailNetworking.sync(player);

		StationMarker first = (StationMarker) data.network().marker(stations.get(0));
		Vec at = data.network().curve(first.segment()).position(first.s());
		player.setGameMode(GameType.CREATIVE);
		player.teleportTo(at.x(), at.y() + 1, at.z() + 5);
		player.addEffect(new MobEffectInstance(MobEffects.NIGHT_VISION, -1, 0, false, false));
		pending = player.getUUID();
		waited = 0;
	}

	/** Seats the player in the cab as soon as the cars exist. */
	private static boolean board(ServerPlayer player) {
		for (var entity : player.serverLevel().getAllEntities()) {
			if (entity instanceof CarEntity car && car.lead() && ++waited > 40) {
				// face the way the train goes, then take the seat
				player.connection.teleport(car.getX(), car.getY() + 1, car.getZ(), car.getYRot(), 5);
				player.startRiding(car, true);
				TrainManager.input(player, DriveInputPayload.Action.TOGGLE);
				for (String line : new String[] {
						"【手動運転】 ← と → を1回ずつ押してドアを閉める → ↑ を何回か押して発車",
						"↑ 加速側  ↓ ブレーキ側  B 非常ブレーキ  H 警笛  G 自動運転に戻す",
						"駅は画面左上の「あと○m」が0付近で停める。やり直しは /rail demo",
						"Webマップと編集画面は /rail web"}) {
					player.sendSystemMessage(Component.literal(line));
				}
				RailMod.LOGGER.info("Demo ready: player is driving");
				return true;
			}
		}
		return false;
	}

	private static void build(NetworkData data, ServerPlayer player) throws TrackException {
		TrackNetwork network = data.network();
		TrackLimits limits = new TrackLimits(20, 60);
		double y = player.getBlockY();
		double x = player.getBlockX() - 100;
		double z = player.getBlockZ() + 0.5;
		Vec east = new Vec(1, 0, 0);
		Vec bent = Vec.fromYaw(-67.5);
		Vec chord = Vec.fromYaw(-78.75);

		Vec start = new Vec(x, y, z);
		Vec curveStart = new Vec(x + 400, y, z);
		Vec curveEnd = curveStart.add(chord.scale(300));
		Vec end = curveEnd.add(bent.scale(320));
		String rail = RtmPacks.rails().containsKey("baru1435mm") ? "baru1435mm" : RailStyle.STANDARD;
		TrackSegment first = network.connect(new Anchor(Anchor.Kind.FREE, start, east, null),
				new Anchor(Anchor.Kind.FREE, curveStart, east, null), limits, rail);
		TrackSegment curve = network.connect(new Anchor(Anchor.Kind.NODE, curveStart, east, first.b()),
				new Anchor(Anchor.Kind.FREE, curveEnd, bent, null), limits, rail);
		TrackSegment last = network.connect(new Anchor(Anchor.Kind.NODE, curveEnd, bent, curve.b()),
				new Anchor(Anchor.Kind.FREE, end, bent, null), limits, rail);

		UUID me = player.getUUID();
		UUID depot = UUID.randomUUID();
		network.putMarker(new DepotMarker(depot, first.id(), 110, MarkerDirection.FORWARD, NAME, 4, me, 0, 100));
		station(network, first, 210, "はじまり", "1", me);
		station(network, last, 110, "なかば", "2", me);
		station(network, last, 290, "おわり", "3", me);
		for (var place : List.of(new Object[] {first, 260.0}, new Object[] {curve, 100.0}, new Object[] {last, 160.0})) {
			network.putMarker(new SignalMarker(UUID.randomUUID(), ((TrackSegment) place[0]).id(), (double) place[1],
					MarkerDirection.FORWARD, me, 0));
		}
		network.putMarker(new SpeedMarker(UUID.randomUUID(), curve.id(), 5, MarkerDirection.BOTH, 80, me, 0, ""));
		network.putMarker(new SpeedMarker(UUID.randomUUID(), first.id(), 5, MarkerDirection.BOTH, 100, me, 0, ""));

		boolean keikyu = RtmPacks.vehicles().containsKey("baru_keikyu_1500_mcp0");
		Formation formation = new Formation(UUID.randomUUID(), NAME, 4, depot,
				keikyu ? "baru_keikyu_1500_mcp0" : "", keikyu ? "baru_keikyu_1500_p0" : "");
		data.formations().put(formation.id(), formation);
		data.setDirty();
	}

	private static void station(TrackNetwork network, TrackSegment segment, double s, String name, String order,
			UUID creator) {
		network.putMarker(new StationMarker(UUID.randomUUID(), segment.id(), s, MarkerDirection.FORWARD, name, order,
				100, DoorSide.LEFT, creator, 0));
	}
}
