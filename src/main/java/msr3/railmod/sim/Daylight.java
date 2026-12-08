package msr3.railmod.sim;

import msr3.railmod.RailMod;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.GameRules;

import java.time.ZonedDateTime;

/** The sky follows the real time of the configured time zone. */
public final class Daylight {
	private static final int DAY = 24000;

	private Daylight() {
	}

	/** Game time of day for a real time: game 0 is 06:00, noon is 6000. */
	public static long dayTime(ZonedDateTime time) {
		long seconds = time.toLocalTime().toSecondOfDay() - 6 * 3600;
		long ticks = Math.floorMod(seconds, 86400L) * DAY / 86400;
		// the day number only turns the moon: keeping it small leaves local difficulty alone
		long day = Math.floorMod(time.minusHours(6).toLocalDate().toEpochDay(), 8L);
		return day * DAY + ticks;
	}

	public static void register() {
		ServerTickEvents.END_SERVER_TICK.register(server -> {
			if (!RailMod.config().realTimeDaylight || server.getTickCount() % 20 != 1) {
				return;
			}
			ServerLevel level = server.overworld();
			var cycle = level.getGameRules().getRule(GameRules.RULE_DAYLIGHT);
			if (cycle.get()) {
				// otherwise the game moves the sun 72 times too fast between our updates
				cycle.set(false, server);
			}
			level.setDayTime(dayTime(ZonedDateTime.now(RailMod.config().zone())));
		});
	}
}
