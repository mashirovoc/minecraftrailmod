package msr3.railmod.client.gui;

import msr3.railmod.net.MarkerSettingsPayload;
import msr3.railmod.net.MarkerSettingsPayload.Kind;
import msr3.railmod.track.SpeedMarker;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.Locale;
import java.util.function.Consumer;

/** Settings of one marker item; remembered while the game runs. */
public final class MarkerScreen extends Screen {
	private static int kmh = 60;
	private static boolean oneWay;
	private static String station = "";
	private static String stabling = "";
	private static String depot = "";
	private static String platform = "1";
	private static int length = 100;
	private static int doors = 2;

	private final Kind kind;

	public MarkerScreen(Kind kind) {
		super(Component.translatable("msr3railmod.screen.kind." + kind.name().toLowerCase(Locale.ROOT)));
		this.kind = kind;
	}

	@Override
	protected void init() {
		int x = width / 2 - 102;
		int y = height / 2 - 40;
		if (kind != Kind.SIGNAL) {
			button(x, y, 204, directionLabel(), b -> {
				oneWay = !oneWay;
				b.setMessage(directionLabel());
			});
		}
		switch (kind) {
			case SPEED -> {
				int[] steps = {-10, -5, 5, 10};
				for (int i = 0; i < steps.length; i++) {
					int step = steps[i];
					button(x + i * 52, y + 40, 48, Component.literal((step > 0 ? "+" : "") + step),
							b -> kmh = Math.max(SpeedMarker.STEP, Math.min(SpeedMarker.MAX, kmh + step)));
				}
			}
			case STATION, STABLING -> {
				boolean station = kind == Kind.STATION;
				field(x, y + 28, 150, station ? MarkerScreen.station : stabling,
						station ? "msr3railmod.screen.station_name" : "msr3railmod.screen.stabling_name", v -> {
							if (station) {
								MarkerScreen.station = v;
							} else {
								stabling = v;
							}
						});
				field(x + 156, y + 28, 48, platform, "msr3railmod.screen.platform", v -> platform = v);
				button(x, y + 52, 100, lengthLabel(), b -> {
					length = length >= 200 ? 40 : length + 20;
					b.setMessage(lengthLabel());
				});
				button(x + 104, y + 52, 100, doorsLabel(), b -> {
					doors = (doors + 1) % 3;
					b.setMessage(doorsLabel());
				});
			}
			case DEPOT -> field(x, y + 28, 204, depot, "msr3railmod.screen.depot_name", v -> depot = v);
			case SIGNAL -> {
			}
		}
		button(x, y + 84, 204, Component.translatable("msr3railmod.screen.done"), b -> onClose());
	}

	private void button(int x, int y, int w, Component label, Button.OnPress press) {
		addRenderableWidget(Button.builder(label, press).bounds(x, y, w, 20).build());
	}

	private void field(int x, int y, int w, String value, String hint, Consumer<String> changed) {
		EditBox box = new EditBox(font, x, y, w, 20, Component.translatable(hint));
		box.setMaxLength(w < 60 ? 8 : 32);
		box.setValue(value);
		box.setHint(Component.translatable(hint));
		box.setResponder(changed);
		addRenderableWidget(box);
	}

	private static Component directionLabel() {
		return Component.translatable(oneWay ? "msr3railmod.screen.marker.one_way" : "msr3railmod.screen.marker.both");
	}

	private static Component lengthLabel() {
		return Component.translatable("msr3railmod.screen.length", length);
	}

	private static Component doorsLabel() {
		return Component.translatable("msr3railmod.screen.doors." + doors);
	}

	@Override
	public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
		super.render(graphics, mouseX, mouseY, partialTick);
		graphics.drawCenteredString(font, title, width / 2, height / 2 - 62, 0xFFFFFF);
		if (kind == Kind.SPEED) {
			graphics.drawCenteredString(font, kmh + " km/h", width / 2, height / 2 - 14, 0xFFFF55);
		} else if (kind == Kind.SIGNAL) {
			graphics.drawCenteredString(font, Component.translatable("msr3railmod.screen.signal_help"), width / 2,
					height / 2 - 20, 0xFFC0C0C0);
		}
	}

	@Override
	public void onClose() {
		String name = kind == Kind.DEPOT ? depot : kind == Kind.STABLING ? stabling : station;
		ClientPlayNetworking.send(new MarkerSettingsPayload(kind, kmh, oneWay, name, platform, length, doors));
		super.onClose();
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
