package msr3.railmod.sim;

import msr3.railmod.track.SignalMarker;
import msr3.railmod.track.TrackNetwork;
import msr3.railmod.track.TrackSegment;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Block signalling (SPEC §12.1). A block is the track from a signal to the next one; a
 * train near a signal reserves the block behind it, first come first served, including
 * any switches in it.
 */
public final class SignalSystem {
	/** Aspects: 0 stop, 1 YY, 2 Y, 3 YG, 4 clear (G), 5 high speed clear (GG). */
	public static final int CLEAR = 4;
	public static final int HIGH = 5;
	private static final double MAX_BLOCK = 800;
	private static final double RESERVE_MARGIN = 100;

	/** lookahead is the train's route continued past its destination. */
	public record Occupant(UUID id, Route lookahead, double u, double halfLength, double brakingDistance, UUID ignores,
			double stopsAt) {
		public Occupant(UUID id, Route lookahead, double u, double halfLength, double brakingDistance) {
			this(id, lookahead, u, halfLength, brakingDistance, null, Double.POSITIVE_INFINITY);
		}

		public Occupant(UUID id, Route lookahead, double u, double halfLength, double brakingDistance, UUID ignores) {
			this(id, lookahead, u, halfLength, brakingDistance, ignores, Double.POSITIVE_INFINITY);
		}
	}

	/** distance is from the front of the train to the signal. */
	public record Authority(UUID signal, double distance, int aspect) {
		public static final Authority NONE = new Authority(null, Double.POSITIVE_INFINITY, CLEAR);
	}

	private record Piece(UUID segment, double low, double high) {
	}

	private record Footprint(List<Piece> pieces, Set<UUID> junctions) {
		boolean conflicts(Footprint other) {
			for (Piece a : pieces) {
				for (Piece b : other.pieces) {
					if (a.segment().equals(b.segment()) && Math.min(a.high(), b.high())
							- Math.max(a.low(), b.low()) > 0.01) {
						return true;
					}
				}
			}
			return junctions.stream().anyMatch(other.junctions::contains);
		}
	}

	private record Reservation(UUID signal, Footprint block) {
	}

	private record Ahead(UUID signal, double u) {
	}

	private final Map<UUID, Reservation> reservations = new HashMap<>();
	/** The highest aspect a signal may show, set by signal blocks; CLEAR where nothing limits it. */
	private final java.util.function.ToIntFunction<UUID> caps;

	public SignalSystem() {
		this(id -> HIGH);
	}

	public SignalSystem(java.util.function.ToIntFunction<UUID> caps) {
		this.caps = caps;
	}

	public Map<UUID, Authority> update(TrackNetwork network, List<Occupant> trains) {
		Map<UUID, List<SignalMarker>> bySegment = bySegment(network);
		Map<UUID, Footprint> occupied = new HashMap<>();
		for (Occupant train : trains) {
			occupied.put(train.id(), footprint(network, train.lookahead(),
					train.u() - train.halfLength(), train.u() + train.halfLength()));
		}
		reservations.keySet().retainAll(occupied.keySet());
		// a moving train also holds the rest of the section it has entered, up to the next
		// signal: otherwise one coming the other way could be let into it
		Map<UUID, Footprint> held = new HashMap<>(occupied);
		for (Occupant train : trains) {
			if (train.brakingDistance() < 0) {
				continue;
			}
			var ahead = signals(bySegment, train.lookahead(), train.u() + train.halfLength());
			if (!ahead.isEmpty()) {
				held.put(train.id(), footprint(network, train.lookahead(), train.u() - train.halfLength(),
						Math.max(ahead.get(0).u(), train.u() + train.halfLength())));
			}
		}

		Map<UUID, Authority> result = new HashMap<>();
		for (Occupant train : trains) {
			double head = train.u() + train.halfLength();
			List<Ahead> signals = signals(bySegment, train.lookahead(), head);
			if (signals.isEmpty()) {
				reservations.remove(train.id());
				result.put(train.id(), Authority.NONE);
				continue;
			}
			int clear = 0;
			Footprint first = null;
			while (clear < HIGH && clear < signals.size()) {
				double from = signals.get(clear).u();
				double to = clear + 1 < signals.size() ? signals.get(clear + 1).u()
						: Math.min(from + MAX_BLOCK, train.lookahead().end());
				Footprint block = footprint(network, train.lookahead(), from, to);
				if (taken(train.id(), train.ignores(), block, held)) {
					break;
				}
				if (clear == 0) {
					first = block;
				}
				clear++;
			}
			Ahead next = signals.get(0);
			int aspect = Math.min(clear >= HIGH ? HIGH : clear == signals.size() ? CLEAR : clear, caps.applyAsInt(next.signal()));
			double distance = next.u() - head;
			Reservation reserved = reservations.get(train.id());
			// a train that is to stop (at a platform) before the signal does not claim what lies beyond it yet: it is
			// not going to pass it for a while, and others (one coming out of the other track of a station, say) may
			boolean stopsFirst = next.u() > train.stopsAt() + 0.5;
			if (aspect > 0 && !stopsFirst && distance <= train.brakingDistance() + RESERVE_MARGIN) {
				reservations.put(train.id(), new Reservation(next.signal(), first));
			} else if (reserved != null
					&& (aspect == 0 || stopsFirst || train.brakingDistance() < 0 || !reserved.signal().equals(next.signal()))) {
				reservations.remove(train.id());
			}
			result.put(train.id(), new Authority(next.signal(), distance, aspect));
		}
		return result;
	}

