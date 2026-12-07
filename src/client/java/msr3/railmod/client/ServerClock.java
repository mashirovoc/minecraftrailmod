package msr3.railmod.client;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;

/** Server time advanced by the monotonic clock, so PC clock changes have no effect. */
public final class ServerClock {
	private static long serverMillis;
	private static long syncedAtNanos;
	private static ZoneId zone = ZoneId.of("UTC");

	private ServerClock() {
	}

	static void sync(long epochMillis, String zoneId) {
		serverMillis = epochMillis;
		syncedAtNanos = System.nanoTime();
		zone = ZoneId.of(zoneId);
	}

	public static ZonedDateTime now() {
		long elapsed = (System.nanoTime() - syncedAtNanos) / 1_000_000;
		return Instant.ofEpochMilli(serverMillis + elapsed).atZone(zone);
	}
}
