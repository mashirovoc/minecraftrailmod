package msr3.railmod.client.gui;

import com.mojang.math.Axis;
import msr3.railmod.schedule.Stop;
import msr3.railmod.track.Marker;
import msr3.railmod.track.StationMarker;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;

/** The stations in one straight line with slanted names and minutes from the start. */
final class RouteStrip {
	private static final int SPACING = 34;

	private int scroll;

	void scroll(double wheel) {
		scroll = Math.max(0, scroll - (int) Math.signum(wheel) * SPACING);
	}

	void render(GuiGraphics graphics, Font font, int left, int top, int right, int bottom, List<Stop> stops,
			Function<UUID, Marker> lookup, List<ScheduleData.Time> times, int colour) {
		graphics.fill(left, top, right, bottom, 0xFF1C2B38);
		graphics.fill(left, top, left + 4, bottom, colour | 0xFF000000);
		record Entry(String name, String time, boolean pass) {
		}
		List<Entry> entries = new ArrayList<>();
		int timed = 0;
		for (Stop stop : stops) {
			String time = "";
			if (!stop.pass()) {
				if (times != null && timed < times.size()) {
					time = Integer.toString(Math.round(times.get(timed).arrive() / 60f));
				}
				timed++;
			}
			if (lookup.apply(stop.platform()) instanceof StationMarker station) {
				entries.add(new Entry(station.station(), time, stop.pass()));
			}
		}
		if (entries.isEmpty()) {
			return;
		}
		scroll = Math.min(scroll, Math.max(0, entries.size() * SPACING - (right - left - 40)));
		int y = top + (bottom - top) * 2 / 3;
		int first = left + 24 - scroll;
		graphics.enableScissor(left + 4, top, right, bottom);
		graphics.fill(first, y - 4, first + (entries.size() - 1) * SPACING + 1, y + 5, 0xFFFFFFFF);
		for (int i = 0; i < entries.size(); i++) {
			Entry entry = entries.get(i);
			int x = first + i * SPACING;
			graphics.fill(x - 3, y - 3, x + 4, y + 4, entry.pass() ? 0xFFC0C4C8 : colour | 0xFF000000);
			graphics.drawString(font, entry.time(), x - font.width(entry.time()) / 2, y - 16, 0xFFB8C0C8);
			graphics.pose().pushPose();
			graphics.pose().translate(x - 2, y - 21, 0);
			graphics.pose().mulPose(Axis.ZP.rotationDegrees(-45));
			graphics.drawString(font, entry.name(), 0, 0, entry.pass() ? 0xFF70787F : 0xFFE8ECF0);
			graphics.pose().popPose();
		}
		graphics.disableScissor();
	}
}
