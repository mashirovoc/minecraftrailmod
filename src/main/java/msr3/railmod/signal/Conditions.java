package msr3.railmod.signal;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A rule's condition as buttons: a list of clauses joined all by "and" or all by "or".
 * Each clause is one reading, such as <code>cross.passes &lt; 30</code> or
 * <code>not a.occupied</code>. Written out it is a plain expression, so what the buttons
 * make and what is typed are the same thing.
 */
public final class Conditions {
	public static final String[] FIELDS = {"occupied", "passes", "departs", "aspect"};
	public static final String[] FIELD_NAMES = {"在線", "通過まで", "出発まで", "信号"};
	public static final String[] OPS = {"<", ">", "=="};
	public static final String[] OP_NAMES = {"より小さい", "より大きい", "と同じ"};
	/** Seconds offered for passes and departs. */
	public static final int[] SECONDS = {0, 5, 10, 15, 20, 30, 45, 60, 90, 120, 180, 300};
	public static final String[] ASPECTS = {"停止", "警戒", "注意", "減速", "進行", "高速進行"};

	/** A clause: field is an index of FIELDS; for occupied, 'negate' means "not there". */
	public record Clause(String alias, int field, int op, int value, boolean negate) {
		public static Clause of(String alias) {
			return new Clause(alias, 1, 0, 30, false);
		}

		public String text() {
			if (field == 0) {
				return (negate ? "not " : "") + alias + ".occupied";
			}
			return alias + "." + FIELDS[field] + " " + OPS[op] + " " + value;
		}

		/** What the clause says, in words. */
		public String words() {
			if (field == 0) {
				return alias + (negate ? " に列車がいない" : " に列車がいる");
			}
			return alias + " の" + FIELD_NAMES[field] + (field == 3 ? " " + OP_NAMES[op] + " " + ASPECTS[Math.max(0, Math.min(5, value))]
					: " " + OP_NAMES[op] + " " + value + "秒");
		}
	}

	/** all: every clause must hold; otherwise one is enough. */
	public record Parsed(boolean all, List<Clause> clauses) {
		public String expr() {
			StringBuilder out = new StringBuilder();
			for (Clause clause : clauses) {
				if (out.length() > 0) {
					out.append(all ? " and " : " or ");
				}
				out.append(clause.text());
			}
			return out.toString();
		}
	}

	private static final Pattern OCCUPIED = Pattern.compile("(not )?([^\\s.()<>=!]+)\\.occupied");
	private static final Pattern READING = Pattern.compile("([^\\s.()<>=!]+)\\.(passes|departs|aspect) (<|>|==) (\\d{1,4})");

	private Conditions() {
	}

	/** The buttons' form of an expression, or empty if it is something the buttons cannot say. */
	public static Optional<Parsed> parse(String expr) {
		String text = expr.strip();
		if (text.isEmpty()) {
			return Optional.of(new Parsed(true, new ArrayList<>()));
		}
		boolean hasAnd = text.contains(" and ");
		boolean hasOr = text.contains(" or ");
		if (hasAnd && hasOr || text.contains("(")) {
			return Optional.empty();
		}
		boolean all = !hasOr;
		List<Clause> clauses = new ArrayList<>();
		for (String part : text.split(hasOr ? " or " : " and ")) {
			String p = part.strip();
			Matcher occupied = OCCUPIED.matcher(p);
			Matcher reading = READING.matcher(p);
			if (occupied.matches()) {
				clauses.add(new Clause(occupied.group(2), 0, 0, 0, occupied.group(1) != null));
			} else if (reading.matches()) {
				int field = reading.group(2).equals("passes") ? 1 : reading.group(2).equals("departs") ? 2 : 3;
				int op = reading.group(3).equals("<") ? 0 : reading.group(3).equals(">") ? 1 : 2;
				clauses.add(new Clause(reading.group(1), field, op, Integer.parseInt(reading.group(4)), false));
			} else {
				return Optional.empty();
			}
		}
		return Optional.of(new Parsed(all, clauses));
	}

	/** The next offered number after 'value' for a field: seconds, or a signal aspect 0 to 4. */
	public static int nextValue(int field, int value) {
		if (field == 3) {
			return (Math.max(0, Math.min(5, value)) + 1) % 6;
		}
		for (int s : SECONDS) {
			if (s > value) {
				return s;
			}
		}
		return SECONDS[0];
	}

	/** The clause after switching to another field, with a value that suits it. */
	public static Clause withField(Clause clause, int field) {
		int value = field == 3 ? 0 : field == 0 ? 0 : (clause.field() == 3 || clause.field() == 0 ? 30 : clause.value());
		return new Clause(clause.alias(), field, field == 3 ? 2 : clause.op(), value, false);
	}
}
