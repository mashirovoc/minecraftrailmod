package msr3.railmod.schedule;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;

import java.util.ArrayList;
import java.util.List;

/** NBT form of lines and services, used for saving and for the editor packets. */
public final class ScheduleNbt {
	private ScheduleNbt() {
	}

	public static CompoundTag write(Line line) {
		CompoundTag tag = new CompoundTag();
		tag.putUUID("id", line.id());
		tag.putInt("version", line.version());
		tag.putString("name", line.name());
		tag.putString("symbol", line.symbol());
		tag.putInt("color", line.color());
		ListTag stations = new ListTag();
		line.stations().forEach(s -> stations.add(StringTag.valueOf(s)));
		tag.put("stations", stations);
		return tag;
	}

	public static Line readLine(CompoundTag tag) {
		List<String> stations = new ArrayList<>();
		for (Tag entry : tag.getList("stations", Tag.TAG_STRING)) {
			stations.add(entry.getAsString());
		}
		return new Line(tag.getUUID("id"), tag.getInt("version"), tag.getString("name"), tag.getString("symbol"),
				tag.getInt("color"), List.copyOf(stations));
	}

	public static CompoundTag write(Service service) {
		CompoundTag tag = new CompoundTag();
		tag.putUUID("id", service.id());
		tag.putInt("version", service.version());
		tag.putString("name", service.name());
		tag.putString("type", service.type());
		tag.putInt("typeColor", service.typeColor());
		ListTag stops = new ListTag();
		for (Stop stop : service.stops()) {
			CompoundTag t = new CompoundTag();
			t.putUUID("platform", stop.platform());
			t.putBoolean("pass", stop.pass());
			t.putInt("dwell", stop.dwellSec());
			t.putInt("run", stop.runSec());
			if (stop.change() != null) {
				t.putBoolean("drop", stop.change().drop());
				t.putUUID("set", stop.change().set());
			}
			stops.add(t);
		}
		tag.put("stops", stops);
		ListTag departures = new ListTag();
		for (Departure departure : service.departures()) {
			CompoundTag t = new CompoundTag();
			t.putUUID("id", departure.id());
			t.putInt("time", departure.time());
			t.putUUID("formation", departure.formation());
			if (!departure.times().isEmpty()) {
				t.putIntArray("times", departure.times().stream().mapToInt(Integer::intValue).toArray());
			}
			t.putIntArray("state", departure.state().toArray());
			if (!departure.with().equals(Departure.UNASSIGNED)) {
				t.putUUID("with", departure.with());
			}
			departures.add(t);
		}
		tag.put("departures", departures);
		tag.putUUID("line", service.line());
		tag.putIntArray("state", service.state().toArray());
		return tag;
	}

	public static Service readService(CompoundTag tag) {
		List<Stop> stops = new ArrayList<>();
		for (Tag entry : tag.getList("stops", Tag.TAG_COMPOUND)) {
			CompoundTag t = (CompoundTag) entry;
			stops.add(new Stop(t.getUUID("platform"), t.getBoolean("pass"), t.getInt("dwell"), t.getInt("run"),
					t.hasUUID("set") ? new Stop.Change(t.getBoolean("drop"), t.getUUID("set")) : null));
		}
		List<Departure> departures = new ArrayList<>();
		for (Tag entry : tag.getList("departures", Tag.TAG_COMPOUND)) {
			CompoundTag t = (CompoundTag) entry;
			departures.add(new Departure(t.getUUID("id"), t.getInt("time"), t.getUUID("formation"),
					java.util.Arrays.stream(t.getIntArray("times")).boxed().toList(), CarState.of(t.getIntArray("state")),
					t.hasUUID("with") ? t.getUUID("with") : Departure.UNASSIGNED));
		}
		return new Service(tag.getUUID("id"), tag.getInt("version"), tag.getString("name"), tag.getString("type"),
				tag.getInt("typeColor"), List.copyOf(stops), List.copyOf(departures),
				tag.hasUUID("line") ? tag.getUUID("line") : Service.NO_LINE, CarState.of(tag.getIntArray("state")));
	}
}
