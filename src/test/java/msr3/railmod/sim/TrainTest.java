package msr3.railmod.sim;

import msr3.railmod.schedule.Stop;
import msr3.railmod.track.Anchor;
import msr3.railmod.track.DepotMarker;
import msr3.railmod.track.DoorSide;
import msr3.railmod.track.Marker;
import msr3.railmod.track.MarkerDirection;
import msr3.railmod.track.RouteMarker;
import msr3.railmod.track.SpeedMarker;
import msr3.railmod.track.StationMarker;
import msr3.railmod.track.TrackException;
import msr3.railmod.track.TrackLimits;
import msr3.railmod.track.TrackNetwork;
import msr3.railmod.track.TrackPlanner;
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
	void aTrainDrawingOutOfItsPlatformIsLeavingNotPassing() {
		Train train = Train.dispatch(network, formation(4), calls(a, b, depot), SETTINGS);
		var here = (StationMarker) network.marker(a);
		assertFalse(train.leaving(network, here));
		for (int i = 0; i < 20 * 300 && train.reached() == 0; i++) {
			train.tick(network, 0.05, 0);
		}
		for (int i = 0; i < 20 * 300 && train.phase() != Train.Phase.RUNNING; i++) {
			train.tick(network, 0.05, 0);
		}
		assertTrue(train.leaving(network, here));
	}

	@Test
	void aDriverWhoRunsPastAStopGoesOnToTheNextWithoutBeingPulledBack() {
		Train train = Train.dispatch(network, formation(2), calls(a, b, depot), SETTINGS);
		train.setManual(true, 5);
		train.setNotch(4);
		double x = train.carPose(0)[0].x();
		for (int i = 0; i < 20 * 300 && x < 400; i++) {
			train.tick(network, 0.05, 0);
			double now = train.carPose(0)[0].x();
			assertTrue(now >= x - 1e-6, "pulled back from " + x + " to " + now);
			x = now;
		}
		assertTrue(x >= 400, "stuck at " + x);
		assertEquals(b, train.currentStop());
	}

	@Test
	void aCrossingIsPassedByATrainStandingOnItOrComingToIt() {
		Train train = Train.dispatch(network, formation(2), calls(a, b, depot), SETTINGS);
		Vec ahead = new Vec(250, 0, 0);
		assertFalse(train.passesWithin(ahead, 160, 5), "not yet moving");
		for (int i = 0; i < 20 * 8; i++) {
			train.tick(network, 0.05, 0);
		}
		assertTrue(train.passesWithin(ahead, 160, 5));
		assertFalse(train.passesWithin(new Vec(250, 0, 40), 160, 5));
		assertFalse(train.passesWithin(new Vec(800, 0, 0), 160, 5));
	}

	@Test
	void comesHomeToTheSameSpotOfAOneWayDepot() {
		// arrow east: the train goes out east and has to come back westwards
		// arrow west: there is no way out westwards, so it leaves from the other end
		for (MarkerDirection arrow : new MarkerDirection[] {MarkerDirection.FORWARD, MarkerDirection.BACKWARD}) {
			UUID home = put(new DepotMarker(UUID.randomUUID(), line.id(), 150, arrow, "h", 4, UUID.randomUUID(), 0));
			Formation formation = new Formation(UUID.randomUUID(), "H", 4, home);
			Train parked = Train.waiting(network, formation, SETTINGS);
			Train train = Train.dispatch(network, formation, calls(a, b, a, home), SETTINGS);
			assertSameCars(parked, train);
			for (int i = 0; i < 20 * 600 && train.phase() != Train.Phase.DONE; i++) {
				train.tick(network, 0.05, 0);
			}
			assertEquals(Train.Phase.DONE, train.phase());
			assertSameCars(parked, train);
		}
	}

	private static void assertSameCars(Train expected, Train actual) {
		for (int car = 0; car < expected.formation().cars(); car++) {
			assertEquals(expected.carPose(car)[0].x(), actual.carPose(car)[0].x(), 0.1, "car " + car);
			assertEquals(expected.carPose(car)[1].x(), actual.carPose(car)[1].x(), 0.01, "heading " + car);
		}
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
				// the doors wait a moment after the train has stopped
				assertFalse(train.doorsOpen(network, true));
				for (int k = 0; k < 20 * 4; k++) {
					train.tick(network, 0.05, 0);
				}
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
			// the brakes let go a moment after the doors shut, so departure is the first movement
			if (Double.isNaN(departed) && train.reached() == 1 && train.phase() == Train.Phase.RUNNING && train.speed() > 0) {
				departed = now;
			}
			if (train.reached() == 2 && Double.isNaN(arrived)) {
				arrived = now;
			}
		}
		assertEquals(1000, departed, 0.2);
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

	private List<Train.Call> shuttleDay(int roundTrips, double start, double every) {
		var settings = new TimetableCalculator.Settings(20, 0.05, 1.0);
		var out = TimetableCalculator.calculate(network, List.of(new Stop(a, false, -1, -1),
				new Stop(b, false, -1, -1)), 80, settings);
		var back = TimetableCalculator.calculate(network, List.of(new Stop(b, false, -1, -1),
				new Stop(a, false, -1, -1)), 80, settings);
		List<DutyPlanner.Leg> legs = new ArrayList<>();
		for (int i = 0; i < roundTrips; i++) {
			legs.add(new DutyPlanner.Leg(start + i * every, out));
			legs.add(new DutyPlanner.Leg(start + i * every + every / 2, back));
		}
		return DutyPlanner.calls(legs, depot, 120);
	}

	@Test
	void turnsBackAtTheSamePlatformWithoutADepotRun() {
		var calls = shuttleDay(2, 1000, 600);
		// A, B, A, B, A and the depot: turnarounds are single calls
		assertEquals(List.of(a, b, a, b, a, depot), calls.stream().map(Train.Call::target).toList());
		assertEquals(1300, calls.get(1).departure(), 1e-9);
		assertEquals(120, calls.get(1).minWait(), 1e-9);
	}

	@Test
	void keepsAWholeDayOfDeparturesOnTime() {
		// 18 hours of a round trip every ten minutes
		var calls = shuttleDay(108, 1000, 600);
		Train train = Train.dispatch(network, formation(4), calls, SETTINGS);
		double time = 700;
		int checked = 0;
		for (int i = 1; i < calls.size() - 2; i += 7) {
			double departure = calls.get(i - 1).departure();
			train.fastForward(network, time, departure + 2);
			time = departure + 2;
			assertEquals(Train.Phase.RUNNING, train.phase(), "departure " + i);
			assertEquals(i, train.reached());
			assertTrue(train.delay() < 0.5, "delay " + train.delay());
			checked++;
		}
		assertTrue(checked > 25);
		train.fastForward(network, time, 1000 + 109 * 600);
		assertEquals(Train.Phase.DONE, train.phase());
	}

	@Test
	void catchingUpEndsWhereRunningLiveWould() {
		var calls = shuttleDay(3, 1000, 600);
		Train live = Train.dispatch(network, formation(4), calls, SETTINGS);
		for (double now = 700; now < 1913; now += 0.05) {
			live.tick(network, 0.05, now);
		}
		Train restored = Train.dispatch(network, formation(4), calls, SETTINGS);
		restored.fastForward(network, 700, 1913);
		assertEquals(live.phase(), restored.phase());
		assertEquals(live.reached(), restored.reached());
		assertEquals(live.carPose(0)[0].x(), restored.carPose(0)[0].x(), 3);
	}

	@Test
	void aLateTrainOnlyStopsForTheMinimumTimeAndReportsTheDelay() {
		Train train = Train.dispatch(network, formation(4), List.of(new Train.Call(a, List.of(), 10),
				new Train.Call(b, List.of(), 20), Train.Call.at(depot)), SETTINGS);
		double now = 100;
		double arrived = Double.NaN;
		while (!(train.phase() == Train.Phase.RUNNING && train.reached() == 1)) {
			train.tick(network, 0.05, now += 0.05);
			if (train.reached() == 1 && Double.isNaN(arrived)) {
				arrived = now;
			}
		}
		// the minimum stop is no shorter than the doors need: opening, five seconds open, closing
		assertEquals(12, now - arrived, 0.3);
		assertEquals(now - 10, train.delay(), 0.2);
	}

	@Test
	void takesOverTripsAddedWhileItIsOut() {
		var one = shuttleDay(1, 1000, 600).subList(0, 2);
		Train train = Train.dispatch(network, formation(4),
				List.of(one.get(0), new Train.Call(b, List.of(), Double.NaN), Train.Call.at(depot)), SETTINGS);
		train.fastForward(network, 700, 990);
		assertTrue(train.replaceCalls(shuttleDay(1, 1000, 600)));
		train.fastForward(network, 990, 1302);
		assertEquals(2, train.reached());
		assertEquals(Train.Phase.RUNNING, train.phase());
		assertTrue(train.delay() < 0.5);
		// the leg being driven cannot be swapped away
		assertFalse(train.replaceCalls(List.of(Train.Call.at(a), Train.Call.at(b), Train.Call.at(depot))));
	}

	@Test
	void aRoutePointSendsTheTrainOverTheOtherBranch() throws TrackException {
		// a passing loop beside the line, between 450 m and 750 m
		var east = EAST;
		var from = TrackPlanner.anchor(network, new Vec(450, 0, 0), -90);
		var limits = new TrackLimits(20, 60);
		var up = network.connect(from, new Anchor(Anchor.Kind.FREE, new Vec(500, 0, 8), east, null), limits);
		var along = network.connect(new Anchor(Anchor.Kind.NODE, new Vec(500, 0, 8), east, up.b()),
				new Anchor(Anchor.Kind.FREE, new Vec(700, 0, 8), east, null), limits);
		network.connect(new Anchor(Anchor.Kind.NODE, new Vec(700, 0, 8), east, along.b()),
				TrackPlanner.anchor(network, new Vec(750, 0, 0), -90), limits);
		UUID start = network.nearestSegment(new Vec(300, 0, 0), 0.1).segment();
		UUID end = network.nearestSegment(new Vec(900, 0, 0), 0.1).segment();
		UUID first = put(new StationMarker(UUID.randomUUID(), start, network.nearestSegment(new Vec(300, 0, 0), 0.1).s(),
				MarkerDirection.BOTH, "x", "1", 100, DoorSide.LEFT, UUID.randomUUID(), 0));
		UUID last = put(new StationMarker(UUID.randomUUID(), end, network.nearestSegment(new Vec(900, 0, 0), 0.1).s(),
				MarkerDirection.BOTH, "y", "1", 100, DoorSide.LEFT, UUID.randomUUID(), 0));
		UUID via = put(new RouteMarker(UUID.randomUUID(), along.id(), 100, MarkerDirection.BOTH, UUID.randomUUID(), 0));

		var settings = new TimetableCalculator.Settings(20, 0.05, 1.0);
		var entries = TimetableCalculator.calculate(network, List.of(new Stop(first, false, -1, -1),
				new Stop(via, true, -1, -1), new Stop(last, false, -1, -1)), 80, settings);
		assertEquals(List.of(via), entries.get(1).via());
		Train train = Train.dispatch(network, formation(2), List.of(new Train.Call(first, List.of(), Double.NaN),
				new Train.Call(last, List.of(via), Double.NaN), Train.Call.at(depot)), SETTINGS);
		boolean onLoop = false;
		for (int i = 0; i < 20 * 200 && train.reached() < 2; i++) {
			train.tick(network, 0.05, 0);
			onLoop |= train.carPose(0)[0].z() > 6;
		}
		assertTrue(onLoop);
	}

	private UUID oneWay(double s, MarkerDirection direction) {
		return put(new StationMarker(UUID.randomUUID(), line.id(), s, direction, "t", "1", 100, DoorSide.LEFT,
				UUID.randomUUID(), 0));
	}

	@Test
	void aOneWayMarkerIsWhereTheFrontStopsAndTheTrainTurnsBackInPlace() {
		UUID depotHead = put(new DepotMarker(UUID.randomUUID(), line.id(), 150, MarkerDirection.FORWARD, "h", 4,
				UUID.randomUUID(), 0, 100));
		UUID east = oneWay(600, MarkerDirection.FORWARD);
		// the same platform for the other direction: its front end is 80 m back
		UUID west = oneWay(520, MarkerDirection.BACKWARD);
		UUID westA = oneWay(300, MarkerDirection.BACKWARD);
		Formation formation = new Formation(UUID.randomUUID(), "H", 4, depotHead);
		Train train = Train.dispatch(network, formation, calls(east, west, westA), SETTINGS);
		List<Double> centres = new ArrayList<>();
		Train.Phase before = train.phase();
		int reached = 0;
		for (int i = 0; i < 20 * 600 && train.phase() != Train.Phase.DONE; i++) {
			train.tick(network, 0.05, 0);
			if (train.reached() != reached) {
				reached = train.reached();
				centres.add(Math.rint(train.route().position(train.route().length()).x()));
			}
		}
		// 80 m long: eastbound front at 600; unchanged when turning; westbound front at 300
		assertEquals(List.of(560.0, 560.0, 340.0), centres);
	}
}
