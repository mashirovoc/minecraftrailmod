package msr3.railmod.client;

import msr3.railmod.net.DriveStatePayload;
import msr3.railmod.schedule.ServiceTime;
import msr3.railmod.sim.Protection;
import msr3.railmod.vehicle.CarEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

/** Speed, limit, signal, notch, next stop and protection state while driving. */
public final class DriveHud {
	private static final int[] ASPECT_COLORS = {0xFFFF3030, 0xFFFFC000, 0xFFFFE040, 0xFFB0E040, 0xFF30E060, 0xFF20FFB0};
	private static final String[] ASPECTS = {"R", "YY", "Y", "YG", "G", "GG"};

	private static DriveStatePayload state = DriveStatePayload.OFF;

	private DriveHud() {
	}

	static void update(DriveStatePayload next) {
		state = next;
	}

	public static DriveStatePayload state() {
		return state;
	}

	static void render(GuiGraphics graphics) {
		Minecraft client = Minecraft.getInstance();
		if (!state.manual() || client.player == null || !(client.player.getVehicle() instanceof CarEntity)
				|| client.options.hideGui) {
			return;
		}
		var font = client.font;
		int x = 8;
		int y = 8;
		graphics.fill(x - 4, y - 4, x + 180, y + 92, 0xA0000000);
		graphics.drawString(font, Math.round(state.speed()) + " km/h  /  " + Math.round(state.limit()) + " km/h",
				x, y, state.speed() > state.limit() + 1 ? 0xFFFF6060 : 0xFFFFFFFF);

		String notch = state.notch() <= Protection.EMERGENCY ? "EB" : state.notch() > 0 ? "P" + state.notch()
				: state.notch() < 0 ? "B" + -state.notch() : "N";
		graphics.drawString(font, Component.translatable("msr3railmod.hud.notch", notch), x, y + 14,
				state.notch() < 0 ? 0xFFFFA040 : state.notch() > 0 ? 0xFF60C0FF : 0xFFFFFFFF);

		if (state.aspect() >= 0) {
			graphics.drawString(font, Component.translatable("msr3railmod.hud.signal", ASPECTS[state.aspect()],
					Math.max(0, Math.round(state.signalDistance()))), x, y + 28, ASPECT_COLORS[state.aspect()]);
		} else {
			graphics.drawString(font, Component.translatable("msr3railmod.hud.no_signal"), x, y + 28, 0xFFAAAAAA);
		}
		graphics.drawString(font, Component.translatable("msr3railmod.hud.stop", state.station(),
				Math.round(state.toStop())), x, y + 42, 0xFFFFFFFF);
		String departure = state.departure() < 0 ? "--:--:--" : ServiceTime.format(state.departure());
		graphics.drawString(font, Component.translatable("msr3railmod.hud.departure", departure, state.delay()),
				x, y + 56, state.delay() >= 5 ? 0xFFFF8080 : 0xFFFFFFFF);

		if (state.ats() == Protection.Ats.EMERGENCY.ordinal()) {
			graphics.drawString(font, Component.translatable("msr3railmod.hud.ats_emergency"), x, y + 72, 0xFFFF3030);
		} else if (state.ats() == Protection.Ats.WARNING.ordinal()) {
			graphics.drawString(font, Component.translatable("msr3railmod.hud.ats_warning"), x, y + 72, 0xFFFFE040);
		} else if (state.atc()) {
			graphics.drawString(font, Component.translatable("msr3railmod.hud.atc"), x, y + 72, 0xFFFFA040);
		}
	}
}
