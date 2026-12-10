package msr3.railmod.client.road;

import msr3.railmod.road.BusActionPayload;
import msr3.railmod.road.BusDeparture;
import msr3.railmod.road.BusRoute;
import msr3.railmod.road.BusUnit;
import msr3.railmod.road.RoadMarker;
import msr3.railmod.road.RoadPacks;
import msr3.railmod.schedule.ServiceTime;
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

/** Bus operation: the buses of the depots, the routes, and who leaves when. */
public final class BusScreen extends Screen {
	private static final int ROWS = 7;
	private static final int[] INTERVALS = {60, 120, 180, 300, 600, 900, 1200, 1800, 3600};
	private static int tab;
	private int page;
	private int depotChoice;
	private int routeChoice;
	private int busChoice;
	private String from = "07:00";
	private String to = "09:00";
	private final List<Row> rows = new ArrayList<>();

	private record Row(int y, String text) {
	}

	public BusScreen() {
		super(Component.literal("バス運行"));
	}

	public void refresh() {
		rebuildWidgets();
	}

	private static void send(String op, Consumer<CompoundTag> more) {
		CompoundTag tag = new CompoundTag();
		tag.putString("op", op);
		more.accept(tag);
		ClientPlayNetworking.send(new BusActionPayload(tag));
	}

	private void button(String label, int x, int y, int w, Runnable action) {
		addRenderableWidget(Button.builder(Component.literal(label), b -> action.run()).bounds(x, y, w, 18).build());
	}

	private <T> List<T> paged(List<T> all, int left) {
		int pages = Math.max(1, (all.size() + ROWS - 1) / ROWS);
		page = Math.max(0, Math.min(page, pages - 1));
		if (pages > 1) {
			button("◀", left + 260, 28, 20, () -> {
				page--;
				rebuildWidgets();
			});
			button("▶", left + 284, 28, 20, () -> {
				page++;
				rebuildWidgets();
			});
		}
		return all.subList(page * ROWS, Math.min(all.size(), page * ROWS + ROWS));
	}

	private static <T> T pick(List<T> list, int index) {
		return list.isEmpty() ? null : list.get(Math.floorMod(index, list.size()));
	}

	@Override
	protected void init() {
		rows.clear();
		int left = width / 2 - 152;
		String[] tabs = {"車両", "路線", "ダイヤ"};
		for (int i = 0; i < tabs.length; i++) {
			int which = i;
			button((tab == i ? "● " : "") + tabs[i], left + i * 78, 28, 74, () -> {
				tab = which;
				page = 0;
				rebuildWidgets();
			});
		}
		switch (tab) {
			case 0 -> vehicles(left);
			case 1 -> routes(left);
			default -> timetable(left);
		}
	}

	private static List<BusUnit> units() {
		return RoadClient.buses().values().stream().sorted(Comparator.comparing(BusUnit::name)).toList();
	}

	private static List<BusRoute> allRoutes() {
		return RoadClient.routes().values().stream().sorted(Comparator.comparing(BusRoute::name)).toList();
	}

	private static String depotName(UUID id) {
		RoadMarker marker = RoadClient.markers().get(id);
		return marker == null ? "(車庫なし)" : marker.name();
	}

	private void vehicles(int left) {
		List<String> models = RoadPacks.busModels();
		int y = 54;
		for (BusUnit bus : paged(units(), left)) {
			rows.add(new Row(y, bus.name() + "  " + depotName(bus.depot()) + "  " + short_(bus.vehicle())));
			int at = models.indexOf(bus.vehicle());
			button("出庫", left + 172, y, 30, () -> send("bus_out", t -> t.putUUID("id", bus.id())));
			button("入庫", left + 204, y, 30, () -> send("bus_in", t -> t.putUUID("id", bus.id())));
			button("車種", left + 236, y, 36, () -> {
				String next = models.isEmpty() ? "" : models.get(Math.floorMod(at + 1, models.size()));
				send("bus_model", t -> {
					t.putUUID("id", bus.id());
					t.putString("vehicle", next);
				});
			});
			button("削除", left + 274, y, 30, () -> send("bus_delete", t -> t.putUUID("id", bus.id())));
			y += 20;
		}
		List<RoadMarker> depots = RoadClient.markers().values().stream().filter(m -> m.kind() == RoadMarker.Kind.BUS_DEPOT).toList();
		RoadMarker depot = pick(depots, depotChoice);
		if (depot == null) {
			rows.add(new Row(y + 4, "先に「バス車庫マーカー」を道路に置いてください"));
			return;
		}
		button("車庫: " + depot.name(), left, 200, 140, () -> {
			depotChoice++;
			rebuildWidgets();
		});
		button("この車庫にバスを追加", left + 144, 200, 160, () -> send("bus_add", t -> {
			t.putUUID("depot", depot.id());
			t.putString("vehicle", RoadPacks.pick(new java.util.Random(), true));
		}));
	}

	private static String short_(String vehicle) {
		String name = vehicle.isEmpty() ? "標準" : vehicle.replace("HojyoCars_", "");
		return name.length() > 14 ? name.substring(0, 14) : name;
	}

