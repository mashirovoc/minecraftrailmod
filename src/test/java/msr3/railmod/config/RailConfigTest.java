package msr3.railmod.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class RailConfigTest {
	@Test
	void writesDefaultsAndReadsThemBack(@TempDir Path dir) throws IOException {
		Path file = dir.resolve("sub").resolve("config.json");
		RailConfig.load(file);
		assertEquals(1067, RailConfig.load(file).track.gaugeMm);
	}

	@Test
	void keepsDefaultsForMissingKeys() throws IOException {
		RailConfig config = RailConfig.parse("{\"fare\":{\"firstFare\":300}}");
		assertEquals(300, config.fare.firstFare);
		assertEquals(25, config.fare.stepYen);
		assertEquals("04:00:00", config.serviceDayStart);
	}

	@Test
	void rejectsInvalidValues() {
		assertThrows(IOException.class, () -> RailConfig.parse("{\"timezone\":\"Mars/Base\"}"));
		assertThrows(IOException.class, () -> RailConfig.parse("{\"serviceDayStart\":\"4時\"}"));
		assertThrows(IOException.class, () -> RailConfig.parse("{\"track\":null}"));
		assertThrows(IOException.class, () -> RailConfig.parse("{"));
	}
}
