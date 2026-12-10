package msr3.railmod.sim;

import msr3.railmod.schedule.CarState;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Turns the trips of a block into the list of calls a train works through. */
public final class DutyPlanner {
	/** departure is epoch seconds; entries come from the timetable calculation. */
	public record Leg(double departure, List<TimetableCalculator.Entry> entries, List<Integer> times, CarState state) {
		public Leg(double departure, List<TimetableCalculator.Entry> entries) {
			this(departure, entries, List.of(), CarState.UNSET);
		}

		public Leg(double departure, List<TimetableCalculator.Entry> entries, List<Integer> times) {
			this(departure, entries, times, CarState.UNSET);
		}
	}

	/** How long after departing a stop is left: as set by hand, or else as the running times give. */
	public static int leaves(List<TimetableCalculator.Entry> entries, List<Integer> times, int i) {
		return i < times.size() && times.get(i) >= 0 ? times.get(i) : entries.get(i).depart();
	}

	/** How long the trip takes: stops held back by hand push the arrival back with them. */
	public static int duration(List<TimetableCalculator.Entry> entries, List<Integer> times) {
		int late = 0;
		for (int i = 1; i + 1 < entries.size(); i++) {
			late = Math.max(late, leaves(entries, times, i) - entries.get(i).depart());
		}
		return entries.get(entries.size() - 1).arrive() + late;
	}

	private DutyPlanner() {
	}

	public static List<Train.Call> calls(List<Leg> legs, UUID depot, double minTurnaround) {
		List<Train.Call> calls = new ArrayList<>();
		for (Leg leg : legs) {
			var entries = leg.entries();
			for (int i = 0; i < entries.size(); i++) {
				var entry = entries.get(i);
				// the terminus has no departure of its own
				double time = i == entries.size() - 1 ? Double.NaN : leg.departure() + leaves(entries, leg.times(), i);
				Train.Call last = calls.isEmpty() ? null : calls.get(calls.size() - 1);
				if (i == 0 && last != null && last.target().equals(entry.platform())) {
					// turning back at the same platform: stay and leave at the next trip's time
					calls.set(calls.size() - 1, new Train.Call(last.target(), last.via(), time, minTurnaround, leg.state()));
				} else {
					calls.add(new Train.Call(entry.platform(), entry.via(), time, Double.NaN, leg.state()));
				}
			}
		}
		calls.add(Train.Call.at(depot));
		return calls;
	}
}
