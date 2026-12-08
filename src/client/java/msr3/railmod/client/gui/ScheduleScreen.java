package msr3.railmod.client.gui;

import msr3.railmod.client.ClientTrack;
import msr3.railmod.client.ServerClock;
import msr3.railmod.net.ScheduleEditPayload;
import msr3.railmod.schedule.Departure;
import msr3.railmod.schedule.Line;
import msr3.railmod.schedule.ScheduleNbt;
import msr3.railmod.schedule.Service;
import msr3.railmod.schedule.ServiceTime;
import msr3.railmod.schedule.Stop;
import msr3.railmod.track.StationMarker;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

/** Line, service and timetable editor (SPEC §14.1). */
public final class ScheduleScreen extends Screen {
	private enum Tab {
		SERVICE, TIMETABLE, DUTY, LINE
	}

	private static final int[] COLORS = {0xE04040, 0xF08020, 0xE0C020, 0x30A050, 0x20A0C0, 0x3060E0, 0x9050C0,
			0xB0B0B0};
	private static final int[] DWELLS = {-1, 10, 20, 30, 45, 60, 90, 120};
	private static final int CELLS = 12;
	private static final int DUTY_ROWS = 5;

	private static Tab tab = Tab.SERVICE;
	private static int lineIndex;
	private static int serviceIndex;
	private static String fromText = "";
	private static String toText = "";
	private static String intervalText = "10";
	private static String offsetText = "5";

	private ScheduleData data;
	private Line line;
	private Service service;
	private int stationPick;
	private int formationPick;
	private int sourcePick;
	private int page;
	private boolean dirty;

	public ScheduleScreen(CompoundTag state) {
		super(Component.translatable("msr3railmod.screen.schedule"));
		data = ScheduleData.read(state);
		select();
	}

	public void update(CompoundTag state) {
		data = ScheduleData.read(state);
		select();
		rebuildWidgets();
	}

	/** Takes fresh drafts of the selected line and service. */
	private void select() {
		line = pick(data.lines(), lineIndex);
		service = pick(data.services(), serviceIndex);
		dirty = false;
	}

	private static <T> T pick(List<T> list, int index) {
		return list.isEmpty() ? null : list.get(Math.floorMod(index, list.size()));
	}

	private static List<StationMarker> platforms() {
		return ClientTrack.NETWORK.markers().stream()
				.filter(StationMarker.class::isInstance).map(StationMarker.class::cast)
				.sorted(Comparator.comparing(StationMarker::station).thenComparing(StationMarker::platform)).toList();
	}

	private int left() {
		return width / 2 - 160;
	}

	private int top() {
		return Math.max(4, height / 2 - 118);
	}

	@Override
	protected void init() {
		int x = left();
		int y = top();
		Tab[] tabs = Tab.values();
		for (int i = 0; i < tabs.length; i++) {
			Tab target = tabs[i];
			Button button = button(x + i * 62, y, 60, "msr3railmod.screen.tab." + target.name().toLowerCase(java.util.Locale.ROOT), () -> {
				tab = target;
				page = 0;
				rebuildWidgets();
			});
			button.active = tab != target;
		}
		button(x + 248, y, 72, "msr3railmod.screen.done", this::onClose);
		switch (tab) {
			case LINE -> initLine(x, y);
			case SERVICE -> initService(x, y);
			case TIMETABLE -> initTimetable(x, y);
			case DUTY -> initDuty(x, y);
		}
	}

