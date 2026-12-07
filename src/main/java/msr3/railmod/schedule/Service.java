package msr3.railmod.schedule;

import java.util.List;
import java.util.UUID;

/** A route trains run, with its stopping pattern, type and timetable. */
public record Service(UUID id, int version, String name, String type, int typeColor, List<Stop> stops,
		List<Departure> departures) {
	public static final int MAX_STOPS = 40;
	public static final int MAX_DEPARTURES = 500;

	public Service withDepartures(List<Departure> next) {
		return new Service(id, version, name, type, typeColor, stops, List.copyOf(next));
	}
}
