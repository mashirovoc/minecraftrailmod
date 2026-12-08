package msr3.railmod.sim;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Turns the trips of a block into the list of calls a train works through. */
public final class DutyPlanner {
	/** departure is epoch seconds; entries come from the timetable calculation. */
	public record Leg(double departure, List<TimetableCalculator.Entry> entries) {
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
				double time = i == entries.size() - 1 ? Double.NaN : leg.departure() + entry.depart();
				Train.Call last = calls.isEmpty() ? null : calls.get(calls.size() - 1);
				if (i == 0 && last != null && last.target().equals(entry.platform())) {
					// turning back at the same platform: stay and leave at the next trip's time
					calls.set(calls.size() - 1, new Train.Call(last.target(), last.via(), time, minTurnaround));
				} else {
					calls.add(new Train.Call(entry.platform(), entry.via(), time));
				}
			}
		}
		calls.add(Train.Call.at(depot));
		return calls;
	}
}
