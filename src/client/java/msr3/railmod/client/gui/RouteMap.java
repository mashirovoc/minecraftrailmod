package msr3.railmod.client.gui;

import msr3.railmod.client.ClientTrack;
import msr3.railmod.schedule.Stop;



import msr3.railmod.track.DepotMarker;
import msr3.railmod.track.Marker;
import msr3.railmod.track.RouteMarker;
import msr3.railmod.track.StationMarker;
import msr3.railmod.track.TrackCurve;
import msr3.railmod.track.TrackNetwork;
import msr3.railmod.track.TrackSegment;
import msr3.railmod.track.Vec;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

/**
 * Top-down map of the track (north up) with the chosen route highlighted. Drag to move,
 * wheel to zoom, click a platform to pick it.
 */
final class RouteMap {
	private static final int BACKGROUND = 0xFF22262C;
	private static final int TRACK = 0xFF6E747C;
	private static final int HIT = 7;

	// view, kept while the game runs; scale is pixels per metre, 0 = fit to the track
	private static double centreX;
	private static double centreZ;
	private static double scale;

	int left;
	int top;
	int right;
	int bottom;

	private List<Stop> routed = List.of();
	private List<Vec> path = new ArrayList<>();

	void bounds(int x0, int y0, int x1, int y1) {
		left = x0;
		top = y0;
		right = x1;
		bottom = y1;
		if (scale == 0) {
			fit();
		}
	}

	boolean contains(double x, double y) {
		return x >= left && x < right && y >= top && y < bottom;
	}

	/** Shows the whole network. */
	void fit() {
		double minX = Double.MAX_VALUE;
		double minZ = Double.MAX_VALUE;
		double maxX = -Double.MAX_VALUE;
		double maxZ = -Double.MAX_VALUE;
		for (var node : ClientTrack.NETWORK.nodes()) {
			minX = Math.min(minX, node.position().x());
			maxX = Math.max(maxX, node.position().x());
			minZ = Math.min(minZ, node.position().z());
			maxZ = Math.max(maxZ, node.position().z());
		}
		if (minX > maxX) {
			return;
		}
		centreX = (minX + maxX) / 2;
		centreZ = (minZ + maxZ) / 2;
		scale = Math.min((right - left - 30) / Math.max(40, maxX - minX), (bottom - top - 30) / Math.max(40, maxZ - minZ));
	}

	void drag(double dx, double dy) {
		centreX -= dx / scale;
		centreZ -= dy / scale;
	}

	void zoom(double wheel, double mouseX, double mouseY) {
		double worldX = centreX + (mouseX - (left + right) / 2.0) / scale;
		double worldZ = centreZ + (mouseY - (top + bottom) / 2.0) / scale;
		scale = Math.max(0.05, Math.min(8, scale * Math.pow(1.25, wheel)));
		centreX = worldX - (mouseX - (left + right) / 2.0) / scale;
		centreZ = worldZ - (mouseY - (top + bottom) / 2.0) / scale;
	}

	private double screenX(Vec p) {
		return (left + right) / 2.0 + (p.x() - centreX) * scale;
	}

	private double screenY(Vec p) {
		return (top + bottom) / 2.0 + (p.z() - centreZ) * scale;
	}

	private static Vec position(Marker marker) {
		return ClientTrack.NETWORK.curve(marker.segment()).position(marker.s());
	}

	/** The platform under the mouse, or null. */
	StationMarker platformAt(double x, double y) {
		StationMarker best = null;
		double nearest = HIT;
		for (Marker marker : ClientTrack.NETWORK.markers()) {
			if (marker instanceof StationMarker station) {
				Vec p = position(station);
				double d = Math.hypot(screenX(p) - x, screenY(p) - y);
				if (d <= nearest) {
					nearest = d;
					best = station;
				}
			}
		}
		return best;
	}

