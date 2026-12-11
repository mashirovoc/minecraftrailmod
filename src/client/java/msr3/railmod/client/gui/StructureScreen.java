package msr3.railmod.client.gui;

import msr3.railmod.build.StructurePayload;
import msr3.railmod.build.StructureTool;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.function.IntFunction;

/** A build tool's settings, kept while the game runs. */
public final class StructureScreen extends Screen {
	private static final StructurePayload[] SETTINGS = {StructurePayload.preset(0), StructurePayload.preset(1),
			StructurePayload.preset(2)};
	private final int tool;
	private int y;

	public StructureScreen(int tool) {
		super(Component.literal(new String[] {"トンネルツール", "線路床ツール", "架線ツール"}[tool]));
		this.tool = tool;
	}

	private void set(int length, int width, int height, int style, int spacing, int mode) {
		SETTINGS[tool] = new StructurePayload(tool, length, width, height, style, spacing, mode).checked();
		rebuildWidgets();
	}

	private void row(String label, int step, IntFunction<Runnable> change) {
		addRenderableWidget(Button.builder(Component.literal("-"), b -> change.apply(-step).run())
				.bounds(width / 2 - 110, y, 30, 20).build());
		addRenderableWidget(Button.builder(Component.literal(label), b -> change.apply(step).run())
				.bounds(width / 2 - 76, y, 152, 20).build());
		addRenderableWidget(Button.builder(Component.literal("+"), b -> change.apply(step).run())
				.bounds(width / 2 + 80, y, 30, 20).build());
		y += 22;
	}

	private void choice(String label, Runnable next) {
		addRenderableWidget(Button.builder(Component.literal(label), b -> next.run())
				.bounds(width / 2 - 110, y, 220, 20).build());
		y += 22;
	}

	@Override
	protected void init() {
		StructurePayload s = SETTINGS[tool];
		y = 28;
		row("長さ " + s.length() + " m", 8, d -> () -> set(s.length() + d, s.width(), s.height(), s.style(), s.spacing(), s.mode()));
		if (tool == StructurePayload.WIRE) {
			row("架線の高さ " + s.height() / 10.0 + " m", 1, d -> () -> set(s.length(), s.width(), s.height() + d, s.style(), s.spacing(), s.mode()));
			row("柱の間隔 " + s.spacing() + " m", 5, d -> () -> set(s.length(), s.width(), s.height(), s.style(), s.spacing() + d, s.mode()));
			row("柱の位置: 中心から " + s.width() + " m", 1, d -> () -> set(s.length(), s.width() + d, s.height(), s.style(), s.spacing(), s.mode()));
			choice("柱は線路の" + (s.style() < 0 ? "左側" : "右側"), () -> set(s.length(), s.width(), s.height(), s.style() < 0 ? 1 : -1, s.spacing(), s.mode()));
			choice(s.mode() == StructureTool.REMOVE ? "モード: 架線を消す" : "モード: 架線を張る",
					() -> set(s.length(), s.width(), s.height(), s.style(), s.spacing(), s.mode() == StructureTool.REMOVE ? 0 : StructureTool.REMOVE));
		} else {
			row("幅 " + s.width() + " m", 1, d -> () -> set(s.length(), s.width() + d, s.height(), s.style(), s.spacing(), s.mode()));
			if (tool == StructurePayload.TUNNEL) {
				if (s.style() != 2) {
					row("高さ " + s.height() / 10.0 + " m", 5, d -> () -> set(s.length(), s.width(), s.height() + d, s.style(), s.spacing(), s.mode()));
				}
				choice("形: " + new String[] {"四角", "アーチ", "シールド(円形・高さは幅で決まる)"}[Math.max(0, s.style())],
						() -> set(s.length(), s.width(), s.height(), (s.style() + 1) % 3, s.spacing(), s.mode()));
				row(s.spacing() == 0 ? "照明なし" : "照明の間隔 " + s.spacing() + " m", 4, d -> () -> set(s.length(), s.width(), s.height(), s.style(), s.spacing() + d, s.mode()));
				choice("モード: " + new String[] {"掘って内装を付ける", "掘るだけ", "内装だけ", "内装を消す"}[s.mode()],
						() -> set(s.length(), s.width(), s.height(), s.style(), s.spacing(), (s.mode() + 1) % 4));
			} else {
				row("厚さ " + s.height() / 10 + " ブロック", 10, d -> () -> set(s.length(), s.width(), s.height() + d, s.style(), s.spacing(), s.mode()));
			}
		}
		addRenderableWidget(Button.builder(Component.translatable("msr3railmod.screen.done"), b -> onClose())
				.bounds(width / 2 - 50, y + 4, 100, 20).build());
	}

	@Override
	public void onClose() {
		ClientPlayNetworking.send(SETTINGS[tool]);
		super.onClose();
	}

	@Override
	public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
		super.render(graphics, mouseX, mouseY, partialTick);
		graphics.drawCenteredString(font, title, width / 2, 10, 0xFFFFFFFF);
		String hint = tool == StructurePayload.BED ? "敷くブロックは、ブロックをShift+右クリックで選びます(初期は砂利)"
				: "線路を右クリックした位置から、向いている方へ引きます";
		graphics.drawCenteredString(font, hint, width / 2, y + 30, 0xFFA0A0A0);
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
