package msr3.railmod.signal;

import msr3.railmod.station.StationBlock;
import msr3.railmod.fare.MachineEntity;
import msr3.railmod.track.Marker;
import msr3.railmod.track.NetworkData;
import msr3.railmod.track.SignalMarker;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * A signal block's links and conditions. It reads from the markers and signals linked to it,
 * works out its rules every half second, limits the linked signals and gives a redstone
 * signal. The rules are server data only.
 */
public final class SignalControlEntity extends BlockEntity {
	public static final int MAX_LINKS = 12;
	public static final int MAX_RULES = 12;
	private static final Pattern ALIAS = Pattern.compile("[\\p{L}_][\\p{L}\\p{N}_]{0,15}");

	/** One thing the block reads: a marker, or a signal head block (by position). */
	public record Link(String alias, UUID marker, BlockPos head) {
		public boolean valid() {
			return ALIAS.matcher(alias).matches() && (marker != null) != (head != null);
		}
	}

	/** cap is the highest aspect the linked signals may show while this holds (-1: no limit); power is redstone 0-15. */
	public record Rule(String expr, int cap, int power) {
	}

	private final List<Link> links = new ArrayList<>();
	private final List<Rule> rules = new ArrayList<>();
	private final Map<String, Readings.Reading> readings = new LinkedHashMap<>();
	private final List<String> errors = new ArrayList<>();
	private int power;
	private static final Map<String, Expr> COMPILED = new HashMap<>();

	public SignalControlEntity(BlockPos pos, BlockState state) {
		super(SignalBlocks.ENTITY, pos, state);
	}

	public List<Link> links() {
		return links;
	}

	public List<Rule> rules() {
		return rules;
	}

	public Map<String, Readings.Reading> readings() {
		return readings;
	}

	/** Error text per rule from the last evaluation, "" where fine. */
	public List<String> errors() {
		return errors;
	}

	public int power() {
		return power;
	}

	/** Replaces links and rules after a screen saved; invalid entries are dropped. Returns what was kept. */
	public void replace(List<Link> wantedLinks, List<Rule> wantedRules) {
		// copies first: the caller may pass this block's own lists
		List<Link> nextLinks = List.copyOf(wantedLinks);
		List<Rule> nextRules = List.copyOf(wantedRules);
		links.clear();
		Map<String, Boolean> seen = new HashMap<>();
		for (Link link : nextLinks) {
			if (link.valid() && seen.put(link.alias(), true) == null && links.size() < MAX_LINKS) {
				links.add(link);
			}
		}
		rules.clear();
		for (Rule rule : nextRules) {
			if (rules.size() < MAX_RULES) {
				rules.add(new Rule(rule.expr().length() > 200 ? rule.expr().substring(0, 200) : rule.expr(),
						Math.max(-1, Math.min(3, rule.cap())), Math.max(0, Math.min(15, rule.power()))));
			}
		}
		setChanged();
	}

	/** A name for a new link, unique among this block's links. */
	public String freshAlias(String wanted) {
		String base = wanted.replaceAll("[^\\p{L}\\p{N}_]", "_");
		if (base.isEmpty() || !Character.isLetter(base.charAt(0)) && base.charAt(0) != '_') {
			base = "s" + base;
		}
		base = base.length() > 12 ? base.substring(0, 12) : base;
		String candidate = base;
		for (int n = 2;; n++) {
			String taken = candidate;
			if (links.stream().noneMatch(l -> l.alias().equals(taken))) {
				return candidate;
			}
			candidate = base + n;
		}
	}

	/** Adds a link or, if it is already there, takes it away. Returns true if it was added. */
	public boolean toggle(UUID marker, BlockPos head, String wantedAlias) {
		for (Link link : links) {
			if (marker != null && marker.equals(link.marker()) || head != null && head.equals(link.head())) {
				links.remove(link);
				setChanged();
				return false;
			}
		}
		if (links.size() >= MAX_LINKS) {
			return false;
		}
		links.add(new Link(freshAlias(wantedAlias), marker, head == null ? null : head.immutable()));
		setChanged();
		return true;
	}

	/** The signal marker a link stands for: the marker itself, or the one a head block follows. */
	private static UUID signalOf(ServerLevel level, Link link) {
		if (link.marker() != null) {
			return link.marker();
		}
		if (level.getBlockState(link.head()).getBlock() instanceof StationBlock block
				&& block.type() == StationBlock.Type.SIGNAL
				&& level.getBlockEntity(link.head()) instanceof MachineEntity entity) {
			return block.effectiveLink(level, link.head(), entity);
		}
		return null;
	}

