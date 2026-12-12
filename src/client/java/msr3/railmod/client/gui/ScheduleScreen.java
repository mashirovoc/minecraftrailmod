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
import msr3.railmod.track.Marker;
import msr3.railmod.track.MarkerDirection;
import msr3.railmod.track.RouteMarker;
import msr3.railmod.track.StationMarker;
import msr3.railmod.track.Vec;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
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
	private final RouteSchematic schematic = new RouteSchematic();
	private final RouteStrip strip = new RouteStrip();
	// route points clicked but not saved yet
	private final Map<UUID, RouteMarker> pendingVias = new HashMap<>();
	private static int view;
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
		button(left + 270, y + 24, 52, "msr3railmod.screen.view." + view, () -> {
			view = (view + 1) % 3;
			rebuildWidgets();
		});
		if (service == null) {
			return;
		}
		button(right - 92, y + 24, 44, "msr3railmod.screen.remove", () -> delete("deleteService", service.id()));
		button(right - 44, y + 24, 44, saveLabel(), this::saveService);
		field(left, y + 48, 150, service.name(), "msr3railmod.screen.service_name", v -> edit(
				copy(v, service.type(), service.typeColor(), service.stops())));
		field(left + 154, y + 48, 80, service.type(), "msr3railmod.screen.type_name", v -> edit(
				copy(service.name(), v, service.typeColor(), service.stops())));
		button(left + 238, y + 48, 48, colored("msr3railmod.screen.color", service.typeColor()), () -> {
			edit(copy(service.name(), service.type(), next(service.typeColor()), service.stops()));
			rebuildWidgets();
		});
		// the line this route belongs to: none, then each line in turn (a saved route only)
		Line of = data.lines().stream().filter(l -> l.id().equals(service.line())).findFirst().orElse(null);
		addRenderableWidget(Button.builder(Component.translatable("msr3railmod.screen.service_line", of == null ? "-" : of.name()), b -> {
			List<Line> lines = data.lines();
			int at = of == null ? -1 : lines.indexOf(of);
			CompoundTag tag = operation("assignLine");
			tag.putUUID("id", service.id());
			tag.putUUID("line", at + 1 < lines.size() ? lines.get(at + 1).id() : Service.NO_LINE);
			ClientPlayNetworking.send(new ScheduleEditPayload(tag));
		}).bounds(left + 290, y + 48, 70, 20).build()).active = service.version() > 0 && !data.lines().isEmpty();
		// a deadhead route carries no passengers: not on maps, guides or boards, and its lights are off
		button(left + 364, y + 48, right - left - 364, Component.translatable(service.deadhead()
				? "msr3railmod.screen.deadhead_on" : "msr3railmod.screen.deadhead_off"), () -> {
			edit(new Service(service.id(), service.version(), service.name(), service.type(), service.typeColor(), service.stops(),
					service.departures(), service.line(), service.state(), !service.deadhead()));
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

	/** A marker of the track, or one clicked on this screen that is not saved yet. */
	private Marker marker(UUID id) {
		Marker pending = pendingVias.get(id);
		return pending != null ? pending : ClientTrack.NETWORK.marker(id);
	}

	/** The part of the route that passes closest to a clicked point: the route point goes there. */
	private int nearestLeg(Vec point) {
		int best = service.stops().size() - 2;
		double nearest = Double.MAX_VALUE;
		for (RoutePaths.Leg leg : RoutePaths.legs(service.stops(), this::marker)) {
			if (leg.route() == null) {
				continue;
			}
			for (double u = 0; u <= leg.route().length(); u += 5) {
				double d = leg.route().position(u).distance(point);
				if (d < nearest) {
					nearest = d;
					best = leg.from();
				}
			}
		}
		return best;
	}

	private void addVia(UUID segment, double s, int after) {
		if (service.stops().size() >= Service.MAX_STOPS) {
			return;
		}
		RouteMarker via = new RouteMarker(UUID.randomUUID(), segment, s, MarkerDirection.BOTH, new UUID(0, 0), 0);
		pendingVias.put(via.id(), via);
		List<Stop> stops = new ArrayList<>(service.stops());
		stops.add(after + 1, new Stop(via.id(), true, -1, -1));
		selected = after + 1;
		stops(stops);
	}

	private void saveService() {
		CompoundTag tag = operation("putService");
		tag.put("service", ScheduleNbt.write(service));
		ListTag vias = new ListTag();
		for (Stop stop : service.stops()) {
			RouteMarker via = pendingVias.get(stop.platform());
			if (via != null) {
				CompoundTag t = new CompoundTag();
				t.putUUID("id", via.id());
				t.putUUID("segment", via.segment());
				t.putDouble("s", via.s());
				vias.add(t);
			}
		}
		tag.put("vias", vias);
		ClientPlayNetworking.send(new ScheduleEditPayload(tag));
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
		int x0 = Math.max(4, width / 2 - 210) + LIST + 4;
		int x1 = Math.min(width - 4, width / 2 + 210);
		if (view == 0) {
			map.render(graphics, font, stops, this::marker, colour, mouseX, mouseY);
		} else if (view == 1) {
			schematic.render(graphics, font, x0, listTop(), x1, height - 36, stops, this::marker, mouseX, mouseY);
		} else {
			strip.render(graphics, font, x0, listTop(), x1, height - 36, stops, this::marker,
					service == null || dirty ? null : data.times().get(service.id()), colour);
		}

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
			String name = marker(stop.platform()) instanceof RouteMarker
					? Component.translatable("msr3railmod.screen.via").getString() : platforms.stream()
					.filter(p -> p.id().equals(stop.platform()))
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
		if (tab == Tab.DUTY) {
			return chart.click(mouseX, mouseY);
		}
		if (tab != Tab.SERVICE || service == null) {
			return false;
		}
		if (view == 1) {
			RouteSchematic.Branch branch = schematic.branchAt(mouseX, mouseY);
			if (branch != null) {
				addVia(branch.segment(), branch.s(), branch.afterStop());
				return true;
			}
		}
		StationMarker platform = view == 0 && map.contains(mouseX, mouseY) ? map.platformAt(mouseX, mouseY) : null;
		if (platform == null && view == 0 && map.contains(mouseX, mouseY) && service.stops().size() > 1) {
			var hit = map.trackAt(mouseX, mouseY);
			if (hit != null) {
				addVia(hit.segment(), hit.s(), nearestLeg(ClientTrack.NETWORK.curve(hit.segment()).position(hit.s())));
				return true;
			}
		}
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
		if (tab == Tab.DUTY && chart.contains(mouseX, mouseY)) {
			chart.drag(dx);
			return true;
		}
		if (tab == Tab.SERVICE && view == 0 && map.contains(mouseX, mouseY)) {
			map.drag(dx, dy);
			return true;
		}
		return super.mouseDragged(mouseX, mouseY, button, dx, dy);
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double horizontal, double vertical) {
		if (tab == Tab.DUTY && chart.contains(mouseX, mouseY)) {
			chart.zoom(vertical, mouseX);
			return true;
		}
		if (tab == Tab.SERVICE && view == 0 && map.contains(mouseX, mouseY)) {
			map.zoom(vertical, mouseX, mouseY);
			return true;
		}
		if (tab == Tab.SERVICE && view == 2 && mouseX > map.left) {
			strip.scroll(vertical);
			return true;
		}
		if (tab == Tab.SERVICE && service != null) {
			scroll = Math.max(0, Math.min(Math.max(0, service.stops().size() - visibleRows()),
					scroll - (int) Math.signum(vertical)));
			return true;
		}
		return super.mouseScrolled(mouseX, mouseY, horizontal, vertical);
	}

	/** On the timetable page: a click on a departure chooses what it couples with, instead of deleting it. */
	private boolean coupling;

	/** The departures this one can run coupled with, soonest to its own time first. */
	private List<Departure> partners(Departure departure) {
		record Found(Departure departure, int apart) {
		}
		List<Found> found = new ArrayList<>();
		for (Service other : data.services()) {
			if (other.id().equals(service.id())
					|| msr3.railmod.sim.Coupling.shared(msr3.railmod.client.ClientTrack.NETWORK, other.stops(), service.stops()) == null) {
				continue;
			}
			for (Departure d : other.departures()) {
				int apart = Math.abs(d.time() - departure.time());
				if (apart <= 3600 && !d.formation().equals(departure.formation())) {
					found.add(new Found(d, apart));
				}
			}
		}
		return found.stream().sorted(java.util.Comparator.comparingInt(Found::apart)).limit(6).map(Found::departure).toList();
	}

	private void couple(Departure departure) {
		List<Departure> choices = partners(departure);
		int at = -1;
		for (int i = 0; i < choices.size(); i++) {
			if (choices.get(i).id().equals(departure.with())) {
				at = i;
			}
		}
		CompoundTag tag = operation("coupleDeparture");
		tag.putUUID("id", service.id());
		tag.putUUID("departure", departure.id());
		tag.putUUID("with", at + 1 < choices.size() ? choices.get(at + 1).id() : Departure.UNASSIGNED);
		ClientPlayNetworking.send(new ScheduleEditPayload(tag));
	}

	/** "⇔6:30" for a departure coupled with the one then, else "". */
	private String coupled(Departure departure) {
		return data.services().stream().flatMap(s -> s.departures().stream()).filter(d -> d.id().equals(departure.with()))
				.findFirst().map(d -> "⇔" + ServiceTime.format(d.time()) + " ").orElse("");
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
					Component.literal(coupled(departure) + ServiceTime.format(departure.time()) + " " + name
							+ (coupling ? "" : " ×")), () -> {
						if (coupling) {
							couple(departure);
							return;
						}
						CompoundTag tag = operation("deleteDeparture");
						tag.putUUID("id", service.id());
						tag.putUUID("departure", departure.id());
						ClientPlayNetworking.send(new ScheduleEditPayload(tag));
					});
		}
		pager(x + 108, y + 198, (departures.size() - 1) / CELLS);
		button(x, y + 198, 104, Component.literal(coupling ? "併結を選ぶ中" : "併結を設定"), () -> {
			coupling = !coupling;
			rebuildWidgets();
		});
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

	private final DutyChart chart = new DutyChart();

	private void initDuty(int x, int y) {
		int left = Math.max(4, width / 2 - 210);
		int right = Math.min(width - 4, width / 2 + 210);
		chart.bounds(left, y + 24, right, height - 48);
		int row = height - 33;
		button(right - 180, row, 90, "msr3railmod.screen.assign", () -> {
			ScheduleData.Train train = chart.selectedRow < data.formations().size()
					? data.formations().get(chart.selectedRow) : pick(data.formations(), 0);
			List<DutyChart.Work> free = DutyChart.work(data, Departure.UNASSIGNED);
			DutyChart.Work work = free.stream()
					.filter(w -> w.departure().id().equals(chart.selectedDeparture))
					.findFirst().orElse(free.isEmpty() ? null : free.get(0));
			if (train != null && work != null) {
				assign(work, train.id());
			}
		});
		button(right - 86, row, 86, "msr3railmod.screen.unassign", () -> data.formations().stream()
				.flatMap(f -> DutyChart.work(data, f.id()).stream())
				.filter(w -> w.departure().id().equals(chart.selectedDeparture))
				.findFirst().ifPresent(w -> assign(w, Departure.UNASSIGNED)));
	}

	private void assign(DutyChart.Work work, UUID formation) {
		CompoundTag tag = operation("assignDeparture");
		tag.putUUID("id", work.service().id());
		tag.putUUID("departure", work.departure().id());
		tag.putUUID("formation", formation);
		ClientPlayNetworking.send(new ScheduleEditPayload(tag));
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
		return new Service(service.id(), service.version(), name, type, color, stops, service.departures(), service.line(),
				service.state(), service.deadhead());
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
			chart.render(graphics, font, data);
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
