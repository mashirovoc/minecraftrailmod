package msr3.railmod.signal;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * The limits signal blocks put on signals. Each block owns its own list; where several
 * limit one signal the lowest wins. Held in memory only: a block that is not loaded
 * limits nothing.
 */
public final class SignalCaps {
	private static final Map<ResourceKey<Level>, Map<BlockPos, Map<UUID, Integer>>> OWNED = new HashMap<>();

	private SignalCaps() {
	}

	public static synchronized void set(ServerLevel level, BlockPos owner, Map<UUID, Integer> caps) {
		var owners = OWNED.computeIfAbsent(level.dimension(), k -> new HashMap<>());
		if (caps.isEmpty()) {
			owners.remove(owner);
		} else {
			owners.put(owner.immutable(), Map.copyOf(caps));
		}
	}

	public static synchronized void clear(ServerLevel level, BlockPos owner) {
		var owners = OWNED.get(level.dimension());
		if (owners != null) {
			owners.remove(owner);
		}
	}

	public static synchronized void clearAll() {
		OWNED.clear();
	}

	/** The highest aspect (4 = no limit) the signal may show. */
	public static synchronized int cap(ServerLevel level, UUID signal) {
		int cap = 4;
		for (var caps : OWNED.getOrDefault(level.dimension(), Map.of()).values()) {
			cap = Math.min(cap, caps.getOrDefault(signal, 4));
		}
		return cap;
	}
}
