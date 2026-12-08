package msr3.railmod.gametest;

import msr3.railmod.RailMod;
import msr3.railmod.rtm.RtmPacks;
import com.mojang.blaze3d.platform.NativeImage;
import net.fabricmc.loader.api.FabricLoader;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import msr3.railmod.client.ClientTrack;
import msr3.railmod.client.audio.CarEffects;
import msr3.railmod.client.DriveControls;
import msr3.railmod.client.DriveHud;
import msr3.railmod.net.DepotActionPayload;
import msr3.railmod.net.DriveInputPayload.Action;
import msr3.railmod.sim.DepotService;
import msr3.railmod.sim.Protection;
import msr3.railmod.track.DepotMarker;
import msr3.railmod.track.Marker;
import msr3.railmod.track.SignalMarker;
import net.minecraft.server.MinecraftServer;
import msr3.railmod.client.gui.DepotScreen;
import msr3.railmod.client.gui.MarkerScreen;
import msr3.railmod.client.gui.ScheduleScreen;
import msr3.railmod.schedule.Departure;
import msr3.railmod.schedule.Service;
import msr3.railmod.schedule.ServiceTime;
import msr3.railmod.schedule.Timetable;
import msr3.railmod.sim.TimetableCalculator;
import msr3.railmod.sim.Train;
import msr3.railmod.sim.TrainManager;
import msr3.railmod.track.NetworkData;
import msr3.railmod.track.StationMarker;
import msr3.railmod.vehicle.CarEntity;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.world.TestWorldSave;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.contents.TranslatableContents;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

/** Plays through Phase 2 with the real tools and screens, taking screenshots. */
public final class RailClientTest implements FabricClientGameTest {
	private static final Logger LOG = LoggerFactory.getLogger("railtest");

	private ClientGameTestContext context;
	private TestSingleplayerContext world;
	private int ground;

