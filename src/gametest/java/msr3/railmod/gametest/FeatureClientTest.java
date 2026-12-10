package msr3.railmod.gametest;

import msr3.railmod.RailMod;
import msr3.railmod.client.audio.CarEffects;
import msr3.railmod.net.DepotActionPayload;
import msr3.railmod.net.DriveInputPayload;
import msr3.railmod.net.RailNetworking;
import msr3.railmod.sim.Daylight;
import msr3.railmod.sim.DepotService;
import msr3.railmod.sim.Train;
import msr3.railmod.sim.TrainManager;
import msr3.railmod.track.Anchor;
import msr3.railmod.track.DepotMarker;
import msr3.railmod.track.DoorSide;
import msr3.railmod.track.MarkerDirection;
import msr3.railmod.track.NetworkData;
import msr3.railmod.track.StationMarker;
import msr3.railmod.track.TrackException;
import msr3.railmod.track.TrackLimits;
import msr3.railmod.track.TrackNetwork;
import msr3.railmod.track.TrackSegment;
import msr3.railmod.track.Vec;
import msr3.railmod.vehicle.CarEntity;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.util.Mth;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.function.BooleanSupplier;

/**
 * The short test for what changed last: set up directly, no replay of earlier features.
 * RailClientTest is the long walk through everything, for use before a release.
 */
public final class FeatureClientTest implements FabricClientGameTest {
	private static final Logger LOG = LoggerFactory.getLogger("railtest");

	private ClientGameTestContext context;
	private TestSingleplayerContext world;

