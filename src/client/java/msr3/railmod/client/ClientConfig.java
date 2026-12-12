package msr3.railmod.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/** Settings of this player (config/msr3railmod/client.json): what the screen shows, how sound is shaped by the surroundings. */
public final class ClientConfig {
	private static JsonObject data;

	private ClientConfig() {
	}

	private static Path file() {
		return FabricLoader.getInstance().getConfigDir().resolve("msr3railmod").resolve("client.json");
	}

	private static synchronized JsonObject data() {
		if (data == null) {
			data = new JsonObject();
			try {
				if (Files.exists(file())) {
					data = JsonParser.parseString(Files.readString(file(), StandardCharsets.UTF_8)).getAsJsonObject();
				}
			} catch (IOException | RuntimeException e) {
				data = new JsonObject();
			}
		}
		return data;
	}

	public static synchronized boolean bool(String key, boolean otherwise) {
		var value = data().get(key);
		return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isBoolean() ? value.getAsBoolean() : otherwise;
	}

	public static synchronized double number(String key, double otherwise) {
		var value = data().get(key);
		return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isNumber() ? value.getAsDouble() : otherwise;
	}

	public static synchronized void set(String key, boolean value) {
		data().addProperty(key, value);
		save();
	}

	public static synchronized void set(String key, double value) {
		data().addProperty(key, value);
		save();
	}

	private static void save() {
		try {
			Files.createDirectories(file().getParent());
			Files.writeString(file(), data().toString() + "\n", StandardCharsets.UTF_8);
		} catch (IOException e) {
			// not kept: it is only a setting
		}
	}
}