	void render(GuiGraphics graphics, Font font, List<Stop> stops, Function<UUID, Marker> lookup, int colour,
			int mouseX, int mouseY) {
		graphics.fill(left, top, right, bottom, BACKGROUND);
		graphics.enableScissor(left, top, right, bottom);
		for (TrackSegment segment : ClientTrack.NETWORK.segments()) {
			TrackCurve curve = ClientTrack.NETWORK.curve(segment.id());
			int pieces = Math.max(1, (int) (curve.length() * scale / 8));
			for (int i = 0; i < pieces; i++) {
				line(graphics, curve.position(curve.length() * i / pieces),
						curve.position(curve.length() * (i + 1) / pieces), 1, TRACK);
			}
		}
		if (!stops.equals(routed)) {
			routed = List.copyOf(stops);
			path = path(stops, lookup);
		}
		for (int i = 1; i < path.size(); i++) {
			if (path.get(i) != null && path.get(i - 1) != null) {
				line(graphics, path.get(i - 1), path.get(i), 3, colour | 0xFF000000);
			}
		}

		Set<UUID> used = new HashSet<>();
		Set<UUID> passed = new HashSet<>();
		stops.forEach(stop -> (stop.pass() ? passed : used).add(stop.platform()));
		for (Stop stop : stops) {
			if (lookup.apply(stop.platform()) instanceof RouteMarker via) {
				int x = (int) Math.round(screenX(position(via)));
				int y = (int) Math.round(screenY(position(via)));
				for (int dy = -4; dy <= 4; dy++) {
					graphics.fill(x - (4 - Math.abs(dy)), y + dy, x + (4 - Math.abs(dy)) + 1, y + dy + 1, 0xFF60E060);
				}
			}
		}
		StationMarker hovered = platformAt(mouseX, mouseY);
		Set<String> named = new HashSet<>();
		for (Marker marker : ClientTrack.NETWORK.markers()) {
			int x = (int) Math.round(screenX(position(marker)));
			int y = (int) Math.round(screenY(position(marker)));
			if (marker instanceof DepotMarker) {
				graphics.fill(x - 4, y - 4, x + 5, y + 5, 0xFF1C2E5A);
				graphics.drawCenteredString(font, "P", x + 1, y - 3, 0xFFFFFFFF);
			} else if (marker instanceof StationMarker station) {
				boolean stop = used.contains(station.id());
				int fill = stop ? 0xFFFFB000 : passed.contains(station.id()) ? 0xFF8A7440 : 0xFF50555C;
				dot(graphics, x, y, station == hovered ? 6 : 4, station == hovered ? 0xFFFFFFFF : fill);
				if (station == hovered) {
					dot(graphics, x, y, 4, fill);
				}
				if (named.add(station.station())) {
					graphics.drawString(font, station.station(), x - font.width(station.station()) / 2, y - 15,
							stop ? 0xFFFFFFFF : 0xFFA0A4AA);
				}
			}
		}
		if (hovered != null) {
			graphics.drawString(font, hovered.station() + " " + hovered.platform() + " (" + hovered.length() + "m)",
					left + 4, top + 4, 0xFFFFFF55);
		}
		graphics.disableScissor();
	}

	private static void dot(GuiGraphics graphics, int x, int y, int radius, int colour) {
		for (int dy = -radius; dy <= radius; dy++) {
			int half = (int) Math.round(Math.sqrt(radius * radius - dy * dy));
			graphics.fill(x - half, y + dy, x + half + 1, y + dy + 1, colour);
		}
	}

	private void line(GuiGraphics graphics, Vec from, Vec to, int thickness, int colour) {
		double x0 = screenX(from);
		double y0 = screenY(from);
		double x1 = screenX(to);
		double y1 = screenY(to);
		if (Math.max(x0, x1) < left || Math.min(x0, x1) > right || Math.max(y0, y1) < top || Math.min(y0, y1) > bottom) {
			return;
		}
		int steps = Math.max(1, (int) Math.ceil(Math.max(Math.abs(x1 - x0), Math.abs(y1 - y0))));
		for (int i = 0; i <= steps; i++) {
			int x = (int) Math.round(x0 + (x1 - x0) * i / steps);
			int y = (int) Math.round(y0 + (y1 - y0) * i / steps);
			graphics.fill(x - thickness / 2, y - thickness / 2, x - thickness / 2 + thickness,
					y - thickness / 2 + thickness, colour);
		}
	}

	/** Points along the track; null marks a leg without a route. */
	private static List<Vec> path(List<Stop> stops, Function<UUID, Marker> lookup) {
		List<Vec> points = new ArrayList<>();
		for (RoutePaths.Leg leg : RoutePaths.legs(stops, lookup)) {
			if (leg.route() == null) {
				points.add(null);
				continue;
			}
			int pieces = Math.max(1, (int) (leg.route().length() / 5));
			for (int p = 0; p <= pieces; p++) {
				points.add(leg.route().position(leg.route().length() * p / pieces));
			}
		}
		return points;
	}

	/** The spot on the track under the mouse, or null. */
	TrackNetwork.Hit trackAt(double x, double y) {
		TrackNetwork.Hit best = null;
		for (TrackSegment segment : ClientTrack.NETWORK.segments()) {
			TrackCurve curve = ClientTrack.NETWORK.curve(segment.id());
			int pieces = Math.max(1, (int) (curve.length() * scale / 3));
			for (int i = 0; i <= pieces; i++) {
				double s = curve.length() * i / pieces;
				Vec p = curve.position(s);
				double d = Math.hypot(screenX(p) - x, screenY(p) - y);
				if (d <= 5 && (best == null || d < best.distance())) {
					best = new TrackNetwork.Hit(segment.id(), s, d);
				}
			}
		}
		return best;
	}
}
