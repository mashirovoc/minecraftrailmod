package msr3.railmod.client.gui;

import msr3.railmod.client.ClientTrack;
import msr3.railmod.fare.GateBlock;
import msr3.railmod.fare.LookPayload;
import msr3.railmod.rtm.RtmMachine;
import msr3.railmod.rtm.RtmPacks;
import msr3.railmod.track.Marker;
import msr3.railmod.track.SignalMarker;
import msr3.railmod.track.StationMarker;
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

/**
 * Settings of a placed gate, machine, platform door, signal, name sign or board: its look
 * (a pack model), the marker it follows, the texts of a sign, a gate's mode. The list is at
 * the left and the world stays clear, so each choice is seen on the block itself.
 */
public final class LookScreen extends Screen {
	private final LookPayload start;
	private String model;
	private int mode;
	private UUID link;
	/** A departure board's platforms, the first being its link. */
	private final List<UUID> platforms = new ArrayList<>();
	private String kana;
	private String romaji;
	private int page;

	public LookScreen(LookPayload start) {
		super(Component.translatable("msr3railmod.look.title"));
		this.start = start;
		this.model = start.model();
		this.mode = start.mode();
		this.link = start.link();
		if (!start.link().equals(LookPayload.NONE)) {
			platforms.add(start.link());
		}
		platforms.addAll(start.more());
		this.kana = start.kana();
		this.romaji = start.romaji();
	}

	private RtmMachine.Kind kind() {
		return switch (start.kind()) {
			case LookPayload.GATE -> RtmMachine.Kind.TURNSTILE;
			case LookPayload.MACHINE -> RtmMachine.Kind.VENDOR;
			case LookPayload.DOOR -> RtmMachine.Kind.PLATFORM_DOOR;
			case LookPayload.SIGNAL -> RtmMachine.Kind.SIGNAL;
			default -> null;
		};
	}

	private List<String> choices() {
		List<String> choices = new ArrayList<>();
		choices.add("");
		if (start.kind() == LookPayload.SIGNAL) {
			msr3.railmod.station.SignalKinds.all().forEach(k -> choices.add(msr3.railmod.station.SignalKinds.PREFIX + k.id()));
		}
		if (kind() != null) {
			RtmPacks.machines().values().stream().filter(m -> m.kind() == kind()).forEach(m -> choices.add(m.id()));
		}
		return choices;
	}

	private boolean hasLink() {
		return start.kind() == LookPayload.DOOR || start.kind() == LookPayload.SIGNAL
				|| start.kind() == LookPayload.SIGN || start.kind() == LookPayload.BOARD;
	}

	/** Markers this block can follow, nearest first for signals and by name for stations. */
	private List<Marker> candidates() {
		List<Marker> found = new ArrayList<>();
		var here = new msr3.railmod.track.Vec(start.pos().getX() + 0.5, start.pos().getY(), start.pos().getZ() + 0.5);
		for (Marker marker : ClientTrack.NETWORK.markers()) {
			if (start.kind() == LookPayload.SIGNAL ? marker instanceof SignalMarker
					: marker instanceof StationMarker s && !s.stabling()) {
				// only what is near, and what is tied already
				if (marker.id().equals(link) || platforms.contains(marker.id())
						|| ClientTrack.NETWORK.curve(marker.segment()).position(marker.s()).distance(here) <= 500) {
					found.add(marker);
				}
			}
		}
		if (start.kind() == LookPayload.SIGNAL) {
			var at = new msr3.railmod.track.Vec(start.pos().getX() + 0.5, start.pos().getY(), start.pos().getZ() + 0.5);
			found.sort(Comparator.comparingDouble(m -> ClientTrack.NETWORK.curve(m.segment()).position(m.s()).distance(at)));
		} else {
			found.sort(Comparator.comparing((Marker m) -> ((StationMarker) m).station())
					.thenComparing(m -> ((StationMarker) m).platform()));
		}
		return found;
	}

	private Component linkLabel() {
		if (link.equals(LookPayload.NONE)) {
			return Component.translatable("msr3railmod.look.link_auto");
		}
		Marker marker = ClientTrack.NETWORK.marker(link);
		if (marker instanceof StationMarker s) {
			return Component.translatable("msr3railmod.look.link", s.station() + " " + s.platform());
		}
		if (marker instanceof SignalMarker) {
			var p = ClientTrack.NETWORK.curve(marker.segment()).position(marker.s());
			return Component.translatable("msr3railmod.look.link", "(" + Math.round(p.x()) + ", " + Math.round(p.z()) + ")");
		}
		return Component.translatable("msr3railmod.look.link_auto");
	}

	private LookPayload payload() {
		if (start.kind() != LookPayload.BOARD) {
			return new LookPayload(start.pos(), start.kind(), model, mode, link, kana, romaji, List.of());
		}
		return new LookPayload(start.pos(), start.kind(), model, mode,
				platforms.isEmpty() ? LookPayload.NONE : platforms.get(0), kana, romaji,
				platforms.size() > 1 ? List.copyOf(platforms.subList(1, platforms.size())) : List.of());
	}

	private static String platform(Marker marker) {
		return marker instanceof StationMarker s ? s.station() + " " + s.platform() + "番線" : "";
	}