	private void initLine(int x, int y) {
		selector(x, y + 24, line == null ? null : line.name(), () -> {
			lineIndex++;
			select();
		});
		button(x + 204, y + 24, 56, "msr3railmod.screen.new", () -> {
			line = new Line(UUID.randomUUID(), 0, "Line " + (data.lines().size() + 1), "L", COLORS[3], List.of());
			lineIndex = data.lines().size();
			dirty = true;
			rebuildWidgets();
		});
		if (line == null) {
			return;
		}
		button(x + 264, y + 24, 56, "msr3railmod.screen.remove", () -> delete("deleteLine", line.id()));

		field(x, y + 50, 160, line.name(), "msr3railmod.screen.line_name", v -> edit(
				new Line(line.id(), line.version(), v, line.symbol(), line.color(), line.stations())));
		field(x + 164, y + 50, 50, line.symbol(), "msr3railmod.screen.symbol", v -> edit(
				new Line(line.id(), line.version(), line.name(), v, line.color(), line.stations())));
		button(x + 218, y + 50, 102, colored("msr3railmod.screen.color", line.color()), () -> {
			edit(new Line(line.id(), line.version(), line.name(), line.symbol(), next(line.color()), line.stations()));
			rebuildWidgets();
		});

		List<String> names = platforms().stream().map(StationMarker::station).distinct().toList();
		String station = pick(names, stationPick);
		button(x, y + 76, 200, Component.translatable("msr3railmod.screen.station_pick",
				station == null ? "-" : station), () -> {
			stationPick++;
			rebuildWidgets();
		});
		button(x + 204, y + 76, 56, "msr3railmod.screen.add", () -> stations(list -> {
			if (station != null) {
				list.add(station);
			}
		}));
		button(x + 264, y + 76, 56, "msr3railmod.screen.remove_last", () -> stations(list -> {
			if (!list.isEmpty()) {
				list.remove(list.size() - 1);
			}
		}));
		button(x, y + 198, 320, saveLabel(), () -> send("putLine", "line", ScheduleNbt.write(line)));
	}

	private void stations(Consumer<List<String>> change) {
		List<String> list = new ArrayList<>(line.stations());
		change.accept(list);
		edit(new Line(line.id(), line.version(), line.name(), line.symbol(), line.color(), List.copyOf(list)));
		rebuildWidgets();
	}

	private static final int LIST = 156;
	private static final int ROW = 13;

	private final RouteMap map = new RouteMap();
	private int selected = -1;
	private int scroll;

	/** The route screen: stop list on the left, map on the right. */
	private void initService(int x, int y) {
		int left = Math.max(4, width / 2 - 210);
		int right = Math.min(width - 4, width / 2 + 210);
		int bottom = height - 36;
		map.bounds(left + LIST + 4, y + 70, right, bottom);

		button(left, y + 24, 170, Component.translatable("msr3railmod.screen.selected",
				service == null ? "-" : service.name()), () -> {
			serviceIndex++;
			selected = -1;
			scroll = 0;
			select();
			rebuildWidgets();
		});
		button(left + 174, y + 24, 44, "msr3railmod.screen.new", () -> {
			service = new Service(UUID.randomUUID(), 0, "Service " + (data.services().size() + 1), "Local",
					COLORS[5], List.of(), List.of());
			serviceIndex = data.services().size();
			selected = -1;
			scroll = 0;
			dirty = true;
			rebuildWidgets();
		});
		button(left + 222, y + 24, 44, "msr3railmod.screen.fit", map::fit);
		if (service == null) {
			return;
		}
		button(right - 92, y + 24, 44, "msr3railmod.screen.remove", () -> delete("deleteService", service.id()));
		button(right - 44, y + 24, 44, saveLabel(), () -> send("putService", "service", ScheduleNbt.write(service)));
		field(left, y + 48, 170, service.name(), "msr3railmod.screen.service_name", v -> edit(
				copy(v, service.type(), service.typeColor(), service.stops())));
		field(left + 174, y + 48, 92, service.type(), "msr3railmod.screen.type_name", v -> edit(
				copy(service.name(), v, service.typeColor(), service.stops())));
		button(left + 270, y + 48, 52, colored("msr3railmod.screen.color", service.typeColor()), () -> {
			edit(copy(service.name(), service.type(), next(service.typeColor()), service.stops()));
			rebuildWidgets();
		});

		// controls for the selected stop
		int controls = height - 33;
		Stop stop = selected >= 0 && selected < service.stops().size() ? service.stops().get(selected) : null;
		button(left, controls, 30, "msr3railmod.screen.add_stop", () -> {
			List<StationMarker> platforms = platforms();
			if (!platforms.isEmpty()) {
				addStop(pick(platforms, service.stops().size()));
			}
		});
		if (stop == null) {
			return;
		}
		button(left + 32, controls, 18, Component.literal("↑"), () -> move(-1));
		button(left + 52, controls, 18, Component.literal("↓"), () -> move(1));
		button(left + 72, controls, 18, Component.literal("×"), () -> {
			List<Stop> stops = new ArrayList<>(service.stops());
			stops.remove(selected);
			selected = Math.min(selected, stops.size() - 1);
			stops(stops);
		});
		button(left + 94, controls, 40, Component.translatable(
				stop.pass() ? "msr3railmod.screen.pass" : "msr3railmod.screen.stop"),
				() -> stop(selected, new Stop(stop.platform(), !stop.pass(), stop.dwellSec(), stop.runSec())));
		button(left + 136, controls, 40, stop.dwellSec() < 0 ? Component.translatable("msr3railmod.screen.auto")
				: Component.literal(stop.dwellSec() + "s"), () -> {
			int at = 0;
			while (at < DWELLS.length - 1 && DWELLS[at] != stop.dwellSec()) {
				at++;
			}
			stop(selected, new Stop(stop.platform(), stop.pass(), DWELLS[(at + 1) % DWELLS.length], stop.runSec()));
		});
		field(left + 178, controls, 56, stop.runSec() < 0 ? "" : Integer.toString(stop.runSec()),
				"msr3railmod.screen.run_seconds", v -> {
					Stop current = service.stops().get(selected);
					replace(selected, new Stop(current.platform(), current.pass(), current.dwellSec(), seconds(v)));
				});
	}

