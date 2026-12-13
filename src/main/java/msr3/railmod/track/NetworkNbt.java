package msr3.railmod.track;

import msr3.railmod.vehicle.Formation;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

import java.util.Map;
import java.util.UUID;

/** NBT form of the network and the registered formations. */
public final class NetworkNbt {
	private NetworkNbt() {
	}

	public static void read(CompoundTag tag, TrackNetwork network, Map<UUID, Formation> formations) {
		for (Tag entry : tag.getList("nodes", Tag.TAG_COMPOUND)) {
			CompoundTag t = (CompoundTag) entry;
			network.putNode(new TrackNode(t.getUUID("id"), getVec(t, "p"), getVec(t, "d")));
		}
		for (Tag entry : tag.getList("segments", Tag.TAG_COMPOUND)) {
			CompoundTag t = (CompoundTag) entry;
			network.putSegment(new TrackSegment(t.getUUID("id"),
					t.getUUID("a"), t.getInt("sideA"), t.getDouble("handleA"),
					t.getUUID("b"), t.getInt("sideB"), t.getDouble("handleB"), t.getString("rail"),
					t.contains("cant") ? t.getInt("cant") : TrackSegment.AUTO));
		}
		for (Tag entry : tag.getList("speedMarkers", Tag.TAG_COMPOUND)) {
			CompoundTag t = (CompoundTag) entry;
			network.putMarker(new SpeedMarker(t.getUUID("id"), t.getUUID("segment"), t.getDouble("s"),
					direction(t), t.getInt("kmh"), t.getUUID("creator"), t.getLong("createdAt"), t.getString("label")));
		}
		for (Tag entry : tag.getList("stationMarkers", Tag.TAG_COMPOUND)) {
			CompoundTag t = (CompoundTag) entry;
			network.putMarker(new StationMarker(t.getUUID("id"), t.getUUID("segment"), t.getDouble("s"),
					direction(t), t.getString("station"), t.getString("platform"), t.getInt("length"),
					DoorSide.valueOf(t.getString("doors")), t.getUUID("creator"), t.getLong("createdAt"),
					t.getBoolean("stabling")));
		}
		for (Tag entry : tag.getList("depotMarkers", Tag.TAG_COMPOUND)) {
			CompoundTag t = (CompoundTag) entry;
			network.putMarker(new DepotMarker(t.getUUID("id"), t.getUUID("segment"), t.getDouble("s"),
					direction(t), t.getString("name"), t.getInt("capacity"),
					t.getUUID("creator"), t.getLong("createdAt"),
					t.contains("length") ? t.getInt("length") : DepotMarker.ANY_LENGTH));
		}
		for (Tag entry : tag.getList("signalMarkers", Tag.TAG_COMPOUND)) {
			CompoundTag t = (CompoundTag) entry;
			network.putMarker(new SignalMarker(t.getUUID("id"), t.getUUID("segment"), t.getDouble("s"),
					direction(t), t.getUUID("creator"), t.getLong("createdAt")));
		}
		for (Tag entry : tag.getList("spotMarkers", Tag.TAG_COMPOUND)) {
			CompoundTag t = (CompoundTag) entry;
			network.putMarker(new SpotMarker(t.getUUID("id"), t.getUUID("segment"), t.getDouble("s"),
					direction(t), t.getString("name"), t.getUUID("creator"), t.getLong("createdAt")));
		}
		for (Tag entry : tag.getList("directionMarkers", Tag.TAG_COMPOUND)) {
			CompoundTag t = (CompoundTag) entry;
			network.putMarker(new DirectionMarker(t.getUUID("id"), t.getUUID("segment"), t.getDouble("s"),
					direction(t), t.getUUID("creator"), t.getLong("createdAt")));
		}
		for (Tag entry : tag.getList("routeMarkers", Tag.TAG_COMPOUND)) {
			CompoundTag t = (CompoundTag) entry;
			network.putMarker(new RouteMarker(t.getUUID("id"), t.getUUID("segment"), t.getDouble("s"),
					direction(t), t.getUUID("creator"), t.getLong("createdAt")));
		}
		msr3.railmod.build.PlatformNbt.read(tag, "platforms").forEach(p -> network.platforms().put(p.id(), p));
		msr3.railmod.build.StructureNbt.read(tag, "structures").forEach(s -> network.structures().put(s.id(), s));
		for (Tag entry : tag.getList("formations", Tag.TAG_COMPOUND)) {
			CompoundTag t = (CompoundTag) entry;
			// worlds saved before free assembly stored a car count with head and middle models
			var units = t.contains("units") ? Formation.decode(t.getString("units"))
					: Formation.arrange(t.getInt("cars"), t.getString("head"), t.getString("middle"));
			Formation formation = new Formation(t.getUUID("id"), t.getString("name"), units, t.getUUID("depot"),
					t.getInt("sign"), t.getInt("limit"));
			formations.put(formation.id(), formation);
		}
	}

