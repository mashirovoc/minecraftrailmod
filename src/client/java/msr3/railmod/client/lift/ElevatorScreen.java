package msr3.railmod.client.lift;

import msr3.railmod.lift.LiftPayload;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;

/** The panel inside a lift: a button for each floor; builders can also name the floor they stand on. */
public final class ElevatorScreen extends Screen {
	private final LiftPayload start;
	private int page;

	public ElevatorScreen(LiftPayload start) {
		super(Component.literal("エレベーター"));
		this.start = start;
	}

	@Override
	protected void init() {
		ListTag floors = start.data().getList("floors", Tag.TAG_COMPOUND);
		int rows = Math.max(2, (height - 100) / 22);
		int pages = Math.max(1, (floors.size() + rows * 3 - 1) / (rows * 3));
		page = Math.max(0, Math.min(page, pages - 1));
		String here = "";
		// highest floor first, three to a row as on a real panel
		for (int i = 0; i < floors.size(); i++) {
			CompoundTag floor = floors.getCompound(floors.size() - 1 - i);
			boolean current = floor.getInt("y") == start.pos().getY();
			if (current) {
				here = floor.getString("name");
			}
			int n = i - page * rows * 3;
			if (n < 0 || n >= rows * 3) {
				continue;
			}
			addRenderableWidget(Button.builder(Component.literal(floor.getString("name")), b -> {
				CompoundTag out = new CompoundTag();
				out.putInt("y", floor.getInt("y"));
				ClientPlayNetworking.send(new LiftPayload(start.pos(), out));
				onClose();
			}).bounds(width / 2 - 98 + n % 3 * 66, 30 + n / 3 * 22, 64, 20).build()).active = !current;
		}
		int y = height - 66;
		if (pages > 1) {
			addRenderableWidget(Button.builder(Component.literal("次のページ " + (page + 1) + "/" + pages), b -> {
				page = (page + 1) % pages;
				rebuildWidgets();
			}).bounds(width / 2 - 98, y - 22, 196, 20).build());
		}
		if (start.data().getBoolean("edit")) {
			EditBox name = new EditBox(font, width / 2 - 98, y, 130, 20, Component.literal("この階の名前"));
			name.setMaxLength(8);
			name.setHint(Component.literal("この階の名前"));
			name.setValue(here);
			addRenderableWidget(name);
			addRenderableWidget(Button.builder(Component.literal("名前を保存"), b -> {
				CompoundTag out = new CompoundTag();
				out.putString("name", name.getValue());
				ClientPlayNetworking.send(new LiftPayload(start.pos(), out));
			}).bounds(width / 2 + 34, y, 64, 20).build());
		}
		addRenderableWidget(Button.builder(Component.literal("閉じる"), b -> onClose())
				.bounds(width / 2 - 49, y + 26, 98, 20).build());
	}

	@Override
	public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
		super.render(graphics, mouseX, mouseY, partialTick);
		graphics.drawCenteredString(font, title, width / 2, 12, 0xFFFFFFFF);
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
