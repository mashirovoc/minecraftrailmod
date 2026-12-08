package msr3.railmod.schedule;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Real-world timetable time (SPEC §4): seconds since midnight of the operating date.
 * The operating date changes at dayStart, so 00:30 belongs to the previous day as 24:30.
 */
public final class ServiceTime {
	private static final Pattern FORMAT = Pattern.compile("(\\d{1,2}):(\\d{2})(?::(\\d{2}))?");

	public record Now(LocalDate date, double seconds) {
	}

	private final ZoneId zone;
	private final int dayStart;

	public ServiceTime(ZoneId zone, String dayStart) {
		this.zone = zone;
		this.dayStart = LocalTime.parse(dayStart).toSecondOfDay();
	}

	public Now at(Instant instant) {
		ZonedDateTime time = instant.atZone(zone);
		LocalDate date = time.toLocalDate();
		double seconds = time.toLocalTime().toNanoOfDay() / 1e9;
		if (seconds < dayStart) {
			return new Now(date.minus(1, ChronoUnit.DAYS), seconds + 86400);
		}
		return new Now(date, seconds);
	}

	/** The instant of a service-day time on an operating date, as epoch seconds. */
	public double epochSeconds(LocalDate date, double seconds) {
		return date.atStartOfDay(zone).toEpochSecond() + seconds;
	}

	/** Times before the start of the service day are taken to be after midnight. */
	public int normalize(int seconds) {
		return seconds < dayStart ? seconds + 86400 : seconds;
	}

	/** Parses HH:MM or HH:MM:SS with hours up to 47; null if invalid. */
	public static Integer parse(String text) {
		Matcher m = FORMAT.matcher(text.strip());
		if (!m.matches()) {
			return null;
		}
		int hours = Integer.parseInt(m.group(1));
		int minutes = Integer.parseInt(m.group(2));
		int seconds = m.group(3) == null ? 0 : Integer.parseInt(m.group(3));
		return hours > 47 || minutes > 59 || seconds > 59 ? null : hours * 3600 + minutes * 60 + seconds;
	}

	public static String format(int seconds) {
		return String.format("%02d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60);
	}
}
