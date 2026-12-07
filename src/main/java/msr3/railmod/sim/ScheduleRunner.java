package msr3.railmod.sim;

import msr3.railmod.RailMod;
import msr3.railmod.schedule.Departure;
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
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Sends formations out of their depots ahead of their departures (SPEC §8.2). */
public final class ScheduleRunner {
	/** A departure that is first noticed this long after its time is not run. */
	private static final double LATE_START = 60;

	private record Key(UUID departure, LocalDate date) {
	}

	private static final Set<Key> DONE = new HashSet<>();
	private static final Set<Key> WAITING = new HashSet<>();
	private static int ticks;

	private ScheduleRunner() {
	}

	public static void register() {
		ServerTickEvents.END_SERVER_TICK.register(server -> {
			if (++ticks % 20 == 0) {
				server.getAllLevels().forEach(ScheduleRunner::check);
			}
		});
		ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
			DONE.clear();
			WAITING.clear();
		});
	}

	/** Lets an added or changed departure be considered again. */
	static void forget(UUID departure) {
		DONE.removeIf(k -> k.departure().equals(departure));
		WAITING.removeIf(k -> k.departure().equals(departure));
	}

	private static void check(ServerLevel level) {
		NetworkData data = NetworkData.get(level);
		if (data.services().isEmpty()) {
			return;
		}
		ServiceTime clock = TrainManager.clock();
		ServiceTime.Now now = clock.at(Instant.now());
		double lead = RailMod.config().schedule.depotLeadMin * 60.0;

		record Due(Service service, Departure departure, int time) {
		}
		List<Due> due = new ArrayList<>();
		for (Service service : data.services().values()) {
			for (Departure departure : service.departures()) {
				int time = clock.normalize(departure.time());
				Key key = new Key(departure.id(), now.date());
				if (now.seconds() >= time - lead && !DONE.contains(key)) {
					if (now.seconds() > time + LATE_START && !WAITING.contains(key)) {
						DONE.add(key);
					} else {
						due.add(new Due(service, departure, time));
					}
				}
			}
		}
		// earliest first, so a formation takes its departures in order
		due.sort((a, b) -> Integer.compare(a.time(), b.time()));
		for (Due next : due) {
			Key key = new Key(next.departure().id(), now.date());
			Formation formation = data.formations().get(next.departure().formation());
			if (formation == null) {
				continue;
			}
			if (TrainManager.isOut(level, formation.id())) {
				WAITING.add(key);
				continue;
			}
			DONE.add(key);
			WAITING.remove(key);
			if (!start(level, data, next.service(), formation, next.time())) {
				RailMod.LOGGER.warn("Cannot run {} at {}: no route or platform", next.service().name(),
						ServiceTime.format(next.time()));
			}
		}
	}

	static boolean start(ServerLevel level, NetworkData data, Service service, Formation formation, int departure) {
		var entries = TimetableCalculator.calculate(data.network(), service.stops(), formation.length(),
				calculation());
		if (entries == null) {
			return false;
		}
		List<Train.Call> calls = new ArrayList<>();
		for (int i = 0; i < entries.size(); i++) {
			var entry = entries.get(i);
			// the terminus has no departure of its own: doors stay open for the dwell time
			double time = i == entries.size() - 1 ? Double.NaN : departure + entry.depart();
			calls.add(new Train.Call(entry.platform(), entry.via(), time));
		}
		calls.add(Train.Call.at(formation.depot()));
		Train train = Train.dispatch(data.network(), formation, calls, TrainManager.settings());
		if (train == null) {
			return false;
		}
		TrainManager.add(level, train);
		return true;
	}

	static TimetableCalculator.Settings calculation() {
		var config = RailMod.config();
		return new TimetableCalculator.Settings(config.schedule.defaultDwellSec, config.schedule.margin,
				config.sim.lateralAccel);
	}
}
