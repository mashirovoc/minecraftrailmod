package msr3.railmod.fare;

import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FareTest {
	@Test
	void firstFareThenAStepForEveryThreeKilometres() {
		assertEquals(200, Fares.fare(0, 200, 25, 3000));
		assertEquals(200, Fares.fare(2999.9, 200, 25, 3000));
		assertEquals(225, Fares.fare(3000, 200, 25, 3000));
		assertEquals(275, Fares.fare(9500, 200, 25, 3000));
	}

	@Test
	void paysAndGivesChange() {
		// one 1000 note for 225: 500 + 100 x 2 + 50 + 10 x 2 + 5 back
		var payment = Cash.pay(new int[] {0, 0, 1, 0, 0, 0, 0, 0, 0}, 225);
		assertArrayEquals(new int[] {0, 0, 0, 1, 2, 1, 2, 1, 0}, payment.change());
		assertNull(Cash.pay(new int[] {0, 0, 0, 0, 2, 0, 2, 0, 4}, 225));
	}

	@Test
	void neverCreatesOrLosesMoney() {
		Random random = new Random(1);
		for (int i = 0; i < 3000; i++) {
			int[] have = new int[Cash.VALUES.length];
			for (int k = 0; k < have.length; k++) {
				have[k] = random.nextInt(4);
			}
			int amount = random.nextInt(i % 2 == 0 ? 1000 : 40000);
			var payment = Cash.pay(have, amount);
			assertEquals(Cash.total(have) >= amount, payment != null);
			if (payment != null) {
				assertEquals(amount, Cash.total(payment.taken()) - Cash.total(payment.change()));
				for (int k = 0; k < have.length; k++) {
					assertTrue(payment.taken()[k] <= have[k]);
				}
			}
		}
	}
}
