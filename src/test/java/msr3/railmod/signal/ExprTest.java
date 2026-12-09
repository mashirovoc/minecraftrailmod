package msr3.railmod.signal;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ExprTest {
	private static final Expr.Env ENV = (name, attr) -> {
		Map<String, Double> values = Map.of("cross.passes", 20.0, "cross.occupied", 0.0, "品川.occupied", 1.0,
				"a.departs", 9999.0, "s1.aspect", 3.0);
		return values.getOrDefault(name + "." + attr, Double.NaN);
	};

	private static boolean test(String text) throws Expr.ParseException {
		return Expr.parse(text).test(ENV);
	}

	@Test
	void comparesAndCombines() throws Expr.ParseException {
		assertTrue(test("cross.passes < 30"));
		assertFalse(test("cross.passes < 10"));
		assertTrue(test("cross.passes < 10 or 品川.occupied"));
		assertFalse(test("cross.passes < 10 and 品川.occupied"));
		assertTrue(test("not cross.occupied"));
		assertTrue(test("(cross.passes <= 20 && s1.aspect == 3) || false"));
		assertTrue(test("!(a.departs < 10)"));
	}

	@Test
	void unknownReadingsAreFalseNotErrors() throws Expr.ParseException {
		assertFalse(test("nothing.passes < 30"));
		assertFalse(test("cross.speed > 0"));
		assertTrue(test("not nothing.occupied"));
	}

	@Test
	void collectsNames() throws Expr.ParseException {
		assertEquals(java.util.List.of("cross", "品川"), java.util.List.copyOf(
				Expr.parse("cross.passes < 5 or 品川.occupied").names()));
	}

	@Test
	void rejectsBrokenInput() {
		for (String bad : new String[] {"", "cross", "cross.", "cross.passes <", "(cross.passes < 3", "cross.passes < 3)",
				"1 +", "a.b $ c", "and", "x".repeat(400)}) {
			assertThrows(Expr.ParseException.class, () -> Expr.parse(bad), bad);
		}
	}

	@Test
	void deepNestingIsRefusedNotAStackOverflow() {
		assertThrows(Expr.ParseException.class, () -> Expr.parse("(".repeat(100) + "1" + ")".repeat(100)));
		assertThrows(Expr.ParseException.class, () -> Expr.parse("not ".repeat(100) + "a.b"));
	}
}
