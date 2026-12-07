package msr3.railmod.client.gui;

import msr3.railmod.net.MarkerSettingsPayload;
import msr3.railmod.track.SpeedMarker;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

public final class MarkerScreen extends Screen {
	private static int kmh = 60;
	private static boolean oneWay;

	public MarkerScreen() {
		super(Component.translatable("msr3railmod.screen.marker"));
	}

	@Override
	protected void init() {
		int x = width / 2;
		int y = height / 2;
		int[] steps = {-10, -5, 5, 10};
		for (int i = 0; i < steps.length; i++) {
			int step = steps[i];
			addRenderableWidget(Button.builder(Component.literal((step > 0 ? "+" : "") + step),
							b -> kmh = Math.max(SpeedMarker.STEP, Math.min(SpeedMarker.MAX, kmh + step)))
					.bounds(x - 102 + i * 52, y - 10, 48, 20).build());
		}
		addRenderableWidget(Button.builder(directionLabel(), b -> {
			oneWay = !oneWay;
			b.setMessage(directionLabel());
		}).bounds(x - 102, y + 16, 204, 20).build());
		addRenderableWidget(Button.builder(Component.translatable("msr3railmod.screen.done"), b -> onClose())
				.bounds(x - 102, y + 42, 204, 20).build());
	}

	private static Component directionLabel() {
		return Component.translatable(oneWay ? "msr3railmod.screen.marker.one_way" : "msr3railmod.screen.marker.both");
	}

	@Override
	public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
		super.render(graphics, mouseX, mouseY, partialTick);
		graphics.drawCenteredString(font, title, width / 2, height / 2 - 52, 0xFFFFFF);
		graphics.drawCenteredString(font, kmh + " km/h", width / 2, height / 2 - 30, 0xFFFF55);
	}

	@Override
	public void onClose() {
		ClientPlayNetworking.send(new MarkerSettingsPayload(kmh, oneWay));
		super.onClose();
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
