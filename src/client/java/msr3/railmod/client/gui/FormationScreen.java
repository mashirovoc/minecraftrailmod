package msr3.railmod.client.gui;

import com.mojang.blaze3d.platform.Lighting;
import com.mojang.math.Axis;
import msr3.railmod.client.render.CarRenderer;
import msr3.railmod.net.DepotActionPayload;
import msr3.railmod.rtm.RtmPacks;
import msr3.railmod.vehicle.Formation;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Build a train car by car: vehicles on the left, a turning 3D view on the right. */
public final class FormationScreen extends Screen {
	private static final int LIST = 140;
	private static final int ROW = 12;

	// the train being put together is kept while the game runs
	private static final List<Formation.Car> CARS = new ArrayList<>();
	private static String name = "";
	/** Top speed typed in, km/h; empty for what the cars can do. */
	private static String limit = "";
	private static String savedLimit = "";
	private static int scroll;
	private static String chosen = "";

	private final Screen parent;
	private final UUID depot;
	/** The formation being changed, or null when a new one is built. */
	private final msr3.railmod.net.DepotStatePayload.Entry editing;
	/** What was being built before an edit began, to be put back after it. */
	private static List<Formation.Car> savedCars = List.of();
	private static String savedName = "";
	private int selected = -1;
	private float yaw = 60;
	private float pitch = 12;
	private float zoom = 1;
	private boolean spinning = true;

	public FormationScreen(Screen parent, UUID depot, msr3.railmod.net.DepotStatePayload.Entry editing) {
		super(Component.translatable(editing == null ? "msr3railmod.screen.build" : "msr3railmod.screen.edit_formation"));
		this.parent = parent;
		this.depot = depot;
		this.editing = editing;
		if (editing != null) {
			savedCars = List.copyOf(CARS);
			savedName = name;
			savedLimit = limit;
			CARS.clear();
			CARS.addAll(Formation.decode(editing.units()));
			name = editing.name();
			limit = editing.limit() > 0 ? String.valueOf(editing.limit()) : "";
		}
	}

	/** Leaves the screen; after an edit, what was being built before comes back. */
	private void leave() {
		if (editing != null) {
			CARS.clear();
			CARS.addAll(savedCars);
			name = savedName;
			limit = savedLimit;
		}
		minecraft.setScreen(parent);
	}

	private static List<String> models() {
		List<String> models = new ArrayList<>();
		models.add("");
		models.addAll(RtmPacks.vehicles().keySet());
		return models;
	}

	private static String label(String model) {
		return model.isEmpty() ? Component.translatable("msr3railmod.screen.built_in").getString() : model;
	}

	@Override
	protected void init() {
		int y = height - 48;
		button(4, y + 24, 60, "msr3railmod.screen.car_add", () -> {
			if (CARS.size() < Formation.MAX_CARS) {
				selected = selected < 0 ? CARS.size() : selected + 1;
				CARS.add(selected, new Formation.Car(chosen, false));
			}
		});
		button(66, y + 24, 20, "msr3railmod.screen.car_left", () -> move(-1));
		button(88, y + 24, 20, "msr3railmod.screen.car_right", () -> move(1));
		button(110, y + 24, 44, "msr3railmod.screen.car_turn", () -> {
			if (selected >= 0 && selected < CARS.size()) {
				Formation.Car car = CARS.get(selected);
				CARS.set(selected, new Formation.Car(car.model(), !car.reversed()));
			}
		});
		button(156, y + 24, 40, "msr3railmod.screen.remove", () -> {
			if (selected >= 0 && selected < CARS.size()) {
				CARS.remove(selected);
				selected = Math.min(selected, CARS.size() - 1);
			}
		});

		EditBox speed = new EditBox(font, width - 292, y + 24, 58, 20, Component.translatable("msr3railmod.screen.formation_speed"));
		speed.setMaxLength(3);
		speed.setFilter(v -> v.matches("\\d*"));
		speed.setHint(Component.translatable("msr3railmod.screen.formation_speed"));
		speed.setTooltip(net.minecraft.client.gui.components.Tooltip.create(Component.translatable("msr3railmod.screen.formation_speed.tip", top())));
		speed.setValue(limit);
		speed.setResponder(v -> limit = v);
		addRenderableWidget(speed);
		EditBox box = new EditBox(font, width - 230, y + 24, 110, 20,
				Component.translatable("msr3railmod.screen.formation_name"));
		box.setMaxLength(32);
		box.setHint(Component.translatable("msr3railmod.screen.formation_name"));
		box.setValue(name);
		box.setResponder(v -> name = v);
		addRenderableWidget(box);
		button(width - 116, y + 24, 60, editing == null ? "msr3railmod.screen.register" : "msr3railmod.screen.save", () -> {
			if (!CARS.isEmpty()) {
				UUID none = DepotActionPayload.NONE;
				ClientPlayNetworking.send(new DepotActionPayload(editing == null ? DepotActionPayload.Action.REGISTER
						: DepotActionPayload.Action.EDIT, depot, editing == null ? none : editing.id(), name,
						CARS.size(), none, none, 1, Formation.encode(CARS), limit.isEmpty() ? 0 : Integer.parseInt(limit)));
				if (editing == null) {
					minecraft.setScreen(parent);
				} else {
					leave();
				}
			}
		});
		button(width - 52, y + 24, 48, "msr3railmod.screen.back", this::leave);
	}

	/** The speed the slowest car of what is built can go, km/h. */
	private static int top() {
		return CARS.isEmpty() ? 0 : new Formation(java.util.UUID.randomUUID(), "", CARS, java.util.UUID.randomUUID(), 0).packTop();
	}

