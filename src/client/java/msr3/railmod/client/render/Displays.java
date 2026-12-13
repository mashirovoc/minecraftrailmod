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

	private static String cars(CompoundTag row) {
		return row.getInt("cars") > 0 ? row.getInt("cars") + "両" : "";
	}

	/**
	 * The strip that takes over part of a board: a train coming in or running through, else people asked not to
	 * run for closing doors. False when there is nothing to say.
	 */
	private static boolean banner(PanelDraw p, CompoundTag info, double top, double bottom) {
		int coming = info.getInt("coming");
		double height = bottom - top;
		if (coming > 0) {
			p.rect(0, top, BOARD_WIDE, bottom, coming == 1 ? 0xFFF26B1D : 0xFFD8261C);
			p.fitted(coming == 1 ? "電車が到着します。ご注意下さい。" : "電車が通過します。ご注意下さい。",
					BOARD_WIDE / 2.0, top + height * 0.12, height / 15, BOARD_WIDE - 12, 0xFFFFFFFF, PanelDraw.CENTER);
			p.fitted(coming == 1 ? "Train coming. Please be careful." : "Train passing. Please stand back.",
					BOARD_WIDE / 2.0, top + height * 0.68, height / 34, BOARD_WIDE - 12, 0xFFFFFFFF, PanelDraw.CENTER);
			return true;
		}
		if (info.getBoolean("closing")) {
			p.rect(0, top, BOARD_WIDE, bottom, 0xFFC81C1C);
			p.text("⊘", 8, top + height * 0.2, height / 13, 0xFFFFE020, PanelDraw.LEFT);
			p.text("⊘", BOARD_WIDE - 8, top + height * 0.2, height / 13, 0xFFFFE020, PanelDraw.RIGHT);
			p.fitted("かけ込み乗車はお止めください", BOARD_WIDE / 2.0, top + height * 0.24, height / 14, BOARD_WIDE - 66,
					0xFFFFE020, PanelDraw.CENTER);
			return true;
		}
		return false;
	}

	/** One train on the LED board. */
	/** A destination on a board: two of them (a train that divides) one above the other, so that neither is cut short. */
	private static void destination(PanelDraw p, String text, double x, double y, double size, double width) {
		int at = text.indexOf('・');
		if (at < 0) {
			p.fitted(text, x, y, size, width, 0xFFFFFFFF, PanelDraw.CENTER);
			return;
		}
		p.fitted(text.substring(0, at), x, y - 2, 1.45, width, 0xFFFFFFFF, PanelDraw.CENTER);
		p.fitted(text.substring(at + 1), x, y + 11, 1.45, width, 0xFFFFFFFF, PanelDraw.CENTER);
	}

	private static void ledRow(PanelDraw p, CompoundTag info, CompoundTag row, int place, double y) {
		boolean several = info.getBoolean("several");
		p.fitted(several ? row.getString("platform") + "番" : place == 0 ? "先発" : "次発", 22, y + 8, 1.7, 36,
				0xFFFFFFFF, PanelDraw.CENTER);
		p.rect(44, y + 4, 96, y + 27, 0xFF000000 | row.getInt("color"));
		p.fitted(row.getString("type"), 70, y + 9, 1.6, 48, 0xFFFFFFFF, PanelDraw.CENTER);
		destination(p, row.getString("dest"), 152, y + 5, 2.5, 106);
		p.text(row.getString("time"), 237, y + 5, 2.5, 0xFFFFFFFF, PanelDraw.CENTER);
		p.text(cars(row), BOARD_WIDE - 4, y + 12, 1.2, 0xFFFF3A2A, PanelDraw.RIGHT);
		if (row.getInt("delay") > 0) {
			p.text("約" + row.getInt("delay") + "分遅れ", 237, y + 31, 0.9, 0xFFFF3A2A, PanelDraw.CENTER);
		}
	}

	/** The LED board: the next train large on top; under it the one after, or the notice. */
	static void boardA(PoseStack matrices, MultiBufferSource consumers, Font font, double top, CompoundTag info) {
		PanelDraw p = hung(matrices, consumers, font, top, 0xFF8C9096);
		p.rect(0, 0, BOARD_WIDE, BOARD_HIGH, 0xFF05070C);
		ListTag rows = rows(info);
		double layer = p.depth();
		if (rows.isEmpty()) {
			p.text("本日の電車は終了しました", BOARD_WIDE / 2.0, 18, 1.8, 0xFFFFA020, PanelDraw.CENTER);
		} else {
			ledRow(p, info, rows.getCompound(0), 0, 6);
		}
		p.depth(layer);
		if (!banner(p, info, 50, BOARD_HIGH) && rows.size() > 1) {
			p.rect(4, 49, BOARD_WIDE - 4, 50, 0xFF303844);
			ledRow(p, info, rows.getCompound(1), 1, 56);
		}
	}

	/** The colour screen: platform, type and cars, destination, time; the notice along the bottom. */
	static void boardB(PoseStack matrices, MultiBufferSource consumers, Font font, double top, CompoundTag info) {
		PanelDraw p = hung(matrices, consumers, font, top, 0xFF16181C);
		p.rect(0, 0, BOARD_WIDE, BOARD_HIGH, 0xFF111624);
		int head = 0xFFC8D0E0;
		p.text("のりば Track", 18, 3, 0.65, head, PanelDraw.CENTER);
		p.text("種別・両数 Train", 68, 3, 0.65, head, PanelDraw.CENTER);
		p.text("行先 Destination", 172, 3, 0.65, head, PanelDraw.CENTER);
		p.text("発車時刻 Dep. Time", 262, 3, 0.65, head, PanelDraw.CENTER);
		p.rect(2, 11, BOARD_WIDE - 2, 11.6, 0xFF8890A0);
		ListTag rows = rows(info);
		double layer = p.depth();
		for (int i = 0; i < Math.min(rows.size(), 2); i++) {
			p.depth(layer);
			CompoundTag row = rows.getCompound(i);
			double y = 14 + i * 31;
			p.text(row.getString("platform"), 18, y + 5, 3.0, 0xFFFFFFFF, PanelDraw.CENTER);
			p.rect(38, y + 1, 98, y + 17, 0xFF000000 | row.getInt("color"));
			p.fitted(row.getString("type"), 68, y + 5, 1.3, 56, 0xFFFFFFFF, PanelDraw.CENTER);
			p.text(cars(row), 68, y + 19, 1.1, 0xFFFFFFFF, PanelDraw.CENTER);
			destination(p, row.getString("dest"), 172, y + 6, 2.4, 132);
			p.text(row.getString("time"), 262, y + 6, 2.4, 0xFFFFFFFF, PanelDraw.CENTER);
		}
		if (rows.isEmpty()) {
			p.text("本日の電車は終了しました", BOARD_WIDE / 2.0, 34, 1.6, head, PanelDraw.CENTER);
		}
		p.depth(layer);
		if (banner(p, info, 74, BOARD_HIGH)) {
			return;
		}
		int delay = rows.isEmpty() ? 0 : rows.getCompound(0).getInt("delay");
		running(p, font, delay > 0 ? "ただいま約" + delay + "分遅れで運転しています。お急ぎのところ申し訳ありません。"
				: info.getString("station") + "  " + info.getString("platform") + "番線", 8, 83, 1.2, 284, head);
	}

	/** Type colours as an LED would show them: never too dark to read on black. */
	private static int brighten(int colour) {
		int r = colour >> 16 & 255, g = colour >> 8 & 255, b = colour & 255;
		int most = Math.max(1, Math.max(r, Math.max(g, b)));
		return (r * 255 / most) << 16 | (g * 255 / most) << 8 | b * 255 / most;
	}
}
