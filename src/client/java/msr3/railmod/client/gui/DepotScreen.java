package msr3.railmod.client.gui;

import msr3.railmod.client.ClientTrack;
import msr3.railmod.net.DepotActionPayload;
import msr3.railmod.net.DepotActionPayload.Action;
import msr3.railmod.net.DepotStatePayload;
import msr3.railmod.rtm.RtmPacks;
import msr3.railmod.rtm.RtmVehicle;
import msr3.railmod.track.DepotMarker;
import msr3.railmod.track.StationMarker;
import msr3.railmod.vehicle.Formation;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/** Register formations and send them out on a shuttle run. */
public final class DepotScreen extends Screen {
	private static int depotIndex;
	private static int formationIndex;
	private static int fromIndex;
	private static int toIndex = 1;
	private static int trips = 1;
	private static int cars = 4;
	private static String name = "";
	private static int headIndex;
	private static int middleIndex;

	private List<DepotStatePayload.Entry> entries;

	public DepotScreen(List<DepotStatePayload.Entry> entries) {
		super(Component.translatable("msr3railmod.screen.depot"));
		this.entries = entries;
	}

	public void update(List<DepotStatePayload.Entry> next) {
		entries = next;
		rebuildWidgets();
	}

	private static List<DepotMarker> depots() {
		return ClientTrack.NETWORK.markers().stream()
				.filter(DepotMarker.class::isInstance).map(DepotMarker.class::cast)
				.sorted(Comparator.comparing(DepotMarker::name)).toList();
	}

	private static List<StationMarker> platforms() {
		return ClientTrack.NETWORK.markers().stream()
				.filter(StationMarker.class::isInstance).map(StationMarker.class::cast)
				.sorted(Comparator.comparing(StationMarker::station).thenComparing(StationMarker::platform)).toList();
	}

	/** 0 is the built-in car, then the pack vehicles. */
	private static String model(int index) {
		List<String> ids = new ArrayList<>();
		ids.add("");
		ids.addAll(RtmPacks.vehicles().keySet());
		return ids.get(Math.floorMod(index, ids.size()));
	}

	private static Component modelName(int index) {
		String id = model(index);
		return id.isEmpty() ? Component.translatable("msr3railmod.screen.built_in") : Component.literal(id);
	}

	private static <T> T pick(List<T> list, int index) {
		return list.isEmpty() ? null : list.get(Math.floorMod(index, list.size()));
	}

	private List<DepotStatePayload.Entry> formationsHere(DepotMarker depot) {
		return depot == null ? List.of() : entries.stream().filter(e -> e.depot().equals(depot.id())).toList();
	}

