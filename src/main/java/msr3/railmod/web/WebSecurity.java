package msr3.railmod.web;

import java.net.URI;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.LongSupplier;

/** The checks of the web server that need no game, so that they can be tested alone. */
public final class WebSecurity {
	private WebSecurity() {
	}

	/**
	 * Who is asking. X-Forwarded-For is believed only when the connection itself comes
	 * from a trusted proxy, and then only its last entry, which that proxy wrote.
	 */
	public static String clientAddress(String remote, String forwardedFor, List<String> trustedProxies) {
		if (forwardedFor == null || !trustedProxies.contains(remote)) {
			return remote;
		}
		String last = forwardedFor.substring(forwardedFor.lastIndexOf(',') + 1).strip();
		return last.isEmpty() || last.length() > 45 ? remote : last;
	}

	/** Host name without port, lower case. */
	static String hostName(String host) {
		String value = host.strip().toLowerCase(Locale.ROOT);
		if (value.startsWith("[")) {
			int end = value.indexOf(']');
			return end < 0 ? "" : value.substring(1, end);
		}
		return value.replaceFirst(":\\d*$", "");
	}

	/**
	 * Accepts this computer, plain IP addresses and the configured public name. Any other
	 * name is refused, which stops DNS rebinding.
	 */
	public static boolean hostAllowed(String host, String publicUrl) {
		if (host == null) {
			return false;
		}
		String name = hostName(host);
		if (name.equals("localhost") || name.matches("\\d{1,3}(\\.\\d{1,3}){3}") || name.matches("[0-9a-f:]*:[0-9a-f:.]*")) {
			return true;
		}
		return !publicUrl.isBlank() && name.equals(hostName(URI.create(publicUrl).getRawAuthority()));
	}

	/** A browser's Origin must be the site that was asked; requests without one pass. */
	public static boolean originAllowed(String origin, String host, String publicUrl) {
		if (origin == null) {
			return true;
		}
		try {
			String authority = URI.create(origin).getRawAuthority();
			if (authority == null) {
				return false;
			}
			return authority.equalsIgnoreCase(host)
					|| !publicUrl.isBlank() && authority.equalsIgnoreCase(URI.create(publicUrl).getRawAuthority());
		} catch (IllegalArgumentException e) {
			return false;
		}
	}

	/** A token bucket per key, holding at most a bounded number of keys. */
	public static final class RateLimiter {
		private static final int MAX_KEYS = 10_000;

		private final double perSecond;
		private final double burst;
		private final LongSupplier clock;
		private final Map<String, double[]> buckets = new LinkedHashMap<>(16, 0.75f, true) {
			@Override
			protected boolean removeEldestEntry(Map.Entry<String, double[]> eldest) {
				return size() > MAX_KEYS;
			}
		};

		public RateLimiter(double perSecond, double burst, LongSupplier clock) {
			this.perSecond = perSecond;
			this.burst = burst;
			this.clock = clock;
		}

		public synchronized boolean allow(String key) {
			long now = clock.getAsLong();
			double[] bucket = buckets.computeIfAbsent(key, k -> new double[] {burst, now});
			bucket[0] = Math.min(burst, bucket[0] + (now - bucket[1]) / 1000.0 * perSecond);
			bucket[1] = now;
			if (bucket[0] < 1) {
				return false;
			}
			bucket[0] -= 1;
			return true;
		}
	}
}
