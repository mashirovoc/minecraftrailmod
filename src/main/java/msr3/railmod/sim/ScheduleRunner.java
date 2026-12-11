package msr3.railmod.sim;

import msr3.railmod.RailMod;
import msr3.railmod.schedule.Departure;
import msr3.railmod.schedule.Duty;
import msr3.railmod.schedule.Service;
import msr3.railmod.schedule.ServiceTime;
import msr3.railmod.track.NetworkData;
import msr3.railmod.vehicle.Formation;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.server.level.ServerLevel;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * Sends formations out for their blocks (SPEC §8.2). A block found already under way,
 * as after a restart, is played forward to where it should be now (§8.5).
 */
public final class ScheduleRunner {
	private record Key(UUID departure, LocalDate date) {
	}

	/** The trips a train that is out was given. */
	private record Active(LocalDate date, List<UUID> departures) {
	}

	private record Plan(UUID service, String model, int cars) {
	}

	private static final class Level {
		final Set<Key> done = new HashSet<>();
		/** Due while the formation was still out: these start late instead of being caught up. */
		final Set<Key> waiting = new HashSet<>();
		final Map<Plan, List<TimetableCalculator.Entry>> plans = new HashMap<>();
		final Map<UUID, Active> active = new HashMap<>();
		long revision = -1;
		boolean started;
	}

	private static final Map<ServerLevel, Level> LEVELS = new HashMap<>();
	private static int ticks;

	private ScheduleRunner() {
	}

	public static void register() {
		ServerTickEvents.END_SERVER_TICK.register(server -> {
			if (++ticks % 20 == 0) {
				server.getAllLevels().forEach(ScheduleRunner::check);
			}
		});
		ServerLifecycleEvents.SERVER_STOPPED.register(server -> LEVELS.clear());
	}

	/** Lets an added or reassigned departure be considered again. */
	static void forget(UUID departure) {
		for (Level level : LEVELS.values()) {
			level.done.removeIf(k -> k.departure().equals(departure));
			level.waiting.removeIf(k -> k.departure().equals(departure));
		}
	}

	private static void check(ServerLevel world) {
		NetworkData data = NetworkData.get(world);
		Level level = LEVELS.computeIfAbsent(world, w -> new Level());
		boolean startup = !level.started;
		level.started = true;
		if (data.services().isEmpty()) {
			return;
		}
		boolean changed = level.revision != data.revision();
		if (changed) {
			level.plans.clear();
			level.revision = data.revision();
		}
		ServiceTime clock = TrainManager.clock();
		ServiceTime.Now now = clock.at(Instant.now());
		for (Formation formation : data.formations().values()) {
			if (changed) {
				refresh(world, data, level, formation, clock);
			}
			run(world, data, level, formation, clock, now, startup);
		}
	}

