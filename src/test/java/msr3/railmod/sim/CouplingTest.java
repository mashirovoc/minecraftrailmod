package msr3.railmod.sim;

import msr3.railmod.schedule.Stop;
import msr3.railmod.track.Anchor;
import msr3.railmod.track.DepotMarker;
import msr3.railmod.track.DoorSide;
import msr3.railmod.track.Marker;
import msr3.railmod.track.MarkerDirection;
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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CouplingTest {
	private static final Train.Settings SETTINGS = new Train.Settings(20, 10, 1.0);
	private static final Vec EAST = new Vec(1, 0, 0);

	private final TrackNetwork network = new TrackNetwork();
	private final TrackSegment line;
	private final UUID depot;
	private final UUID a;
	private final UUID b;
	private final UUID c;

	CouplingTest() throws TrackException {
		line = network.connect(new Anchor(Anchor.Kind.FREE, new Vec(0, 0, 0), EAST, null),
				new Anchor(Anchor.Kind.FREE, new Vec(1500, 0, 0), EAST, null), new TrackLimits(20, 60));
		depot = put(new DepotMarker(UUID.randomUUID(), line.id(), 100, MarkerDirection.BOTH, "d", 8, UUID.randomUUID(), 0));
		a = put(station(400, "a"));
		b = put(station(900, "b"));
		c = put(station(1300, "c"));
	}

	private StationMarker station(double s, String name) {
		return new StationMarker(UUID.randomUUID(), line.id(), s, MarkerDirection.BOTH, name, "1", 200,
				DoorSide.LEFT, UUID.randomUUID(), 0);
	}

	private UUID put(Marker marker) {
		network.putMarker(marker);
		return marker.id();
	}

	private static List<Train.Call> calls(UUID... ids) {
		return java.util.Arrays.stream(ids).map(Train.Call::at).toList();
	}

	private static List<Stop> stops(UUID... ids) {
		return java.util.Arrays.stream(ids).map(id -> new Stop(id, false, -1, -1)).toList();
	}

	private Formation formation(String name, int cars) {
		return new Formation(UUID.randomUUID(), name, cars, depot);
	}

	@Test
	void routesCoupleOnlyWhereOneEndIsShared() {
		var split = Coupling.shared(network, stops(a, b, c), stops(a, b));
		assertNull(split);
		var apart = Coupling.shared(network, stops(a, b, c), stops(a, b, a));
		assertTrue(apart.split());
		assertEquals(2, apart.count());
		assertEquals("b", apart.station());
		var join = Coupling.shared(network, stops(a, b, c), stops(c, b, c));
		assertFalse(join.split());
		assertEquals("b", join.station());
	}

	private void until(Train train, java.util.function.BooleanSupplier done) {
		for (int i = 0; i < 20 * 600 && !done.getAsBoolean(); i++) {
			train.tick(network, 0.05, 0);
		}
		assertTrue(done.getAsBoolean());
	}

	@Test
	void aTrainClosesUpAndCouples() {
		Formation first = formation("A", 4);
		Formation second = formation("B", 2);
		Train front = Train.dispatch(network, first, calls(a, b, depot), SETTINGS);
		until(front, () -> front.phase() == Train.Phase.DOORS_OPEN);
		front.await(true);
		Train rear = Train.dispatch(network, second, calls(a, b, depot), SETTINGS);
		assertTrue(Coupling.closeUp(rear, front));
		until(rear, () -> rear.phase() == Train.Phase.DOORS_OPEN);
		double gap = front.route().position(front.position()).x() - rear.route().position(rear.position()).x();
		assertEquals((first.length() + second.length()) / 2 + 0.3, gap, 0.6);
		Train whole = Coupling.merge(network, front, rear, SETTINGS);
		assertNotNull(whole);
		assertEquals(6, whole.formation().cars());
		until(whole, () -> whole.phase() == Train.Phase.RUNNING);
	}

	@Test
	void theRearCarsAreLeftBehindAndGoOnTheirOwnWay() {
		Formation whole = formation("A", 6);
		Formation rear = formation("B", 2);
		Train train = Train.dispatch(network, whole, calls(a, b, depot), SETTINGS);
		until(train, () -> train.phase() == Train.Phase.DOORS_OPEN);
		double x = train.route().position(train.position()).x();
		// the set's own way: from this stop on
		var onward = train.calls().subList(train.reached() - 1, train.calls().size());
		Train[] halves = Coupling.dropRear(network, train, rear, onward, SETTINGS);
		assertNotNull(halves);
		assertEquals(2, halves[0].formation().cars());
		assertEquals(4, halves[1].formation().cars());
		assertEquals("B", halves[0].formation().name());
		assertEquals("A", halves[1].formation().name());
		double each = whole.length() / 6;
		assertEquals(x + each, halves[1].route().position(halves[1].position()).x(), 0.6, "the front part");
		assertEquals(x - 2 * each, halves[0].route().position(halves[0].position()).x(), 0.6, "the rear part");
	}

	@Test
	void aSetRunsAsAnyTrainUntilItClosesUp() {
		Train set = Train.dispatch(network, formation("B", 2), calls(a, b, depot), SETTINGS);
		// it knows from the depot on which train it is to join
		set.coupleWith(java.util.UUID.randomUUID());
		double[] fastest = {0};
		until(set, () -> {
			fastest[0] = Math.max(fastest[0], set.speed());
			return set.phase() == Train.Phase.DOORS_OPEN;
		});
		assertTrue(fastest[0] > 10, "no faster than " + fastest[0]);
		until(set, () -> set.phase() == Train.Phase.RUNNING);
		double[] onward = {0};
		until(set, () -> {
			onward[0] = Math.max(onward[0], set.speed());
			return set.phase() == Train.Phase.DOORS_OPEN;
		});
		assertTrue(onward[0] > 10, "after a stop, no faster than " + onward[0]);
	}

	@Test
	void theWholeStandsWhereItBelongsAndTheRearCreepsUp() {
		Formation first = formation("A", 4);
		Formation second = formation("B", 2);
		Train front = Train.dispatch(network, first, calls(a, b, depot), SETTINGS);
		// short of two cars it stops forward by half their length
		front.stopBeyond(network, second.length() / 2);
		int[] crawled = {0};
		until(front, () -> {
			crawled[0] += front.speed() > 0 && front.speed() < 1 ? 1 : 0;
			return front.phase() == Train.Phase.DOORS_OPEN;
		});
		assertTrue(crawled[0] < 20 * 12, "crept for " + crawled[0] / 20 + " s");
		front.await(true);
		assertTrue(Double.isNaN(front.closesIn(0)), "no bell while the other half is wanted");
		Train rear = Train.dispatch(network, second, calls(a, b, depot), SETTINGS);
		assertTrue(Coupling.closeUp(rear, front));
		double[] fastestAtTheEnd = {0};
		int[] stoodShort = {0};
		until(rear, () -> {
			double gap = front.route().position(front.position()).x() - rear.route().position(rear.position()).x()
					- (first.length() + second.length()) / 2;
			if (gap < 1.8) {
				fastestAtTheEnd[0] = Math.max(fastestAtTheEnd[0], rear.speed());
			}
			// two metres short (and the 0.3 m the coupled cars keep), standing
			stoodShort[0] += rear.speed() == 0 && Math.abs(gap - 2.3) < 0.4 ? 1 : 0;
			return rear.phase() == Train.Phase.DOORS_OPEN;
		});
		assertTrue(fastestAtTheEnd[0] <= 0.75, "came up at " + fastestAtTheEnd[0]);
		assertTrue(stoodShort[0] >= 20 * 3 / 2, "stood for " + stoodShort[0] / 20.0 + " s");
		Train whole = Coupling.merge(network, front, rear, SETTINGS);
		assertEquals(400, whole.route().position(whole.position()).x(), 1);
	}
}