	@Override
	public void runTest(ClientGameTestContext context) {
		this.context = context;
		context.runOnClient(client -> {
			RailClientTest.writeTestPack();
			RailMod.loadPacks();
		});
		try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
			world = singleplayer;
			singleplayer.getClientWorld().waitForChunksRender();
			int ground = context.computeOnClient(client -> client.player.getBlockY());
			build(ground);
			daylight();
			builtInRide(ground);
			packVehicle(ground);
		}
		LOG.info("ALL CHECKS PASSED");
	}

	/** Straight to x = 150, then a curve; depot, station A on the straight and B beyond the curve. */
	private void build(int ground) {
		world.getServer().runOnServer(server -> {
			server.getPlayerList().setAllowCommandsForAllPlayers(true);
			NetworkData data = NetworkData.get(server.overworld());
			TrackNetwork network = data.network();
			Vec east = new Vec(1, 0, 0);
			TrackLimits limits = new TrackLimits(20, 60);
			try {
				TrackSegment straight = network.connect(new Anchor(Anchor.Kind.FREE, new Vec(0, ground, 0.5), east, null),
						new Anchor(Anchor.Kind.FREE, new Vec(150, ground, 0.5), east, null), limits);
				TrackSegment curve = network.connect(
						new Anchor(Anchor.Kind.NODE, new Vec(150, ground, 0.5), east, straight.b()),
						new Anchor(Anchor.Kind.FREE, new Vec(300, ground, 80), new Vec(0.5, 0, 0.866), null), limits);
				UUID me = UUID.randomUUID();
				network.putMarker(new DepotMarker(UUID.randomUUID(), straight.id(), 30, MarkerDirection.BOTH, "d", 8, me, 0));
				network.putMarker(new StationMarker(UUID.randomUUID(), straight.id(), 70, MarkerDirection.BOTH, "A", "1",
						100, DoorSide.BOTH, me, 0));
				network.putMarker(new StationMarker(UUID.randomUUID(), curve.id(), network.curve(curve.id()).length() - 25,
						MarkerDirection.BOTH, "B", "1", 100, DoorSide.BOTH, me, 0));
			} catch (TrackException e) {
				throw new AssertionError(e);
			}
			data.setDirty();
			RailNetworking.sync(server.getPlayerList().getPlayers().get(0));
		});
		world.getServer().runCommand("gamerule sendCommandFeedback false");
		world.getServer().runCommand("gamemode creative @a");
	}

	private void daylight() {
		context.waitTicks(50);
		long expected = Daylight.dayTime(ZonedDateTime.now(RailMod.config().zone())) % 24000;
		long actual = context.computeOnClient(client -> client.level.getDayTime()) % 24000;
		check(Math.abs(expected - actual) <= 5, "sky follows real time: " + actual + " (expected " + expected + ")");
	}

	private void builtInRide(int ground) {
		world.getServer().runCommand("tp @a 80 " + (ground + 1) + " 4");
		dispatch("T1", "");
		waitUntil(() -> phaseIs(Train.Phase.DOORS_OPEN), 20 * 60, "T1 at A");
		context.waitTicks(20);
		world.getServer().runOnServer(server -> {
			var player = server.getPlayerList().getPlayers().get(0);
			for (var entity : server.overworld().getAllEntities()) {
				if (entity instanceof CarEntity car && car.lead()) {
					player.startRiding(car, true);
					player.getInventory().add(new net.minecraft.world.item.ItemStack(msr3.railmod.item.RailItems.MASTER_KEY));
					LOG.info("boarding {}", car);
				}
			}
		});
		context.waitTicks(10);
		// the horn belongs to the driver: take over, sound it, hand back
		for (var action : new DriveInputPayload.Action[] {DriveInputPayload.Action.TOGGLE,
				DriveInputPayload.Action.HORN, DriveInputPayload.Action.TOGGLE}) {
			context.runOnClient(client -> ClientPlayNetworking.send(new DriveInputPayload(action)));
			context.waitTicks(5);
			context.waitTicks(5);
		}
		context.waitTicks(10);
		check(context.computeOnClient(client -> CarEffects.PLAYED.contains("horn")), "the horn sounds");

		waitUntil(() -> phaseIs(Train.Phase.RUNNING), 20 * 40, "T1 leaving A");
		context.waitTicks(60);
		List<double[]> samples = new ArrayList<>();
		boolean rolling = false;
		for (int i = 0; i < 200 && phaseIs(Train.Phase.RUNNING); i++) {
			samples.add(context.computeOnClient(client -> {
				var car = client.player.getVehicle();
				return car == null ? null : new double[] {car.getX(), car.getZ(), car.getYRot()};
			}));
			rolling |= context.computeOnClient(client -> CarEffects.audible().contains("rolling"));
			context.waitTick();
		}
		check(rolling, "rolling noise while riding");
		double worstStep = 0;
		double worstTurn = 0;
		for (int i = 2; i < samples.size(); i++) {
			double[] a = samples.get(i - 2);
			double[] b = samples.get(i - 1);
			double[] c = samples.get(i);
			worstStep = Math.max(worstStep, Math.abs(Math.hypot(c[0] - b[0], c[1] - b[1])
					- Math.hypot(b[0] - a[0], b[1] - a[1])));
			worstTurn = Math.max(worstTurn, Math.abs(Mth.wrapDegrees(c[2] - b[2]) - Mth.wrapDegrees(b[2] - a[2])));
		}
		check(samples.size() > 100 && worstStep < 0.08 && worstTurn < 0.4, String.format(Locale.ROOT,
				"smooth over %d ticks: movement changes at most %.3f m, turning %.2f deg per tick",
				samples.size(), worstStep, worstTurn));
		context.takeScreenshot("f1-riding");
		world.getServer().runOnServer(server -> {
			server.getPlayerList().getPlayers().get(0).stopRiding();
			TrainManager.trains(server.overworld()).forEach(t -> TrainManager.recall(server.overworld(), t.formation().id()));
		});
	}

	private void packVehicle(int ground) {
		world.getServer().runCommand("tp @a 70 " + (ground + 3) + " 12 180 10");
		dispatch("T2", "msr3_test");
		waitUntil(() -> phaseIs(Train.Phase.DOORS_OPEN), 20 * 60, "T2 at A");
		context.waitTicks(20 * 5);
		check(context.computeOnClient(client -> {
			for (var entity : client.level.entitiesForRendering()) {
				if (entity instanceof CarEntity car) {
					var draws = CarEffects.draws(car.getId());
					return draws != null && draws.stream()
							.anyMatch(d -> d.objects().contains("door") && Math.abs(d.matrix()[11] - 1.2f) < 0.01f);
				}
			}
			return false;
		}), "the pack script slid the door open");
		world.getServer().runOnServer(server -> {
			var formation = NetworkData.get(server.overworld()).formations().values().stream()
					.filter(f -> f.name().equals("T2")).findFirst().orElseThrow();
			UUID none = DepotActionPayload.NONE;
			DepotService.handle(server.getPlayerList().getPlayers().get(0), new DepotActionPayload(
					DepotActionPayload.Action.SIGN, formation.depot(), formation.id(), "", 1, none, none, 0));
		});
		context.waitTicks(10);
		check(context.computeOnClient(client -> {
			for (var entity : client.level.entitiesForRendering()) {
				if (entity instanceof CarEntity car && car.end() != 0) {
					return car.sign() == 1;
				}
			}
			return false;
		}), "the destination sign changes on a train that is out");
		context.takeScreenshot("f2-pack");
	}

	private void dispatch(String name, String model) {
		world.getServer().runOnServer(server -> {
			var player = server.getPlayerList().getPlayers().get(0);
			NetworkData data = NetworkData.get(server.overworld());
			UUID depot = data.network().markers().stream().filter(DepotMarker.class::isInstance).findFirst()
					.orElseThrow().id();
			UUID none = DepotActionPayload.NONE;
			DepotService.handle(player, new DepotActionPayload(DepotActionPayload.Action.REGISTER, depot, none, name, 2,
					none, none, 1, model, ""));
			UUID formation = data.formations().values().stream().filter(f -> f.name().equals(name)).findFirst()
					.orElseThrow().id();
			DepotService.handle(player, new DepotActionPayload(DepotActionPayload.Action.DISPATCH, depot, formation, name,
					2, station(data, "A"), station(data, "B"), 1));
		});
		context.waitTicks(10);
	}

	private static UUID station(NetworkData data, String name) {
		return data.network().markers().stream()
				.filter(m -> m instanceof StationMarker s && s.station().equals(name)).findFirst().orElseThrow().id();
	}

	private boolean phaseIs(Train.Phase phase) {
		return world.getServer().computeOnServer(server -> TrainManager.trains(server.overworld()).stream()
				.anyMatch(t -> t.phase() == phase));
	}

	private void waitUntil(BooleanSupplier condition, int ticks, String what) {
		for (int i = 0; !condition.getAsBoolean(); i++) {
			if (i >= ticks) {
				throw new AssertionError("FAILED: timed out waiting for " + what);
			}
			context.waitTick();
		}
	}

	private static void check(boolean ok, String what) {
		if (!ok) {
			throw new AssertionError("FAILED: " + what);
		}
		LOG.info("PASS: {}", what);
	}
}
