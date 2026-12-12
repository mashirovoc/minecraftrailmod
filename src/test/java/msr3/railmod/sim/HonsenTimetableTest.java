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

/** The main line demo's trains, run for an hour and a half. */
class HonsenTimetableTest {
	@Test
	void theTrainsRunWithoutGettingStuckOrOverlapping() throws TrackException {
		TrackNetwork network = new TrackNetwork();
		Map<String, UUID> marks = HonsenLayout.build(network, new Vec(0, 0, 0.5), UUID.randomUUID(), "");
		Map<UUID, Formation> formations = new LinkedHashMap<>();
		Map<UUID, Line> lines = new LinkedHashMap<>();
		Map<UUID, Service> services = new LinkedHashMap<>();
		var settings = new TimetableCalculator.Settings(20, 0.05, 1.0);
		int every = HonsenTimetable.write(network, marks, formations, lines, services, false, 400, 5800, settings);
		System.out.println("HON every " + every + " formations " + formations.size() + " services " + services.values().stream().map(Service::name).sorted().toList());

		Map<UUID, List<DutyPlanner.Leg>> duties = new LinkedHashMap<>();
		for (Formation formation : formations.values()) {
			List<DutyPlanner.Leg> legs = new ArrayList<>();
			for (Service service : services.values()) {
				var entries = TimetableCalculator.calculate(network, service.stops(), formation.length(), formation.spec(),
						settings);
				service.departures().stream().filter(d -> d.formation().equals(formation.id()))
						.forEach(d -> legs.add(new DutyPlanner.Leg(d.time(), entries)));
			}
			legs.sort(Comparator.comparingDouble(DutyPlanner.Leg::departure));
			duties.put(formation.id(), legs);
		}
		Map<UUID, Train> running = new LinkedHashMap<>();
		SignalSystem signals = new SignalSystem();
		double[] speeds = {0, 25 / 3.6, 45 / 3.6, 75 / 3.6};
		double worst = 0;
		int overlaps = 0;
		Map<UUID, Integer> still = new HashMap<>();
		int longest = 0;
		String longestWho = "";
		for (int step = 0; step < 20 * 5400; step++) {
			double now = step / 20.0;
			for (Formation formation : formations.values()) {
				var legs = duties.get(formation.id());
				if (!legs.isEmpty() && !running.containsKey(formation.id()) && now >= legs.get(0).departure() - 300) {
					var calls = DutyPlanner.calls(legs, formation.depot(), 30);
					Train made = Train.dispatch(network, formation, calls, new Train.Settings(20, 10, 1.0));
					if (made == null) {
						throw new AssertionError("no way from the depot for " + formation.name());
					}
					// a depot shared by several lets one out at a time, as in the game
					var others = running.values().stream().map(Train::occupant).toList();
					if (!SignalSystem.overlaps(network, made.occupant(), others)) {
						running.put(formation.id(), made);
					}
				}
			}
			var authorities = signals.update(network, running.values().stream().map(Train::occupant).toList());
			for (var entry : running.entrySet()) {
				Train train = entry.getValue();
				train.signal(authorities.get(entry.getKey()), speeds);
				train.tick(network, 0.05, now);
				worst = Math.max(worst, train.delay());
				if (train.phase() == Train.Phase.HALTED) {
					var at = train.carPose(0)[0];
					throw new AssertionError(formations.get(entry.getKey()).name() + " halted at t=" + Math.round(now)
							+ " after call " + train.reached() + " x=" + Math.round(at.x()) + " z=" + Math.round(at.z()));
				}
			}
			if (step % 20 != 0) {
				continue;
			}
			for (var t : running.entrySet()) {
				int stood = t.getValue().speed() < 0.5 && t.getValue().phase() != Train.Phase.DONE
						? still.merge(t.getKey(), 1, Integer::sum) : 0;
				if (stood == 0) {
					still.put(t.getKey(), 0);
				}
				if (stood > longest) {
					longest = stood;
					var at = t.getValue().carPose(0)[0];
					longestWho = formations.get(t.getKey()).name() + " t=" + Math.round(now) + " x=" + Math.round(at.x()) + " z=" + Math.round(at.z());
				}
			}
			var occupants = running.values().stream().map(Train::occupant).toList();
			for (int i = 0; i < occupants.size(); i++) {
				if (SignalSystem.overlaps(network, occupants.get(i), occupants.subList(i + 1, occupants.size()))) {
					overlaps++;
				}
			}
		}
		System.out.println("HON worst delay " + Math.round(worst) + " s, longest stand " + longest + " (" + longestWho
				+ "), overlaps " + overlaps);
		assertTrue(longest < every, "a train stood " + longest + " s: " + longestWho);
		assertEquals(0, overlaps);
		assertTrue(worst < 180, "delay " + worst);
	}
}
