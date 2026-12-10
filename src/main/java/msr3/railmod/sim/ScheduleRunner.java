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

			Train train = Train.dispatch(data.network(), formation,
					calls(data, level, formation, clock, now.date(), block), TrainManager.settings());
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
			if (catchUp) {
				train.fastForward(data.network(), clock.epochSeconds(now.date(), start), TrainManager.now());
			}
			if (train.phase() != Train.Phase.DONE) {
				TrainManager.add(world, train);
				level.active.put(formation.id(),
						new Active(now.date(), block.stream().map(Duty.Trip::departure).toList()));
				break;
			}
		}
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
		return DutyPlanner.calls(legs, formation.depot(), RailMod.config().schedule.minTurnaroundSec);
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
