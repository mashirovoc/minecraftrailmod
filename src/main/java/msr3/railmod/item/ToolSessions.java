package msr3.railmod.item;

import msr3.railmod.net.MarkerSettingsPayload;
import msr3.railmod.net.ToolStatePayload;
import msr3.railmod.track.Anchor;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.level.ServerPlayer;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Per-player tool settings. Not saved: they reset when the player leaves. */
public final class ToolSessions {
	public enum EditMode {
		DELETE, SPLIT, MOVE, CANT
	}

	static final class Session {
		Anchor start;
		String rail = "";
		final Map<MarkerSettingsPayload.Kind, MarkerSettingsPayload> markers = new HashMap<>();
		EditMode editMode = EditMode.DELETE;
		UUID movingNode;
	}

	private static final Map<UUID, Session> SESSIONS = new HashMap<>();

	private ToolSessions() {
	}

	static Session get(ServerPlayer player) {
		return SESSIONS.computeIfAbsent(player.getUUID(), id -> new Session());
	}

	static void setStart(ServerPlayer player, Anchor start) {
		get(player).start = start;
		ServerPlayNetworking.send(player, new ToolStatePayload(Optional.ofNullable(start)));
	}

	public static void clearStart(ServerPlayer player) {
		get(player).movingNode = null;
		setStart(player, null);
	}

	public static void setRail(ServerPlayer player, String style) {
		get(player).rail = style;
	}

	public static void setMarker(ServerPlayer player, MarkerSettingsPayload settings) {
		get(player).markers.put(settings.kind(), settings);
	}

	static MarkerSettingsPayload marker(ServerPlayer player, MarkerSettingsPayload.Kind kind) {
		return get(player).markers.getOrDefault(kind, MarkerSettingsPayload.DEFAULT.as(kind));
	}


	public static void remove(ServerPlayer player) {
		SESSIONS.remove(player.getUUID());
	}
}
