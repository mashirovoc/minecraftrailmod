package msr3.railmod.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.DateTimeException;
import java.time.LocalTime;
import java.time.ZoneId;

/** Server settings (SPEC §16). Missing keys keep their defaults. */
public final class RailConfig {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

	public String timezone = ZoneId.systemDefault().getId();
	public String serviceDayStart = "04:00:00";
	/** The overworld sky follows real time (turns off the daylight cycle rule). */
	public boolean realTimeDaylight = true;
	/** The /time command is removed: the trains run by the real clock, which it cannot change. */
	public boolean disableTimeCommand = true;
	public Track track = new Track();
	public Sim sim = new Sim();
	public Schedule schedule = new Schedule();
	public Signal signal = new Signal();
	public Fare fare = new Fare();
	public Web web = new Web();

	public static final class Track {
		public int gaugeMm = 1067;
		public double minRadius = 20.0;
		public double maxGradePermille = 60;
		public boolean free = true;
	}

	public static final class Sim {
		public int nearTickHz = 20;
		public double farStepSeconds = 1.0;
		/** Allowed sideways acceleration in curves, m/s². */
		public double lateralAccel = 1.0;
		public int materializeMarginChunks = 2;
	}

	public static final class Schedule {
		public int defaultDwellSec = 20;
		public int minDwellSec = 10;
		public int minTurnaroundSec = 30;
		public double margin = 0.05;
		public int depotLeadMin = 5;
		/** A train idle for longer than this goes back to its depot between trips. */
		public int stayOutMin = 30;
	}

	public static final class Signal {
		public int[] speedsKmh = {0, 25, 45, 75};
		public int atsWarnSec = 5;
		/** A train at a platform whose starting signal is at stop within this far (m) waits with its doors open. */
		public int holdDoorsMeters = 300;
		public boolean allowNoProtection = false;
	}

	public static final class Fare {
		/** The fare under one step; then stepYen more for every full stepMeters. */
		public int firstFare = 200;
		public int stepYen = 25;
		public int stepMeters = 3000;
		/** Price of a new, empty IC card. */
		public int icCardPrice = 0;
		public int maxBalance = 20000;
	}

	public static final class Web {
		public boolean enabled = true;
		/** The address people use when a reverse proxy publishes the site, e.g. "https://rail.example.com/". */
		public String publicUrl = "";
		/** Proxies whose X-Forwarded-For is believed. */
		public java.util.List<String> trustedProxies = java.util.List.of("127.0.0.1", "0:0:0:0:0:0:0:1");
		/** Whether the passenger map can be seen without logging in. */
		public boolean publicMap = true;
		public int port = 8123;
		public String bind = "127.0.0.1";
	}

	/** Writes the settings back, after a command changed one. */
	public void save(Path file) throws IOException {
		Files.writeString(file, GSON.toJson(this), StandardCharsets.UTF_8);
	}

	public ZoneId zone() {
		return ZoneId.of(timezone);
	}

	/** Reads the file, writing a default one if it does not exist. */
	public static RailConfig load(Path file) throws IOException {
		if (Files.notExists(file)) {
			RailConfig defaults = new RailConfig();
			Files.createDirectories(file.getParent());
			Files.writeString(file, GSON.toJson(defaults), StandardCharsets.UTF_8);
			return defaults;
		}
		return parse(Files.readString(file, StandardCharsets.UTF_8));
	}

	static RailConfig parse(String json) throws IOException {
		try {
			RailConfig config = GSON.fromJson(json, RailConfig.class);
			if (config == null) {
				throw new IOException("config is empty");
			}
			config.validate();
			return config;
		} catch (JsonParseException | DateTimeException e) {
			throw new IOException(e.getMessage(), e);
		}
	}

	private void validate() throws IOException {
		if (timezone == null || serviceDayStart == null || track == null || sim == null
				|| schedule == null || signal == null || fare == null || web == null) {
			throw new IOException("config values must not be null");
		}
		ZoneId.of(timezone);
		LocalTime.parse(serviceDayStart);
		if (fare.stepMeters <= 0 || fare.firstFare < 0 || fare.stepYen < 0 || fare.maxBalance < 0
				|| fare.icCardPrice < 0) {
			throw new IOException("fare values must not be negative, stepMeters positive, icCardPrice not negative");
		}
		if (web.publicUrl == null || web.trustedProxies == null
				|| !web.publicUrl.isBlank() && !web.publicUrl.matches("https?://[^/\\s]+(/.*)?")) {
			throw new IOException("web.publicUrl must be empty or an http(s) address");
		}
		if (web.port < 1 || web.port > 65535) {
			throw new IOException("web.port must be 1-65535");
		}
	}
}
