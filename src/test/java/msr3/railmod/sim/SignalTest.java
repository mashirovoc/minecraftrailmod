package msr3.railmod.sim;

import msr3.railmod.track.Anchor;
import msr3.railmod.track.DepotMarker;
import msr3.railmod.track.DoorSide;
import msr3.railmod.track.Marker;
import msr3.railmod.track.MarkerDirection;
import msr3.railmod.track.SignalMarker;
import msr3.railmod.track.StationMarker;
import msr3.railmod.track.TrackException;
import msr3.railmod.track.TrackLimits;
import msr3.railmod.track.TrackNetwork;
import msr3.railmod.track.TrackSegment;
import msr3.railmod.track.Vec;
import msr3.railmod.vehicle.Formation;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SignalTest {
	private static final double[] SPEEDS = {0, 25 / 3.6, 45 / 3.6, 75 / 3.6};
	private static final Vec EAST = new Vec(1, 0, 0);

	private final TrackNetwork network = new TrackNetwork();
	private final SignalSystem signals = new SignalSystem();
	private final TrackSegment line;
	private final UUID depot;
	private final UUID far;

	SignalTest() throws TrackException {
		line = network.connect(new Anchor(Anchor.Kind.FREE, new Vec(0, 0, 0), EAST, null),
				new Anchor(Anchor.Kind.FREE, new Vec(2000, 0, 0), EAST, null), new TrackLimits(20, 60));
		depot = put(new DepotMarker(UUID.randomUUID(), line.id(), 100, MarkerDirection.BOTH, "d", 4, UUID.randomUUID(), 0));
		far = put(new StationMarker(UUID.randomUUID(), line.id(), 1800, MarkerDirection.BOTH, "B", "1", 100,
				DoorSide.BOTH, UUID.randomUUID(), 0));
		for (int s : new int[] {400, 800, 1200, 1600}) {
			put(new SignalMarker(UUID.randomUUID(), line.id(), s, MarkerDirection.FORWARD, UUID.randomUUID(), 0));
		}
	}

	private UUID put(Marker marker) {
		network.putMarker(marker);
		return marker.id();
	}

	private Train train() {
		return Train.dispatch(network, new Formation(UUID.randomUUID(), "T", 2, depot),
				List.of(new Train.Call(far, List.of(), 1e9), Train.Call.at(depot)),
				new Train.Settings(20, 10, 1.0));
	}

	private void step(List<Train> trains) {
		var result = signals.update(network, trains.stream().map(Train::occupant).toList());
		for (Train train : trains) {
			train.signal(result.get(train.formation().id()), SPEEDS);
			train.tick(network, 0.05, 0);
		}
	}

	private static double head(Train train) {
		return train.carPose(0)[0].x() + 10;
	}

	@Test
	void aFollowingTrainStopsAtTheSignalBehindAStandingOne() {
		Train first = train();
		for (int i = 0; i < 20 * 300; i++) {
			step(List.of(first));
		}
		assertEquals(1, first.reached());
		Train second = train();
		double fastest = 0;
		for (int i = 0; i < 20 * 400; i++) {
			step(List.of(first, second));
			fastest = Math.max(fastest, second.speed());
		}
		// the first train stands beyond the signal at 1600 m
		assertEquals(0, second.speed());
		assertEquals(1600 - 3, head(second), 5);
		assertEquals(0, second.authority().aspect());
		assertTrue(fastest > 10, "fastest " + fastest);
	}

	/** Drives by hand with the power handle held at full, as a careless driver would. */
	@Test
	void atsAndAtcKeepAManualTrainOffAnOccupiedBlock() {
		Train first = train();
		for (int i = 0; i < 20 * 300; i++) {
			step(List.of(first));
		}
		Train second = train();
		second.setManual(true, 5);
		boolean warned = false;
		boolean emergency = false;
		boolean atc = false;
		for (int i = 0; i < 20 * 400; i++) {
			second.setNotch(Protection.MAX_POWER);
			step(List.of(first, second));
			warned |= second.protection().ats() == Protection.Ats.WARNING;
			emergency |= second.protection().ats() == Protection.Ats.EMERGENCY;
			atc |= second.protection().atcActive();
			assertTrue(head(second) < 1600, "passed the stop signal: " + head(second));
		}
		assertTrue(warned && atc, "warned " + warned + " atc " + atc);
		assertTrue(emergency);
	}

	@Test
	void atcBrakesDownToTheSignalledSpeed() {
		var protection = new Protection();
		var vehicle = msr3.railmod.vehicle.VehicleSpec.BUILT_IN;
		double speed = 20;
		for (int i = 0; i < 20 * 60; i++) {
			int applied = protection.apply(Protection.MAX_POWER, speed, 25 / 3.6, 100, Double.POSITIVE_INFINITY,
					vehicle, 5, 0.05);
			speed = Math.max(0, speed + Protection.acceleration(applied, speed, 0, 1e9, vehicle) * 0.05);
		}
		assertEquals(25 / 3.6, speed, 0.6);
	}

	/** Two tracks crossing on the level with no switch between them: each knows of the other. */
	@Test
	void aCrossingIsFound() throws TrackException {
		TrackNetwork crossed = new TrackNetwork();
		var one = crossed.connect(new Anchor(Anchor.Kind.FREE, new Vec(0, 0, 0), EAST, null),
				new Anchor(Anchor.Kind.FREE, new Vec(80, 0, 4), EAST, null), new TrackLimits(20, 60));
		var two = crossed.connect(new Anchor(Anchor.Kind.FREE, new Vec(0, 0, 4), EAST, null),
				new Anchor(Anchor.Kind.FREE, new Vec(80, 0, 0), EAST, null), new TrackLimits(20, 60));
		// and a track alongside, which crosses nothing
		var beside = crossed.connect(new Anchor(Anchor.Kind.FREE, new Vec(0, 0, 8), EAST, null),
				new Anchor(Anchor.Kind.FREE, new Vec(80, 0, 8), EAST, null), new TrackLimits(20, 60));
		var found = SignalSystem.crossings(crossed);
		assertEquals(40, found.get(one.id()).get(0).here(), 1.5);
		assertEquals(two.id(), found.get(one.id()).get(0).other());
		assertEquals(null, found.get(beside.id()));
	}

	/** With its starting signal at stop close ahead, a train waits at the platform with its doors open. */
	@Test
	void aTrainWaitsWithDoorsOpenForItsStartingSignal() {
		UUID near = put(new StationMarker(UUID.randomUUID(), line.id(), 370, MarkerDirection.BOTH, "A", "1", 100,
				DoorSide.BOTH, UUID.randomUUID(), 0));
		UUID ahead = put(new StationMarker(UUID.randomUUID(), line.id(), 600, MarkerDirection.BOTH, "M", "1", 100,
				DoorSide.BOTH, UUID.randomUUID(), 0));
		Train first = Train.dispatch(network, new Formation(UUID.randomUUID(), "F", 2, depot),
				List.of(new Train.Call(ahead, List.of(), 400), new Train.Call(far, List.of(), 1e9), Train.Call.at(depot)),
				new Train.Settings(20, 10, 1.0));
		for (int i = 0; i < 20 * 200; i++) {
			step(List.of(first));
		}
		Train second = Train.dispatch(network, new Formation(UUID.randomUUID(), "S", 2, depot),
				List.of(new Train.Call(near, List.of(), 0), new Train.Call(far, List.of(), 1e9), Train.Call.at(depot)),
				new Train.Settings(20, 10, 1.0));
		for (int i = 0; i < 20 * 150; i++) {
			step(List.of(first, second));
		}
		assertEquals(Train.Phase.DOORS_OPEN, second.phase(), "held at its platform with the doors open");
		assertTrue(Double.isNaN(second.closesIn(0)), "no departure bell while held");
	}

	/** A signal that turns red just as a train reaches it stops it short; it is never carried past and left there. */
	@Test
	void aSignalTurningRedAtTheLastMomentStillHoldsTheTrain() {
		Train train = train();
		boolean red = false;
		for (int i = 0; i < 20 * 200; i++) {
			var result = signals.update(network, List.of(train.occupant())).get(train.formation().id());
			// the first signal, at 400: red from the moment the train is a few metres from it and still moving
			red |= result.signal() != null && result.distance() < 6 && result.distance() > 0 && head(train) < 400 && train.speed() > 2;
			if (red && head(train) < 420) {
				result = new SignalSystem.Authority(result.signal(), result.distance(), 0);
			}
			train.signal(result, SPEEDS);
			train.tick(network, 0.05, 0);
		}
		assertTrue(red, "the train never came up to the signal at speed");
		assertTrue(head(train) <= 400.1, "passed the red signal: " + head(train));
	}

	/** A train about to stop short of a signal does not hold the block beyond it against one that will pass. */
	@Test
	void aTrainStoppingBeforeASignalLeavesTheBlockBeyondItFree() {
		var template = train().occupant();
		var passing = new SignalSystem.Occupant(UUID.randomUUID(), template.lookahead(), 40, 20, 500);
		var stopping = new SignalSystem.Occupant(UUID.randomUUID(), template.lookahead(), 245, 20, 500, null, 255);
		var result = new SignalSystem().update(network, List.of(stopping, passing));
		assertTrue(result.get(passing.id()).aspect() > 0, "the one that passes is let through");
		var holding = new SignalSystem.Occupant(UUID.randomUUID(), template.lookahead(), 245, 20, 500);
		var other = new SignalSystem().update(network, List.of(holding, passing));
		assertEquals(0, other.get(passing.id()).aspect(), "one that does not stop first holds the block");
	}
}
