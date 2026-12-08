package msr3.railmod.sim;

import msr3.railmod.schedule.Line;
import msr3.railmod.schedule.Service;
import msr3.railmod.track.TrackException;
import msr3.railmod.track.TrackNetwork;
import msr3.railmod.track.Vec;
import msr3.railmod.vehicle.Formation;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Runs the demo timetable for an hour and a half with signals, the way the server does. */
class KeikyuLayoutTest {
	@Test
	void keepsTimeNeverOverlapsAndTheExpressOvertakesBothWays() throws TrackException {
		TrackNetwork network = new TrackNetwork();
		Map<UUID, Formation> formations = new LinkedHashMap<>();
		Map<UUID, Line> lines = new LinkedHashMap<>();
		Map<UUID, Service> services = new LinkedHashMap<>();
		KeikyuLayout.build(network, formations, lines, services, new Vec(0, 0, 0.5), UUID.randomUUID(), "", false);
		var settings = new TimetableCalculator.Settings(20, 0.05, 1.0);
		KeikyuLayout.timetable(network, formations, services, 400, 5800, settings);

		Map<UUID, List<DutyPlanner.Leg>> duties = new LinkedHashMap<>();
		for (Formation formation : formations.values()) {
			List<DutyPlanner.Leg> legs = new ArrayList<>();
			for (Service service : services.values()) {
				var entries = TimetableCalculator.calculate(network, service.stops(), formation.length(),
						formation.spec(), settings);
				service.departures().stream().filter(d -> d.formation().equals(formation.id()))
						.forEach(d -> legs.add(new DutyPlanner.Leg(d.time(), entries)));
			}
			legs.sort(Comparator.comparingDouble(DutyPlanner.Leg::departure));
			duties.put(formation.id(), legs);
		}
		UUID express = formations.values().stream().filter(f -> f.name().equals("2100形")).findFirst().orElseThrow().id();

		Map<UUID, Train> running = new LinkedHashMap<>();
		SignalSystem signals = new SignalSystem();
		double[] speeds = {0, 25 / 3.6, 45 / 3.6, 75 / 3.6};
		double worst = 0;
		int overlaps = 0;
		Map<String, Double> was = new HashMap<>();
		List<String> overtakes = new ArrayList<>();
		for (int step = 0; step < 20 * 5400; step++) {
			double now = step / 20.0;
			for (Formation formation : formations.values()) {
				var legs = duties.get(formation.id());
				if (!running.containsKey(formation.id()) && now >= legs.get(0).departure() - 300) {
					running.put(formation.id(), Train.dispatch(network, formation,
							DutyPlanner.calls(legs, formation.depot(), 120), new Train.Settings(20, 10, 1.0)));
				}
			}
			var authorities = signals.update(network, running.values().stream().map(Train::occupant).toList());
			for (var entry : running.entrySet()) {
				Train train = entry.getValue();
				train.signal(authorities.get(entry.getKey()), speeds);
				double before = train.delay();
				train.tick(network, 0.05, now);
				if (train.delay() != before && train.delay() > 20) {
					System.out.println("late " + formations.get(entry.getKey()).name() + " " + Math.round(train.delay())
							+ "s at t=" + Math.round(now) + " x=" + Math.round(train.carPose(0)[0].x()));
				}
				worst = Math.max(worst, train.delay());
			}
			if (step % 20 != 0 || !running.containsKey(express)) {
				continue;
			}
			// no two trains on the same piece of track
			var occupants = running.values().stream().map(Train::occupant).toList();
			for (int i = 0; i < occupants.size(); i++) {
				if (SignalSystem.overlaps(network, occupants.get(i), occupants.subList(i + 1, occupants.size()))) {
					overlaps++;
				}
			}
			// the express getting ahead of a local that is on the same side of the line
			Vec e = running.get(express).carPose(1)[0];
			for (var entry : running.entrySet()) {
				if (entry.getKey().equals(express)) {
					continue;
				}
				Vec p = entry.getValue().carPose(1)[0];
				boolean east = e.z() < 8;
				boolean atYokohama = Math.abs(e.x() - 3110) < 400 && Math.abs(p.x() - 3110) < 400 && (p.z() < 8) == east;
				String key = entry.getKey() + (east ? "down" : "up");
				if (!atYokohama) {
					was.remove(key);
					continue;
				}
				double ahead = (e.x() - p.x()) * (east ? 1 : -1);
				Double last = was.put(key, ahead);
				if (last != null && last < 0 && ahead >= 0) {
					overtakes.add((east ? "down " : "up ") + Math.round(now));
				}
			}
		}
		System.out.println("worst delay " + worst + " s, overlaps " + overlaps + ", overtakes " + overtakes);
		for (Service s : services.values()) {
			System.out.println(s.name() + " " + s.departures().stream().limit(3).map(d -> d.time()).toList());
		}
		assertEquals(0, overlaps);
		assertTrue(worst < 30, "delay " + worst);
		assertTrue(overtakes.stream().filter(o -> o.startsWith("down")).count() >= 3, "down " + overtakes);
		assertTrue(overtakes.stream().filter(o -> o.startsWith("up")).count() >= 3, "up " + overtakes);
	}
}
