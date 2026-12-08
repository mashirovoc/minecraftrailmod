package msr3.railmod.client.gui;

import msr3.railmod.schedule.Line;
import msr3.railmod.schedule.ScheduleNbt;
import msr3.railmod.schedule.Service;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** The server's schedule state as received by the editor. */
record ScheduleData(List<Line> lines, List<Service> services, Map<UUID, List<Time>> times, List<Train> formations,
		String message, int dayStart, int minTurnaround, int stayOut) {
	record Time(UUID platform, int arrive, int depart, double run, double max) {
	}

	record Train(UUID id, String name, int cars) {
	}

	static ScheduleData read(CompoundTag state) {
		List<Line> lines = new ArrayList<>();
		for (Tag entry : state.getList("lines", Tag.TAG_COMPOUND)) {
			lines.add(ScheduleNbt.readLine((CompoundTag) entry));
		}
		List<Service> services = new ArrayList<>();
		Map<UUID, List<Time>> times = new HashMap<>();
		for (Tag entry : state.getList("services", Tag.TAG_COMPOUND)) {
			CompoundTag tag = (CompoundTag) entry;
			Service service = ScheduleNbt.readService(tag);
			services.add(service);
			if (tag.contains("times")) {
				List<Time> list = new ArrayList<>();
				for (Tag item : tag.getList("times", Tag.TAG_COMPOUND)) {
					CompoundTag t = (CompoundTag) item;
					list.add(new Time(t.getUUID("platform"), t.getInt("arrive"), t.getInt("depart"),
							t.getDouble("run"), t.getDouble("max")));
				}
				times.put(service.id(), list);
			}
		}
		List<Train> formations = new ArrayList<>();
		for (Tag entry : state.getList("formations", Tag.TAG_COMPOUND)) {
			CompoundTag t = (CompoundTag) entry;
			formations.add(new Train(t.getUUID("id"), t.getString("name"), t.getInt("cars")));
		}
		return new ScheduleData(lines, services, times, formations, state.getString("message"),
				state.getInt("dayStart"), state.getInt("minTurnaround"), state.getInt("stayOut"));
	}
}
