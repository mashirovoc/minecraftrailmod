package msr3.railmod.client.gui;

import msr3.railmod.fare.LookPayload;
import msr3.railmod.fare.PickPayload;
import msr3.railmod.rtm.RtmMachine;
import msr3.railmod.rtm.RtmPacks;
import msr3.railmod.station.SignalKinds;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/** The model to place next, opened by using the item while sneaking. */
public final class PickScreen extends Screen {
	private final int kind;
	private final String current;
	private int page;

	public PickScreen(PickPayload state) {
		super(Component.literal("置くモデルを選ぶ"));
		this.kind = state.kind();
		this.current = state.choice();
	}

	private List<String> choices() {
		if (kind == LookPayload.SIGN || kind == LookPayload.BOARD) {
			return List.of("design:a", "design:b");
		}
		List<String> choices = new ArrayList<>();
		choices.add("");
		if (kind == LookPayload.SIGNAL) {
			SignalKinds.all().forEach(k -> choices.add(SignalKinds.PREFIX + k.id()));
		}
		RtmMachine.Kind wanted = switch (kind) {
			case LookPayload.GATE -> RtmMachine.Kind.TURNSTILE;
			case LookPayload.MACHINE -> RtmMachine.Kind.VENDOR;
			case LookPayload.DOOR -> RtmMachine.Kind.PLATFORM_DOOR;
			default -> RtmMachine.Kind.SIGNAL;
		};
		RtmPacks.machines().values().stream().filter(m -> m.kind() == wanted).forEach(m -> choices.add(m.id()));
		return choices;
	}

	private static String label(String choice) {
		if (choice.isEmpty()) {
			return "標準";
		}
		if (choice.startsWith("design:")) {
			return choice.endsWith("a") ? "デザインA" : "デザインB";
		}
		return choice.startsWith(SignalKinds.PREFIX) ? SignalKinds.of(choice).name() : choice;
	}

	@Override
	protected void init() {
		List<String> choices = choices();
		int rows = Math.max(1, (height - 76) / 22);
		page = Math.max(0, Math.min(page, (choices.size() - 1) / rows));
		for (int i = 0; i < rows && page * rows + i < choices.size(); i++) {
			String choice = choices.get(page * rows + i);
			addRenderableWidget(Button.builder(Component.literal((choice.equals(current) ? "● " : "") + label(choice)), b -> {
				ClientPlayNetworking.send(new PickPayload(kind, choice));
				onClose();
			}).bounds(width / 2 - 110, 28 + i * 22, 220, 20).build());
		}
		if (choices.size() > rows) {
			addRenderableWidget(Button.builder(Component.literal("<"), b -> {
				page--;
				rebuildWidgets();
			}).bounds(width / 2 - 110, height - 40, 40, 20).build()).active = page > 0;
			addRenderableWidget(Button.builder(Component.literal(">"), b -> {
				page++;
				rebuildWidgets();
			}).bounds(width / 2 + 70, height - 40, 40, 20).build()).active = (page + 1) * rows < choices.size();
		}
	}

	@Override
	public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
		super.render(graphics, mouseX, mouseY, partialTick);
		graphics.drawCenteredString(font, title, width / 2, 10, 0xFFFFFFFF);
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