	/** Reads everything, evaluates the rules and applies the result. */
	public void evaluate(ServerLevel level) {
		var network = NetworkData.get(level).network();
		readings.clear();
		Map<UUID, Boolean> signals = new HashMap<>();
		for (Link link : links) {
			UUID signal = signalOf(level, link);
			Marker marker = network.marker(link.marker() != null ? link.marker() : signal);
			Readings.Reading reading = marker == null ? Readings.Reading.NONE : Readings.ofMarker(level, marker);
			readings.put(link.alias(), reading);
			if (signal != null && network.marker(signal) instanceof SignalMarker) {
				signals.put(signal, true);
			}
		}
		Expr.Env env = (name, attribute) -> {
			Readings.Reading reading = readings.get(name);
			return reading == null ? Double.NaN : reading.value(attribute);
		};
		errors.clear();
		int cap = 4;
		int newPower = 0;
		for (Rule rule : rules) {
			Expr expr;
			try {
				synchronized (COMPILED) {
					expr = COMPILED.get(rule.expr());
					if (expr == null) {
						expr = Expr.parse(rule.expr());
						if (COMPILED.size() > 500) {
							COMPILED.clear();
						}
						COMPILED.put(rule.expr(), expr);
					}
				}
			} catch (Expr.ParseException e) {
				errors.add(e.getMessage());
				continue;
			}
			errors.add("");
			if (expr.test(env)) {
				if (rule.cap() >= 0) {
					cap = Math.min(cap, rule.cap());
				}
				newPower = Math.max(newPower, rule.power());
			}
		}
		Map<UUID, Integer> caps = new HashMap<>();
		int limit = cap;
		if (limit < 4) {
			signals.keySet().forEach(id -> caps.put(id, limit));
		}
		SignalCaps.set(level, worldPosition, caps);
		if (newPower != power) {
			power = newPower;
			BlockState state = getBlockState();
			if (state.hasProperty(SignalControlBlock.POWER)) {
				level.setBlock(worldPosition, state.setValue(SignalControlBlock.POWER, power), Block.UPDATE_ALL);
				level.updateNeighborsAt(worldPosition, state.getBlock());
			}
		}
	}

	@Override
	public void setLevel(net.minecraft.world.level.Level next) {
		super.setLevel(next);
		if (next instanceof ServerLevel server) {
			SignalBlocks.loaded(server).add(worldPosition.immutable());
		}
	}

	@Override
	public void setRemoved() {
		super.setRemoved();
		if (level instanceof ServerLevel server) {
			SignalCaps.clear(server, worldPosition);
			SignalBlocks.loaded(server).remove(worldPosition);
		}
	}

	@Override
	protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
		super.loadAdditional(tag, registries);
		links.clear();
		for (Tag entry : tag.getList("links", Tag.TAG_COMPOUND)) {
			CompoundTag t = (CompoundTag) entry;
			Link link = new Link(t.getString("alias"), t.hasUUID("marker") ? t.getUUID("marker") : null,
					t.contains("head") ? BlockPos.of(t.getLong("head")) : null);
			if (link.valid()) {
				links.add(link);
			}
		}
		rules.clear();
		for (Tag entry : tag.getList("rules", Tag.TAG_COMPOUND)) {
			CompoundTag t = (CompoundTag) entry;
			rules.add(new Rule(t.getString("expr"), t.getInt("cap"), t.getInt("power")));
		}
	}

	@Override
	protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
		super.saveAdditional(tag, registries);
		ListTag linkList = new ListTag();
		for (Link link : links) {
			CompoundTag t = new CompoundTag();
			t.putString("alias", link.alias());
			if (link.marker() != null) {
				t.putUUID("marker", link.marker());
			} else {
				t.putLong("head", link.head().asLong());
			}
			linkList.add(t);
		}
		tag.put("links", linkList);
		ListTag ruleList = new ListTag();
		for (Rule rule : rules) {
			CompoundTag t = new CompoundTag();
			t.putString("expr", rule.expr());
			t.putInt("cap", rule.cap());
			t.putInt("power", rule.power());
			ruleList.add(t);
		}
		tag.put("rules", ruleList);
	}
}