	/** A button for each platform; those ticked are all shown on the board. None ticked: the nearest. */
	private void boardPlatforms(int bottom) {
		var found = new java.util.LinkedHashMap<String, UUID>();
		candidates().forEach(m -> found.putIfAbsent(platform(m), m.id()));
		var ticked = platforms.stream().map(id -> platform(ClientTrack.NETWORK.marker(id))).toList();
		List<String> names = List.copyOf(found.keySet());
		int rows = Math.max(1, (bottom - 52) / 22);
		page = Math.max(0, Math.min(page, (names.size() - 1) / rows));
		for (int i = 0; i < rows && page * rows + i < names.size(); i++) {
			String name = names.get(page * rows + i);
			boolean on = ticked.contains(name);
			addRenderableWidget(Button.builder(Component.literal((on ? "✔ " : "　 ") + name), b -> {
				if (on) {
					platforms.removeIf(id -> platform(ClientTrack.NETWORK.marker(id)).equals(name));
				} else if (platforms.size() < LookPayload.MAX_LINKS) {
					platforms.add(found.get(name));
				}
				send();
			}).bounds(8, 24 + i * 22, 220, 20).build());
		}
		if (names.size() > rows) {
			addRenderableWidget(Button.builder(Component.literal("<"), b -> {
				page--;
				rebuildWidgets();
			}).bounds(8, bottom - 24, 108, 20).build()).active = page > 0;
			addRenderableWidget(Button.builder(Component.literal(">"), b -> {
				page++;
				rebuildWidgets();
			}).bounds(120, bottom - 24, 108, 20).build()).active = page < (names.size() - 1) / rows;
		}
	}

	private void send() {
		ClientPlayNetworking.send(payload());
		rebuildWidgets();
	}

	@Override
	protected void init() {
		int below = (hasLink() ? 1 : 0) + (start.kind() == LookPayload.SIGN ? 2 : 0)
				+ (start.kind() == LookPayload.GATE ? 1 : 0) + 1;
		int bottom = height - 8 - below * 24;
		boolean models = kind() != null;
		if (models) {
			List<String> choices = choices();
			int rows = Math.max(1, (bottom - 52) / 22);
			page = Math.max(0, Math.min(page, (choices.size() - 1) / rows));
			for (int i = 0; i < rows && page * rows + i < choices.size(); i++) {
				String choice = choices.get(page * rows + i);
				Component name = choice.isEmpty() ? Component.translatable("msr3railmod.look.standard")
						: choice.startsWith(msr3.railmod.station.SignalKinds.PREFIX)
								? Component.literal(msr3.railmod.station.SignalKinds.of(choice).name())
								: Component.literal(choice);
				Button button = Button.builder(name, b -> {
					model = choice;
					send();
				}).bounds(8, 24 + i * 22, 140, 20).build();
				button.active = !choice.equals(model);
				addRenderableWidget(button);
			}
			if (choices.size() > rows) {
				addRenderableWidget(Button.builder(Component.literal("<"), b -> {
					page--;
					rebuildWidgets();
				}).bounds(8, bottom - 24, 68, 20).build()).active = page > 0;
				addRenderableWidget(Button.builder(Component.literal(">"), b -> {
					page++;
					rebuildWidgets();
				}).bounds(80, bottom - 24, 68, 20).build()).active = page < (choices.size() - 1) / rows;
			}
		}
		int y = bottom;
		if (start.kind() == LookPayload.BOARD) {
			boardPlatforms(bottom);
			addRenderableWidget(Button.builder(Component.literal(platforms.isEmpty() ? "ホーム: 自動(いちばん近いホーム)" : "すべて外して自動にする"), b -> {
				platforms.clear();
				send();
			}).bounds(8, y, 220, 20).build());
			y += 24;
		} else if (hasLink()) {
			addRenderableWidget(Button.builder(linkLabel(), b -> {
				List<Marker> list = candidates();
				int at = -1;
				for (int i = 0; i < list.size(); i++) {
					if (list.get(i).id().equals(link)) {
						at = i;
					}
				}
				// automatic, then each candidate in turn
				link = at + 1 < list.size() ? list.get(at + 1).id() : LookPayload.NONE;
				send();
			}).bounds(8, y, 220, 20).build());
			y += 24;
		}
		if (start.kind() == LookPayload.SIGN) {
			addRenderableWidget(field(8, y, kana, "msr3railmod.look.kana", v -> kana = v));
			addRenderableWidget(field(8, y + 24, romaji, "msr3railmod.look.romaji", v -> romaji = v));
			y += 48;
		}
		if (start.kind() == LookPayload.GATE) {
			String key = "msr3railmod.gate.mode." + GateBlock.Mode.values()[mode].getSerializedName();
			addRenderableWidget(Button.builder(
					Component.translatable("msr3railmod.gate.mode", Component.translatable(key)), b -> {
						mode = (mode + 1) % GateBlock.Mode.values().length;
						send();
					}).bounds(8, y, 140, 20).build());
			y += 24;
		}
		addRenderableWidget(Button.builder(Component.translatable("msr3railmod.screen.done"), b -> onClose())
				.bounds(8, y, 140, 20).build());
	}

	private EditBox field(int x, int y, String value, String hint, java.util.function.Consumer<String> changed) {
		EditBox box = new EditBox(font, x, y, 220, 20, Component.translatable(hint));
		box.setMaxLength(40);
		box.setValue(value);
		box.setHint(Component.translatable(hint));
		box.setResponder(changed);
		return box;
	}

	@Override
	public void onClose() {
		// texts are sent once, when the screen closes
		if (start.kind() == LookPayload.SIGN) {
			ClientPlayNetworking.send(payload());
		}
		super.onClose();
	}

	@Override
	public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
		super.render(graphics, mouseX, mouseY, partialTick);
		graphics.drawString(font, title, 8, 10, 0xFFFFFFFF);
	}

	@Override
	public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
		graphics.fill(0, 0, 236, height, 0xA0000000);
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
