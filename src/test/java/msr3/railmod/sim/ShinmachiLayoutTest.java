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

/** Runs the demo timetable for an hour and a half with signals: no train overlaps or sticks, and both expresses overtake. */
class ShinmachiLayoutTest {
	@Test
	void keepsTimeAndNeverOverlaps() throws TrackException {
		TrackNetwork network = new TrackNetwork();
		Map<UUID, Formation> formations = new LinkedHashMap<>();
		Map<UUID, Line> lines = new LinkedHashMap<>();
		Map<UUID, Service> services = new LinkedHashMap<>();
		ShinmachiLayout.build(network, formations, lines, services, new Vec(0, 0, 0.5), UUID.randomUUID(), "", false);
		var settings = new TimetableCalculator.Settings(20, 0.05, 1.0);
		ShinmachiLayout.timetable(network, formations, services, 400, 5800, settings);

		Map<UUID, List<DutyPlanner.Leg>> duties = new LinkedHashMap<>();
		for (Formation formation : formations.values()) {
			List<DutyPlanner.Leg> legs = new ArrayList<>();
			if (formation.name().equals("増結4両")) {
				duties.put(formation.id(), legs);
				continue;
			}
			for (Service service : services.values()) {
				var entries = TimetableCalculator.calculate(network, service.stops(), formation.length(),
						formation.spec(), settings);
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
		Map<String, Double> was = new HashMap<>();
		Map<UUID, Integer> still = new HashMap<>();
		int longest = 0;
		List<String> overtakes = new ArrayList<>();
		for (int step = 0; step < 20 * 5400; step++) {
			double now = step / 20.0;
			for (Formation formation : formations.values()) {
				var legs = duties.get(formation.id());
				if (!legs.isEmpty() && !running.containsKey(formation.id()) && now >= legs.get(0).departure() - 300) {
					var calls = DutyPlanner.calls(legs, formation.depot(), 120);
					Train made = Train.dispatch(network, formation, calls, new Train.Settings(20, 10, 1.0));
					if (made == null) {
						StringBuilder which = new StringBuilder(formation.name() + " calls:");
						for (var call : calls) {
							var m = network.marker(call.target());
							which.append(" ").append(m instanceof msr3.railmod.track.StationMarker x ? x.station() + x.platform() : m.getClass().getSimpleName());
						}
						throw new AssertionError(which.toString());
					}
					running.put(formation.id(), made);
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
				if (train.phase() == Train.Phase.HALTED) {
					throw new AssertionError(formations.get(entry.getKey()).name() + " halted at t=" + Math.round(now) + " after call " + train.reached() + " x=" + Math.round(train.carPose(0)[0].x()) + " z=" + Math.round(train.carPose(0)[0].z()));
				}
			}
			if (step % 20 != 0 || running.isEmpty()) {
				continue;
			}
			// an express getting ahead of a local going the same way, near a four-track station
			for (var fast : running.entrySet()) {
				String kind = formations.get(fast.getKey()).name().substring(0, 2);
				if (kind.equals("普通")) {
					continue;
				}
				for (var slow : running.entrySet()) {
					if (!formations.get(slow.getKey()).name().startsWith("普通")) {
						continue;
					}
					Vec e = fast.getValue().carPose(1)[0];
					Vec p = slow.getValue().carPose(1)[0];
					boolean east = e.z() < 8;
					String key = fast.getKey() + "/" + slow.getKey() + east;
					int station = Math.abs(p.x() - 1000) < 250 ? 1 : Math.abs(p.x() - 2100) < 250 ? 2 : 0;
					if (station == 0 || (p.z() < 8) != east || Math.abs(e.x() - p.x()) > 400) {
						was.remove(key);
						continue;
					}
					double ahead = (e.x() - p.x()) * (east ? 1 : -1);
					Double last = was.put(key, ahead);
					if (last != null && last < 0 && ahead >= 0) {
						overtakes.add(kind + (east ? "下り" : "上り") + (station == 1 ? "青物" : "新町"));
					}
				}
			}
			for (var t : running.entrySet()) {
				int stood = t.getValue().speed() < 0.5 ? still.merge(t.getKey(), 1, Integer::sum) : 0;
				if (stood == 0) {
					still.put(t.getKey(), 0);
				}
				longest = Math.max(longest, stood);
			}
			// no two trains on the same piece of track
			var occupants = running.values().stream().map(Train::occupant).toList();
			for (int i = 0; i < occupants.size(); i++) {
				if (SignalSystem.overlaps(network, occupants.get(i), occupants.subList(i + 1, occupants.size()))) {
					overlaps++;
				}
			}
		}
		System.out.println("SHIN worst delay " + worst + " s, overlaps " + overlaps + ", formations " + formations.size());
		for (Service s : services.values()) {
			System.out.println("SHIN " + s.name() + " " + s.departures().stream().limit(3).map(x -> x.time()).toList());
		}
		for (var train : running.entrySet()) {
		}
		System.out.println("SHIN overtakes " + overtakes);
		System.out.println("SHIN longest stand " + longest);
		assertTrue(longest < ShinmachiLayout.EVERY, "a train stood " + longest + " s");
		assertEquals(0, overlaps);
		for (String wanted : List.of("特急下り青物", "特急上り青物", "快特下り新町", "快特上り新町")) {
			assertTrue(overtakes.contains(wanted), wanted + " is missing: " + overtakes);
		}
		assertTrue(worst < 90, "delay " + worst);
	}

	@Test
	void theFourCarsHaveRoutesOfTheirOwnToTheSidingAndBackToShinmachi() throws TrackException {
		TrackNetwork network = new TrackNetwork();
		Map<UUID, Formation> formations = new LinkedHashMap<>();
		Map<UUID, Service> services = new LinkedHashMap<>();
		ShinmachiLayout.build(network, formations, new LinkedHashMap<>(), services, new Vec(0, 0, 0.5), UUID.randomUUID(),
				"", false);
		Formation set = formations.values().stream().filter(f -> f.name().equals("増結4両")).findFirst().orElseThrow();
		var settings = new Train.Settings(20, 10, 1.0);
		Service away = services.values().stream().filter(s -> s.name().equals(ShinmachiLayout.SET_AWAY)).findFirst().orElseThrow();
		Service back = services.values().stream().filter(s -> s.name().equals(ShinmachiLayout.SET_BACK)).findFirst().orElseThrow();
		var shinmachiDown = (msr3.railmod.track.StationMarker) network.marker(away.stops().get(1).platform());
		var yard = away.stops().get(2).platform();
		// leaving: from the platform, by its own calls, to the siding and its depot
		var centre = new RoutePoint(shinmachiDown.segment(), shinmachiDown.s() - set.length() / 2, true);
		Train left = Train.standing(network, set, List.of(Train.Call.at(shinmachiDown.id()), Train.Call.at(yard), Train.Call.at(set.depot())),
				centre, settings);
		org.junit.jupiter.api.Assertions.assertNotNull(left);
		for (int i = 0; i < 20 * 300 && left.phase() != Train.Phase.DONE; i++) {
			left.tick(network, 0.05, 0);
		}
		assertEquals(Train.Phase.DONE, left.phase());
		// coming: from the depot to the siding stop, and from there to Shinmachi
		Train coming = Train.dispatch(network, set, List.of(Train.Call.at(yard), Train.Call.at(back.stops().get(1).platform()),
				Train.Call.at(set.depot())), settings);
		org.junit.jupiter.api.Assertions.assertNotNull(coming);
		int arrivals = 0;
		for (int i = 0; i < 20 * 600 && arrivals < 2; i++) {
			Train.Phase before = coming.phase();
			coming.tick(network, 0.05, 0);
			if (before != Train.Phase.DOORS_OPEN && coming.phase() == Train.Phase.DOORS_OPEN) {
				arrivals++;
			}
		}
		assertEquals(2, arrivals);
	}
}
