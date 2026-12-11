package msr3.railmod.lift;

import msr3.railmod.RailMod;
import msr3.railmod.fare.FareBlocks;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.level.block.Block;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/** Escalators and lifts. */
public final class Lifts {
	public static final Block ESCALATOR = FareBlocks.register("escalator", EscalatorBlock::new);
	public static final Block ELEVATOR = FareBlocks.register("elevator_floor", ElevatorBlock::new);
	private static final ResourceKey<EntityType<?>> KEY = ResourceKey.create(Registries.ENTITY_TYPE,
			ResourceLocation.fromNamespaceAndPath(RailMod.MOD_ID, "lift_car"));
	// not noSave: a type that cannot be saved cannot be ridden
	public static final EntityType<LiftCar> CAR = Registry.register(BuiltInRegistries.ENTITY_TYPE, KEY,
			EntityType.Builder.<LiftCar>of(LiftCar::new, MobCategory.MISC).sized(1.4f, 2.4f).noSummon()
					.clientTrackingRange(8).updateInterval(1).build(KEY));
	/** Those whose key is still down, so that one press goes one floor. */
	private static final Set<UUID> HELD = new HashSet<>();
	private static final int REACH = 64;

	private Lifts() {
	}

	public static void register() {
		ServerTickEvents.END_WORLD_TICK.register(Lifts::tick);
	}

	private static void tick(ServerLevel level) {
		for (ServerPlayer player : level.players()) {
			var input = player.getLastClientInput();
			boolean up = input.jump();
			boolean down = input.shift();
			if (!up && !down) {
				HELD.remove(player.getUUID());
				continue;
			}
			if (player.isPassenger() || player.isSpectator() || HELD.contains(player.getUUID())) {
				continue;
			}
			BlockPos floor = BlockPos.containing(player.getX(), player.getY() - 0.2, player.getZ());
			if (!level.getBlockState(floor).is(ELEVATOR)) {
				// the jump has already lifted the player a little off the floor
				floor = BlockPos.containing(player.getX(), player.getY() - 1.4, player.getZ());
				if (!up || !level.getBlockState(floor).is(ELEVATOR)) {
					continue;
				}
			}
			HELD.add(player.getUUID());
			for (int step = 2; step <= REACH; step++) {
				BlockPos other = floor.above(up ? step : -step);
				if (level.getBlockState(other).is(ELEVATOR)) {
					ride(level, player, floor, other.getY() + 1);
					break;
				}
			}
		}
	}

	private static void ride(ServerLevel level, ServerPlayer player, BlockPos from, double height) {
		LiftCar car = new LiftCar(CAR, level);
		car.moveTo(from.getX() + 0.5, from.getY() + 1, from.getZ() + 0.5, player.getYRot(), 0);
		car.goTo(height);
		level.addFreshEntity(car);
		player.startRiding(car, true);
	}
}
