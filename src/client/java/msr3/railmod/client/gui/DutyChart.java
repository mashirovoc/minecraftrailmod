package msr3.railmod.client.gui;

import msr3.railmod.client.ServerClock;
import msr3.railmod.schedule.Departure;
import msr3.railmod.schedule.Service;
import msr3.railmod.schedule.ServiceTime;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/**
 * Duties as a time chart: one row per formation, a bar per trip in the route's colour,
 * the turnaround between trips in blue (red when too short), and a row of trips not yet
 * assigned. Wheel zooms the time axis, dragging moves along it.
 */
final class DutyChart {
	private static final int LABEL = 52;
	private static final int HEADER = 12;
	private static final int ROW = 16;

	/** One departure with its place on the time axis (service-day seconds). */
	record Work(Service service, Departure departure, int time, int arrival) {
	}

	private record Bar(Work work, int x0, int y0, int x1) {
	}

	// view, kept while the game runs
	private static double pixelsPerHour;
	private static double from = -1;
	private static int scroll;

	private final List<Bar> bars = new ArrayList<>();
	UUID selectedDeparture;
	int selectedRow;

	int left;
	int top;
	int right;
	int bottom;

	void bounds(int x0, int y0, int x1, int y1) {
		left = x0;
		top = y0;
		right = x1;
		bottom = y1;
	}

	boolean contains(double x, double y) {
		return x >= left && x < right && y >= top && y < bottom;
	}

	static List<Work> work(ScheduleData data, UUID formation) {
		List<Work> result = new ArrayList<>();
		for (Service service : data.services()) {
			List<ScheduleData.Time> times = data.times().get(service.id());
			for (Departure departure : service.departures()) {
				if (departure.formation().equals(formation)) {
					int time = departure.time() < data.dayStart() ? departure.time() + 86400 : departure.time();
					int arrival = times == null ? time + 60 : time + times.get(times.size() - 1).arrive();
					result.add(new Work(service, departure, time, arrival));
				}
			}
		}
		result.sort(Comparator.comparingInt(Work::time));
		return result;
	}

	private static int now(ScheduleData data) {
		int seconds = ServerClock.now().toLocalTime().toSecondOfDay();
		return seconds < data.dayStart() ? seconds + 86400 : seconds;
	}

	private int x(double seconds) {
		return (int) Math.round(left + LABEL + (seconds - from) / 3600 * pixelsPerHour);
	}

	void drag(double dx) {
		from -= dx / pixelsPerHour * 3600;
	}

	void zoom(double wheel, double mouseX) {
		double under = from + (mouseX - left - LABEL) / pixelsPerHour * 3600;
		pixelsPerHour = Math.max(20, Math.min(2400, pixelsPerHour * Math.pow(1.25, wheel)));
		from = under - (mouseX - left - LABEL) / pixelsPerHour * 3600;
	}

	/** Selects the bar or row under the mouse. */
	boolean click(double mouseX, double mouseY) {
		if (!contains(mouseX, mouseY) || mouseY < top + HEADER) {
			return false;
		}
		selectedRow = scroll + (int) (mouseY - top - HEADER) / ROW;
		for (Bar bar : bars) {
			if (mouseX >= bar.x0() && mouseX <= bar.x1() && mouseY >= bar.y0() && mouseY < bar.y0() + ROW) {
				selectedDeparture = bar.work().departure().id();
				return true;
			}
		}
		selectedDeparture = null;
		return true;
	}