	private void addStop(StationMarker platform) {
		boolean repeated = !service.stops().isEmpty()
				&& service.stops().get(service.stops().size() - 1).platform().equals(platform.id());
		if (service.stops().size() < Service.MAX_STOPS && !repeated) {
			List<Stop> stops = new ArrayList<>(service.stops());
			stops.add(new Stop(platform.id(), false, -1, -1));
			selected = stops.size() - 1;
			scroll = Math.max(0, stops.size() - visibleRows());
			stops(stops);
		}
	}

	private void move(int by) {
		int to = selected + by;
		if (to >= 0 && to < service.stops().size()) {
			List<Stop> stops = new ArrayList<>(service.stops());
			java.util.Collections.swap(stops, selected, to);
			selected = to;
			stops(stops);
		}
	}

	private void stops(List<Stop> stops) {
		edit(copy(service.name(), service.type(), service.typeColor(), List.copyOf(stops)));
		rebuildWidgets();
	}

	private int listTop() {
		return top() + 70;
	}

	private int visibleRows() {
		return Math.max(1, (height - 36 - listTop() - 13) / ROW);
	}

	/** The stop list with minutes from the start, drawn like a line diagram. */
	private void renderRoute(GuiGraphics graphics, int mouseX, int mouseY) {
		List<Stop> stops = service == null ? List.of() : service.stops();
		int colour = service == null ? 0 : service.typeColor();
		map.render(graphics, font, stops, colour, mouseX, mouseY);

		int left = Math.max(4, width / 2 - 210);
		int y = listTop();
		graphics.fill(left, y, left + LIST, height - 36, 0xD0182430);
		graphics.fill(left, y, left + 3, height - 36, colour | 0xFF000000);
		graphics.drawString(font, Component.translatable("msr3railmod.screen.stops"), left + 8, y + 3, 0xFFFFFFFF);
		if (service == null) {
			return;
		}
		if (stops.isEmpty()) {
			graphics.drawWordWrap(font, Component.translatable("msr3railmod.screen.click_map"), left + 8, y + 18,
					LIST - 14, 0xFFA0A8B0);
			return;
		}
		List<ScheduleData.Time> times = dirty ? null : data.times().get(service.id());
		List<StationMarker> platforms = platforms();
		int timed = 0;
		for (int index = 0; index < stops.size(); index++) {
			Stop stop = stops.get(index);
			String time = "";
			if (!stop.pass()) {
				if (times != null && timed < times.size()) {
					int arrive = times.get(timed).arrive();
					time = String.format("%d:%02d", arrive / 60, arrive % 60);
				}
				timed++;
			}
			int row = index - scroll;
			if (row < 0 || row >= visibleRows()) {
				continue;
			}
			int rowY = y + 14 + row * ROW;
			if (index == selected) {
				graphics.fill(left + 4, rowY, left + LIST, rowY + ROW, 0x604090FF);
			}
			// the line through the stops, with a dot per stop (hollow when passing)
			graphics.fill(left + 11, index == 0 ? rowY + 6 : rowY, left + 13,
					index == stops.size() - 1 ? rowY + 6 : rowY + ROW, 0xFFB0B8C0);
			graphics.fill(left + 9, rowY + 4, left + 15, rowY + 10, stop.pass() ? 0xFF50585F : 0xFFFFFFFF);
			String name = platforms.stream().filter(p -> p.id().equals(stop.platform()))
					.map(p -> p.station() + " " + p.platform()).findFirst().orElse("?");
			graphics.drawString(font, font.plainSubstrByWidth(name, LIST - 56), left + 19, rowY + 3,
					stop.pass() ? 0xFF8890A0 : 0xFFFFFFFF);
			graphics.drawString(font, time, left + LIST - 4 - font.width(time), rowY + 3, 0xFFE0E4E8);
		}
		if (!dirty && times == null && stops.size() > 1) {
			Component none = Component.translatable("msr3railmod.screen.no_times");
			graphics.drawString(font, none, left + LIST - 4 - font.width(none), y + 3, 0xFFFF8080);
		}
		if (dirty) {
			graphics.drawString(font, Component.translatable("msr3railmod.screen.unsaved"),
					left + LIST - 4 - font.width(Component.translatable("msr3railmod.screen.unsaved")), y + 3, 0xFFFF8080);
		}
	}

