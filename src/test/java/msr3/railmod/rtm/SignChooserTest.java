package msr3.railmod.rtm;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SignChooserTest {
	private static final List<String> NAMES = List.of("無表示", "普通", "普通_京成高砂", "快速_京成高砂", "特急_京成上野");

	@Test
	void matchesTypeAndDestination() {
		assertEquals(3, SignChooser.choose(NAMES, "快速", "高砂"));
		assertEquals(2, SignChooser.choose(NAMES, "普通", "京成高砂"));
		assertEquals(4, SignChooser.choose(NAMES, "普通", "上野"));
		assertEquals(-1, SignChooser.choose(NAMES, "普通", "青砥"));
	}
}