	private static void run(ServerLevel world, NetworkData data, Level level, Formation formation, ServiceTime clock,
			ServiceTime.Now now, boolean startup) {
		var schedule = RailMod.config().schedule;
		var trips = trips(data, level, formation, clock,
				departure -> !level.done.contains(new Key(departure, now.date())));
		for (List<Duty.Trip> block : Duty.blocks(trips, schedule.stayOutMin * 60)) {
			Duty.Trip first = block.get(0);
			double start = first.time() - schedule.depotLeadMin * 60.0;
			if (now.seconds() < start) {
				break;
			}
			Key key = new Key(first.departure(), now.date());
			if (TrainManager.isOut(world, formation.id())) {
				level.waiting.add(key);
				break;
			}
			boolean late = level.waiting.remove(key);
			// after a restart, or once the first departure has passed, go to the planned position
			boolean catchUp = !late && (startup || now.seconds() >= first.time());

			List<Train.Call> calls = calls(data, level, formation, clock, now.date(), block);
			Formation running = formation;
			TrainManager.Split split = null;
			TrainManager.Join join = null;
			// the other half's duty, taken as done only once the coupled train is really out
			List<Duty.Trip> taken = List.of();
			Departure own = find(data, first.departure());
			Departure primary = own == null ? null : find(data, own.with());
			var shared = primary == null ? null : shared(data, primary, own);
			// the half that is carried from the start waits for the other's depot, unless that never comes
			if (!catchUp && shared != null && shared.split() && now.seconds() < clock.normalize(primary.time())
					&& data.formations().containsKey(primary.formation())) {
				break;
			}
			if (!catchUp) {
				// another departure that is carried from here and divides further on
				for (Departure other : departures(data)) {
					var how = other.with().equals(first.departure()) ? shared(data, own, other) : null;
					Formation second = data.formations().get(other.formation());
					if (how == null || !how.split() || second == null || second.id().equals(formation.id())
							|| TrainManager.isOut(world, second.id())) {
						continue;
					}
					var theirs = trips(data, level, second, clock, d -> !level.done.contains(new Key(d, now.date())));
					var block2 = Duty.blocks(theirs, schedule.stayOutMin * 60).stream()
							.filter(b -> b.get(0).departure().equals(other.id())).findFirst().orElse(null);
					if (block2 == null) {
						RailMod.LOGGER.warn("{} does not couple with {}: that departure is not a first one that can be run",
								second.name(), formation.name());
						continue;
					}
					List<Train.Call> behind = calls(data, level, second, clock, now.date(), block2);
					int at = Coupling.callAt(data.network(), calls, how.station(), how.platform(), Double.NEGATIVE_INFINITY);
					int from = Coupling.callAt(data.network(), behind, how.station(), how.platform(), Double.NEGATIVE_INFINITY);
					if (at < 0 || from < 0) {
						RailMod.LOGGER.warn("{} does not couple with {}: they do not both call at {}", second.name(), formation.name(),
								how.station());
						continue;
					}
					var cars = new ArrayList<>(formation.units());
					cars.addAll(second.units());
					running = new Formation(formation.id(), formation.name(), cars, formation.depot(), formation.sign());
					split = new TrainManager.Split(how.station(), how.platform(), formation, second,
							List.copyOf(calls.subList(at, calls.size())), List.copyOf(behind.subList(from, behind.size())));
					taken = block2;
					break;
				}
				// this duty ends a trip by coupling onto another train
				for (Duty.Trip trip : block) {
					Departure mine = find(data, trip.departure());
					Departure into = mine == null ? null : find(data, mine.with());
					var how = into == null ? null : shared(data, into, mine);
					if (how == null || how.split() || into.formation().equals(formation.id())) {
						continue;
					}
					int at = Coupling.callAt(data.network(), calls, how.station(), how.platform(),
							clock.epochSeconds(now.date(), trip.time()) - 1);
					if (at < 0) {
						continue;
					}
					List<Train.Call> shortened = new ArrayList<>(calls.subList(0, at + 1));
					shortened.add(calls.get(calls.size() - 1));
					calls = shortened;
					join = new TrainManager.Join(into.formation(), how.station(), how.platform(), at);
					break;
				}
			}
			// a set that is left and picked up on the way: whether the train has it with it now
			Formation set = null;
			boolean has = false;
			boolean any = false;
			for (Train.Call call : calls) {
				if (call.change() == null || data.formations().get(call.change().set()) == null) {
					continue;
				}
				if (!any) {
					set = data.formations().get(call.change().set());
					has = call.change().drop();
					any = true;
				}
				if (call.departure() <= TrainManager.now()) {
					has = !call.change().drop();
				}
			}
			if (has && set != null && split == null && join == null) {
				var cars = new ArrayList<>(set.units());
				cars.addAll(formation.units());
				running = new Formation(formation.id(), formation.name(), cars, formation.depot(), formation.sign());
			}
			Train train = Train.dispatch(data.network(), running, calls, TrainManager.settings());
			if (train == null && split != null) {
				// too long for the depot track, say: better two trains than none
				RailMod.LOGGER.warn("{} cannot leave coupled; running it alone", formation.name());
				split = null;
				taken = List.of();
				train = Train.dispatch(data.network(), formation, calls, TrainManager.settings());
			}
			if (train == null) {
				block.forEach(t -> level.done.add(new Key(t.departure(), now.date())));
				RailMod.LOGGER.warn("Cannot run {} from {}: no route from the depot", formation.name(),
						ServiceTime.format(first.time()));
				continue;
			}
			if (!catchUp && !TrainManager.canPlace(world, train)) {
				// another train is in the way: try again, then run late
				level.waiting.add(key);
				break;
			}
			block.forEach(t -> level.done.add(new Key(t.departure(), now.date())));
			taken.forEach(t -> level.done.add(new Key(t.departure(), now.date())));
			if (catchUp) {
				train.fastForward(data.network(), clock.epochSeconds(now.date(), start), TrainManager.now());
			}
			if (train.phase() != Train.Phase.DONE) {
				TrainManager.add(world, train, split, join);
				if (has && set != null && running.cars() > formation.cars()) {
					TrainManager.carry(world, formation.id(), set.id());
				}
				// a shortened duty is not to be replaced by the whole one when the timetable is edited
				if (join == null) {
					level.active.put(formation.id(),
							new Active(now.date(), block.stream().map(Duty.Trip::departure).toList()));
				}
				break;
			}
		}
	}

	private static List<Departure> departures(NetworkData data) {
		return data.services().values().stream().flatMap(s -> s.departures().stream()).toList();
	}

	private static Departure find(NetworkData data, UUID id) {
		return departures(data).stream().filter(d -> d.id().equals(id)).findFirst().orElse(null);
	}

	/** How 'second' runs coupled with 'first'; null if their routes do not allow it. */
	private static Coupling.Shared shared(NetworkData data, Departure first, Departure second) {
		Service a = null;
		Service b = null;
		for (Service service : data.services().values()) {
			a = service.departures().contains(first) ? service : a;
			b = service.departures().contains(second) ? service : b;
		}
		return a == null || b == null ? null : Coupling.shared(data.network(), a.stops(), b.stops());
	}

