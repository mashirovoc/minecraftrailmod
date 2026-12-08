package msr3.railmod.web;

import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.LongSupplier;

/**
 * Web login without passwords: a player gets a one-time code in game, types it with
 * their name in the browser, and receives a session. The code works once, for five
 * minutes, and only a few wrong tries are allowed.
 */
public final class WebAuth {
	public record User(UUID id, String name) {
	}

	private record Code(User user, String code, long expires) {
	}

	private record Session(User user, long expires) {
	}

	private static final String ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
	static final long CODE_MILLIS = 5 * 60_000L;
	static final long SESSION_MILLIS = 12 * 3600_000L;
	static final int CODE_TRIES = 5;
	private static final int ADDRESS_TRIES = 20;

	private final SecureRandom random = new SecureRandom();
	private final LongSupplier clock;
	private final Map<String, Code> codes = new HashMap<>();
	private final Map<String, Integer> codeFailures = new HashMap<>();
	private final Map<String, int[]> addressFailures = new HashMap<>();
	private final Map<String, Long> addressWindow = new HashMap<>();
	private final Map<String, Session> sessions = new HashMap<>();

	public WebAuth(LongSupplier clock) {
		this.clock = clock;
	}

	/** A new one-time code for the player; any earlier one stops working. */
	public synchronized String issue(UUID id, String name) {
		StringBuilder code = new StringBuilder();
		for (int i = 0; i < 8; i++) {
			code.append(ALPHABET.charAt(random.nextInt(ALPHABET.length())));
		}
		String key = name.toLowerCase(Locale.ROOT);
		codes.put(key, new Code(new User(id, name), code.toString(), clock.getAsLong() + CODE_MILLIS));
		codeFailures.remove(key);
		return code.toString();
	}

	/** A session token, or null. */
	public synchronized String login(String name, String code, String address) {
		long now = clock.getAsLong();
		if (now - addressWindow.getOrDefault(address, 0L) > CODE_MILLIS) {
			addressWindow.put(address, now);
			addressFailures.put(address, new int[1]);
		}
		int[] failures = addressFailures.computeIfAbsent(address, a -> new int[1]);
		if (failures[0] >= ADDRESS_TRIES) {
			return null;
		}
		String key = name.strip().toLowerCase(Locale.ROOT);
		Code issued = codes.get(key);
		boolean right = issued != null && now <= issued.expires()
				&& MessageDigest.isEqual(issued.code().getBytes(), code.strip().toUpperCase(Locale.ROOT).getBytes());
		if (!right) {
			failures[0]++;
			if (issued != null && codeFailures.merge(key, 1, Integer::sum) >= CODE_TRIES) {
				codes.remove(key);
			}
			return null;
		}
		codes.remove(key);
		byte[] bytes = new byte[32];
		random.nextBytes(bytes);
		String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
		sessions.put(token, new Session(issued.user(), now + SESSION_MILLIS));
		return token;
	}

	public synchronized User user(String token) {
		Session session = token == null ? null : sessions.get(token);
		if (session == null || clock.getAsLong() > session.expires()) {
			return null;
		}
		return session.user();
	}

	public synchronized void logout(String token) {
		sessions.remove(token);
	}
}
