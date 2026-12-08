package msr3.railmod.web;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WebAuthTest {
	private final AtomicLong now = new AtomicLong(1_000_000);
	private final WebAuth auth = new WebAuth(now::get);
	private final UUID id = UUID.randomUUID();

	private String session(String address) {
		return auth.login("Alex", auth.issue(id, "Alex"), address);
	}

	@Test
	void aCodeWorksOnceAndGivesASession() {
		String code = auth.issue(id, "Alex");
		String token = auth.login("alex", code.toLowerCase(), "a");
		assertEquals(id, auth.user(token).id());
		assertNull(auth.login("alex", code, "a"));
		auth.logout(token);
		assertNull(auth.user(token));
	}

	@Test
	void codesAndSessionsExpireAlsoWhenIdle() {
		String code = auth.issue(id, "Alex");
		now.addAndGet(WebAuth.CODE_MILLIS + 1);
		assertNull(auth.login("Alex", code, "a"));
		String idle = session("a");
		now.addAndGet(WebAuth.IDLE_MILLIS + 1);
		assertNull(auth.user(idle));
		String used = session("a");
		for (long t = 0; t < WebAuth.SESSION_MILLIS; t += WebAuth.IDLE_MILLIS / 2) {
			assertNotNull(auth.user(used));
			now.addAndGet(WebAuth.IDLE_MILLIS / 2);
		}
		now.addAndGet(1);
		assertNull(auth.user(used));
	}

	@Test
	void aGuesserIsSlowedDownButCannotCancelAnotherPlayersCode() {
		String code = auth.issue(id, "Alex");
		for (int i = 0; i < 50; i++) {
			assertNull(auth.login("Alex", "WRONGWRONG", "attacker"));
		}
		// the attacker is blocked, even with the right code
		assertNull(auth.login("Alex", code, "attacker"));
		assertNotNull(auth.login("Alex", code, "owner"));
	}

	@Test
	void sessionsAreLimitedAndCanBeRevoked() {
		List<String> tokens = new ArrayList<>();
		for (int i = 0; i <= WebAuth.SESSIONS_PER_USER; i++) {
			tokens.add(session("a"));
		}
		assertNull(auth.user(tokens.get(0)));
		assertNotNull(auth.user(tokens.get(1)));
		assertEquals(WebAuth.SESSIONS_PER_USER, auth.revoke(id));
		assertNull(auth.user(tokens.get(1)));
	}

	@Test
	void forwardedAddressesAreOnlyBelievedFromTheProxy() {
		List<String> trusted = List.of("127.0.0.1");
		assertEquals("9.9.9.9", WebSecurity.clientAddress("127.0.0.1", "1.1.1.1, 9.9.9.9", trusted));
		assertEquals("5.5.5.5", WebSecurity.clientAddress("5.5.5.5", "1.1.1.1", trusted));
		assertEquals("127.0.0.1", WebSecurity.clientAddress("127.0.0.1", null, trusted));
	}

	@Test
	void foreignHostNamesAndOriginsAreRefused() {
		String site = "https://rail.example.com/";
		assertTrue(WebSecurity.hostAllowed("127.0.0.1:8123", ""));
		assertTrue(WebSecurity.hostAllowed("[::1]:8123", ""));
		assertTrue(WebSecurity.hostAllowed("rail.example.com", site));
		assertFalse(WebSecurity.hostAllowed("evil.test:8123", site));
		assertFalse(WebSecurity.hostAllowed(null, site));
		assertTrue(WebSecurity.originAllowed("https://rail.example.com", "rail.example.com", site));
		assertFalse(WebSecurity.originAllowed("https://evil.test", "rail.example.com", site));
		assertFalse(WebSecurity.originAllowed("null", "rail.example.com", site));
	}

	@Test
	void theRateLimitRefillsOverTime() {
		var limiter = new WebSecurity.RateLimiter(1, 3, now::get);
		assertTrue(limiter.allow("x") && limiter.allow("x") && limiter.allow("x"));
		assertFalse(limiter.allow("x"));
		assertTrue(limiter.allow("y"));
		now.addAndGet(2000);
		assertTrue(limiter.allow("x"));
	}
}