	@Override
	protected void init() {
		int x = width / 2 - 122;
		int y = Math.max(-4, height / 2 - 122);
		DepotMarker depot = pick(depots(), depotIndex);
		if (depot == null) {
			button(x, y + 190, 244, Component.translatable("msr3railmod.screen.done"), true, b -> onClose());
			return;
		}
		DepotStatePayload.Entry formation = pick(formationsHere(depot), formationIndex);
		List<StationMarker> platforms = platforms();
		StationMarker from = pick(platforms, fromIndex);
		StationMarker to = pick(platforms, toIndex);

		button(x, y + 14, 244, Component.translatable("msr3railmod.screen.depot.select", depot.name()), true, b -> {
			depotIndex++;
			formationIndex = 0;
			rebuildWidgets();
		});

		EditBox box = new EditBox(font, x, y + 40, 110, 20, Component.translatable("msr3railmod.screen.formation_name"));
		box.setMaxLength(32);
		box.setHint(Component.translatable("msr3railmod.screen.formation_name"));
		box.setValue(name);
		box.setResponder(v -> name = v);
		addRenderableWidget(box);
		button(x + 114, y + 40, 60, Component.translatable("msr3railmod.screen.cars", cars), true, b -> {
			cars = cars % Formation.MAX_CARS + 1;
			rebuildWidgets();
		});
		button(x + 178, y + 40, 66, Component.translatable("msr3railmod.screen.register"), true,
				b -> send(Action.REGISTER, depot.id(), DepotActionPayload.NONE, from, to));

		Component selected = formation == null ? Component.translatable("msr3railmod.screen.no_formation")
				: Component.translatable(formation.out() ? "msr3railmod.screen.formation_out"
						: "msr3railmod.screen.formation_in", formation.name(), formation.cars());
		button(x, y + 74, 244, selected, formation != null, b -> {
			formationIndex++;
			rebuildWidgets();
		});
		button(x, y + 100, 244, platformLabel("msr3railmod.screen.from", from), from != null, b -> {
			fromIndex++;
			rebuildWidgets();
		});
		button(x, y + 124, 244, platformLabel("msr3railmod.screen.to", to), to != null, b -> {
			toIndex++;
			rebuildWidgets();
		});
		button(x, y + 148, 120, Component.translatable("msr3railmod.screen.trips", trips), true, b -> {
			trips = trips % 10 + 1;
			rebuildWidgets();
		});
		boolean out = formation != null && formation.out();
		button(x + 124, y + 148, 120,
				Component.translatable(out ? "msr3railmod.screen.recall" : "msr3railmod.screen.dispatch"),
				formation != null && (out || from != null && to != null),
				b -> send(out ? Action.RECALL : Action.DISPATCH, depot.id(), formation.id(), from, to));
		button(x, y + 172, 120, Component.translatable("msr3railmod.screen.delete"), formation != null && !out,
				b -> send(Action.DELETE, depot.id(), formation.id(), from, to));
		button(x + 124, y + 172, 120, Component.translatable("msr3railmod.screen.done"), true, b -> onClose());
		RtmVehicle vehicle = formation == null ? null : RtmPacks.vehicles().get(formation.head());
		if (vehicle != null && !vehicle.rollsign().names().isEmpty()) {
			List<String> names = vehicle.rollsign().names();
			button(x, y + 220, 244, Component.translatable("msr3railmod.screen.sign",
					names.get(Math.floorMod(formation.sign(), names.size()))), true, b -> ClientPlayNetworking.send(
					new DepotActionPayload(Action.SIGN, depot.id(), formation.id(), "", formation.sign() + 1,
							DepotActionPayload.NONE, DepotActionPayload.NONE, 0)));
		}
		button(x, y + 196, 120, Component.translatable("msr3railmod.screen.head_model", modelName(headIndex)), true, b -> {
			headIndex++;
			rebuildWidgets();
		});
		button(x + 124, y + 196, 120, Component.translatable("msr3railmod.screen.middle_model", modelName(middleIndex)),
				true, b -> {
					middleIndex++;
					rebuildWidgets();
				});
	}

	private static Component platformLabel(String key, StationMarker platform) {
		return platform == null ? Component.translatable(key, "-", "-")
				: Component.translatable(key, platform.station(), platform.platform());
	}

	private void send(Action action, UUID depot, UUID formation, StationMarker from, StationMarker to) {
		ClientPlayNetworking.send(new DepotActionPayload(action, depot, formation, name, cars,
				from == null ? DepotActionPayload.NONE : from.id(),
				to == null ? DepotActionPayload.NONE : to.id(), trips, model(headIndex), model(middleIndex)));
	}

	private void button(int x, int y, int w, Component label, boolean active, Button.OnPress press) {
		Button button = Button.builder(label, press).bounds(x, y, w, 20).build();
		button.active = active;
		addRenderableWidget(button);
	}

	@Override
	public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
		super.render(graphics, mouseX, mouseY, partialTick);
		graphics.drawCenteredString(font, title, width / 2, Math.max(4, height / 2 - 112) + 2, 0xFFFFFF);
		if (depots().isEmpty()) {
			graphics.drawCenteredString(font, Component.translatable("msr3railmod.screen.no_depot"),
					width / 2, height / 2, 0xFF5555);
		}
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