	void render(GuiGraphics graphics, Font font, ScheduleData data) {
		graphics.fill(left, top, right, bottom, 0xFF141C26);
		if (from < 0) {
			// start at the first trip of the day, or around now
			int first = data.services().stream().flatMap(s -> s.departures().stream())
					.mapToInt(d -> d.time() < data.dayStart() ? d.time() + 86400 : d.time()).min().orElse(now(data));
			from = Math.max(0, first - 300);
			// fit the day's trips into the width, but keep each of them readable
			int last = data.services().stream().flatMap(s -> s.departures().stream())
					.mapToInt(d -> d.time() < data.dayStart() ? d.time() + 86400 : d.time()).max().orElse(first);
			pixelsPerHour = Math.max(240, Math.min(1200, (right - left - LABEL) * 3600.0 / (last - from + 600)));
		}
		bars.clear();
		graphics.enableScissor(left + LABEL, top, right, bottom);
		// time grid: hours, or finer when zoomed in
		int step = pixelsPerHour > 900 ? 300 : pixelsPerHour > 300 ? 900 : 3600;
		for (int t = (int) (from / step) * step; x(t) < right; t += step) {
			graphics.fill(x(t), top + HEADER, x(t) + 1, bottom, 0xFF2A3644);
			String label = step == 3600 ? String.format("%02d", t / 3600 % 24)
					: String.format("%02d:%02d", t / 3600 % 24, t / 60 % 60);
			graphics.drawString(font, label, x(t) + 2, top + 2, 0xFFB0B8C0);
		}
		graphics.disableScissor();

		int rows = data.formations().size() + 1;
		int visible = Math.max(1, (bottom - top - HEADER) / ROW);
		scroll = Math.max(0, Math.min(scroll, rows - visible));
		selectedRow = Math.max(0, Math.min(selectedRow, rows - 1));
		for (int row = scroll; row < rows && row - scroll < visible; row++) {
			boolean free = row == data.formations().size();
			int y = top + HEADER + (row - scroll) * ROW;
			if (row == selectedRow) {
				graphics.fill(left, y, right, y + ROW, 0x303090FF);
			}
			String name = free ? net.minecraft.network.chat.Component.translatable("msr3railmod.screen.free_row")
					.getString() : data.formations().get(row).name();
			graphics.drawString(font, font.plainSubstrByWidth(name, LABEL - 4), left + 3, y + 4, 0xFFFFFFFF);

			List<Work> duty = work(data, free ? Departure.UNASSIGNED : data.formations().get(row).id());
			graphics.enableScissor(left + LABEL, top, right, bottom);
			for (int i = 0; i < duty.size(); i++) {
				Work work = duty.get(i);
				if (!free && i + 1 < duty.size()) {
					int gap = duty.get(i + 1).time() - work.arrival();
					if (gap <= data.stayOut()) {
						graphics.fill(x(work.arrival()), y + 5, x(duty.get(i + 1).time()), y + 11,
								gap < data.minTurnaround() ? 0xFFE05050 : 0xFF2080E0);
					}
				}
				int x0 = x(work.time());
				int x1 = Math.max(x0 + 3, x(work.arrival()));
				boolean chosen = work.departure().id().equals(selectedDeparture);
				graphics.fill(x0, y + 2, x1, y + ROW - 2, chosen ? 0xFFFFFFFF : 0xFF101010);
				graphics.fill(x0 + 1, y + 3, x1 - 1, y + ROW - 3, work.service().typeColor() | 0xFF000000);
				String label = font.plainSubstrByWidth(work.service().name(), Math.max(0, x1 - x0 - 4));
				graphics.drawString(font, label, x0 + 2, y + 4, 0xFFFFFFFF);
				bars.add(new Bar(work, x0, y, x1));
			}
			graphics.disableScissor();
		}
		int nowX = x(now(data));
		if (nowX > left + LABEL && nowX < right) {
			graphics.fill(nowX, top + HEADER, nowX + 1, bottom, 0xFFFFE040);
		}
		bars.stream().filter(b -> b.work().departure().id().equals(selectedDeparture)).findFirst().ifPresent(b -> {
			Work w = b.work();
			String text = ServiceTime.format(w.time()) + " → " + ServiceTime.format(w.arrival()) + "  " + w.service().name();
			graphics.drawString(font, text, left, bottom + 4, 0xFFFFFF80);
		});
	}
}
