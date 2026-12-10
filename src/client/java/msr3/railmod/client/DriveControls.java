package msr3.railmod.client;

import msr3.railmod.net.DriveInputPayload;
import msr3.railmod.net.DriveInputPayload.Action;
import msr3.railmod.vehicle.CarEntity;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.KeyMapping;
import org.lwjgl.glfw.GLFW;

import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;

/** The driving keys; they can be changed in the controls settings. */
public final class DriveControls {
	public static final Map<Action, KeyMapping> KEYS = new EnumMap<>(Action.class);

	private DriveControls() {
	}

	static void register() {
		key(Action.POWER, GLFW.GLFW_KEY_UP);
		key(Action.BRAKE, GLFW.GLFW_KEY_DOWN);
		key(Action.EMERGENCY, GLFW.GLFW_KEY_B);
		key(Action.DOOR_LEFT, GLFW.GLFW_KEY_LEFT);
		key(Action.DOOR_RIGHT, GLFW.GLFW_KEY_RIGHT);
		key(Action.HORN, GLFW.GLFW_KEY_H);
		// the button to get off a bus
		KeyMapping button = KeyBindingHelper.registerKeyBinding(new KeyMapping("key.msr3railmod.stop_button",
				GLFW.GLFW_KEY_G, "key.categories.msr3railmod"));
		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			while (button.consumeClick()) {
				if (client.player != null && client.player.getVehicle() instanceof msr3.railmod.road.RoadCarEntity) {
					ClientPlayNetworking.send(new msr3.railmod.road.StopRequestPayload());
				}
			}
		});
		ClientTickEvents.END_CLIENT_TICK.register(client -> KEYS.forEach((action, mapping) -> {
			while (mapping.consumeClick()) {
				if (client.player != null && client.player.getVehicle() instanceof CarEntity) {
					ClientPlayNetworking.send(new DriveInputPayload(action));
				}
			}
		}));
	}

	private static void key(Action action, int code) {
		KEYS.put(action, KeyBindingHelper.registerKeyBinding(new KeyMapping(
				"key.msr3railmod." + action.name().toLowerCase(Locale.ROOT), code, "key.categories.msr3railmod")));
	}
}
