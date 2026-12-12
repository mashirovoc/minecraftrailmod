package msr3.railmod.client.gui;

import msr3.railmod.net.MarkerChangePayload;
import msr3.railmod.track.DepotMarker;
import msr3.railmod.track.Marker;
import msr3.railmod.track.SpeedMarker;
import msr3.railmod.track.SpotMarker;
import msr3.railmod.track.StationMarker;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.Locale;
import java.util.function.Consumer;

/** Change or delete one marker. */
public final class MarkerEditScreen extends Screen {
	private final Marker marker;
	private String name = "";
	private String platform = "";
	private int length;
	private int kmh;
	private int doors = -1;

	public MarkerEditScreen(Marker marker) {
		super(Component.translatable("msr3railmod.screen.marker_edit", Component.translatable(
				"msr3railmod.screen.kind." + kind(marker).toLowerCase(Locale.ROOT))));
		this.marker = marker;
		switch (marker) {
			case StationMarker m -> {
				name = m.station();
				platform = m.platform();
				length = m.length();
				doors = m.doors().ordinal();
			}
			case DepotMarker m -> {
				name = m.name();
				length = m.length();
			}
			case SpeedMarker m -> kmh = m.kmh();
			case SpotMarker m -> name = m.name();
			default -> {
			}
		}
	}

	private static String kind(Marker marker) {
		return switch (marker) {
			case StationMarker m -> m.stabling() ? "stabling" : "station";
			case DepotMarker m -> "depot";
			case SpeedMarker m -> "speed";
			case SpotMarker m -> "spot";
			default -> marker.getClass().getSimpleName().startsWith("Signal") ? "signal" : "route";
		};
	}

	@Override
	protected void init() {
		int x = width / 2 - 102;
		int y = height / 2 - 40;
		if (marker instanceof SpeedMarker) {
			int[] steps = {-10, -5, 5, 10};
			for (int i = 0; i < steps.length; i++) {
				int step = steps[i];
				button(x + i * 52, y + 28, 48, Component.literal((step > 0 ? "+" : "") + step),
						() -> kmh = Math.max(SpeedMarker.STEP, Math.min(SpeedMarker.MAX, kmh + step)));
			}
		} else if (marker instanceof SpotMarker) {
			field(x, y, 204, name, "msr3railmod.screen.spot_name", v -> name = v);
		} else if (marker instanceof StationMarker || marker instanceof DepotMarker) {
			boolean station = marker instanceof StationMarker;
			field(x, y, station ? 150 : 204, name, "msr3railmod.screen.name", v -> name = v);
			if (station) {
				field(x + 156, y, 48, platform, "msr3railmod.screen.platform", v -> platform = v);
			}
			button(x, y + 28, 100, Component.literal("-20 m"), () -> length = Math.max(20, length - 20));
			button(x + 104, y + 28, 100, Component.literal("+20 m"), () -> length = Math.min(400, length + 20));
			if (station) {
				button(x, y + 50, 204, Component.translatable("msr3railmod.screen.doors." + doors), () -> {
					doors = (doors + 1) % 3;
					rebuildWidgets();
				});
			}
		}
		button(x, y + 72, 100, Component.translatable("msr3railmod.screen.remove"), () -> send(true));
		boolean editable = marker instanceof SpeedMarker || marker instanceof StationMarker
				|| marker instanceof DepotMarker || marker instanceof SpotMarker;
		button(x + 104, y + 72, 100, Component.translatable(editable ? "msr3railmod.screen.save"
				: "msr3railmod.screen.back"), () -> {
			if (editable) {
				send(false);
			} else {
				onClose();
			}
		});
	}

	private void send(boolean delete) {
		ClientPlayNetworking.send(new MarkerChangePayload(marker.id(), delete, name, platform, length, kmh, doors));
		onClose();
	}

	private void button(int x, int y, int w, Component label, Runnable press) {
		addRenderableWidget(Button.builder(label, b -> press.run()).bounds(x, y, w, 20).build());
	}

	private void field(int x, int y, int w, String value, String hint, Consumer<String> changed) {
		EditBox box = new EditBox(font, x, y, w, 20, Component.translatable(hint));
		box.setMaxLength(w < 60 ? 8 : 32);
		box.setValue(value);
		box.setHint(Component.translatable(hint));
		box.setResponder(changed);
		addRenderableWidget(box);
	}

	@Override
	public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
		super.render(graphics, mouseX, mouseY, partialTick);
		graphics.drawCenteredString(font, title, width / 2, height / 2 - 62, 0xFFFFFF);
		if (marker instanceof SpeedMarker) {
			graphics.drawCenteredString(font, kmh + " km/h", width / 2, height / 2 - 28, 0xFFFF55);
		} else if (marker instanceof StationMarker || marker instanceof DepotMarker) {
			graphics.drawCenteredString(font, Component.translatable("msr3railmod.screen.length", length), width / 2,
					height / 2 + 14, 0xFFFF55);
		}
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
