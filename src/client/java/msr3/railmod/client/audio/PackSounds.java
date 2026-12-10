package msr3.railmod.client.audio;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import msr3.railmod.RailMod;
import msr3.railmod.rtm.PackFiles;

import java.io.IOException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/** The .ogg data behind a "domain:name" sound of a pack, found through its sounds.json. */
final class PackSounds {
	private record Key(Path pack, String sound) {
	}

	private static final Map<Key, Optional<byte[]>> CACHE = new HashMap<>();

	private PackSounds() {
	}

	static void clear() {
		CACHE.clear();
	}

	static byte[] bytes(Path pack, String sound) {
		return CACHE.computeIfAbsent(new Key(pack, sound), PackSounds::load).orElse(null);
	}

	private static Optional<byte[]> load(Key key) {
		int colon = key.sound().indexOf(':');
		String domain = colon < 0 ? "minecraft" : key.sound().substring(0, colon);
		String name = key.sound().substring(colon + 1);
		try {
			// the index is usually next to the domain folder, but some packs put it in sounds/
			byte[] raw;
			try {
				raw = PackFiles.read(key.pack(), "assets/" + domain + "/sounds.json");
			} catch (IOException e) {
				raw = PackFiles.read(key.pack(), "assets/" + domain + "/sounds/sounds.json");
			}
			JsonObject index = JsonParser.parseString(PackFiles.text(raw)).getAsJsonObject();
			String file = name.replace('.', '/');
			if (index.has(name)) {
				JsonElement first = index.getAsJsonObject(name).getAsJsonArray("sounds").get(0);
				file = first.isJsonObject() ? first.getAsJsonObject().get("name").getAsString() : first.getAsString();
			}
			file = file.substring(file.indexOf(':') + 1);
			// some indexes name the file with its ending
			if (file.endsWith(".ogg")) {
				file = file.substring(0, file.length() - 4);
			}
			return Optional.of(PackFiles.read(key.pack(), "assets/" + domain + "/sounds/" + file + ".ogg"));
		} catch (IOException | RuntimeException e) {
			RailMod.LOGGER.warn("Cannot load sound {}: {}", key.sound(), e.toString());
			return Optional.empty();
		}
	}
}