	public static void write(CompoundTag tag, TrackNetwork network, Map<UUID, Formation> formations) {
		ListTag nodes = new ListTag();
		for (TrackNode node : network.nodes()) {
			CompoundTag t = new CompoundTag();
			t.putUUID("id", node.id());
			putVec(t, "p", node.position());
			putVec(t, "d", node.direction());
			nodes.add(t);
		}
		tag.put("nodes", nodes);
		tag.put("structures", msr3.railmod.build.StructureNbt.write(network.structures().values()));
		ListTag segments = new ListTag();
		for (TrackSegment segment : network.segments()) {
			CompoundTag t = new CompoundTag();
			t.putUUID("id", segment.id());
			t.putUUID("a", segment.a());
			t.putInt("sideA", segment.sideA());
			t.putDouble("handleA", segment.handleA());
			t.putUUID("b", segment.b());
			t.putInt("sideB", segment.sideB());
			t.putDouble("handleB", segment.handleB());
			t.putString("rail", segment.rail());
			t.putInt("cant", segment.cant());
			segments.add(t);
		}
		tag.put("segments", segments);

		ListTag speed = new ListTag();
		ListTag stations = new ListTag();
		ListTag depots = new ListTag();
		ListTag signals = new ListTag();
		ListTag spots = new ListTag();
		ListTag routes = new ListTag();
		ListTag directions = new ListTag();
		for (Marker marker : network.markers()) {
			CompoundTag t = new CompoundTag();
			t.putUUID("id", marker.id());
			t.putUUID("segment", marker.segment());
			t.putDouble("s", marker.s());
			t.putString("direction", marker.direction().name());
			t.putUUID("creator", marker.creator());
			t.putLong("createdAt", marker.createdAt());
			switch (marker) {
				case SpeedMarker m -> {
					t.putInt("kmh", m.kmh());
					t.putString("label", m.label());
					speed.add(t);
				}
				case StationMarker m -> {
					t.putString("station", m.station());
					t.putString("platform", m.platform());
					t.putInt("length", m.length());
					t.putString("doors", m.doors().name());
					t.putBoolean("stabling", m.stabling());
					stations.add(t);
				}
				case SignalMarker m -> signals.add(t);
				case SpotMarker m -> {
					t.putString("name", m.name());
					spots.add(t);
				}
				case RouteMarker m -> routes.add(t);
				case DirectionMarker m -> directions.add(t);
				case DepotMarker m -> {
					t.putString("name", m.name());
					t.putInt("capacity", m.capacity());
					t.putInt("length", m.length());
					depots.add(t);
				}
			}
		}
		tag.put("speedMarkers", speed);
		tag.put("stationMarkers", stations);
		tag.put("depotMarkers", depots);
		tag.put("signalMarkers", signals);
		tag.put("spotMarkers", spots);
		tag.put("routeMarkers", routes);
		tag.put("directionMarkers", directions);
		tag.put("platforms", msr3.railmod.build.PlatformNbt.write(network.platforms().values()));

		ListTag list = new ListTag();
		for (Formation formation : formations.values()) {
			CompoundTag t = new CompoundTag();
			t.putUUID("id", formation.id());
			t.putString("name", formation.name());
			t.putUUID("depot", formation.depot());
			t.putInt("sign", formation.sign());
			t.putInt("limit", formation.limit());
			t.putString("units", Formation.encode(formation.units()));
			list.add(t);
		}
		tag.put("formations", list);
	}

	private static MarkerDirection direction(CompoundTag tag) {
		return MarkerDirection.valueOf(tag.getString("direction"));
	}

	private static void putVec(CompoundTag tag, String key, Vec v) {
		tag.putDouble(key + "x", v.x());
		tag.putDouble(key + "y", v.y());
		tag.putDouble(key + "z", v.z());
	}

	private static Vec getVec(CompoundTag tag, String key) {
		return new Vec(tag.getDouble(key + "x"), tag.getDouble(key + "y"), tag.getDouble(key + "z"));
	}
}