	private void routes(int left) {
		List<BusRoute> routes = allRoutes();
		BusRoute route = pick(routes, routeChoice);
		if (route == null) {
			rows.add(new Row(58, "「バス路線ツール」でバス停を順に右クリックして作ります"));
			return;
		}
		button("路線: " + route.name() + " ▶", left, 50, 100, () -> {
			routeChoice++;
			page = 0;
			rebuildWidgets();
		});
		EditBox name = new EditBox(font, left + 104, 50, 80, 18, Component.literal("名前"));
		name.setValue(route.name());
		addRenderableWidget(name);
		button("名前変更", left + 188, 50, 50, () -> send("route_name", t -> {
			t.putUUID("id", route.id());
			t.putString("name", name.getValue());
		}));
		button("路線削除", left + 254, 50, 50, () -> send("route_delete", t -> t.putUUID("id", route.id())));
		button("運行間隔: " + route.interval() / 60 + "分", left, 70, 100, () -> {
			int next = INTERVALS[0];
			for (int value : INTERVALS) {
				if (value > route.interval()) {
					next = value;
					break;
				}
			}
			int chosen = next;
			send("route_interval", t -> {
				t.putUUID("id", route.id());
				t.putInt("interval", chosen);
			});
		});
		List<UUID> stops = route.stops();
		int y = 92;
		int pages = Math.max(1, (stops.size() + 5) / 6);
		page = Math.max(0, Math.min(page, pages - 1));
		for (int i = page * 6; i < Math.min(stops.size(), page * 6 + 6); i++) {
			int index = i;
			RoadMarker stop = RoadClient.markers().get(stops.get(i));
			rows.add(new Row(y, (i + 1) + ". " + (stop == null ? "?" : stop.name())));
			button("↑", left + 250, y, 20, () -> send("route_up", t -> {
				t.putUUID("id", route.id());
				t.putInt("index", index);
			}));
			button("✕", left + 274, y, 30, () -> send("route_drop", t -> {
				t.putUUID("id", route.id());
				t.putInt("index", index);
			}));
			y += 20;
		}
		if (pages > 1) {
			button("次の停留所", left + 110, 70, 80, () -> {
				page = (page + 1) % pages;
				rebuildWidgets();
			});
		}
	}

	private void timetable(int left) {
		List<BusDeparture> departures = RoadClient.departures().values().stream()
				.sorted(Comparator.comparingInt(BusDeparture::time)).toList();
		int y = 54;
		for (BusDeparture departure : paged(departures, left)) {
			BusRoute route = RoadClient.routes().get(departure.route());
			BusUnit bus = RoadClient.buses().get(departure.bus());
			rows.add(new Row(y, ServiceTime.format(departure.time()).substring(0, 5) + "  "
					+ (route == null ? "?" : route.name()) + "  " + (bus == null ? "?" : bus.name() + " (" + depotName(bus.depot()) + ")")));
			button("削除", left + 274, y, 30, () -> send("departure_delete", t -> t.putUUID("id", departure.id())));
			y += 20;
		}
		BusRoute route = pick(allRoutes(), routeChoice);
		BusUnit bus = pick(units(), busChoice);
		if (route == null || bus == null) {
			rows.add(new Row(y + 4, "路線とバスの両方を先に登録してください"));
			return;
		}
		button("路線: " + route.name(), left, 196, 150, () -> {
			routeChoice++;
			rebuildWidgets();
		});
		button("バス: " + bus.name(), left + 154, 196, 150, () -> {
			busChoice++;
			rebuildWidgets();
		});
		EditBox first = new EditBox(font, left, 218, 44, 18, Component.literal("発車"));
		first.setValue(from);
		first.setResponder(value -> from = value);
		addRenderableWidget(first);
		button("1本追加", left + 48, 218, 50, () -> add(route, bus, false));
		EditBox last = new EditBox(font, left + 116, 218, 44, 18, Component.literal("最終"));
		last.setValue(to);
		last.setResponder(value -> to = value);
		addRenderableWidget(last);
		button("ここまで" + route.interval() / 60 + "分間隔で追加", left + 164, 218, 140, () -> add(route, bus, true));
	}

	private void add(BusRoute route, BusUnit bus, boolean repeated) {
		Integer start = ServiceTime.parse(from);
		Integer end = ServiceTime.parse(to);
		if (start == null || repeated && end == null) {
			minecraft.player.displayClientMessage(Component.literal("時刻は 07:30 の形で入れてください"), true);
			return;
		}
		send("departure_add", t -> {
			t.putUUID("route", route.id());
			t.putUUID("bus", bus.id());
			t.putInt("from", start % 86400);
			if (repeated) {
				t.putInt("to", end % 86400);
			}
		});
	}

	@Override
	public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
		super.render(graphics, mouseX, mouseY, partialTick);
		graphics.drawCenteredString(font, title, width / 2, 10, 0xFFFFFFFF);
		for (Row row : rows) {
			graphics.drawString(font, row.text(), width / 2 - 152, row.y() + 5, 0xFFE0E0E0);
		}
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
