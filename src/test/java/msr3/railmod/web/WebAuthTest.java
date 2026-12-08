package msr3.railmod.web;

import org.junit.jupiter.api.Test;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

class WebAuthTest {
	private final AtomicLong now = new AtomicLong(1_000_000);
	private final WebAuth auth = new WebAuth(now::get);

	@Test
	void aCodeWorksOnceAndGivesASession() {
		UUID id = UUID.randomUUID();
		String code = auth.issue(id, "Alex");
		String token = auth.login("alex", code.toLowerCase(), "a");
		assertEquals(id, auth.user(token).id());
		assertNull(auth.login("alex", code, "a"));
		auth.logout(token);
		assertNull(auth.user(token));
	}

	@Test
	void codesAndSessionsExpire() {
		String code = auth.issue(UUID.randomUUID(), "Alex");
		now.addAndGet(WebAuth.CODE_MILLIS + 1);
		assertNull(auth.login("Alex", code, "a"));
		String token = auth.login("Alex", auth.issue(UUID.randomUUID(), "Alex"), "a");
		assertNotNull(auth.user(token));
		now.addAndGet(WebAuth.SESSION_MILLIS + 1);
		assertNull(auth.user(token));
	}

	@Test
	void guessingBurnsTheCode() {
		String code = auth.issue(UUID.randomUUID(), "Alex");
		for (int i = 0; i < WebAuth.CODE_TRIES; i++) {
			assertNull(auth.login("Alex", "WRONG", "a"));
		}
		assertNull(auth.login("Alex", code, "a"));
	}
}
