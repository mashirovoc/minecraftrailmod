package msr3.railmod.schedule;

import java.util.List;
import java.util.UUID;

/** A route trains run, with its stopping pattern, type and timetable. */
public record Service(UUID id, int version, String name, String type, int typeColor, List<Stop> stops,
		List<Departure> departures, UUID line, CarState state) {
	/** No line: the route stands by itself. */
	public static final UUID NO_LINE = new UUID(0, 0);

	public Service(UUID id, int version, String name, String type, int typeColor, List<Stop> stops,
			List<Departure> departures) {
		this(id, version, name, type, typeColor, stops, departures, NO_LINE, CarState.UNSET);
	}

	public static final int MAX_STOPS = 40;
	public static final int MAX_DEPARTURES = 500;

	public Service withDepartures(List<Departure> next) {
		return new Service(id, version, name, type, typeColor, stops, List.copyOf(next), line, state);
	}

	public Service withLine(UUID next) {
		return new Service(id, version + 1, name, type, typeColor, stops, departures, next, state);
	}
}
