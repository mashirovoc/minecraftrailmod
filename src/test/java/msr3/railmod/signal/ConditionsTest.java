package msr3.railmod.signal;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConditionsTest {
	@Test
	void whatTheButtonsWriteIsReadBack() {
		for (String text : new String[] {"cross.passes < 30", "not a.occupied", "a.occupied and b.departs > 10 and c.aspect == 0",
				"x.passes < 5 or y.occupied"}) {
			var parsed = Conditions.parse(text).orElseThrow();
			assertEquals(text, parsed.expr());
		}
	}

	@Test
	void buttonExpressionsAreValidExpressions() throws Exception {
		var parsed = Conditions.parse("a.occupied and b.passes < 30").orElseThrow();
		assertEquals(1.0, Expr.parse(parsed.expr()).eval((name, attr) -> 1.0 * (attr.equals("occupied") ? 1 : 10)));
	}

	@Test
	void handWrittenFormsAreLeftAlone() {
		assertTrue(Conditions.parse("a.occupied and (b.occupied or c.occupied)").isEmpty());
		assertTrue(Conditions.parse("a.occupied and b.occupied or c.occupied").isEmpty());
		assertTrue(Conditions.parse("a.passes + 1 < 3").isEmpty());
		assertTrue(Conditions.parse("").orElseThrow().clauses().isEmpty());
	}

	@Test
	void numbersStepThroughTheOffered() {
		assertEquals(5, Conditions.nextValue(1, 0));
		assertEquals(0, Conditions.nextValue(1, 300));
		assertEquals(5, Conditions.nextValue(3, 4));
		assertEquals(0, Conditions.nextValue(3, 5));
	}
}
