package msr3.railmod.sim;

import msr3.railmod.schedule.Line;
import msr3.railmod.schedule.Service;
import msr3.railmod.track.TrackException;
import msr3.railmod.track.TrackNetwork;
import msr3.railmod.track.Vec;
import msr3.railmod.vehicle.Formation;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** The main line demo's trains run through without the game, much faster than real time. */
final class HonsenSim {
	private static final TimetableCalculator.Settings SETTINGS = new TimetableCalculator.Settings(20, 0.05, 1.0);

	final TrackNetwork network = new TrackNetwork();
	private final Map<String, UUID> marks;

	/** How it went: how late trains were leaving (the worst, and all the lateness added up), and what went wrong. */
	record Result(double worst, double total, int departures, int overlaps, int longest, String trouble, int crawl) {
		/** Less is better. */
		double score() {
			return trouble != null ? 1e9 : overlaps * 1e6 + total / Math.max(1, departures) * 20 + worst;
		}

		@Override
		public String toString() {
			return "crawling " + crawl + " s, worst " + Math.round(worst) + " s, mean " + Math.round(total / Math.max(1, departures)) + " s, departures "
					+ departures + ", overlaps " + overlaps + ", longest stand " + longest + " s"
					+ (trouble == null ? "" : ", " + trouble);
		}
	}

	HonsenSim() {
		try {
			marks = HonsenLayout.build(network, new Vec(0, 0, 0.5), UUID.randomUUID(), "");
		} catch (TrackException e) {
			throw new IllegalStateException(e);
		}
	}

	/** Where lateness is gathered, when someone is asking: place to seconds. */
	java.util.Map<String, Double> where;

	/** Runs the plan for 'seconds' of the trains' time, in steps of 'step' seconds. */
	Result run(HonsenTimetable.Plan plan, int seconds, double step) {
		return run(plan, seconds, step, Double.POSITIVE_INFINITY);
	}

	/** The same, given up as soon as a train is later than 'give': a search has no use for the rest of a bad plan. */
	Result run(HonsenTimetable.Plan plan, int seconds, double step, double give) {
		Map<UUID, Formation> formations = new LinkedHashMap<>();
		Map<UUID, Line> lines = new LinkedHashMap<>();
		Map<UUID, Service> services = new LinkedHashMap<>();
		HonsenTimetable.write(plan, network, marks, formations, lines, services, false, 400, 400 + seconds, SETTINGS);

		Map<UUID, List<Train.Call>> duties = new LinkedHashMap<>();
		Map<UUID, Double> starts = new HashMap<>();
		Map<Service, List<TimetableCalculator.Entry>> times = new HashMap<>();
		for (Formation formation : formations.values()) {
			List<DutyPlanner.Leg> legs = new ArrayList<>();
			for (Service service : services.values()) {
				for (var departure : service.departures()) {
					if (departure.formation().equals(formation.id())) {
						var entries = times.computeIfAbsent(service,
								s -> TimetableCalculator.calculate(network, s.stops(), formation.length(), formation.spec(), SETTINGS));
						legs.add(new DutyPlanner.Leg(departure.time(), entries));
					}
				}
			}
			if (legs.isEmpty()) {
				continue;
			}
			legs.sort(Comparator.comparingDouble(DutyPlanner.Leg::departure));
			duties.put(formation.id(), DutyPlanner.calls(legs, formation.depot(), 30));
			starts.put(formation.id(), legs.get(0).departure());
		}

		Map<UUID, Train> running = new LinkedHashMap<>();
		SignalSystem signals = new SignalSystem();
		double[] speeds = {0, 25 / 3.6, 45 / 3.6, 75 / 3.6};
		double worst = 0;
		double total = 0;
		int departures = 0;
		int overlaps = 0;
		int longest = 0;
		// seconds spent creeping along between stations, held by the signals of a train in front
		int crawl = 0;
		Map<UUID, Double> stood = new HashMap<>();
		Map<UUID, Double> lastLate = new HashMap<>();
		int second = (int) Math.round(1 / step);
		for (int i = 0; i < seconds * second; i++) {
			double now = i * step;
			if (i % second == 0) {
				for (var entry : duties.entrySet()) {
					if (!running.containsKey(entry.getKey()) && now >= starts.get(entry.getKey()) - 300) {
						Train made = Train.dispatch(network, formations.get(entry.getKey()), entry.getValue(),
								new Train.Settings(20, 10, 1.0));
						if (made == null) {
							return new Result(0, 0, 0, 0, 0, "no way from the depot", 0);
						}
						// a depot shared by several lets one out at a time, as in the game
						var others = running.values().stream().map(Train::occupant).toList();
						if (!SignalSystem.overlaps(network, made.occupant(), others)) {
							running.put(entry.getKey(), made);
						}
					}
				}
			}
			var authorities = signals.update(network, running.values().stream().map(Train::occupant).toList());
			for (var entry : running.entrySet()) {
				Train train = entry.getValue();
				train.signal(authorities.get(entry.getKey()), speeds);
				var was = train.phase();
				train.tick(network, step, now);
				if (train.phase() == Train.Phase.HALTED) {
					return new Result(0, 0, 0, 0, 0, "a train came to a halt at t=" + Math.round(now), 0);
				}
				if (was == Train.Phase.DOORS_CLOSING && train.phase() == Train.Phase.RUNNING) {
					double late = Math.max(0, train.delay() - 15);
					worst = Math.max(worst, late);
					total += late;
					if (late > give) {
						return new Result(late, total, departures + 1, 0, 0, "given up", crawl);
					}
					departures++;
					if (where != null && network.marker(train.currentStop()) instanceof msr3.railmod.track.StationMarker next) {
						double before = lastLate.getOrDefault(entry.getKey(), 0.0);
						if (train.delay() - before > 10) {
							var p = train.carPose(0)[0];
							where.merge(formations.get(entry.getKey()).name().substring(0, 2) + " x" + Math.round(p.x() / 100) * 100 + "z" + Math.round(p.z()) + " →" + next.station() + next.platform(), train.delay() - before, Double::sum);
						}
						lastLate.put(entry.getKey(), train.delay());
					}
				}
			}
			if (i % second != 0) {
				continue;
			}
			for (var t : running.entrySet()) {
				Train going = t.getValue();
				if (going.phase() == Train.Phase.RUNNING && going.speed() < 30 / 3.6 && going.distanceToStop() > 400) {
					crawl++;
				}
				// standing out on the line, not at a platform: waiting for the way to be clear
				double still = t.getValue().speed() < 0.5 && t.getValue().phase() == Train.Phase.RUNNING
						? stood.merge(t.getKey(), 1.0, Double::sum) : 0;
				if (still == 0) {
					stood.put(t.getKey(), 0.0);
				}
				longest = Math.max(longest, (int) still);
			}
			if (longest > 600) {
				return new Result(0, 0, 0, 0, longest, "a train stood " + longest + " s on the line", 0);
			}
			if (i % (second * 2) == 0) {
				var occupants = running.values().stream().map(Train::occupant).toList();
				for (int a = 0; a < occupants.size(); a++) {
					if (SignalSystem.overlaps(network, occupants.get(a), occupants.subList(a + 1, occupants.size()))) {
						overlaps++;
					}
				}
			}
		}
		return new Result(worst, total, departures, overlaps, longest, null, crawl);
	}
}
