package msr3.railmod.client.gui;

import msr3.railmod.client.ClientTrack;
import msr3.railmod.schedule.Stop;
import msr3.railmod.sim.Route;
import msr3.railmod.track.Marker;
import msr3.railmod.track.StationMarker;
import msr3.railmod.track.TrackCurve;
import msr3.railmod.track.TrackNetwork;
import msr3.railmod.track.TrackSegment;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;

/**
 * The route straightened out like a track diagram: platforms as blocks, and at every
 * junction the branches not taken. Clicking a branch makes the route go that way.
 */
final class RouteSchematic {
	/** A branch that can be chosen: where a route point for it would go. */
	record Branch(int x, int y, int afterStop, UUID segment, double s) {
	}

	private static final int LINE = 0xFFE04040;
	private static final int BRANCH = 0xFF50C050;
	private static final int ROW_HEIGHT = 46;

	private final List<Branch> branches = new ArrayList<>();

	Branch branchAt(double x, double y) {
		return branches.stream().filter(b -> Math.abs(b.x() - x) <= 8 && Math.abs(b.y() - y) <= 8)
				.findFirst().orElse(null);
	}

	void render(GuiGraphics graphics, Font font, int left, int top, int right, int bottom, List<Stop> stops,
			Function<UUID, Marker> lookup, int mouseX, int mouseY) {
		graphics.fill(left, top, right, bottom, 0xFFF4F4F4);
		branches.clear();
		List<RoutePaths.Leg> legs = RoutePaths.legs(stops, lookup);
		double total = legs.stream().filter(l -> l.route() != null).mapToDouble(l -> l.route().length()).sum();
		if (total <= 0) {
			return;
		}
		int width = right - left - 40;
		int rows = Math.max(1, Math.min((bottom - top - 10) / ROW_HEIGHT, (int) Math.ceil(total / 600)));
		double perPixel = total / (width * rows);
		graphics.enableScissor(left, top, right, bottom);

		// the main line, wrapped over the rows
		for (int row = 0; row < rows; row++) {
			graphics.fill(left + 20, rowY(top, row), left + 20 + width, rowY(top, row) + 2, LINE);
		}
		double done = 0;
		for (RoutePaths.Leg leg : legs) {
			if (leg.route() == null) {
				continue;
			}
			junctions(graphics, leg, done, perPixel, left, top, width, mouseX, mouseY);
			done += leg.route().length();
		}
		done = 0;
		for (int i = 0; i < stops.size(); i++) {
			if (lookup.apply(stops.get(i).platform()) instanceof StationMarker station) {
				int[] at = place(done, perPixel, left, top, width, rows);
				boolean pass = stops.get(i).pass();
				graphics.fill(at[0] - 9, at[1] - 7, at[0] + 10, at[1] - 2, pass ? 0xFFC8C8C8 : 0xFF808080);
				String name = station.station();
				graphics.drawString(font, name, at[0] - font.width(name) / 2, at[1] + 7, 0xFF202020, false);
				graphics.drawString(font, station.platform(), at[0] - font.width(station.platform()) / 2, at[1] - 17,
						0xFF606060, false);
			}
			if (i < legs.size() && legs.get(i).route() != null) {
				done += legs.get(i).route().length();
			}
		}
		graphics.disableScissor();
	}

	private static int rowY(int top, int row) {
		return top + 24 + row * ROW_HEIGHT;
	}

	private static int[] place(double distance, double perPixel, int left, int top, int width, int rows) {
		int pixel = (int) Math.round(distance / perPixel);
		int row = Math.min(rows - 1, pixel / width);
		return new int[] {left + 20 + Math.min(width, pixel - row * width), rowY(top, row)};
	}

	private void junctions(GuiGraphics graphics, RoutePaths.Leg leg, double before, double perPixel, int left, int top,
			int width, int mouseX, int mouseY) {
		TrackNetwork network = ClientTrack.NETWORK;
		List<Route.Span> spans = leg.route().spans();
		for (int i = 0; i + 1 < spans.size(); i++) {
			Route.Span span = spans.get(i);
			Route.Span next = spans.get(i + 1);
			TrackSegment segment = network.segment(span.segment());
			if (segment == null || span.segment().equals(next.segment())) {
				continue;
			}
			UUID node = span.forward() ? segment.b() : segment.a();
			int index = 0;
			for (TrackSegment other : network.segmentsAt(node)) {
				if (other.id().equals(span.segment()) || other.id().equals(next.segment())) {
					continue;
				}
				// only branches that leave the node ahead, not the other track joining from behind
				boolean fromStart = other.a().equals(node);
				int side = fromStart ? other.sideA() : other.sideB();
				if (side != -(span.forward() ? segment.sideB() : segment.sideA())) {
					continue;
				}
				double distance = before + leg.route().startOf(i + 1);
				int[] at = place(distance, perPixel, left, top, width, 99);
				int up = index++ % 2 == 0 ? -1 : 1;
				int tipX = at[0] + 14;
				int tipY = at[1] + up * 14;
				boolean hover = Math.abs(tipX - mouseX) <= 8 && Math.abs(tipY - mouseY) <= 8;
				for (int p = 0; p <= 14; p++) {
					graphics.fill(at[0] + p, at[1] + up * p, at[0] + p + 2, at[1] + up * p + 2, BRANCH);
				}
				graphics.fill(tipX - (hover ? 4 : 3), tipY - (hover ? 4 : 3), tipX + (hover ? 5 : 4),
						tipY + (hover ? 5 : 4), hover ? 0xFF108010 : BRANCH);
				TrackCurve curve = network.curve(other.id());
				double s = Math.min(15, curve.length() / 2);
				branches.add(new Branch(tipX, tipY, leg.from(), other.id(), fromStart ? s : curve.length() - s));
			}
		}
	}
}
