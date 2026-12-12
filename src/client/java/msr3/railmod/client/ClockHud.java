package msr3.railmod.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.api.EnvType;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.format.DateTimeFormatter;

/**
 * The time the trains keep (the server's clock) at the top right. It can be switched off in the controls settings
 * (a key of its own, not bound until you choose one) or with /railclock; the choice is kept in config/msr3railmod/client.json.
 */
public final class ClockHud {
	private static final DateTimeFormatter FORMAT = DateTimeFormatter.ofPattern("HH:mm:ss");
	private static boolean shown = true;
	private static KeyMapping key;

	private ClockHud() {
	}

	private static Path file() {
		return FabricLoader.getInstance().getConfigDir().resolve("msr3railmod").resolve("client.json");
	}

	private static void load() {
		try {
			if (Files.exists(file())) {
				JsonObject o = JsonParser.parseString(Files.readString(file(), StandardCharsets.UTF_8)).getAsJsonObject();
				shown = !o.has("clock") || o.get("clock").getAsBoolean();
			}
		} catch (IOException | RuntimeException e) {
			shown = true;
		}
	}

	private static void save() {
		try {
			Files.createDirectories(file().getParent());
			Files.writeString(file(), "{\"clock\": " + shown + "}\n", StandardCharsets.UTF_8);
		} catch (IOException e) {
			// not kept: it is only a setting
		}
	}

	public static boolean shown() {
		return shown;
	}

	public static void set(boolean on) {
		shown = on;
		save();
	}

	static void register() {
		load();
		key = KeyBindingHelper.registerKeyBinding(new KeyMapping("key.msr3railmod.clock", GLFW.GLFW_KEY_UNKNOWN,
				"key.categories.msr3railmod"));
		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			while (key.consumeClick()) {
				set(!shown);
			}
		});
		net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback.EVENT.register((dispatcher, registry) ->
				dispatcher.register(net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.literal("railclock")
						.executes(context -> {
							set(!shown);
							context.getSource().sendFeedback(Component.literal(shown ? "時計を表示します" : "時計を隠します"));
							return 1;
						})));
	}

	static void render(GuiGraphics graphics) {
		Minecraft client = Minecraft.getInstance();
		if (!shown || client.player == null || client.options.hideGui || client.getDebugOverlay().showDebugScreen()) {
			return;
		}
		String text = ServerClock.now().format(FORMAT);
		int width = client.font.width(text);
		int x = graphics.guiWidth() - width - 8;
		graphics.fill(x - 4, 4, x + width + 4, 17, 0x90000000);
		graphics.drawString(client.font, text, x, 7, 0xFFFFFFFF);
	}
}