	@Override
	public boolean mouseClicked(double mouseX, double mouseY, int button) {
		if (super.mouseClicked(mouseX, mouseY, button)) {
			return true;
		}
		if (tab != Tab.SERVICE || service == null) {
			return false;
		}
		StationMarker platform = map.contains(mouseX, mouseY) ? map.platformAt(mouseX, mouseY) : null;
		if (platform != null) {
			addStop(platform);
			return true;
		}
		int left = Math.max(4, width / 2 - 210);
		int row = (int) Math.floor((mouseY - listTop() - 14) / ROW);
		if (mouseX >= left && mouseX < left + LIST && row >= 0 && row < visibleRows()
				&& row + scroll < service.stops().size()) {
			selected = row + scroll;
			rebuildWidgets();
			return true;
		}
		return false;
	}

	@Override
	public boolean mouseDragged(double mouseX, double mouseY, int button, double dx, double dy) {
		if (tab == Tab.SERVICE && map.contains(mouseX, mouseY)) {
			map.drag(dx, dy);
			return true;
		}
		return super.mouseDragged(mouseX, mouseY, button, dx, dy);
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double horizontal, double vertical) {
		if (tab == Tab.SERVICE && map.contains(mouseX, mouseY)) {
			map.zoom(vertical, mouseX, mouseY);
			return true;
		}
		if (tab == Tab.SERVICE && service != null) {
			scroll = Math.max(0, Math.min(Math.max(0, service.stops().size() - visibleRows()),
					scroll - (int) Math.signum(vertical)));
			return true;
		}
		return super.mouseScrolled(mouseX, mouseY, horizontal, vertical);
	}

