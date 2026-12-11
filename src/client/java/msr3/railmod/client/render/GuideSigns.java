package msr3.railmod.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

/** Route maps, line signs and direction signs, filled in from the lines the station is on. */
final class GuideSigns {
	private static final int DARK = 0xFF2A2E33;
	private static final int WHITE = 0xFFF4F4F4;
	private static final int INK = 0xFF16181C;
	private static final int GREY = 0xFFA8ACB0;

	private GuideSigns() {
	}

	/** A board 'wide' by 'high' blocks with its top at 'top', and a pen for its face in hundredths of a block. */
	private static PanelDraw board(PoseStack matrices, MultiBufferSource consumers, Font font, int light, double wide,
			double top, double high) {
		StationRenderer.box(matrices, consumers, light, DARK, -wide / 2 - 0.03, top - high - 0.03, -0.06, wide / 2 + 0.03,
				top + 0.03, -0.001);
		return new PanelDraw(matrices, consumers, font, light, -wide / 2, top, 100);
	}

	private static int colour(CompoundTag info) {
		return 0xFF000000 | (info.contains("color") ? info.getInt("color") : 0x808890);
	}

	static void routeMap(PoseStack matrices, MultiBufferSource consumers, Font font, int light, CompoundTag info) {
		PanelDraw p = board(matrices, consumers, font, light, 3, 1.9, 1.2);
		p.rect(0, 0, 300, 120, WHITE);
		int line = colour(info);
		p.rect(0, 0, 300, 18, line);
		ListTag stations = info.getList("stations", Tag.TAG_STRING);
		if (stations.isEmpty()) {
			p.fitted("路線がありません", 150, 5, 1.2, 280, WHITE, PanelDraw.CENTER);
			return;
		}
		p.fitted(info.getString("symbol") + "  " + info.getString("line"), 150, 5, 1.2, 280, WHITE, PanelDraw.CENTER);
		int count = stations.size();
		int here = info.getInt("index");
		double gap = count > 1 ? 276.0 / (count - 1) : 0;
		p.rect(12, 30, 288, 34, line);
		// the stations stand side by side: each starts from the same layer, or they would creep out towards the viewer
		double layer = p.depth();
		for (int i = 0; i < count; i++) {
			p.depth(layer);
			double x = count > 1 ? 12 + gap * i : 150;
			boolean at = i == here;
			p.circle(x, 32, at ? 6.5 : 4.5, at ? 0xFFD81818 : line);
			p.circle(x, 32, at ? 3.5 : 2.8, WHITE);
			// the names stand upright, one character below another
			String name = stations.getString(i);
			double size = Math.max(0.7, Math.min(1.4, Math.min(gap == 0 ? 1.4 : gap / 10, 76.0 / (name.length() * 9.5))));
			double letters = p.depth();
			for (int c = 0; c < name.length(); c++) {
				p.depth(letters);
				p.text(String.valueOf(name.charAt(c)), x, 42 + c * 9.5 * size, size, at ? 0xFFD81818 : INK, PanelDraw.CENTER);
			}
		}
	}

	static void lineSign(PoseStack matrices, MultiBufferSource consumers, Font font, int light, CompoundTag info) {
		PanelDraw p = board(matrices, consumers, font, light, 1.8, 1.75, 0.5);
		p.rect(0, 0, 180, 50, WHITE);
		int line = colour(info);
		p.circle(27, 25, 19, line);
		p.circle(27, 25, 14, WHITE);
		int index = info.getInt("index");
		p.fitted(info.getString("symbol"), 27, 15, 1.1, 26, INK, PanelDraw.CENTER);
		if (info.contains("index")) {
			p.text(String.format(java.util.Locale.ROOT, "%02d", index + 1), 27, 26, 1.2, INK, PanelDraw.CENTER);
		}
		p.fitted(info.contains("line") ? info.getString("line") : "路線がありません", 113, 14, 2.0, 124, INK, PanelDraw.CENTER);
		p.rect(52, 38, 176, 43, line);
	}

	static void waySign(PoseStack matrices, MultiBufferSource consumers, Font font, int light, CompoundTag info) {
		PanelDraw p = board(matrices, consumers, font, light, 2.6, 1.75, 0.55);
		p.rect(0, 0, 260, 55, 0xFF15181D);
		p.rect(0, 49, 260, 55, colour(info));
		String platform = info.getString("platform");
		p.rect(8, 8, 46, 42, WHITE);
		p.fitted(platform, 27, 12, 2.4, 34, INK, PanelDraw.CENTER);
		p.text("番線", 27, 32, 0.9, INK, PanelDraw.CENTER);
		String towards = info.getString("towards");
		p.fitted(towards.isEmpty() ? info.getString("station") : towards + " 方面", 128, 15, 2.2, 150, WHITE, PanelDraw.CENTER);
		p.fitted(info.contains("line") ? info.getString("line") : "", 128, 37, 1.0, 150, GREY, PanelDraw.CENTER);
		// the arrow: left, right or straight on, as chosen by clicking the sign
		int way = Math.floorMod(info.getInt("variant"), 3);
		double cx = 232;
		double cy = 25;
		if (way == 2) {
			p.rect(cx - 4, cy - 6, cx + 4, cy + 18, WHITE);
			for (int i = 0; i < 12; i++) {
				p.rect(cx - 1.5 - i, cy - 20 + i * 1.3, cx + 1.5 + i, cy - 20 + (i + 1) * 1.3, WHITE);
			}
		} else {
			double to = way == 0 ? -1 : 1;
			p.rect(cx - 12, cy - 4, cx + 12, cy + 4, WHITE);
			for (int i = 0; i < 12; i++) {
				double tip = cx + to * (22 - i * 1.3);
				p.rect(Math.min(tip, tip - to * 1.3), cy - 1.5 - i, Math.max(tip, tip - to * 1.3), cy + 1.5 + i, WHITE);
			}
		}
	}
}
