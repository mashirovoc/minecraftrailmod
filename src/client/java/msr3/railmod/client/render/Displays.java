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
	private static final int BOARD_WIDE = 300;
	private static final int BOARD_HIGH = 100;

	/** A departure board hangs 3 blocks wide and one high, its top at 'top'. */
	private static PanelDraw hung(PoseStack matrices, MultiBufferSource consumers, Font font, double top, int casing) {
		StationRenderer.box(matrices, consumers, 0xF000F0, casing, -1.54, top - 1.04, -0.08, 1.54, top + 0.04, -0.001);
		return new PanelDraw(matrices, consumers, font, 0xF000F0, -1.5, top, 100);
	}

	/** A line of text that is too long for its place runs through it from the right, a character at a time. */
	private static void running(PanelDraw p, Font font, String text, double x, double y, double size, double wide, int colour) {
		if (font.width(text) * size <= wide) {
			p.text(text, x + wide / 2, y, size, colour, PanelDraw.CENTER);
			return;
		}
		String loop = text + "　　　";
		int start = (int) (System.currentTimeMillis() / 250 % loop.length());
		StringBuilder shown = new StringBuilder();
		for (int i = 0; i < loop.length(); i++) {
			String next = shown.toString() + loop.charAt((start + i) % loop.length());
			if (font.width(next) * size > wide) {
				break;
			}
			shown.append(loop.charAt((start + i) % loop.length()));
		}
		p.text(shown.toString(), x, y, size, colour, PanelDraw.LEFT);
	}

	/** The line along the bottom: a train coming, a delay, or the train after the ones shown. */
	private static String notice(CompoundTag info, ListTag rows) {
		int coming = info.getInt("coming");
		if (coming == 1) {
			return "電車がまいります。黄色い線の内側でお待ちください。";
		}
		if (coming == 2) {
			return "電車が通過します。黄色い線の内側にお下がりください。";
		}
		if (!rows.isEmpty() && rows.getCompound(0).getInt("delay") > 0) {
			return "ただいま約" + rows.getCompound(0).getInt("delay") + "分遅れで運転しています。お急ぎのところ申し訳ありません。";
		}
		return info.getString("station") + "  " + info.getString("platform") + "番線";
	}

	private static String cars(CompoundTag row) {
		return row.getInt("cars") > 0 ? row.getInt("cars") + "両" : "";
	}

	/** The classic LED board: coloured letters on black. */
	static void boardA(PoseStack matrices, MultiBufferSource consumers, Font font, double top, CompoundTag info) {
		PanelDraw p = hung(matrices, consumers, font, top, 0xFF303438);
		p.rect(0, 0, BOARD_WIDE, BOARD_HIGH, 0xFF040404);
		int amber = 0xFFFFA020;
		int green = 0xFF50E860;
		p.text("種別", 30, 4, 1.0, green, PanelDraw.CENTER);
		p.text("時刻", 86, 4, 1.0, green, PanelDraw.CENTER);
		p.text("行先", 168, 4, 1.0, green, PanelDraw.CENTER);
		p.text("両数", 262, 4, 1.0, green, PanelDraw.CENTER);
		ListTag rows = rows(info);
		double layer = p.depth();
		for (int i = 0; i < Math.min(rows.size(), 2); i++) {
			p.depth(layer);
			CompoundTag row = rows.getCompound(i);
			double y = 20 + i * 27;
			p.fitted(row.getString("type"), 30, y, 2.0, 50, 0xFF000000 | brighten(row.getInt("color")), PanelDraw.CENTER);
			p.text(row.getString("time"), 86, y, 2.0, amber, PanelDraw.CENTER);
			p.fitted(row.getString("dest"), 168, y, 2.0, 100, amber, PanelDraw.CENTER);
			p.text(cars(row), 262, y, 2.0, green, PanelDraw.CENTER);
		}
		if (rows.isEmpty()) {
			p.text("本日の電車は終了しました", BOARD_WIDE / 2.0, 32, 1.6, amber, PanelDraw.CENTER);
		}
		boolean coming = info.getInt("coming") > 0;
		// the notice blinks while a train is coming in
		if (!coming || System.currentTimeMillis() / 600 % 4 != 0) {
			running(p, font, notice(info, rows), 8, 78, 1.6, 284, coming ? 0xFFFF4030 : green);
		}
	}

	/** A modern full-colour board: platform number, type chips, white rows. */
	static void boardB(PoseStack matrices, MultiBufferSource consumers, Font font, double top, CompoundTag info) {
		PanelDraw p = hung(matrices, consumers, font, top, 0xFF9AA0A8);
		p.rect(0, 0, BOARD_WIDE, BOARD_HIGH, 0xFF10141C);
		p.rect(3, 3, 43, 74, 0xFFF2F2F2);
		p.fitted(info.getString("platform"), 23, 16, 4.5, 34, 0xFF10141C, PanelDraw.CENTER);
		p.text("番線", 23, 60, 1.0, 0xFF10141C, PanelDraw.CENTER);
		ListTag rows = rows(info);
		double layer = p.depth();
		for (int i = 0; i < Math.min(rows.size(), 3); i++) {
			p.depth(layer);
			CompoundTag row = rows.getCompound(i);
			double y = 5 + i * 23.5;
			p.rect(48, y, BOARD_WIDE - 3, y + 21, i == 0 ? 0xFF232B3A : 0xFF1A202C);
			p.rect(51, y + 3, 99, y + 18, 0xFF000000 | row.getInt("color"));
			p.fitted(row.getString("type"), 75, y + 7, 1.1, 44, 0xFFFFFFFF, PanelDraw.CENTER);
			p.text(row.getString("time"), 106, y + 5, 1.6, 0xFFFFFFFF, PanelDraw.LEFT);
			p.fitted(row.getString("dest"), 200, y + 5, 1.6, 90, 0xFFFFFFFF, PanelDraw.CENTER);
			p.text(cars(row), BOARD_WIDE - 8, y + 7, 1.1, 0xFFB8C4D8, PanelDraw.RIGHT);
		}
		if (rows.isEmpty()) {
			p.text("本日の電車は終了しました", 170, 32, 1.4, 0xFFB8C4D8, PanelDraw.CENTER);
		}
		int coming = info.getInt("coming");
		p.rect(0, 78, BOARD_WIDE, BOARD_HIGH, coming == 0 ? 0xFF1A202C
				: System.currentTimeMillis() / 500 % 2 == 0 ? 0xFFC81C1C : 0xFF801010);
		running(p, font, notice(info, rows), 8, 84, 1.3, 284, 0xFFFFFFFF);
	}

	/** Type colours as an LED would show them: never too dark to read on black. */
	private static int brighten(int colour) {
		int r = colour >> 16 & 255, g = colour >> 8 & 255, b = colour & 255;
		int most = Math.max(1, Math.max(r, Math.max(g, b)));
		return (r * 255 / most) << 16 | (g * 255 / most) << 8 | b * 255 / most;
	}
}