	private boolean taken(UUID train, UUID ignored, Footprint block, Map<UUID, Footprint> occupied) {
		for (var entry : occupied.entrySet()) {
			if (!entry.getKey().equals(train) && !entry.getKey().equals(ignored) && block.conflicts(entry.getValue())) {
				return true;
			}
		}
		for (var entry : reservations.entrySet()) {
			if (!entry.getKey().equals(train) && !entry.getKey().equals(ignored) && block.conflicts(entry.getValue().block())) {
				return true;
			}
		}
		return false;
	}

	/** What a signal shows by itself; fromSignal is the track ahead of it. */
	public int display(TrackNetwork network, Route fromSignal, List<Occupant> trains) {
		Map<UUID, Footprint> occupied = new HashMap<>();
		for (Occupant train : trains) {
			occupied.put(train.id(), footprint(network, train.lookahead(),
					train.u() - train.halfLength(), train.u() + train.halfLength()));
		}
		List<Ahead> signals = signals(bySegment(network), fromSignal, 0);
		int clear = 0;
		while (clear < HIGH && clear < signals.size()) {
			double to = clear + 1 < signals.size() ? signals.get(clear + 1).u()
					: Math.min(signals.get(clear).u() + MAX_BLOCK, fromSignal.end());
			if (taken(null, null, footprint(network, fromSignal, signals.get(clear).u(), to), occupied)) {
				return clear;
			}
			clear++;
		}
		return clear >= HIGH ? HIGH : CLEAR;
	}

	/** Whether any of the trains stands on the track this train would occupy. */
	public static boolean overlaps(TrackNetwork network, Occupant train, List<Occupant> others) {
		Footprint own = footprint(network, train.lookahead(), train.u() - train.halfLength(),
				train.u() + train.halfLength());
		return others.stream().anyMatch(o -> own.conflicts(footprint(network, o.lookahead(),
				o.u() - o.halfLength(), o.u() + o.halfLength())));
	}

	private static Map<UUID, List<SignalMarker>> bySegment(TrackNetwork network) {
		Map<UUID, List<SignalMarker>> map = new HashMap<>();
		for (var marker : network.markers()) {
			if (marker instanceof SignalMarker signal) {
				map.computeIfAbsent(signal.segment(), k -> new ArrayList<>()).add(signal);
			}
		}
		return map;
	}

	private static List<Ahead> signals(Map<UUID, List<SignalMarker>> bySegment, Route route, double from) {
		List<Ahead> result = new ArrayList<>();
		for (int i = 0; i < route.spans().size(); i++) {
			Route.Span span = route.spans().get(i);
			for (SignalMarker marker : bySegment.getOrDefault(span.segment(), List.of())) {
				if (RoutePoint.allows(marker, span.forward())) {
					double d = span.forward() ? marker.s() - span.from() : span.from() - marker.s();
					double u = route.startOf(i) + d;
					if (d >= 0 && d <= span.length() && u >= from - 0.5) {
						result.add(new Ahead(marker.id(), u));
					}
				}
			}
		}
		result.sort(Comparator.comparingDouble(Ahead::u));
		return result;
	}

	/** The track between two distances of a route, with the switches passed over. */
	private static Footprint footprint(TrackNetwork network, Route route, double from, double to) {
		List<Piece> pieces = new ArrayList<>();
		Set<UUID> junctions = new HashSet<>();
		for (int i = 0; i < route.spans().size(); i++) {
			Route.Span span = route.spans().get(i);
			double start = route.startOf(i);
			double low = Math.max(from, start);
			double high = Math.min(to, start + span.length());
			if (high <= low) {
				continue;
			}
			int sign = span.forward() ? 1 : -1;
			double a = span.from() + sign * (low - start);
			double b = span.from() + sign * (high - start);
			pieces.add(new Piece(span.segment(), Math.min(a, b), Math.max(a, b)));
			TrackSegment segment = network.segment(span.segment());
			if (segment != null) {
				if (Math.min(a, b) < 0.01 && network.segmentsAt(segment.a()).size() >= 3) {
					junctions.add(segment.a());
				}
				if (Math.max(a, b) > span.curve().length() - 0.01 && network.segmentsAt(segment.b()).size() >= 3) {
					junctions.add(segment.b());
				}
			}
		}
		return new Footprint(pieces, junctions);
	}
}
