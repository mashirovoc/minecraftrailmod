package msr3.railmod.rtm;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Loads the packs in the msr3packs folder (third-party, never committed) and exercises each
 * Keisei vehicle's model and scripts. Skipped where the folder is not there.
 */
class PackCompatTest {
	private static String at(RtmVehicle v, String script, String failure) {
		try {
			var m = java.util.regex.Pattern.compile("pack-script#(\\d+)").matcher(failure);
			if (!m.find()) {
				return "?";
			}
			String[] lines = PackFiles.text(PackFiles.read(v.pack(), script)).split("\\n");
			int n = Integer.parseInt(m.group(1));
			return script.substring(script.lastIndexOf('/') + 1) + ":" + n + " " + lines[Math.min(n, lines.length) - 1].strip();
		} catch (Exception e) {
			return "?";
		}
	}

	@Test
	void everyVehicleLoads() throws Exception {
		org.junit.jupiter.api.Assumptions.assumeTrue(java.nio.file.Files.isDirectory(Path.of("msr3packs")));
		RtmPacks.load(Path.of("msr3packs").toAbsolutePath());
		System.out.println("C vehicles " + RtmPacks.vehicles().size() + " machines " + RtmPacks.machines().size()
				+ " rails " + RtmPacks.rails().size());
		List<String> bad = new ArrayList<>();
		int checked = 0;
		for (RtmVehicle v : RtmPacks.vehicles().values()) {
			String pack = v.pack().getFileName().toString();
			if (!pack.contains("Keisei")) {
				continue;
			}
			checked++;
			try {
				String text = PackFiles.text(PackFiles.read(v.pack(), v.body().modelFile()));
				ModelData model = v.body().modelFile().toLowerCase(Locale.ROOT).endsWith(".obj")
						? ObjParser.parse(text) : MqoParser.parse(text);
				if (model.faces().isEmpty()) {
					bad.add(v.id() + ": no faces");
				}
				var materials = new java.util.TreeSet<String>();
				model.faces().forEach(f -> materials.add(f.material()));
				for (String m : materials) {
					var t = v.body().textures().getOrDefault(m, v.body().textures().get("default"));
					if (t == null && m.isEmpty()) {
						continue;
					}
					if (t == null) {
						bad.add(v.id() + ": no texture for material " + m);
					} else {
						PackFiles.read(v.pack(), t.file());
					}
				}
				for (RtmVehicle.Bogie b : v.bogies()) {
					MqoParser.parse(PackFiles.text(PackFiles.read(v.pack(), b.part().modelFile())));
				}
				if (!v.renderScript().isEmpty()) {
					ScriptHost host = new ScriptHost(PackFiles.text(PackFiles.read(v.pack(), v.renderScript())), v.id());
					int[] data = new int[16];
					data[4] = 3;
					data[6] = 1;
					var draws = host.frame(new ScriptHost.State(1, 100, data, 40, 3));
					if (host.failure() != null) {
						bad.add(v.id() + ": render script: " + host.failure() + " @ " + at(v, v.renderScript(), host.failure()));
					} else if (draws == null || draws.isEmpty()) {
						bad.add(v.id() + ": render script drew nothing");
					}
				}
				if (!v.soundScript().isEmpty()) {
					ScriptHost host = new ScriptHost(PackFiles.text(PackFiles.read(v.pack(), v.soundScript())), v.id());
					for (int i = 0; i < 5; i++) {
						host.sounds(new ScriptHost.State(1, i, new int[16], 40, 3));
					}
					if (host.failure() != null) {
						bad.add(v.id() + ": sound script: " + host.failure() + " @ " + at(v, v.soundScript(), host.failure()));
					}
				}
				var spec = v.spec();
				if (spec.carLength() < 8 || spec.seats() < 1) {
					bad.add(v.id() + ": odd spec length " + spec.carLength() + " seats " + spec.seats());
				}
			} catch (Exception | StackOverflowError e) {
				bad.add(v.id() + ": " + e);
			}
		}
		System.out.println("C checked " + checked + ", problems " + bad.size());
		bad.forEach(b -> System.out.println("C BAD " + b));
		org.junit.jupiter.api.Assertions.assertTrue(bad.isEmpty(), bad.toString());
	}
}
