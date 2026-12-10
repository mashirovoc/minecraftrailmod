package msr3.railmod.sound;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import msr3.railmod.RailMod;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Station sound packs: zips holding SoundPack.json and Ogg Vorbis files (tools/soundpack makes them).
 * A sound is known as "pack/id".
 */
public final class SoundPacks {
	/** Files larger than this are not read. */
	private static final int MAX_BYTES = 8 * 1024 * 1024;

	public record Sound(String key, String name, String category, Path pack, String file) {
	}

	private static volatile Map<String, Sound> sounds = Map.of();

	private SoundPacks() {
	}

	public static Map<String, Sound> all() {
		return sounds;
	}

	public static void load(Path folder) {
		Map<String, Sound> found = new LinkedHashMap<>();
		try {
			Files.createDirectories(folder);
			try (var list = Files.list(folder)) {
				list.filter(p -> p.getFileName().toString().endsWith(".zip")).sorted().forEach(zip -> read(zip, found));
			}
		} catch (IOException e) {
			RailMod.LOGGER.warn("Cannot list sound packs in {}: {}", folder, e.toString());
		}
		sounds = Map.copyOf(found).isEmpty() ? Map.of() : java.util.Collections.unmodifiableMap(found);
		RailMod.LOGGER.info("Sound packs: {} sounds", sounds.size());
	}

	private static void read(Path zip, Map<String, Sound> into) {
		try (ZipFile file = new ZipFile(zip.toFile(), StandardCharsets.UTF_8)) {
			ZipEntry index = file.getEntry("SoundPack.json");
			if (index == null) {
				return;
			}
			String text;
			try (InputStream in = file.getInputStream(index)) {
				text = new String(in.readNBytes(MAX_BYTES), StandardCharsets.UTF_8);
			}
			JsonObject root = JsonParser.parseString(text).getAsJsonObject();
			String pack = root.get("name").getAsString();
			for (JsonElement element : root.getAsJsonArray("sounds")) {
				JsonObject o = element.getAsJsonObject();
				String key = pack + "/" + o.get("id").getAsString();
				if (key.length() <= 64) {
					into.put(key, new Sound(key, o.get("name").getAsString(),
							o.has("category") ? o.get("category").getAsString() : "", zip, o.get("file").getAsString()));
				}
			}
		} catch (IOException | RuntimeException e) {
			RailMod.LOGGER.warn("Cannot read sound pack {}: {}", zip.getFileName(), e.toString());
		}
	}

	/** The Ogg file of a sound, or null. */
	public static byte[] bytes(String key) {
		Sound sound = sounds.get(key);
		if (sound == null) {
			return null;
		}
		try (ZipFile file = new ZipFile(sound.pack().toFile(), StandardCharsets.UTF_8)) {
			ZipEntry entry = file.getEntry(sound.file());
			if (entry == null) {
				return null;
			}
			try (InputStream in = file.getInputStream(entry)) {
				return in.readNBytes(MAX_BYTES);
			}
		} catch (IOException e) {
			RailMod.LOGGER.warn("Cannot read sound {}: {}", key, e.toString());
			return null;
		}
	}
}
