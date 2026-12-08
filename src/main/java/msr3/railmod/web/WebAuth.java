package msr3.railmod.web;

import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.LongSupplier;

/**
 * Web login without passwords: a player gets a one-time code in game, types it with
 * their name in the browser, and receives a session.
 *
 * The code has 50 bits, works once and lives five minutes, so guessing is hopeless.
 * Failures are counted per client address only: counting them per name would let a
 * stranger cancel somebody else's code. Only hashes of session tokens are kept.
 */
public final class WebAuth {
	public record User(UUID id, String name) {
	}

	private record Code(User user, String code, long expires) {
	}

	private static final class Session {
		final User user;
		final long expires;
		long seen;

		Session(User user, long now) {
			this.user = user;
			this.expires = now + SESSION_MILLIS;
			this.seen = now;
		}
	}

	private static final String ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
	static final int CODE_LENGTH = 10;
	static final long CODE_MILLIS = 5 * 60_000L;
	static final long SESSION_MILLIS = 12 * 3600_000L;
	static final long IDLE_MILLIS = 2 * 3600_000L;
	static final int ADDRESS_TRIES = 10;
	static final int SESSIONS_PER_USER = 5;

	private final SecureRandom random = new SecureRandom();
	private final LongSupplier clock;
	private final Map<String, Code> codes = new HashMap<>();
	private final WebSecurity.RateLimiter failures;
	private final Map<String, Session> sessions = new LinkedHashMap<>();

	public WebAuth(LongSupplier clock) {
		this.clock = clock;
		// ten wrong tries at once, then one every thirty seconds
		this.failures = new WebSecurity.RateLimiter(1.0 / 30, ADDRESS_TRIES, clock);
	}

	/** A new one-time code for the player, shown as XXXXX-XXXXX; any earlier one stops working. */
	public synchronized String issue(UUID id, String name) {
		StringBuilder code = new StringBuilder();
		for (int i = 0; i < CODE_LENGTH; i++) {
			code.append(ALPHABET.charAt(random.nextInt(ALPHABET.length())));
		}
		codes.put(name.toLowerCase(Locale.ROOT),
				new Code(new User(id, name), code.toString(), clock.getAsLong() + CODE_MILLIS));
		return code.substring(0, 5) + "-" + code.substring(5);
	}

	private final java.util.Set<String> blocked = new java.util.HashSet<>();
	private long blockedSince;

	/** A session token, or null. */
	public synchronized String login(String name, String code, String address) {
		long now = clock.getAsLong();
		if (now - blockedSince > 30_000) {
			blocked.clear();
			blockedSince = now;
		}
		if (blocked.contains(address)) {
			return null;
		}
		String key = name.strip().toLowerCase(Locale.ROOT);
		String typed = code.replace("-", "").strip().toUpperCase(Locale.ROOT);
		Code issued = codes.get(key);
		boolean right = issued != null && now <= issued.expires()
				&& MessageDigest.isEqual(issued.code().getBytes(), typed.getBytes());
		if (!right) {
			if (!failures.allow(address)) {
				blocked.add(address);
			}
			return null;
		}
		codes.remove(key);

		// a bounded number of sessions per player: the oldest goes
		sessions.values().removeIf(s -> now > s.expires || now - s.seen > IDLE_MILLIS);
		long mine = sessions.values().stream().filter(s -> s.user.id().equals(issued.user().id())).count();
		for (Iterator<Session> it = sessions.values().iterator(); it.hasNext() && mine >= SESSIONS_PER_USER; ) {
			if (it.next().user.id().equals(issued.user().id())) {
				it.remove();
				mine--;
			}
		}
		byte[] bytes = new byte[32];
		random.nextBytes(bytes);
		String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
		sessions.put(hash(token), new Session(issued.user(), now));
		return token;
	}

	public synchronized User user(String token) {
		if (token == null) {
			return null;
		}
		String key = hash(token);
		Session session = sessions.get(key);
		long now = clock.getAsLong();
		if (session == null || now > session.expires || now - session.seen > IDLE_MILLIS) {
			sessions.remove(key);
			return null;
		}
		session.seen = now;
		return session.user;
	}

	public synchronized void logout(String token) {
		if (token != null) {
			sessions.remove(hash(token));
		}
	}

	/** Ends every session and any unused code of the player; returns the sessions ended. */
	public synchronized int revoke(UUID player) {
		codes.values().removeIf(c -> c.user().id().equals(player));
		int before = sessions.size();
		sessions.values().removeIf(s -> s.user.id().equals(player));
		return before - sessions.size();
	}

	private static String hash(String token) {
		try {
			return Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-256").digest(token.getBytes()));
		} catch (java.security.NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}
}
