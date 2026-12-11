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
	void aTrainDividesIntoTwoStandingEndToEnd() {
		Formation first = formation("A", 4);
		Formation second = formation("B", 2);
		var cars = new java.util.ArrayList<>(first.units());
		cars.addAll(second.units());
		Formation whole = new Formation(first.id(), "A", cars, depot, 0);
		Train train = Train.dispatch(network, whole, calls(a, b, depot), SETTINGS);
		until(train, () -> train.phase() == Train.Phase.DOORS_OPEN);
		Train[] halves = Coupling.split(network, train, 4, first, calls(a, b, depot), second, calls(a, c, depot), SETTINGS);
		assertNotNull(halves);
		assertEquals(4, halves[0].formation().cars());
		assertEquals(second.id(), halves[1].formation().id());
		double apart = halves[0].carPose(0)[0].x() - halves[1].carPose(0)[0].x();
		// first car to first car: the length of the front half
		assertEquals(first.length(), apart, 0.5);
		for (Train half : halves) {
			until(half, () -> half.phase() == Train.Phase.RUNNING);
		}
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
		until(rear, () -> {
			double gap = front.route().position(front.position()).x() - rear.route().position(rear.position()).x()
					- (first.length() + second.length()) / 2;
			if (gap < 10) {
				fastestAtTheEnd[0] = Math.max(fastestAtTheEnd[0], rear.speed());
			}
			return rear.phase() == Train.Phase.DOORS_OPEN;
		});
		assertTrue(fastestAtTheEnd[0] <= 1.3, "came up at " + fastestAtTheEnd[0]);
		Train whole = Coupling.merge(network, front, rear, SETTINGS);
		assertEquals(400, whole.route().position(whole.position()).x(), 1);
	}
}
