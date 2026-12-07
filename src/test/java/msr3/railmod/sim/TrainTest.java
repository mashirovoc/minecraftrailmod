package msr3.railmod.sim;

import msr3.railmod.schedule.Stop;
import msr3.railmod.track.Anchor;
import msr3.railmod.track.DepotMarker;
import msr3.railmod.track.DoorSide;
import msr3.railmod.track.Marker;
import msr3.railmod.track.MarkerDirection;
import msr3.railmod.track.SpeedMarker;
import msr3.railmod.track.StationMarker;
import msr3.railmod.track.TrackException;
import msr3.railmod.track.TrackLimits;
import msr3.railmod.track.TrackNetwork;
import msr3.railmod.track.TrackSegment;
import msr3.railmod.track.Vec;
import msr3.railmod.vehicle.Formation;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TrainTest {
	private static final Train.Settings SETTINGS = new Train.Settings(20, 10, 1.0);
	private static final Vec EAST = new Vec(1, 0, 0);

	private final TrackNetwork network = new TrackNetwork();
	private final TrackSegment line;
	private final UUID depot;
	private final UUID a;
	private final UUID b;

	TrainTest() throws TrackException {
		// depot at 100 m, station A at 300 m, station B at 900 m on a straight 1000 m line
		line = network.connect(new Anchor(Anchor.Kind.FREE, new Vec(0, 0, 0), EAST, null),
				new Anchor(Anchor.Kind.FREE, new Vec(1000, 0, 0), EAST, null), new TrackLimits(20, 60));
		depot = put(new DepotMarker(UUID.randomUUID(), line.id(), 100, MarkerDirection.BOTH, "d", 4, UUID.randomUUID(), 0));
		a = put(station(300));
		b = put(station(900));
	}

	private StationMarker station(double s) {
		return new StationMarker(UUID.randomUUID(), line.id(), s, MarkerDirection.BOTH, "s", "1", 100,
				DoorSide.LEFT, UUID.randomUUID(), 0);
	}

	private UUID put(Marker marker) {
		network.putMarker(marker);
		return marker.id();
	}

	private static List<Train.Call> calls(UUID... ids) {
		return java.util.Arrays.stream(ids).map(Train.Call::at).toList();
	}

	private Formation formation(int cars) {
		return new Formation(UUID.randomUUID(), "A", cars, depot);
	}

	@Test
	void shuttlesBetweenTwoStationsAndReturnsToTheDepot() {
		Train train = Train.dispatch(network, formation(4), calls(a, b, a, depot), SETTINGS);
		List<Double> stoppedAt = new ArrayList<>();
		Train.Phase before = train.phase();
		double fastest = 0;
		for (int i = 0; i < 20 * 600 && train.phase() != Train.Phase.DONE; i++) {
			train.tick(network, 0.05, 0);
			fastest = Math.max(fastest, train.speed());
			if (before == Train.Phase.RUNNING && train.phase() != Train.Phase.RUNNING) {
				stoppedAt.add(train.route().position(train.route().length()).x());
			}
			before = train.phase();
		}
		assertEquals(Train.Phase.DONE, train.phase());
		assertEquals(List.of(300.0, 900.0, 300.0, 100.0), stoppedAt.stream().map(x -> Math.rint(x * 10) / 10).toList());
		assertTrue(fastest > 20 && fastest <= 100 / 3.6 + 1e-9, "fastest " + fastest);
	}

	@Test
	void obeysASpeedMarkerInItsDirectionOnly() {
		put(new SpeedMarker(UUID.randomUUID(), line.id(), 500, MarkerDirection.FORWARD, 30, UUID.randomUUID(), 0, ""));
		Train train = Train.dispatch(network, formation(2), calls(a, b, a, depot), SETTINGS);
		double eastbound = 0;
		double westbound = 0;
		for (int i = 0; i < 20 * 600 && train.phase() != Train.Phase.DONE; i++) {
			Vec[] before = train.carPose(0);
			train.tick(network, 0.05, 0);
			Vec[] after = train.carPose(0);
			double x = after[0].x();
			if (train.phase() == Train.Phase.RUNNING && x > 560 && x < 800) {
				if (after[0].x() > before[0].x()) {
					eastbound = Math.max(eastbound, train.speed());
				} else {
					westbound = Math.max(westbound, train.speed());
				}
			}
		}
		assertTrue(eastbound <= 30 / 3.6 + 0.05, "eastbound " + eastbound);
		assertTrue(westbound > 40 / 3.6, "westbound " + westbound);
	}

	@Test
	void doorsOpenOnTheStationSideWhicheverWayTheTrainFaces() {
		Train train = Train.dispatch(network, formation(2), calls(a, b, a, depot), SETTINGS);
		int stops = 0;
		for (int i = 0; i < 20 * 600 && stops < 3; i++) {
			Train.Phase before = train.phase();
			train.tick(network, 0.05, 0);
			if (before == Train.Phase.RUNNING && train.phase() == Train.Phase.DOORS_OPEN) {
				stops++;
				// the cars never turn round, so left of the car stays left of the segment
				assertTrue(train.doorsOpen(network, true));
				assertFalse(train.doorsOpen(network, false));
			}
		}
		assertEquals(3, stops);
	}

	@Test
	void refusesWhenTheTrackIsTooShortForTheTrain() {
		assertTrue(Train.canRun(network, formation(4), calls(a, b, a, depot), SETTINGS));
		// 12 cars = 240 m: needs 120 m beyond station B at 900 m of 1000 m
		assertFalse(Train.canRun(network, formation(12), calls(a, b, a, depot), SETTINGS));
	}

	@Test
	void departsOnTimeAndRunningTimesMatchTheCalculation() {
		var stops = List.of(new Stop(a, false, -1, -1), new Stop(b, false, -1, -1));
		var entries = TimetableCalculator.calculate(network, stops, 80,
				new TimetableCalculator.Settings(20, 0.05, 1.0));
		assertEquals(2, entries.size());
		assertEquals((int) Math.ceil(entries.get(1).runSeconds() * 1.05), entries.get(1).arrive());

		Train train = Train.dispatch(network, formation(4), List.of(
				new Train.Call(a, List.of(), 1000),
				new Train.Call(b, List.of(), 1000 + entries.get(1).arrive()),
				Train.Call.at(depot)), SETTINGS);
		double departed = Double.NaN;
		double arrived = Double.NaN;
		for (double now = 900; now < 1200 && Double.isNaN(arrived); now += 0.05) {
			Train.Phase before = train.phase();
			train.tick(network, 0.05, now);
			if (before == Train.Phase.DOORS_CLOSING && train.phase() == Train.Phase.RUNNING && train.reached() == 1) {
				departed = now;
			}
			if (train.reached() == 2 && Double.isNaN(arrived)) {
				arrived = now;
			}
		}
		assertEquals(1000, departed, 0.1);
		assertEquals(entries.get(1).runSeconds(), arrived - departed, entries.get(1).runSeconds() * 0.01);
	}

	@Test
	void aPassedPlatformIsNotAStop() {
		UUID middle = put(station(600));
		var entries = TimetableCalculator.calculate(network, List.of(new Stop(a, false, -1, -1),
				new Stop(middle, true, -1, -1), new Stop(b, false, -1, 99)), 80,
				new TimetableCalculator.Settings(20, 0.05, 1.0));
		assertEquals(2, entries.size());
		assertEquals(List.of(middle), entries.get(1).via());
		assertEquals(99, entries.get(1).arrive());
		assertTrue(entries.get(1).maxSpeed() > 20);
	}
}