	private void initTimetable(int x, int y) {
		selector(x, y + 24, service == null ? null : service.name(), () -> {
			serviceIndex++;
			page = 0;
			select();
		});
		if (service == null || service.version() == 0) {
			return;
		}
		List<ScheduleData.Train> choices = new ArrayList<>(data.formations());
		choices.add(new ScheduleData.Train(Departure.UNASSIGNED,
				Component.translatable("msr3railmod.screen.unassigned").getString(), 0));
		ScheduleData.Train train = pick(choices, formationPick);
		button(x, y + 48, 150, Component.translatable("msr3railmod.screen.formation_pick",
				train == null ? "-" : train.name()), () -> {
			formationPick++;
			rebuildWidgets();
		});
		field(x + 154, y + 48, 90, fromText, "msr3railmod.screen.time", v -> fromText = v);
		button(x + 248, y + 48, 72, "msr3railmod.screen.add", () -> add(train, fromText, fromText));
		field(x + 60, y + 70, 90, toText, "msr3railmod.screen.until", v -> toText = v);
		field(x + 154, y + 70, 90, intervalText, "msr3railmod.screen.interval", v -> intervalText = v);
		button(x + 248, y + 70, 72, "msr3railmod.screen.generate", () -> add(train, fromText, toText));

		List<Service> others = data.services().stream().filter(s -> !s.id().equals(service.id())).toList();
		Service source = pick(others, sourcePick);
		button(x, y + 92, 150, Component.translatable("msr3railmod.screen.copy_from",
				source == null ? "-" : source.name()), () -> {
			sourcePick++;
			rebuildWidgets();
		});
		field(x + 154, y + 92, 90, offsetText, "msr3railmod.screen.offset", v -> offsetText = v);
		button(x + 248, y + 92, 72, "msr3railmod.screen.copy", () -> {
			if (source != null && train != null) {
				CompoundTag tag = operation("copyDepartures");
				tag.putUUID("id", service.id());
				tag.putUUID("source", source.id());
				tag.putUUID("formation", train.id());
				tag.putInt("offset", Math.max(0, seconds(offsetText)) * 60);
				ClientPlayNetworking.send(new ScheduleEditPayload(tag));
			}
		});

		List<Departure> departures = service.departures();
		page = Math.max(0, Math.min(page, (departures.size() - 1) / CELLS));
		for (int cell = 0; cell < CELLS && page * CELLS + cell < departures.size(); cell++) {
			Departure departure = departures.get(page * CELLS + cell);
			String name = choices.stream().filter(f -> f.id().equals(departure.formation()))
					.map(ScheduleData.Train::name).findFirst().orElse("?");
			button(x + cell % 3 * 107, y + 118 + cell / 3 * 20, 105,
					Component.literal(ServiceTime.format(departure.time()) + " " + name + " ×"), () -> {
						CompoundTag tag = operation("deleteDeparture");
						tag.putUUID("id", service.id());
						tag.putUUID("departure", departure.id());
						ClientPlayNetworking.send(new ScheduleEditPayload(tag));
					});
		}
		pager(x + 108, y + 198, (departures.size() - 1) / CELLS);
	}

	private void add(ScheduleData.Train train, String from, String to) {
		Integer start = ServiceTime.parse(from);
		Integer end = ServiceTime.parse(to);
		if (train == null || start == null || end == null) {
			data = new ScheduleData(data.lines(), data.services(), data.times(), data.formations(),
					train == null ? "msr3railmod.schedule.error.no_formation" : "msr3railmod.schedule.error.time",
					data.dayStart(), data.minTurnaround(), data.stayOut());
			return;
		}
		CompoundTag tag = operation("addDepartures");
		tag.putUUID("id", service.id());
		tag.putUUID("formation", train.id());
		tag.putInt("from", start);
		tag.putInt("to", end);
		tag.putInt("interval", Math.max(0, seconds(intervalText)) * 60);
		ClientPlayNetworking.send(new ScheduleEditPayload(tag));
	}

	/** One departure of some service, as shown on the duty tab. */
	private record Work(Service service, Departure departure, int time, int arrival) {
	}

