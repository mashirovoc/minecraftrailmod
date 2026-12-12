package msr3.railmod.vehicle;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

class FormationLimitTest {
	private static Formation built(int cars) {
		return new Formation(UUID.randomUUID(), "t", Formation.arrange(cars, "", ""), UUID.randomUUID(), 0);
	}

	@Test
	void limitLowersTheTopSpeed() {
		assertEquals(100 / 3.6, built(4).spec().maxSpeed(), 1e-9);
		assertEquals(60 / 3.6, built(4).withLimit(60).spec().maxSpeed(), 1e-9);
		assertEquals(60, built(4).withLimit(60).limit());
	}

	@Test
	void limitNeverGoesAboveTheCars() {
		assertEquals(100, built(4).withLimit(300).limit());
		assertEquals(100 / 3.6, built(4).withLimit(300).spec().maxSpeed(), 1e-9);
	}

	@Test
	void noLimitMeansWhatTheCarsCanDo() {
		assertEquals(0, built(4).withLimit(0).limit());
		assertEquals(0, built(4).withLimit(-5).limit());
	}
}
