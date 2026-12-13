package msr3.railmod.client;

import msr3.railmod.net.RideInfoPayload;
import msr3.railmod.vehicle.CarEntity;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

/** While riding: the train's type and destination, how it is running, and the stops it has still to make, under the clock. */
public final class RideHud {
	/** How many stops are listed; the last station is always among them. */
	private static final int LISTED = 6;

	private static boolean shown = true;
	private static RideInfoPayload info;
	private static long heard;

	private RideHud() {
	}

	static void register() {
		shown = ClientConfig.bool("rideInfo", true);
		ClientCommandRegistrationCallback.EVENT.register((dispatcher, registry) -> dispatcher.register(
				ClientCommandManager.literal("railinfo").executes(context -> {
					ClientConfig.set("rideInfo", shown = !shown);
					context.getSource().sendFeedback(Component.literal(shown ? "乗車案内を表示します" : "乗車案内を隠します"));
					return 1;
				})));
	}

	static void receive(RideInfoPayload payload) {
		info = payload;
		heard = System.currentTimeMillis();
	}

	static void render(GuiGraphics graphics) {
		Minecraft client = Minecraft.getInstance();
		if (!shown || info == null || System.currentTimeMillis() - heard > 3000 || client.player == null
				|| !(client.player.getVehicle() instanceof CarEntity car) || client.options.hideGui
				|| client.getDebugOverlay().showDebugScreen()) {
			return;
		}
		var font = client.font;
		java.util.List<String> lines = new java.util.ArrayList<>();
		var stops = info.stops();
		// speed and time keeping first, then the way ahead
		String time = info.late() < 5 ? "定刻" : info.late() < 60 ? "遅れ " + info.late() + "秒"
				: "遅れ " + info.late() / 60 + "分" + info.late() % 60 + "秒";
		lines.add(Math.round(Math.abs(car.speed())) + " km/h　" + time);
		int first = lines.size();
		for (int i = 0; i < stops.size(); i++) {
			if (i < LISTED - 1 || i == stops.size() - 1) {
				lines.add((i == 0 ? info.standing() ? "ただいま " : "次は " : "　") + stops.get(i)
						+ (i == 0 && !info.platform().isEmpty() ? " " + info.platform() + "番線" : ""));
			} else if (i == LISTED - 1) {
				lines.add("　…");
			}
		}
		String head = info.destination().isEmpty() ? "" : info.destination() + "行き";
		int badge = info.kind().isEmpty() ? 0 : font.width(info.kind()) + 6;
		int width = badge + (head.isEmpty() ? 0 : 4 + font.width(head));
		for (String line : lines) {
			width = Math.max(width, font.width(line));
		}
		int right = graphics.guiWidth() - 4;
		int left = right - width - 8;
		// under the clock
		int top = 20;
		graphics.fill(left, top, right, top + 15 + lines.size() * 10 + 2, 0x90000000);
		graphics.fill(left + 4, top + 2, left + 4 + badge, top + 13, 0xFF000000 | info.color());
		graphics.drawString(font, info.kind(), left + 7, top + 4, 0xFFFFFFFF);
		graphics.drawString(font, head, left + 8 + badge, top + 4, 0xFFFFFFFF);
		for (int i = 0; i < lines.size(); i++) {
			graphics.drawString(font, lines.get(i), left + 4, top + 16 + i * 10, i == first ? 0xFFFFE070 : i < first ? info.late() < 60 ? 0xFFFFFFFF : 0xFFFF8070 : 0xFFD8D8D8);
		}
	}
}
