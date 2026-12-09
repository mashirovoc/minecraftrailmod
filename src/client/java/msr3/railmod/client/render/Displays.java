package msr3.railmod.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

/** The faces of the station name signs and departure boards (two designs of each). */
final class Displays {
	/** Panel size in panel pixels; 100 pixels to the block. */
	static final int WIDTH = 220;
	static final int HEIGHT = 66;
	static final double PER_BLOCK = 100;

	private Displays() {
	}

	/** A panel 2.2 blocks wide whose top left is at the given block coordinates. */
	private static PanelDraw panel(PoseStack matrices, MultiBufferSource consumers, Font font, int light, double top) {
		return new PanelDraw(matrices, consumers, font, light, -WIDTH / 2.0 / PER_BLOCK, top, PER_BLOCK);
	}

	/** Two posts and the back of the panel, so that it does not float. */
	static void frame(PoseStack matrices, MultiBufferSource consumers, Font font, int light, double top, int color) {
		// a board with some thickness behind the face, so that it is not a flat sheet
		double w = WIDTH / PER_BLOCK;
		double h = HEIGHT / PER_BLOCK;
		StationRenderer.box(matrices, consumers, light, color, -w / 2 - 0.04, top - h - 0.04, -0.14, w / 2 + 0.04, top + 0.04, -0.002);
		PanelDraw back = panel(matrices, consumers, font, light, top);
		back.rect(-3, -3, WIDTH + 3, HEIGHT + 3, color);
	}

	private static int color(CompoundTag info, String key, int fallback) {
		return info.contains(key) ? 0xFF000000 | info.getInt(key) : fallback;
	}

	// --- station name signs ---

	/** Blue sign with the line's symbol in a ring and the neighbouring stations below. */
	static void signA(PoseStack matrices, MultiBufferSource consumers, Font font, int light, double top,
			CompoundTag info, String kana, String romaji) {
		frame(matrices, consumers, font, light, top, 0xFF0B1F57);
		PanelDraw p = panel(matrices, consumers, font, light, top);
		int line = color(info, "color", 0xFF40DCFF);
		p.rect(0, 0, WIDTH, HEIGHT, 0xFF14348C);
		String name = info.getString("name");
		boolean symbol = info.contains("symbol");
		p.fitted(kana, WIDTH / 2.0, 3, 1.0, 150, 0xFFFFFFFF, PanelDraw.CENTER);
		if (symbol) {
			p.circle(34, 26, 17, 0xFF000000 | (line & 0xFFFFFF));
			p.circle(34, 26, 14.5, 0xFFFFFFFF);
			p.text(info.getString("symbol"), 34, 14, 1.0, 0xFF14348C, PanelDraw.CENTER);
			p.text(info.getString("number"), 34, 24, 1.5, 0xFF14348C, PanelDraw.CENTER);
		}
		p.fitted(name, symbol ? 128 : WIDTH / 2.0, 12, 3.0, symbol ? 150 : 190, 0xFFFFFFFF, PanelDraw.CENTER);
		p.fitted(romaji, symbol ? 128 : WIDTH / 2.0, 37, 1.1, 170, 0xFFFFFFFF, PanelDraw.CENTER);
		p.rect(0, 47, WIDTH, 51, line);
		p.rect(0, 51, WIDTH, 53, 0xFFFFFFFF);
		neighbours(p, info, 0xFFFFFFFF, 0xFF14348C, line, 0xFFFFFFFF);
	}

	/** White hanging sign with a red band, the neighbours in the band. */
	static void signB(PoseStack matrices, MultiBufferSource consumers, Font font, int light, double top,
			CompoundTag info, String kana, String romaji) {
		frame(matrices, consumers, font, light, top, 0xFF101010);
		PanelDraw p = panel(matrices, consumers, font, light, top);
		p.rect(0, 0, WIDTH, HEIGHT, 0xFFFFFFFF);
		String name = info.getString("name");
		p.fitted(kana, WIDTH / 2.0, 3, 1.0, 130, 0xFF202020, PanelDraw.CENTER);
		p.fitted(name, WIDTH / 2.0, 12, 3.3, 180, 0xFF101010, PanelDraw.CENTER);
		p.fitted(romaji, WIDTH / 2.0, 38, 1.0, 170, 0xFF202020, PanelDraw.CENTER);
		if (info.contains("symbol")) {
			int line = color(info, "color", 0xFF1060D0);
			p.rect(6, 6, 36, 34, line);
			p.text(info.getString("symbol"), 21, 10, 1.0, 0xFFFFFFFF, PanelDraw.CENTER);
			p.text(info.getString("number"), 21, 20, 1.5, 0xFFFFFFFF, PanelDraw.CENTER);
		}
		p.rect(0, 49, WIDTH, HEIGHT, 0xFFD0101C);
		neighbours(p, info, 0xFFFFFFFF, 0, 0, 0xFFFFFFFF);
	}

