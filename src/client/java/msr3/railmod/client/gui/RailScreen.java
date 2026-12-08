package msr3.railmod.client.gui;

import msr3.railmod.net.RailStylePayload;
import msr3.railmod.rtm.RtmPacks;
import msr3.railmod.track.RailStyle;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/** Choose the gauge, then the rail the track tool lays. */
public final class RailScreen extends Screen {
	private static final int ROWS = 6;
	private static int gauge = 1067;
	private static int page;
	private static String chosen = RailStyle.NARROW;

	public RailScreen() {
		super(Component.translatable("msr3railmod.screen.rail"));
	}

	private static List<String> styles() {
		List<String> styles = new ArrayList<>();
		styles.add(gauge == 1435 ? RailStyle.STANDARD : RailStyle.NARROW);
		RtmPacks.rails().values().stream().filter(r -> r.gaugeMm() == gauge).forEach(r -> styles.add(r.id()));
		return styles;
	}

	@Override
	protected void init() {
		int x = width / 2 - 140;
		int y = height / 2 - 95;
		int[] gauges = {1067, 1435};
		for (int i = 0; i < gauges.length; i++) {
			int value = gauges[i];
			button(x + i * 142, y, 138, Component.literal(value + "mm"), () -> {
				gauge = value;
				page = 0;
				rebuildWidgets();
			}).active = gauge != value;
		}
		List<String> styles = styles();
		int last = (styles.size() - 1) / (ROWS * 2);
		page = Math.max(0, Math.min(page, last));
		for (int i = 0; i < ROWS * 2 && page * ROWS * 2 + i < styles.size(); i++) {
			String style = styles.get(page * ROWS * 2 + i);
			Component label = style.equals(RailStyle.NARROW) || style.equals(RailStyle.STANDARD)
					? Component.translatable("msr3railmod.screen.rail.builtin", gauge)
					: Component.literal(style);
			button(x + i % 2 * 142, y + 24 + i / 2 * 22, 138, label, () -> {
				chosen = style;
				ClientPlayNetworking.send(new RailStylePayload(style));
				onClose();
			}).active = !style.equals(chosen);
		}
		button(x, y + 160, 60, Component.literal("<"), () -> {
			page--;
			rebuildWidgets();
		}).active = page > 0;
		button(x + 64, y + 160, 60, Component.literal(">"), () -> {
			page++;
			rebuildWidgets();
		}).active = page < last;
		button(x + 142, y + 160, 138, Component.translatable("msr3railmod.screen.done"), this::onClose);
	}

	private Button button(int x, int y, int w, Component label, Runnable press) {
		return addRenderableWidget(Button.builder(label, b -> press.run()).bounds(x, y, w, 20).build());
	}

	@Override
	public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
		super.render(graphics, mouseX, mouseY, partialTick);
		graphics.drawCenteredString(font, title, width / 2, height / 2 - 108, 0xFFFFFF);
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