	private List<Work> work(UUID formation) {
		List<Work> result = new ArrayList<>();
		for (Service each : data.services()) {
			List<ScheduleData.Time> times = data.times().get(each.id());
			for (Departure departure : each.departures()) {
				if (departure.formation().equals(formation)) {
					int time = departure.time() < data.dayStart() ? departure.time() + 86400 : departure.time();
					int arrival = times == null ? time : time + times.get(times.size() - 1).arrive();
					result.add(new Work(each, departure, time, arrival));
				}
			}
		}
		result.sort(Comparator.comparingInt(Work::time));
		return result;
	}

	private void initDuty(int x, int y) {
		ScheduleData.Train train = pick(data.formations(), formationPick);
		selector(x, y + 24, train == null ? null : train.name(), () -> {
			formationPick++;
			page = 0;
		});
		if (train == null) {
			return;
		}
		List<Work> duty = work(train.id());
		page = Math.max(0, Math.min(page, (duty.size() - 1) / DUTY_ROWS));
		for (int row = 0; row < DUTY_ROWS && page * DUTY_ROWS + row < duty.size(); row++) {
			Work item = duty.get(page * DUTY_ROWS + row);
			button(x + 300, y + 48 + row * 22, 20, Component.literal("×"), () -> assign(item, Departure.UNASSIGNED));
		}
		List<Work> free = work(Departure.UNASSIGNED);
		Work next = pick(free, sourcePick);
		button(x, y + 176, 240, Component.translatable("msr3railmod.screen.free_departure",
				next == null ? "-" : ServiceTime.format(next.time()) + " " + next.service().name()), () -> {
			sourcePick++;
			rebuildWidgets();
		});
		button(x + 244, y + 176, 76, "msr3railmod.screen.assign", () -> {
			if (next != null) {
				assign(next, train.id());
			}
		});
		pager(x + 108, y + 198, (duty.size() - 1) / DUTY_ROWS);
	}

	private void assign(Work item, UUID formation) {
		CompoundTag tag = operation("assignDeparture");
		tag.putUUID("id", item.service().id());
		tag.putUUID("departure", item.departure().id());
		tag.putUUID("formation", formation);
		ClientPlayNetworking.send(new ScheduleEditPayload(tag));
	}

	/** Each trip with what follows it: turnaround time, depot, or a problem. */
	private void renderDuty(GuiGraphics graphics, int x, int y) {
		ScheduleData.Train train = pick(data.formations(), formationPick);
		if (train == null) {
			return;
		}
		List<Work> duty = work(train.id());
		for (int row = 0; row < DUTY_ROWS && page * DUTY_ROWS + row < duty.size(); row++) {
			int index = page * DUTY_ROWS + row;
			Work item = duty.get(index);
			graphics.drawString(font, ServiceTime.format(item.time()) + " " + item.service().name(),
					x, y + 54 + row * 22, 0xFFFFFFFF);
			int gap = index + 1 < duty.size() ? duty.get(index + 1).time() - item.arrival() : Integer.MAX_VALUE;
			Component after = gap > data.stayOut() ? Component.translatable("msr3railmod.screen.to_depot")
					: gap < 0 ? Component.translatable("msr3railmod.screen.overlap")
					: Component.translatable(gap < data.minTurnaround() ? "msr3railmod.screen.short_turn"
							: "msr3railmod.screen.turn", String.format("%d:%02d", gap / 60, gap % 60));
			boolean problem = gap < data.minTurnaround();
			graphics.drawString(font, after, x + 180, y + 54 + row * 22, problem ? 0xFFFF8080 : 0xFFAAAAAA);
		}
	}

	/** Server time in the same notation as departures (24:30 after midnight). */
	private String clock() {
		int seconds = ServerClock.now().toLocalTime().toSecondOfDay();
		return ServiceTime.format(seconds < data.dayStart() ? seconds + 86400 : seconds);
	}