	/** Previous station at the left with an arrow, next at the right. */
	private static void neighbours(PanelDraw p, CompoundTag info, int text, int ringText, int ringColor, int arrow) {
		String prev = info.getString("prev");
		String next = info.getString("next");
		double y = 55;
		if (!prev.isEmpty()) {
			p.text("←", 5, y, 1.3, arrow, PanelDraw.LEFT);
			p.fitted(prev, 22, y + 1, 1.0, 70, text, PanelDraw.LEFT);
		}
		if (!next.isEmpty()) {
			p.text("→", WIDTH - 5, y, 1.3, arrow, PanelDraw.RIGHT);
			p.fitted(next, WIDTH - 22, y + 1, 1.0, 70, text, PanelDraw.RIGHT);
		}
	}

	// --- departure boards ---

	private static ListTag rows(CompoundTag info) {
		return info.getList("rows", Tag.TAG_COMPOUND);
	}

	/** Black dot-matrix style board: platform number, and for each train its type, destination and time. */
	static void boardA(PoseStack matrices, MultiBufferSource consumers, Font font, double top, CompoundTag info) {
		int light = 0xF000F0;
		frame(matrices, consumers, font, light, top, 0xFF303030);
		PanelDraw p = panel(matrices, consumers, font, light, top);
		p.rect(0, 0, WIDTH, HEIGHT, 0xFF050505);
		p.text(info.getString("platform"), 17, 14, 4.0, 0xFFFFFFFF, PanelDraw.CENTER);
		ListTag rows = rows(info);
		if (rows.isEmpty()) {
			p.text("--", 120, 24, 2.0, 0xFF808080, PanelDraw.CENTER);
			return;
		}
		String[] labels = {"先発", "次発", "次々", "次々"};
		for (int i = 0; i < Math.min(rows.size(), 3); i++) {
			CompoundTag row = rows.getCompound(i);
			double y = 4 + i * 20;
			p.text(labels[i], 33, y + 4, 1.0, i == 0 ? 0xFFFFE840 : 0xFFFFFFFF, PanelDraw.LEFT);
			int chip = 0xFF000000 | row.getInt("color");
			p.rect(58, y + 1, 98, y + 17, chip);
			p.fitted(row.getString("type"), 78, y + 5, 1.0, 36, 0xFFFFFFFF, PanelDraw.CENTER);
			p.fitted(row.getString("dest"), 104, y + 4, 1.2, 62, 0xFFFFFFFF, PanelDraw.LEFT);
			p.text(row.getString("time"), WIDTH - 6, y + 4, 1.4, i == 0 ? 0xFFFFE840 : 0xFFFFFFFF, PanelDraw.RIGHT);
		}
	}

	/** Modern board: big platform number, white rows on black with a coloured type label. */
	static void boardB(PoseStack matrices, MultiBufferSource consumers, Font font, double top, CompoundTag info) {
		int light = 0xF000F0;
		frame(matrices, consumers, font, light, top, 0xFF3A3F47);
		PanelDraw p = panel(matrices, consumers, font, light, top);
		p.rect(0, 0, WIDTH, HEIGHT, 0xFF15181D);
		p.rect(2, 2, 52, HEIGHT - 2, 0xFF22262D);
		p.text(info.getString("platform"), 27, 14, 5.0, 0xFFE8E8E8, PanelDraw.CENTER);
		p.fitted(info.getString("station"), 136, 3, 1.0, 150, 0xFFB8C0CC, PanelDraw.CENTER);
		ListTag rows = rows(info);
		if (rows.isEmpty()) {
			p.text("--", 136, 26, 2.0, 0xFF808080, PanelDraw.CENTER);
			return;
		}
		for (int i = 0; i < Math.min(rows.size(), 3); i++) {
			CompoundTag row = rows.getCompound(i);
			double y = 14 + i * 17;
			p.rect(58, y, WIDTH - 4, y + 15, 0xFF2A2F37);
			p.rect(60, y + 2, 98, y + 13, 0xFF000000 | row.getInt("color"));
			p.fitted(row.getString("type"), 79, y + 4, 0.9, 36, 0xFFFFFFFF, PanelDraw.CENTER);
			p.text(row.getString("time"), 104, y + 3, 1.4, 0xFFFFFFFF, PanelDraw.LEFT);
			p.fitted(row.getString("dest"), WIDTH - 8, y + 4, 1.2, 70, 0xFFFFFFFF, PanelDraw.RIGHT);
		}
	}
}