	private void move(int by) {
		int to = selected + by;
		if (selected >= 0 && selected < CARS.size() && to >= 0 && to < CARS.size()) {
			java.util.Collections.swap(CARS, selected, to);
			selected = to;
		}
	}

	private void button(int x, int y, int w, String key, Runnable press) {
		addRenderableWidget(Button.builder(Component.translatable(key), b -> press.run()).bounds(x, y, w, 20).build());
	}

	private int listBottom() {
		return height - 52;
	}

	private int stripWidth() {
		return Math.min(34, (width - 8) / Math.max(1, CARS.size()));
	}

	@Override
	public boolean mouseClicked(double x, double y, int button) {
		if (super.mouseClicked(x, y, button)) {
			return true;
		}
		if (x < LIST && y >= 16 && y < listBottom()) {
			int index = scroll + (int) (y - 16) / ROW;
			List<String> models = models();
			if (index < models.size()) {
				chosen = models.get(index);
				selected = -1;
			}
			return true;
		}
		if (y >= height - 46 && y < height - 28) {
			int index = (int) (x - 4) / stripWidth();
			if (index >= 0 && index < CARS.size()) {
				selected = index;
				chosen = CARS.get(index).model();
				return true;
			}
		}
		return false;
	}

	@Override
	public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
		if (x > LIST && y < listBottom()) {
			spinning = false;
			yaw += (float) dx;
			pitch = Math.max(-10, Math.min(80, pitch + (float) dy));
			return true;
		}
		return super.mouseDragged(x, y, button, dx, dy);
	}

	@Override
	public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
		if (x < LIST) {
			int visible = (listBottom() - 16) / ROW;
			scroll = Math.max(0, Math.min(Math.max(0, models().size() - visible), scroll - (int) Math.signum(vertical) * 3));
		} else {
			zoom = Math.max(0.5f, Math.min(5, zoom * (float) Math.pow(1.15, vertical)));
		}
		return true;
	}

	@Override
	public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
		super.render(graphics, mouseX, mouseY, partialTick);
		graphics.drawString(font, title, 4, 4, 0xFFFFFFFF);

		graphics.fill(0, 14, LIST, listBottom(), 0xD0182430);
		List<String> models = models();
		for (int i = scroll; i < models.size() && 16 + (i - scroll + 1) * ROW <= listBottom(); i++) {
			int y = 16 + (i - scroll) * ROW;
			if (models.get(i).equals(chosen)) {
				graphics.fill(0, y, LIST, y + ROW, 0x804090FF);
			}
			String text = label(models.get(i));
			// pack ids share a long prefix: show the end, which tells them apart
			while (font.width(text) > LIST - 8 && text.length() > 4) {
				text = text.substring(1);
			}
			graphics.drawString(font, text, 4, y + 2, 0xFFE8ECF0);
		}

		graphics.fill(LIST + 2, 14, width, listBottom(), 0xFF2A3340);
		String shown = selected >= 0 && selected < CARS.size() ? CARS.get(selected).model() : chosen;
		boolean turned = selected >= 0 && selected < CARS.size() && CARS.get(selected).reversed();
		preview(graphics, shown, turned);
		var vehicle = RtmPacks.vehicles().get(shown);
		var spec = new Formation.Car(shown, false).spec();
		graphics.drawString(font, label(shown), LIST + 8, 18, 0xFFFFFF55);
		graphics.drawString(font, Component.translatable("msr3railmod.screen.spec",
				String.format("%.1f", spec.carLength()), Math.round(spec.maxSpeed() * 3.6),
				vehicle == null ? spec.seats() : vehicle.seats().size()), LIST + 8, 30, 0xFFC0C8D0);

		// the train, front on the left
		int w = stripWidth();
		for (int i = 0; i < CARS.size(); i++) {
			int x = 4 + i * w;
			Formation.Car car = CARS.get(i);
			graphics.fill(x, height - 46, x + w - 2, height - 28, i == selected ? 0xFF4090FF : 0xFF50606E);
			graphics.drawCenteredString(font, (car.reversed() ? "<" : ">"), x + w / 2 - 1, height - 41, 0xFFFFFFFF);
		}
		double total = CARS.stream().mapToDouble(c -> c.spec().carLength()).sum();
		graphics.drawString(font, Component.translatable("msr3railmod.screen.train_size", CARS.size(),
				Math.round(total)), LIST + 8, listBottom() - 12, 0xFFFFFFFF);
	}

	private void preview(GuiGraphics graphics, String model, boolean turned) {
		if (spinning) {
			yaw = (Util.getMillis() / 40f) % 360;
		}
		var spec = new Formation.Car(model, false).spec();
		float scale = (float) ((width - LIST - 40) / (spec.carLength() + 2)) * zoom;
		graphics.enableScissor(LIST + 2, 14, width, listBottom());
		var pose = graphics.pose();
		pose.pushPose();
		pose.translate((LIST + width) / 2f, (14 + listBottom()) / 2f, 400);
		pose.scale(scale, -scale, scale);
		pose.mulPose(Axis.XP.rotationDegrees(pitch));
		pose.mulPose(Axis.YP.rotationDegrees(yaw + (turned ? 180 : 0)));
		pose.translate(0, -2, 0);
		Lighting.setupForEntityInInventory();
		graphics.drawSpecial(consumers -> CarRenderer.preview(model, pose, consumers));
		graphics.flush();
		Lighting.setupFor3DItems();
		pose.popPose();
		graphics.disableScissor();
	}

	@Override
	public void onClose() {
		minecraft.setScreen(parent);
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