	/** Passes edits of the timetable on to a train that is already out. */
	private static void refresh(ServerLevel world, NetworkData data, Level level, Formation formation,
			ServiceTime clock) {
		Active active = level.active.get(formation.id());
		Train train = TrainManager.train(world, formation.id());
		if (active == null || train == null) {
			level.active.remove(formation.id());
			return;
		}
		var trips = trips(data, level, formation, clock, departure -> active.departures().contains(departure)
				|| !level.done.contains(new Key(departure, active.date())));
		for (List<Duty.Trip> block : Duty.blocks(trips, RailMod.config().schedule.stayOutMin * 60)) {
			if (!block.get(0).departure().equals(active.departures().get(0))) {
				continue;
			}
			if (train.replaceCalls(calls(data, level, formation, clock, active.date(), block))) {
				block.forEach(t -> level.done.add(new Key(t.departure(), active.date())));
				level.active.put(formation.id(),
						new Active(active.date(), block.stream().map(Duty.Trip::departure).toList()));
			}
		}
	}

	private static List<Duty.Trip> trips(NetworkData data, Level level, Formation formation, ServiceTime clock,
			Predicate<UUID> wanted) {
		List<Duty.Trip> trips = new ArrayList<>();
		for (Service service : data.services().values()) {
			for (Departure departure : service.departures()) {
				if (!departure.formation().equals(formation.id()) || !wanted.test(departure.id())) {
					continue;
				}
				var entries = plan(data, level, service, formation);
				if (entries == null) {
					continue;
				}
				int time = clock.normalize(departure.time());
				trips.add(new Duty.Trip(departure.id(), service.id(), time,
						time + DutyPlanner.duration(entries, departure.times())));
			}
		}
		return trips;
	}

	private static List<Train.Call> calls(NetworkData data, Level level, Formation formation, ServiceTime clock,
			LocalDate date, List<Duty.Trip> block) {
		List<DutyPlanner.Leg> legs = block.stream().map(t -> {
			Service service = data.services().get(t.service());
			var entries = plan(data, level, service, formation);
			var trip = departure(data, t);
			var state = trip.map(msr3.railmod.schedule.Departure::state).orElse(msr3.railmod.schedule.CarState.UNSET)
					.over(service.state());
			return new DutyPlanner.Leg(clock.epochSeconds(date, t.time()), entries,
					trip.map(msr3.railmod.schedule.Departure::times).orElse(List.of()),
					destination(data, formation, service, entries.get(entries.size() - 1).platform(), state));
		}).toList();
		List<Train.Call> calls = new ArrayList<>(DutyPlanner.calls(legs, formation.depot(), RailMod.config().schedule.minTurnaroundSec));
		for (int i = 0; i < block.size(); i++) {
			for (var stop : data.services().get(block.get(i).service()).stops()) {
				if (stop.change() == null) {
					continue;
				}
				for (int c = 0; c < calls.size(); c++) {
					if (calls.get(c).target().equals(stop.platform()) && !(calls.get(c).departure() < legs.get(i).departure())) {
						calls.set(c, calls.get(c).with(stop.change()));
						break;
					}
				}
			}
		}
		return calls;
	}

	/**
	 * Where neither the trip, the route nor the formation names a destination sign, takes the vehicle's sign for
	 * this type and terminus, if it has one.
	 */
	private static msr3.railmod.schedule.CarState destination(NetworkData data, Formation formation, Service service,
			UUID terminus, msr3.railmod.schedule.CarState state) {
		var vehicle = msr3.railmod.rtm.RtmPacks.vehicles().get(formation.units().get(0).model());
		if (state.sign() >= 0 || formation.sign() > 0 || vehicle == null
				|| !(data.network().marker(terminus) instanceof msr3.railmod.track.StationMarker station)) {
			return state;
		}
		int sign = msr3.railmod.rtm.SignChooser.choose(vehicle.rollsign().names(), service.type(), station.station());
		return sign < 0 || sign > 255 ? state
				: new msr3.railmod.schedule.CarState(state.lights(), state.pantograph(), sign);
	}

	/** Calculated times, cached until the network or the schedule changes. */
	private static List<TimetableCalculator.Entry> plan(NetworkData data, Level level, Service service,
			Formation formation) {
		return level.plans.computeIfAbsent(new Plan(service.id(), formation.head(), formation.cars()),
				k -> TimetableCalculator.calculate(data.network(), service.stops(), formation.length(), formation.spec(),
						calculation()));
	}

	private static java.util.Optional<msr3.railmod.schedule.Departure> departure(NetworkData data, Duty.Trip trip) {
		return data.services().get(trip.service()).departures().stream().filter(d -> d.id().equals(trip.departure()))
				.findFirst();
	}

	public static TimetableCalculator.Settings calculation() {
		var config = RailMod.config();
		return new TimetableCalculator.Settings(config.schedule.defaultDwellSec, config.schedule.margin,
				config.sim.lateralAccel);
	}
}
