package msr3.railmod.schedule;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** The three ways of adding departures (SPEC §7.2). */
public final class Timetable {
	private Timetable() {
	}

	public static List<Departure> repeat(int from, int to, int interval, UUID formation) {
		List<Departure> result = new ArrayList<>();
		if (interval <= 0) {
			return result;
		}
		for (int t = from; t <= to && result.size() < Service.MAX_DEPARTURES; t += interval) {
			result.add(new Departure(UUID.randomUUID(), t, formation));
		}
		return result;
	}

	public static List<Departure> shifted(List<Departure> source, int offset, UUID formation) {
		return source.stream()
				.filter(d -> d.time() + offset >= 0 && d.time() + offset < 48 * 3600)
				.map(d -> new Departure(UUID.randomUUID(), d.time() + offset, formation, d.times(), d.state()))
				.toList();
	}

	/** Sorted by time, without two departures of the same formation at the same time. */
	public static List<Departure> merge(List<Departure> existing, List<Departure> added) {
		List<Departure> result = new ArrayList<>(existing);
		for (Departure departure : added) {
			if (result.size() < Service.MAX_DEPARTURES && result.stream()
					.noneMatch(d -> d.time() == departure.time() && d.formation().equals(departure.formation()))) {
				result.add(departure);
			}
		}
		result.sort((a, b) -> Integer.compare(a.time(), b.time()));
		return result;
	}
}
