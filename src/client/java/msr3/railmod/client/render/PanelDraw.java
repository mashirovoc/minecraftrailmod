package msr3.railmod.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;

/**
 * Draws flat signs: rectangles, circles and text in "panel pixels" (x right, y down, origin
 * at the top left of the panel), on the front of a block (local +z). Used by the station
 * name signs and departure boards.
 */
final class PanelDraw {
	static final int LEFT = 0;
	static final int CENTER = 1;
	static final int RIGHT = 2;
	private static final ResourceLocation WHITE = ResourceLocation.withDefaultNamespace("textures/block/white_concrete.png");

	private final PoseStack matrices;
	private final MultiBufferSource consumers;
	private final Font font;
	private final int light;
	private final double originX;
	private final double originY;
	private final double perBlock;
	/** Each thing drawn sits a hair in front of the last, so that overlaps do not flicker. */
	private double depth;
	/**
	 * How far each layer sits in front of the last. The depth buffer tells layers apart worse the further away they
	 * are, so the step grows with the distance of what is drawn: set by the renderer before each block.
	 */
	static double step = 0.0015;

	/** The panel is 'width' pixels wide and its top left corner is at (left, top) blocks. */
	PanelDraw(PoseStack matrices, MultiBufferSource consumers, Font font, int light, double left, double top,
			double pixelsPerBlock) {
		this.matrices = matrices;
		this.consumers = consumers;
		this.font = font;
		this.light = light;
		this.originX = left;
		this.originY = top;
		this.perBlock = pixelsPerBlock;
	}

	/** Where the next thing would be drawn in front of the face: for things side by side, which need not stack. */
	double depth() {
		return depth;
	}

	void depth(double next) {
		depth = next;
	}

	private double x(double px) {
		return originX + px / perBlock;
	}

	private double y(double py) {
		return originY - py / perBlock;
	}

	void rect(double x0, double y0, double x1, double y1, int argb) {
		quad(new double[][] {{x0, y0}, {x1, y0}, {x1, y1}, {x0, y1}}, argb);
	}

	void circle(double cx, double cy, double r, int argb) {
		int steps = 20;
		double[][] points = new double[steps][];
		for (int i = 0; i < steps; i++) {
			double a = Math.PI * 2 * i / steps;
			points[i] = new double[] {cx + Math.cos(a) * r, cy + Math.sin(a) * r};
		}
		// a fan of quads from the middle, two edge points each
		for (int i = 0; i < steps; i += 2) {
			quad(new double[][] {{cx, cy}, points[i], points[(i + 1) % steps], points[(i + 2) % steps]}, argb);
		}
	}

	private void quad(double[][] corners, int argb) {
		boolean translucent = (argb >>> 24) < 255;
		VertexConsumer buffer = consumers.getBuffer(translucent ? RenderType.entityTranslucent(WHITE)
				: RenderType.entityCutoutNoCull(WHITE));
		var pose = matrices.last();
		depth += step;
		for (double[] c : corners) {
			buffer.addVertex(pose, (float) x(c[0]), (float) y(c[1]), (float) depth)
					.setColor(argb)
					.setUv(0.5f, 0.5f)
					.setOverlay(OverlayTexture.NO_OVERLAY)
					.setLight(light)
					.setNormal(pose, 0, 0, 1);
		}
	}

	int width(String text, double scale) {
		return (int) Math.ceil(font.width(text) * scale);
	}

	/** y is the top of the text; size 1 is the usual 8 pixel text. */
	void text(String text, double x, double y, double size, int argb, int align) {
		if (text.isEmpty()) {
			return;
		}
		double w = font.width(text) * size;
		double left = align == CENTER ? x - w / 2 : align == RIGHT ? x - w : x;
		matrices.pushPose();
		depth += 0.0007;
		matrices.translate(x(left), y(y), depth + 0.0009);
		float s = (float) (size / perBlock);
		matrices.scale(s, -s, s);
		font.drawInBatch(text, 0, 0, argb, false, matrices.last().pose(), consumers, Font.DisplayMode.NORMAL, 0, light);
		matrices.popPose();
	}

	/** Text squeezed to fit 'width' pixels if it would be wider. */
	void fitted(String text, double x, double y, double size, double width, int argb, int align) {
		double natural = font.width(text) * size;
		double fit = natural > width && natural > 0 ? size * width / natural : size;
		text(text, x, y, fit, argb, align);
	}
}
