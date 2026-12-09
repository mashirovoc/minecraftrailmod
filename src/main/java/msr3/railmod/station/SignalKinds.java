package msr3.railmod.station;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The mod's own signal heads, after the usual railway kinds: how many lamps, which colours
 * (R red, Y yellow, G green, W milk white, top to bottom) and which are lit for each aspect
 * (0 stop, 1 YY, 2 Y, 3 YG, 4 G, 5 GG). A look is stored as "builtin:" and the id.
 */
public final class SignalKinds {
	public static final String PREFIX = "builtin:";

	/** shape: v a column of lamps, shunt, guide, relay. */
	public record Kind(String id, String name, String shape, String colors, String[] lit) {
		public boolean lit(int aspect, int slot) {
			String slots = lit[Math.max(0, Math.min(5, aspect))];
			return slots.indexOf((char) ('0' + slot)) >= 0;
		}
	}

	private static final Map<String, Kind> KINDS = new LinkedHashMap<>();

	static {
		add("2y", "二灯式(注意)", "v", "YR", "1", "0", "0", "0", "0", "0");
		add("2g", "二灯式(進行)", "v", "GR", "1", "1", "1", "1", "0", "0");
		add("3", "三灯式", "v", "GYR", "2", "1", "1", "1", "0", "0");
		add("4a", "四灯式A", "v", "YRGY", "1", "03", "3", "3", "2", "2");
		add("4b", "四灯式B", "v", "YRYG", "1", "2", "2", "03", "3", "3");
		add("5a", "五灯式A", "v", "YYRYG", "2", "03", "3", "14", "4", "4");
		add("5b", "五灯式B", "v", "GGYRG", "3", "2", "2", "2", "1", "04");
		add("6", "六灯式", "v", "YGRGYG", "2", "4", "4", "03", "3", "15");
		add("shunt", "入換信号機", "shunt", "WWW", "12", "01", "01", "01", "01", "01");
		add("guide", "誘導信号機", "guide", "WW", "", "01", "01", "01", "01", "01");
		add("relay", "中継信号機", "relay", "WWWWWW", "041", "051", "051", "051", "023", "023");
	}

	private SignalKinds() {
	}

	private static void add(String id, String name, String shape, String colors, String... lit) {
		KINDS.put(id, new Kind(id, name, shape, colors, lit));
	}

	public static Kind get(String id) {
		return KINDS.get(id);
	}

	public static Iterable<Kind> all() {
		return KINDS.values();
	}

	/** The kind a look names, or the three-lamp head when it names none. */
	public static Kind of(String model) {
		Kind kind = model.startsWith(PREFIX) ? KINDS.get(model.substring(PREFIX.length())) : null;
		return kind == null ? KINDS.get("3") : kind;
	}
}