	/** A non-negative whole number, or -1 for blank or invalid text. */
	private static int seconds(String text) {
		return text.matches("\\d{1,4}") ? Integer.parseInt(text) : -1;
	}

	private Service copy(String name, String type, int color, List<Stop> stops) {
		return new Service(service.id(), service.version(), name, type, color, stops, service.departures());
	}

	private void replace(int index, Stop stop) {
		List<Stop> stops = new ArrayList<>(service.stops());
		stops.set(index, stop);
		edit(copy(service.name(), service.type(), service.typeColor(), List.copyOf(stops)));
	}

	private void stop(int index, Stop stop) {
		replace(index, stop);
		rebuildWidgets();
	}

	private void edit(Line next) {
		line = next;
		dirty = true;
	}

	private void edit(Service next) {
		service = next;
		dirty = true;
	}

	private static CompoundTag operation(String name) {
		CompoundTag tag = new CompoundTag();
		tag.putString("op", name);
		return tag;
	}

	private void send(String op, String key, CompoundTag value) {
		CompoundTag tag = operation(op);
		tag.put(key, value);
		ClientPlayNetworking.send(new ScheduleEditPayload(tag));
	}

	private void delete(String op, UUID id) {
		CompoundTag tag = operation(op);
		tag.putUUID("id", id);
		ClientPlayNetworking.send(new ScheduleEditPayload(tag));
	}

	private Component saveLabel() {
		return Component.translatable("msr3railmod.screen.save");
	}

	private static int next(int color) {
		for (int i = 0; i < COLORS.length; i++) {
			if (COLORS[i] == color) {
				return COLORS[(i + 1) % COLORS.length];
			}
		}
		return COLORS[0];
	}

	private static Component colored(String key, int color) {
		return Component.translatable(key).withStyle(style -> style.withColor(color));
	}

	private void selector(int x, int y, String name, Runnable advance) {
		button(x, y, 200, Component.translatable("msr3railmod.screen.selected", name == null ? "-" : name), () -> {
			advance.run();
			rebuildWidgets();
		});
	}

	private void pager(int x, int y, int last) {
		button(x, y, 28, Component.literal("<"), () -> {
			page--;
			rebuildWidgets();
		}).active = page > 0;
		button(x + 30, y, 28, Component.literal(">"), () -> {
			page++;
			rebuildWidgets();
		}).active = page < last;
	}

	private Button button(int x, int y, int w, String key, Runnable press) {
		return button(x, y, w, Component.translatable(key), press);
	}

	private Button button(int x, int y, int w, Component label, Runnable press) {
		return addRenderableWidget(Button.builder(label, b -> press.run()).bounds(x, y, w, 20).build());
	}

	private void field(int x, int y, int w, String value, String key, Consumer<String> changed) {
		EditBox box = new EditBox(font, x, y, w, 20, Component.translatable(key));
		box.setMaxLength(32);
		box.setValue(value);
		box.setHint(Component.translatable(key));
		box.setResponder(changed);
		addRenderableWidget(box);
	}

	@Override
	public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
		super.render(graphics, mouseX, mouseY, partialTick);
		int x = left();
		int y = top();
		if (tab == Tab.LINE && line != null) {
			String route = String.join(" → ", line.stations());
			int rowY = y + 104;
			for (var part : font.split(Component.literal(route), 320)) {
				graphics.drawString(font, part, x, rowY, line.color() | 0xFF000000);
				rowY += 11;
			}
		} else if (tab == Tab.SERVICE) {
			renderRoute(graphics, mouseX, mouseY);
		} else if (tab == Tab.DUTY) {
			renderDuty(graphics, x, y);
		} else if (tab == Tab.TIMETABLE) {
			graphics.drawString(font, Component.translatable("msr3railmod.screen.now",
					clock()), x + 210, y + 30, 0xFFFFFF55);
		}
		if (!data.message().isEmpty()) {
			graphics.drawCenteredString(font, Component.translatable(data.message()), width / 2, height - 11, 0xFFFFFF55);
		}
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
