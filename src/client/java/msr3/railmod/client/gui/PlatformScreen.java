package msr3.railmod.client.gui;

import msr3.railmod.build.PlatformPayload;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.function.IntConsumer;

/** The platform tool's settings, kept while the game runs. */
public final class PlatformScreen extends Screen {
	private static PlatformPayload settings = PlatformPayload.DEFAULT;

	public PlatformScreen() {
		super(Component.literal("ホーム設置ツール"));
	}

	private void set(PlatformPayload next) {
		settings = next.checked();
		rebuildWidgets();
	}

	private void row(int y, String label, int step, IntConsumer change) {
		addRenderableWidget(Button.builder(Component.literal("-"), b -> change.accept(-step))
				.bounds(width / 2 - 110, y, 30, 20).build());
		addRenderableWidget(Button.builder(Component.literal(label), b -> change.accept(step))
				.bounds(width / 2 - 76, y, 152, 20).build());
		addRenderableWidget(Button.builder(Component.literal("+"), b -> change.accept(step))
				.bounds(width / 2 + 80, y, 30, 20).build());
	}

	@Override
	protected void init() {
		PlatformPayload s = settings;
		String side = s.side() == 0 ? "両側" : s.side() > 0 ? "右側" : "左側";
		addRenderableWidget(Button.builder(Component.literal("線路の: " + side), b -> set(new PlatformPayload(
				s.side() == 1 ? -1 : s.side() == -1 ? 0 : 1, s.length(), s.width(), s.height(), s.gap(), s.remove())))
				.bounds(width / 2 - 110, 30, 220, 20).build());
		row(54, "長さ " + s.length() + " m", 10, d -> set(new PlatformPayload(s.side(), s.length() + d, s.width(), s.height(), s.gap(), s.remove())));
		row(78, "幅 " + s.width() + " m", 1, d -> set(new PlatformPayload(s.side(), s.length(), s.width() + d, s.height(), s.gap(), s.remove())));
		row(102, "高さ " + s.height() / 10.0 + " m(レールから)", 1, d -> set(new PlatformPayload(s.side(), s.length(), s.width(), s.height() + d, s.gap(), s.remove())));
		row(126, "線路中心から " + s.gap() / 4.0 + " m", 1, d -> set(new PlatformPayload(s.side(), s.length(), s.width(), s.height(), s.gap() + d, s.remove())));
		addRenderableWidget(Button.builder(Component.literal(s.remove() ? "モード: ホームを消す" : "モード: ホームを置く"), b -> set(
				new PlatformPayload(s.side(), s.length(), s.width(), s.height(), s.gap(), !s.remove())))
				.bounds(width / 2 - 110, 150, 220, 20).build());
		addRenderableWidget(Button.builder(Component.translatable("msr3railmod.screen.done"), b -> onClose())
				.bounds(width / 2 - 50, 180, 100, 20).build());
	}

	@Override
	public void onClose() {
		ClientPlayNetworking.send(settings);
		super.onClose();
	}

	@Override
	public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
		super.render(graphics, mouseX, mouseY, partialTick);
		graphics.drawCenteredString(font, title, width / 2, 10, 0xFFFFFFFF);
		graphics.drawCenteredString(font, "線路を右クリックした位置から、向いている方へ引きます", width / 2, 206, 0xFFA0A0A0);
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
