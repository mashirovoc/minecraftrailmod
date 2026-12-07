package msr3.railmod.schedule;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class ServiceTimeTest {
	private final ServiceTime time = new ServiceTime(ZoneId.of("Asia/Tokyo"), "04:00:00");

	@Test
	void afterMidnightBelongsToThePreviousDay() {
		var now = time.at(Instant.parse("2026-01-01T15:30:00Z")); // 00:30 on 2 January in Tokyo
		assertEquals(LocalDate.of(2026, 1, 1), now.date());
		assertEquals(24 * 3600 + 1800, now.seconds(), 1e-9);
		assertEquals(24 * 3600 + 1800, time.normalize(1800));
		assertEquals(5 * 3600, time.normalize(5 * 3600));
	}

	@Test
	void parsesAndFormats() {
		assertEquals(6 * 3600 + 5 * 60, ServiceTime.parse("6:05"));
		assertEquals("24:30:15", ServiceTime.format(ServiceTime.parse("24:30:15")));
		assertNull(ServiceTime.parse("12:60"));
		assertNull(ServiceTime.parse("noon"));
	}

	@Test
	void repeatsAndCopiesWithoutDuplicates() {
		UUID train = UUID.randomUUID();
		List<Departure> every10 = Timetable.repeat(6 * 3600, 7 * 3600, 600, train);
		assertEquals(7, every10.size());
		assertEquals(7, Timetable.merge(every10, Timetable.shifted(every10, 0, train)).size());
		assertEquals(14, Timetable.merge(every10, Timetable.shifted(every10, 300, train)).size());
	}
}