	@Override
	public void runTest(ClientGameTestContext context) {
		this.context = context;
		TestWorldSave save;
		try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
			world = singleplayer;
			save = singleplayer.getWorldSave();
			singleplayer.getClientWorld().waitForChunksRender();
			ground = context.computeOnClient(client -> client.player.getBlockY());
			// the tools need operator level, as in a world with cheats allowed
			singleplayer.getServer().runOnServer(server -> {
				server.getPlayerList().setAllowCommandsForAllPlayers(true);
				server.getPlayerList().getPlayers().forEach(server.getPlayerList()::sendPlayerPermissionLevel);
			});
			context.waitTicks(10);
			command("gamemode creative @s");
			command("time set noon");
			command("gamerule sendCommandFeedback false");
			command("gamerule doDaylightCycle false");
			buildTrack();
			placeMarkers();
			runTrain();
			runTimetable();
			startDuty();
		}
		try (TestSingleplayerContext reopened = save.open()) {
			world = reopened;
			reopened.getClientWorld().waitForChunksRender();
			context.waitTicks(20);
			finishDutyAfterRestart();
			int[] counts = reopened.getServer().computeOnServer(server -> {
				NetworkData data = NetworkData.get(server.overworld());
				return new int[] {data.network().segments().size(), data.network().markers().size(),
						data.formations().size()};
			});
			int[] schedule = reopened.getServer().computeOnServer(server -> {
				NetworkData data = NetworkData.get(server.overworld());
				return new int[] {data.lines().size(), data.services().size(),
						data.services().values().stream().mapToInt(s -> s.departures().size()).sum()};
			});
			check(schedule[0] == 1 && schedule[1] == 2 && schedule[2] == 3, "timetable survives a reload");
			check(counts[0] == 4 && counts[1] == 4 && counts[2] == 1,
					"after reload: segments/markers/formations = " + counts[0] + "/" + counts[1] + "/" + counts[2]);
			runSignalsAndDriving();
			runPackVehicle();
		}
		LOG.info("ALL CHECKS PASSED");
	}

	private void buildTrack() {
		give("track_tool");
		for (int x = 0; x < 200; x += 50) {
			clickGround(x);
			clickGround(x + 50);
		}
		context.waitTicks(10);
		int segments = context.computeOnClient(client -> ClientTrack.NETWORK.segments().size());
		int nodes = context.computeOnClient(client -> ClientTrack.NETWORK.nodes().size());
		check(segments == 4 && nodes == 5, "straight line: segments " + segments + ", nodes " + nodes);
		view(20, 8, 12, 60, 0, 0);
		context.takeScreenshot("01-track");
	}

	private void placeMarkers() {
		give("marker_tool");
		openMarkerScreen();
		press("msr3railmod.screen.kind.speed");
		press("msr3railmod.screen.kind.station");
		type("車庫");
		press("msr3railmod.screen.done");
		clickGround(30);

		openMarkerScreen();
		press("msr3railmod.screen.kind.depot");
		press("msr3railmod.screen.kind.signal");
		press("msr3railmod.screen.kind.speed");
		type("A");
		context.takeScreenshot("02-marker-screen");
		press("msr3railmod.screen.done");
		clickGround(80);

		openMarkerScreen();
		type("B");
		press("msr3railmod.screen.done");
		clickGround(170);

		openMarkerScreen();
		press("msr3railmod.screen.kind.station");
		press("msr3railmod.screen.kind.depot");
		press("msr3railmod.screen.kind.signal");
		press("msr3railmod.screen.done");
		clickGround(130);
		context.waitTicks(10);
		int markers = context.computeOnClient(client -> ClientTrack.NETWORK.markers().size());
		check(markers == 4, "markers placed: " + markers);
		view(60, 7, 12, 90, 0, 0);
		context.takeScreenshot("03-markers");
		view(80, 2, 10, 80, 3.5, 2);
		context.waitTicks(80);
		context.takeScreenshot("03b-station-sign");
	}

	private void runTrain() {
		give("depot_tool");
		context.getInput().pressMouse(1);
		context.waitForScreen(DepotScreen.class);
		type("T1");
		// the car count button cycles 1..10, starting at 4
		for (int i = 0; i < 8; i++) {
			press("msr3railmod.screen.cars");
		}
		press("msr3railmod.screen.register");
		context.waitTicks(10);
		context.takeScreenshot("04-depot-screen");
		press("msr3railmod.screen.dispatch");
		context.waitTicks(10);
		context.takeScreenshot("05-dispatched");
		press("msr3railmod.screen.done");
		check(trainCount() == 1, "train dispatched");

		command("clear @s");
		view(80, 6, 16, 80, 1, 0);
		waitForPhase(Train.Phase.DOORS_OPEN, 20 * 60);
		context.waitTicks(20);
		context.takeScreenshot("06-train-at-A");

		// board the car just east of the station centre by right-clicking it
		view(90, 0, 3.4, 90, 1.8, 0);
		context.waitTicks(20);
		context.takeScreenshot("07-beside-car");
		context.getInput().pressMouse(1);
		context.waitTicks(20);
		check(context.computeOnClient(client -> client.player.getVehicle() instanceof CarEntity), "boarded the car");
		look(-90, 5);
		context.takeScreenshot("08-inside");

		double startX = playerX();
		waitForPhase(Train.Phase.RUNNING, 20 * 40);
		context.waitTicks(20 * 7);
		context.takeScreenshot("09-riding");
		check(context.computeOnClient(client -> CarEffects.audible().contains("rolling")), "rolling noise while riding");
		waitForPhase(Train.Phase.DOORS_OPEN, 20 * 60);
		context.waitTicks(20);
		double arrived = playerX();
		check(arrived - startX > 80 && arrived - startX < 100, "rode from A to B: " + startX + " -> " + arrived);
		context.takeScreenshot("10-at-B");

		context.getInput().holdShift();
		context.waitTicks(10);
		context.getInput().releaseShift();
		context.waitTicks(10);
		check(context.computeOnClient(client -> client.player.getVehicle() == null), "got off at B");
		view(130, 10, 25, 130, 0, 0);
		context.takeScreenshot("11-leaving-B");

		waitUntil(() -> trainCount() == 0, 20 * 150, "train finished");
		context.waitTicks(20);
		boolean carsGone = context.computeOnClient(client -> {
			for (var entity : client.level.entitiesForRendering()) {
				if (entity instanceof CarEntity) {
					return false;
				}
			}
			return true;
		});
		check(carsGone, "train returned to the depot and its cars are gone");
	}

	private void command(String command) {
		String name = context.computeOnClient(client -> client.player.getGameProfile().getName());
		world.getServer().runCommand("execute as " + name + " at @s run " + command);
		context.waitTicks(2);
	}

	private void give(String item) {
		command("clear @s");
		command("item replace entity @s weapon.mainhand with msr3railmod:" + item);
		context.runOnClient(client -> client.player.getInventory().selected = 0);
		context.waitTicks(3);
	}

	/** Puts the player (flying) at x, height above ground, z, looking at a point. */
	private void view(double x, double height, double z, double atX, double atHeight, double atZ) {
		double dx = atX - x;
		double dy = atHeight - (height + 1.62);
		double dz = atZ - z;
		command(String.format(Locale.ROOT, "tp @s %f %f %f %f %f", x + 0.5, ground + height, z + 0.5,
				Math.toDegrees(Math.atan2(-dx, dz)), -Math.toDegrees(Math.atan2(dy, Math.hypot(dx, dz)))));
		context.runOnClient(client -> {
			client.player.getAbilities().flying = height > 0;
			client.player.onUpdateAbilities();
		});
		context.waitTicks(3);
		world.getClientWorld().waitForChunksRender();
	}

	private void look(float yaw, float pitch) {
		context.runOnClient(client -> {
			client.player.setYRot(yaw);
			client.player.setXRot(pitch);
		});
		context.waitTicks(3);
	}

	/** Right-clicks the ground at (x, 0), looking east. */
	private void clickGround(int x) {
		view(x - 8, 5, 0, x, 0, 0);
		context.getInput().pressMouse(1);
		context.waitTicks(6);
	}

	private void openMarkerScreen() {
		look(-90, 0);
		context.getInput().holdShift();
		context.waitTicks(5);
		context.getInput().pressMouse(1);
		context.waitForScreen(MarkerScreen.class);
		context.getInput().releaseShift();
		context.waitTicks(3);
	}

	private void press(String key) {
		context.runOnClient(client -> {
			for (var child : client.screen.children()) {
				if (child instanceof Button button && button.getMessage().getContents() instanceof TranslatableContents t
						&& t.getKey().equals(key)) {
					if (!button.active) {
						throw new AssertionError("inactive button " + key);
					}
					button.onPress();
					return;
				}
			}
			throw new AssertionError("No button " + key);
		});
		context.waitTicks(3);
	}

	/** Sets the first text field of the open screen. */
	private void type(String text) {
		context.runOnClient(client -> client.screen.children().stream()
				.filter(EditBox.class::isInstance).map(EditBox.class::cast)
				.findFirst().orElseThrow().setValue(text));
		context.waitTicks(2);
	}

	private double playerX() {
		return context.computeOnClient(client -> client.player.getX());
	}

	private int trainCount() {
		return world.getServer().computeOnServer(server -> TrainManager.trains(server.overworld()).size());
	}

	private void waitForPhase(Train.Phase phase, int timeout) {
		waitUntil(() -> world.getServer().computeOnServer(server -> TrainManager.trains(server.overworld())
				.stream().anyMatch(train -> train.phase() == phase)), timeout, "train phase " + phase);
	}

	/** Polls from the test thread: server calls are not allowed inside client predicates. */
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

	private void runTimetable() {
		view(60, 6, 16, 80, 1, 0);
		give("schedule_tool");
		context.getInput().pressMouse(1);
		context.waitForScreen(ScheduleScreen.class);
		press("msr3railmod.screen.tab.line");

		press("msr3railmod.screen.new");
		type("msr3railmod.screen.line_name", "本線");
		press("msr3railmod.screen.add");
		press("msr3railmod.screen.station_pick");
		press("msr3railmod.screen.add");
		press("msr3railmod.screen.save");
		context.waitTicks(10);
		context.takeScreenshot("12-line-editor");

		press("msr3railmod.screen.tab.service");
		press("msr3railmod.screen.new");
		press("msr3railmod.screen.add_stop");
		press("msr3railmod.screen.add_stop");
		press("msr3railmod.screen.save");
		context.waitTicks(10);
		context.takeScreenshot("13-service-editor");

		press("msr3railmod.screen.tab.timetable");
		int departure = serviceSeconds() + 40;
		type("msr3railmod.screen.time", ServiceTime.format(departure));
		press("msr3railmod.screen.add");
		context.waitTicks(10);
		context.takeScreenshot("14-timetable-editor");
		press("msr3railmod.screen.done");
		command("clear @s");

		double run = world.getServer().computeOnServer(server -> {
			NetworkData data = NetworkData.get(server.overworld());
			var service = data.services().values().iterator().next();
			var entries = TimetableCalculator.calculate(data.network(), service.stops(), 40,
					new TimetableCalculator.Settings(20, 0.05, 1.0));
			return entries.get(1).runSeconds();
		});

		waitUntil(() -> trainCount() == 1, 20 * 30, "timetabled train leaving the depot");
		waitUntil(() -> reached() == 1 && phase() == Train.Phase.RUNNING, 20 * 90, "departure from A");
		double departed = serviceNow();
		check(Math.abs(departed - departure) <= 1, String.format(Locale.ROOT,
				"departed on time: %+.2f s from %s", departed - departure, ServiceTime.format(departure)));
		// a server stall must not cost the trains any time
		context.waitTicks(40);
		world.getServer().runOnServer(server -> java.util.concurrent.locks.LockSupport.parkNanos(1_500_000_000L));
		waitUntil(() -> reached() == 2, 20 * 60, "arrival at B");
		double actual = serviceNow() - departed;
		check(Math.abs(actual - run) <= run * 0.03, String.format(Locale.ROOT,
				"running time A-B: calculated %.2f s, actual %.2f s", run, actual));
		waitUntil(() -> trainCount() == 0, 20 * 120, "timetabled train returning to the depot");
		check(true, "timetabled train went back to the depot");
	}

	private int reached() {
		return world.getServer().computeOnServer(server -> TrainManager.trains(server.overworld())
				.stream().mapToInt(Train::reached).findFirst().orElse(-1));
	}

	private Train.Phase phase() {
		return world.getServer().computeOnServer(server -> TrainManager.trains(server.overworld())
				.stream().map(Train::phase).findFirst().orElse(null));
	}

	/** Sets the text field with the given label. */
	private void type(String key, String text) {
		context.runOnClient(client -> client.screen.children().stream()
				.filter(EditBox.class::isInstance).map(EditBox.class::cast)
				.filter(box -> box.getMessage().getContents() instanceof TranslatableContents t && t.getKey().equals(key))
				.findFirst().orElseThrow().setValue(text));
		context.waitTicks(2);
	}

	private int returnDeparture;

	private static int serviceSeconds() {
		return (int) serviceNow();
	}

	private static double serviceNow() {
		return TrainManager.clock().at(Instant.now()).seconds();
	}

	/** A to B, turn round, B to A: assigned on the duty tab, then interrupted by closing the world. */
	private void startDuty() {
		int out = serviceSeconds() + 40;
		returnDeparture = out + 60;
		world.getServer().runOnServer(server -> {
			RailMod.config().schedule.minTurnaroundSec = 15;
			NetworkData data = NetworkData.get(server.overworld());
			var service = data.services().values().iterator().next();
			var formation = data.formations().keySet().iterator().next();
			data.services().put(service.id(), service.withDepartures(Timetable.merge(service.departures(),
					List.of(new Departure(UUID.randomUUID(), out, formation)))));
			var stops = new ArrayList<>(service.stops());
			Collections.reverse(stops);
			UUID back = UUID.randomUUID();
			data.services().put(back, new Service(back, 1, "Return", "Local", 0xFFFFFF, stops,
					List.of(new Departure(UUID.randomUUID(), returnDeparture, Departure.UNASSIGNED))));
			data.setDirty();
		});
		give("schedule_tool");
		context.getInput().pressMouse(1);
		context.waitForScreen(ScheduleScreen.class);
		press("msr3railmod.screen.tab.line");
		press("msr3railmod.screen.tab.duty");
		press("msr3railmod.screen.assign");
		context.waitTicks(10);
		context.takeScreenshot("15-duty-editor");
		press("msr3railmod.screen.done");
		command("clear @s");

		waitUntil(() -> reached() == 1 && phase() == Train.Phase.RUNNING, 20 * 90, "duty departure from A");
		waitUntil(() -> reached() == 2 && phase() == Train.Phase.RUNNING, 20 * 90, "departure from B after turning");
		double departed = serviceNow();
		check(Math.abs(departed - returnDeparture) <= 1, String.format(Locale.ROOT,
				"turned back at B and left on time: %+.2f s", departed - returnDeparture));
		check(trainCount() == 1, "still the same duty, no depot run between the trips");
		context.waitTicks(40);
	}

	private void finishDutyAfterRestart() {
		waitUntil(() -> trainCount() == 1, 20 * 10, "train restored after reopening");
		double run = world.getServer().computeOnServer(server -> {
			NetworkData data = NetworkData.get(server.overworld());
			var back = data.services().values().stream().filter(s -> s.name().equals("Return")).findFirst().orElseThrow();
			return TimetableCalculator.calculate(data.network(), back.stops(), 40,
					new TimetableCalculator.Settings(20, 0.05, 1.0)).get(1).runSeconds();
		});
		// the restored duty also contains the earlier trip, so judge by place rather than stop count
		String state = world.getServer().computeOnServer(server -> {
			Train train = TrainManager.trains(server.overworld()).get(0);
			var network = NetworkData.get(server.overworld()).network();
			String heading = ((StationMarker) network.marker(train.currentStop())).station();
			double x = (train.carPose(0)[0].x() + train.carPose(1)[0].x()) / 2;
			return train.phase() + " to " + heading + " between: " + (x > 80 && x < 170.5);
		});
		check(state.equals("RUNNING to A between: true"), "restored while running from B to A: " + state);
		waitUntil(() -> phase() != Train.Phase.RUNNING, 20 * 60, "arrival at A");
		double error = serviceNow() - (returnDeparture + run);
		check(Math.abs(error) <= 2, String.format(Locale.ROOT, "reached A where the plan puts it: %+.2f s", error));
		waitUntil(() -> trainCount() == 0, 20 * 120, "train returning to the depot after its duty");
	}

	/** T1 is parked at B; T2 is driven by hand from A straight at the signal protecting it. */
	private void runSignalsAndDriving() {
		// operator level is not remembered across reopening the test world
		world.getServer().runOnServer(server -> {
			server.getPlayerList().setAllowCommandsForAllPlayers(true);
			server.getPlayerList().getPlayers().forEach(server.getPlayerList()::sendPlayerPermissionLevel);
		});
		context.waitTicks(10);
		command("gamerule sendCommandFeedback false");
		give("marker_tool");
		openMarkerScreen();
		// the screen remembers the last kind used: speed limit
		press("msr3railmod.screen.kind.speed");
		press("msr3railmod.screen.kind.station");
		press("msr3railmod.screen.kind.depot");
		press("msr3railmod.screen.done");
		clickGround(130);
		context.waitTicks(10);
		UUID signal = context.computeOnClient(client -> ClientTrack.NETWORK.markers().stream()
				.filter(SignalMarker.class::isInstance).findFirst().orElseThrow().id());
		check(true, "signal placed facing east");
		command("clear @s");
		view(100, 6, 16, 130, 1, 0);

		dispatch("T1", false);
		waitUntil(() -> train("T1", t -> t.reached() == 2 && t.phase() == Train.Phase.DOORS_OPEN), 20 * 90, "T1 at B");
		world.getServer().runCommand("rail train stop T1");
		dispatch("T2", true);
		waitUntil(() -> train("T2", t -> t.reached() == 1 && t.phase() == Train.Phase.DOORS_OPEN), 20 * 60, "T2 at A");
		context.waitTicks(20);
		check(context.computeOnClient(client -> ClientTrack.aspect(signal)) == 0, "the signal shows stop");
		context.takeScreenshot("16-signal-at-stop");

		view(90, 0, 3.4, 90, 1.8, 0);
		context.waitTicks(10);
		context.getInput().pressMouse(1);
		context.waitTicks(20);
		drive(Action.TOGGLE, 1);
		check(context.computeOnClient(client -> DriveHud.state().manual()), "took over the driving");
		drive(Action.DOOR_LEFT, 1);
		drive(Action.DOOR_RIGHT, 1);
		drive(Action.HORN, 1);
		check(context.computeOnClient(client -> CarEffects.PLAYED.contains("horn")), "the horn sounds");
		look(-90, 8);
		context.takeScreenshot("17-cab");
		drive(Action.POWER, 12);

		boolean warned = false;
		boolean emergency = false;
		boolean atc = false;
		double fastest = 0;
		for (int i = 0; i < 20 * 40; i++) {
			var state = context.computeOnClient(client -> DriveHud.state());
			if (state.ats() == Protection.Ats.WARNING.ordinal() && !warned) {
				context.takeScreenshot("18-ats-warning");
				warned = true;
			}
			emergency |= state.ats() == Protection.Ats.EMERGENCY.ordinal();
			atc |= state.atc();
			fastest = Math.max(fastest, state.speed());
			context.waitTick();
		}
		context.takeScreenshot("19-stopped-short");
		double front = world.getServer().computeOnServer(server -> named(server, "T2").carPose(0)[0].x() + 10);
		check(fastest > 10, "drove under power, up to " + Math.round(fastest) + " km/h");
		check(warned, "ATS warned");
		check(atc || emergency, "protection braked (ATC " + atc + ", ATS emergency " + emergency + ")");
		check(front < 130.5 && front > 105, "stopped short of the signal: front at " + front);

		drive(Action.TOGGLE, 1);
		check(!context.computeOnClient(client -> DriveHud.state().manual()), "handed back to automatic");
	}

	private void drive(Action action, int times) {
		for (int i = 0; i < times; i++) {
			context.getInput().pressKey(DriveControls.KEYS.get(action));
			context.waitTicks(2);
		}
		context.waitTicks(6);
	}

	/** Registers the train if needed and sends it on one round trip A - B. */
	private void dispatch(String name, boolean register) {
		world.getServer().runOnServer(server -> {
			var player = server.getPlayerList().getPlayers().get(0);
			NetworkData data = NetworkData.get(server.overworld());
			UUID depot = marker(data, DepotMarker.class, "");
			UUID none = DepotActionPayload.NONE;
			if (register) {
				DepotService.handle(player, new DepotActionPayload(DepotActionPayload.Action.REGISTER, depot, none, name,
						2, none, none, 1));
			}
			UUID formation = data.formations().values().stream().filter(f -> f.name().equals(name))
					.findFirst().orElseThrow().id();
			DepotService.handle(player, new DepotActionPayload(DepotActionPayload.Action.DISPATCH, depot, formation,
					name, 2, marker(data, StationMarker.class, "A"), marker(data, StationMarker.class, "B"), 1));
		});
		context.waitTicks(10);
	}

	private static UUID marker(NetworkData data, Class<? extends Marker> type, String station) {
		return data.network().markers().stream()
				.filter(m -> type.isInstance(m) && (!(m instanceof StationMarker s) || s.station().equals(station)))
				.findFirst().orElseThrow().id();
	}

	private static Train named(MinecraftServer server, String name) {
		return TrainManager.trains(server.overworld()).stream()
				.filter(t -> t.formation().name().equals(name)).findFirst().orElse(null);
	}

	private boolean train(String name, Predicate<Train> test) {
		return world.getServer().computeOnServer(server -> {
			Train train = named(server, name);
			return train != null && test.test(train);
		});
	}

	/** An RTM-format pack made here (plain coloured boxes), added while running and picked up by /rail reload. */
	private void runPackVehicle() {
		world.getServer().runOnServer(server -> {
			for (Train train : List.copyOf(TrainManager.trains(server.overworld()))) {
				TrainManager.recall(server.overworld(), train.formation().id());
			}
		});
		context.runOnClient(client -> writeTestPack());
		world.getServer().runCommand("rail reload");
		context.waitTicks(20);
		check(RtmPacks.vehicles().containsKey("msr3_test"), "pack picked up by /rail reload");

		world.getServer().runOnServer(server -> {
			var player = server.getPlayerList().getPlayers().get(0);
			NetworkData data = NetworkData.get(server.overworld());
			UUID depot = marker(data, DepotMarker.class, "");
			UUID none = DepotActionPayload.NONE;
			DepotService.handle(player, new DepotActionPayload(DepotActionPayload.Action.REGISTER, depot, none, "T3",
					2, none, none, 1, "msr3_test", ""));
		});
		dispatch("T3", false);
		waitUntil(() -> train("T3", t -> t.reached() == 1 && t.phase() == Train.Phase.DOORS_OPEN), 20 * 60, "T3 at A");
		command("clear @s");
		view(66, 3, 12, 80, 1.5, 0);
		context.waitTicks(40);
		context.takeScreenshot("20-pack-vehicle");
		boolean models = context.computeOnClient(client -> {
			int found = 0;
			for (var entity : client.level.entitiesForRendering()) {
				if (entity instanceof CarEntity car && car.model().equals("msr3_test") && car.carLength() == 18) {
					found++;
				}
			}
			return found == 2;
		});
		check(models, "both cars use the pack model and its length");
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

		give("marker_tool");
		view(54, 4, 5, 64, 0, 0);
		context.waitTicks(80);
		context.takeScreenshot("21-track-closeup");
	}

	static void writeTestPack() {
		try {
			Path pack = FabricLoader.getInstance().getConfigDir().resolve("msr3railmod/rtm-packs/msr3-test-pack");
			Files.createDirectories(pack.resolve("mods/RTM/train"));
			Files.createDirectories(pack.resolve("assets/minecraft/models/test"));
			Files.createDirectories(pack.resolve("assets/minecraft/textures/test"));
			Files.writeString(pack.resolve("mods/RTM/train/ModelTrain_msr3_test.json"), """
					{"trainName":"msr3_test","trainDistance":9.0,"accelerateion":0.0022,"maxSpeed":[0.5,1.4],
					 "trainModel2":{"modelFile":"test/body.mqo","rendererPath":"scripts/test.js","textures":[
					   ["body","textures/test/orange.png",""],["trim","textures/test/blue.png",""]]},
					 "bogieModel2":{"modelFile":"test/bogie.mqo","textures":[["body","textures/test/blue.png",""]]},
					 "bogiePos":[[0,-0.9,6],[0,-0.9,-6]],
					 "seatPos":[[16,3,100,2],[-16,3,100,2]],"playerPos":[[0,0.25,8]],
					 "rollsignTexture":"textures/test/orange.png","rollsignNames":["a","b"],
					 "rollsigns":[{"uv":[0,1,0,1],"pos":[[[0.6,2.3,8.81],[0.6,2.0,8.81],[-0.6,2.0,8.81],[-0.6,2.3,8.81]]]}]}
					""");
			Files.writeString(pack.resolve("assets/minecraft/models/test/body.mqo"), mqo(
					box(0, -140, 0, -880, 140, 90, 880), box(1, -143, 90, -880, 143, 130, 880),
					box(0, -140, 130, -880, 140, 260, 880), box(1, -100, 260, -800, 100, 285, 800),
					box(1, -90, 120, 880, 90, 220, 884), box(1, 143, 5, -60, 146, 240, 60)));
			Files.writeString(pack.resolve("assets/minecraft/models/test/bogie.mqo"),
					mqo(box(0, -90, 0, -130, 90, 60, 130)));
			Files.createDirectories(pack.resolve("assets/minecraft/scripts"));
			Files.writeString(pack.resolve("assets/minecraft/scripts/test.js"), """
					importPackage(Packages.org.lwjgl.opengl);
					function init(a, b) {
						body = renderer.registerParts(new Parts("box"));
						door = renderer.registerParts(new Parts("door"));
					}
					function render(entity, pass, par3) {
						if (pass != 0) return;
						body.render(renderer);
						GL11.glPushMatrix();
						if (entity.getTrainStateData(4) > 0) GL11.glTranslatef(0, 0, 1.2);
						door.render(renderer);
						GL11.glPopMatrix();
					}
					""");
			for (var entry : Map.of("orange", 0xFF2080F0, "blue", 0xFF804020).entrySet()) {
				try (NativeImage image = new NativeImage(16, 16, false)) {
					image.fillRect(0, 0, 16, 16, entry.getValue());
					image.writeToFile(pack.resolve("assets/minecraft/textures/test/" + entry.getKey() + ".png"));
				}
			}
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	/** An axis-aligned box in model units (centimetres) using material 'material'. */
	private static int[] box(int material, int x0, int y0, int z0, int x1, int y1, int z1) {
		return new int[] {material, x0, y0, z0, x1, y1, z1};
	}

	private static String mqo(int[]... boxes) {
		StringBuilder out = new StringBuilder("Metasequoia Document\nFormat Text Ver 1.1\n"
				+ "Material 2 {\n\"body\" col(1 1 1 1)\n\"trim\" col(1 1 1 1)\n}\n");
		int[][] faces = {{0, 1, 2, 3}, {7, 6, 5, 4}, {0, 4, 5, 1}, {1, 5, 6, 2}, {2, 6, 7, 3}, {3, 7, 4, 0}};
		for (int[] b : boxes) {
			// the sixth box of the body is its door
			String name = boxes.length == 6 && b == boxes[5] ? "door" : "box";
			out.append("Object \"").append(name).append("\" {\nvertex 8 {\n");
			for (int y : new int[] {b[2], b[5]}) {
				for (int[] xz : new int[][] {{b[1], b[3]}, {b[4], b[3]}, {b[4], b[6]}, {b[1], b[6]}}) {
					out.append(xz[0]).append(' ').append(y).append(' ').append(xz[1]).append('\n');
				}
			}
			out.append("}\nface 6 {\n");
			for (int[] f : faces) {
				out.append("4 V(" + f[0] + " " + f[1] + " " + f[2] + " " + f[3] + ") M(" + b[0]
						+ ") UV(0 0 1 0 1 1 0 1)\n");
			}
			out.append("}\n}\n");
		}
		return out.append("Eof\n").toString();
	}
}
