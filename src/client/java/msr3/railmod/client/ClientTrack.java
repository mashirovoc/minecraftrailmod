package msr3.railmod.client;

import msr3.railmod.client.render.TrackRenderer;
import msr3.railmod.net.NetworkSyncPayload;
import msr3.railmod.track.Anchor;
import msr3.railmod.track.TrackLimits;
import msr3.railmod.track.TrackNetwork;

import java.util.Map;
import java.util.UUID;

/** Read-only copy of the server's track for the current dimension. */
public final class ClientTrack {
	/** Tunnel linings and overhead wires, drawn with the track. */
	public static final java.util.List<msr3.railmod.track.Structure> STRUCTURES = new java.util.ArrayList<>();
	public static final TrackNetwork NETWORK = new TrackNetwork();
	private static TrackLimits limits = new TrackLimits(20, 60);
	private static double gauge = 1.067;
	private static Anchor start;
	private static Map<UUID, Integer> aspects = Map.of();
	/** The platforms to draw. */
	public static final java.util.List<msr3.railmod.track.PlatformStrip> PLATFORMS = new java.util.ArrayList<>();

	private ClientTrack() {
	}

	static void apply(NetworkSyncPayload payload) {
		if (payload.reset()) {
			NETWORK.clear();
		}
		limits = new TrackLimits(payload.minRadius(), payload.maxGrade());
		gauge = payload.gaugeMm() / 1000.0;
		payload.nodes().forEach(NETWORK::putNode);
		payload.segments().forEach(NETWORK::putSegment);
		payload.markers().forEach(NETWORK::putMarker);
		TrackRenderer.invalidate();
	}

	static void setStart(Anchor anchor) {
		start = anchor;
	}

	static void clear() {
		NETWORK.clear();
		start = null;
		TrackRenderer.invalidate();
	}

	static void setAspects(Map<UUID, Integer> next) {
		aspects = next;
	}

	/** What the signal shows; clear until the server says otherwise. */
	public static int aspect(UUID signal) {
		return aspects.getOrDefault(signal, 5);
	}

	public static TrackLimits limits() {
		return limits;
	}

	public static double gauge() {
		return gauge;
	}

	public static Anchor start() {
		return start;
	}
}
