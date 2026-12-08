package msr3.railmod.client.gui;

import msr3.railmod.fare.GateBlock;
import msr3.railmod.fare.LookPayload;
import msr3.railmod.rtm.RtmPacks;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * The look of a placed gate or machine, and the gate's mode. The list sits at the left
 * and the world stays clear, so each choice is seen on the block itself.
 */
public final class LookScreen extends Screen {
	private final LookPayload start;
	private String model;
	private int mode;
	private int page;

	public LookScreen(LookPayload start) {
		super(Component.translatable("msr3railmod.look.title"));
		this.start = start;
		this.model = start.model();
		this.mode = start.mode();
	}

	private List<String> choices() {
		List<String> choices = new ArrayList<>();
		choices.add("");
		RtmPacks.machines().values().stream().filter(m -> m.gate() == (start.mode() >= 0))
				.forEach(m -> choices.add(m.id()));
		return choices;
	}

	private void send() {
		ClientPlayNetworking.send(new LookPayload(start.pos(), model, mode));
		rebuildWidgets();
	}

	@Override
	protected void init() {
		List<String> choices = choices();
		int rows = Math.max(1, (height - 100) / 22);
		page = Math.max(0, Math.min(page, (choices.size() - 1) / rows));
		for (int i = 0; i < rows && page * rows + i < choices.size(); i++) {
			String choice = choices.get(page * rows + i);
			Component name = choice.isEmpty() ? Component.translatable("msr3railmod.look.standard")
					: Component.literal(choice);
			Button button = Button.builder(name, b -> {
				model = choice;
				send();
			}).bounds(8, 24 + i * 22, 140, 20).build();
			button.active = !choice.equals(model);
			addRenderableWidget(button);
		}
		int bottom = height - 72;
		if (choices.size() > rows) {
			addRenderableWidget(Button.builder(Component.literal("<"), b -> {
				page--;
				rebuildWidgets();
			}).bounds(8, bottom, 68, 20).build()).active = page > 0;
			addRenderableWidget(Button.builder(Component.literal(">"), b -> {
				page++;
				rebuildWidgets();
			}).bounds(80, bottom, 68, 20).build()).active = page < (choices.size() - 1) / rows;
		}
		if (start.mode() >= 0) {
			String key = "msr3railmod.gate.mode." + GateBlock.Mode.values()[mode].getSerializedName();
			addRenderableWidget(Button.builder(
					Component.translatable("msr3railmod.gate.mode", Component.translatable(key)), b -> {
						mode = (mode + 1) % GateBlock.Mode.values().length;
						send();
					}).bounds(8, bottom + 24, 140, 20).build());
		}
		addRenderableWidget(Button.builder(Component.translatable("msr3railmod.screen.done"), b -> onClose())
				.bounds(8, bottom + 48, 140, 20).build());
	}

	@Override
	public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
		super.render(graphics, mouseX, mouseY, partialTick);
		graphics.drawString(font, title, 8, 10, 0xFFFFFFFF);
	}

	@Override
	public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
		graphics.fill(0, 0, 156, height, 0xA0000000);
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
