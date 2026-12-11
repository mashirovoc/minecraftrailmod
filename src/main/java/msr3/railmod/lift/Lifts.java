package msr3.railmod.lift;

import msr3.railmod.RailMod;
import msr3.railmod.fare.FareBlocks;
import msr3.railmod.permission.RailPermissions;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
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

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Escalators and lifts. */
public final class Lifts {
	public static final Block ESCALATOR = FareBlocks.register("escalator", EscalatorBlock::new);
	public static final Block ELEVATOR = FareBlocks.register("elevator_floor", ElevatorBlock::new);
	public static final Block BUTTON = FareBlocks.register("elevator_button", ElevatorButtonBlock::new);
	private static final ResourceKey<EntityType<?>> KEY = ResourceKey.create(Registries.ENTITY_TYPE,
			ResourceLocation.fromNamespaceAndPath(RailMod.MOD_ID, "lift_car"));
	// not noSave: a type that cannot be saved cannot be ridden
	public static final EntityType<LiftCar> CAR = Registry.register(BuiltInRegistries.ENTITY_TYPE, KEY,
			EntityType.Builder.<LiftCar>of(LiftCar::new, MobCategory.MISC).sized(1.4f, 2.4f).noSummon()
					.clientTrackingRange(8).updateInterval(1).build(KEY));
	private static final ResourceKey<EntityType<?>> RIDE_KEY = ResourceKey.create(Registries.ENTITY_TYPE,
			ResourceLocation.fromNamespaceAndPath(RailMod.MOD_ID, "escalator_ride"));
	public static final EntityType<EscalatorRide> RIDE = Registry.register(BuiltInRegistries.ENTITY_TYPE, RIDE_KEY,
			EntityType.Builder.<EscalatorRide>of(EscalatorRide::new, MobCategory.MISC).sized(0.6f, 0.1f).noSummon()
					.clientTrackingRange(8).updateInterval(20).build(RIDE_KEY));
	/** Those whose key is still down, so that one press goes one floor. */
	private static final Set<UUID> HELD = new HashSet<>();
	private static final int REACH = 64;

	private record Column(ResourceKey<net.minecraft.world.level.Level> dimension, long column) {
	}

	/** The cab entity of each lift that has one. */
	private static final Map<Column, UUID> CARS = new HashMap<>();
	/** The floor each player has chosen for the buttons they place. */
	private static final Map<UUID, BlockPos> PICKED = new HashMap<>();

	private Lifts() {
	}

	public static void register() {
		ServerTickEvents.END_WORLD_TICK.register(Lifts::tick);
		ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
			CARS.clear();
			PICKED.clear();
			HELD.clear();
		});
		PayloadTypeRegistry.playS2C().register(LiftPayload.TYPE, LiftPayload.CODEC);
		PayloadTypeRegistry.playC2S().register(LiftPayload.TYPE, LiftPayload.CODEC);
		ServerPlayNetworking.registerGlobalReceiver(LiftPayload.TYPE,
				(payload, context) -> chosen(context.player(), payload));
	}

	private static void tick(ServerLevel level) {
		for (ServerPlayer player : level.players()) {
			escalate(level, player);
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
			BlockPos floor = standingOn(level, player, up);
			if (floor == null) {
				continue;
			}
			HELD.add(player.getUUID());
			for (int step = 2; step <= REACH; step++) {
				BlockPos other = floor.above(up ? step : -step);
				if (level.getBlockState(other).is(ELEVATOR)) {
					ride(level, floor, other.getY());
					break;
				}
			}
		}
		if (level.getGameTime() % 20 == 3) {
			park(level);
		}
	}

	/** The floor block a player stands on, allowing for a jump that has just begun; null if none. */
	private static BlockPos standingOn(ServerLevel level, ServerPlayer player, boolean jumping) {
		BlockPos floor = BlockPos.containing(player.getX(), player.getY() - 0.2, player.getZ());
		if (level.getBlockState(floor).is(ELEVATOR)) {
			return floor;
		}
		floor = BlockPos.containing(player.getX(), player.getY() - 1.4, player.getZ());
		return jumping && level.getBlockState(floor).is(ELEVATOR) ? floor : null;
	}

	private static long column(BlockPos pos) {
		return BlockPos.asLong(pos.getX(), 0, pos.getZ());
	}

	/** The heights of a column's floor blocks, lowest first. */
	private static List<Integer> floors(ServerLevel level, BlockPos pos) {
		List<Integer> floors = new ArrayList<>();
		var at = pos.mutable();
		for (int y = level.getMinY(); y <= level.getMaxY() && floors.size() < 64; y++) {
			if (level.getBlockState(at.setY(y)).is(ELEVATOR)) {
				floors.add(y);
			}
		}
		return floors;
	}

	private static String name(LiftData data, BlockPos column, List<Integer> floors, int y) {
		String set = data.names.get(column.atY(y).asLong());
		return set != null ? set : (floors.indexOf(y) + 1) + "F";
	}

	/** The cab of the column through 'floor', made standing there if the column has none yet. */
	private static LiftCar car(ServerLevel level, BlockPos floor) {
		long column = column(floor);
		var key = new Column(level.dimension(), column);
		UUID id = CARS.get(key);
		if (id != null && level.getEntity(id) instanceof LiftCar car && !car.isRemoved()) {
			return car;
		}
		if (!level.isPositionEntityTicking(floor)) {
			return null;
		}
		LiftData data = LiftData.get(level);
		int at = data.parked.getOrDefault(column, floor.getY());
		if (!level.getBlockState(floor.atY(at)).is(ELEVATOR)) {
			at = floor.getY();
		}
		data.parked.put(column, at);
		data.setDirty();
		LiftCar car = new LiftCar(CAR, level);
		car.place(floor.getX() + 0.5, at + 1, floor.getZ() + 0.5);
		level.addFreshEntity(car);
		CARS.put(key, car.getUUID());
		return car;
	}

	/** Keeps a cab standing in every lift near a player, and takes away lifts that have lost their floors. */
	private static void park(ServerLevel level) {
		LiftData data = LiftData.get(level);
		for (long column : List.copyOf(data.parked.keySet())) {
			BlockPos base = BlockPos.of(column);
			if (level.players().stream().noneMatch(p -> Math.hypot(p.getX() - base.getX(), p.getZ() - base.getZ()) < 48)
					|| !level.isLoaded(base)) {
				continue;
			}
			BlockPos floor = base.atY(data.parked.get(column));
			if (!level.getBlockState(floor).is(ELEVATOR)) {
				List<Integer> left = floors(level, base);
				UUID id = CARS.get(new Column(level.dimension(), column));
				if (id != null && level.getEntity(id) instanceof LiftCar car) {
					if (car.moving()) {
						continue;
					}
					car.discard();
				}
				if (left.isEmpty()) {
					data.parked.remove(column);
				} else {
					data.parked.put(column, left.get(0));
				}
				data.setDirty();
				continue;
			}
			car(level, floor);
		}
	}

	/** Moves a cab to another floor block's height, taking whoever stands on the floor it leaves. */
	static void send(ServerLevel level, LiftCar car, int height) {
		BlockPos from = BlockPos.containing(car.getX(), car.getY() - 0.5, car.getZ());
		if (car.moving() || from.getY() == height || !level.getBlockState(from.atY(height)).is(ELEVATOR)) {
			return;
		}
		for (ServerPlayer player : level.players()) {
			if (!player.isPassenger() && !player.isSpectator() && Math.abs(player.getX() - car.getX()) < 0.8
					&& Math.abs(player.getZ() - car.getZ()) < 0.8 && Math.abs(player.getY() - car.getY()) < 1.5) {
				player.startRiding(car, true);
			}
		}
		car.go(height + 1);
	}

	private static void ride(ServerLevel level, BlockPos floor, int height) {
		LiftCar car = car(level, floor);
		if (car == null || car.moving()) {
			return;
		}
		if (car.getY() != floor.getY() + 1) {
			car.call(floor.getY());
			return;
		}
		send(level, car, height);
	}

	static void arrived(ServerLevel level, LiftCar car) {
		BlockPos floor = BlockPos.containing(car.getX(), car.getY() - 0.5, car.getZ());
		LiftData data = LiftData.get(level);
		data.parked.put(column(floor), floor.getY());
		data.setDirty();
		light(level, data, floor, false);
		level.playSound(null, floor.above(), SoundEvents.NOTE_BLOCK_BELL.value(), SoundSource.BLOCKS, 0.8f, 1.2f);
	}

	private static void light(ServerLevel level, LiftData data, BlockPos floor, boolean on) {
		data.buttons.forEach((button, target) -> {
			BlockPos pos = BlockPos.of(button);
			if (target == floor.asLong() && level.isLoaded(pos)) {
				var state = level.getBlockState(pos);
				if (state.is(BUTTON)) {
					level.setBlock(pos, state.setValue(ElevatorButtonBlock.LIT, on), Block.UPDATE_ALL);
				}
			}
		});
	}

	/** With a button in hand: the floor the next buttons placed are for. */
	static void pick(ServerPlayer player, BlockPos floor) {
		PICKED.put(player.getUUID(), floor.immutable());
		say(player, "msr3railmod.lift.picked");
	}

	static void placed(ServerLevel level, BlockPos pos, ServerPlayer player) {
		BlockPos floor = PICKED.get(player.getUUID());
		if (floor == null || !level.getBlockState(floor).is(ELEVATOR)) {
			// none chosen: the nearest floor block below or beside the button
			floor = null;
			double best = Double.MAX_VALUE;
			for (BlockPos other : BlockPos.betweenClosed(pos.offset(-4, -3, -4), pos.offset(4, 0, 4))) {
				if (level.getBlockState(other).is(ELEVATOR) && other.distSqr(pos) < best) {
					best = other.distSqr(pos);
					floor = other.immutable();
				}
			}
		}
		if (floor == null) {
			say(player, "msr3railmod.lift.no_floor");
			return;
		}
		LiftData data = LiftData.get(level);
		data.buttons.put(pos.asLong(), floor.asLong());
		data.setDirty();
		car(level, floor);
		say(player, "msr3railmod.lift.tied", name(data, floor, floors(level, floor), floor.getY()));
	}

	/** A call button: brings the cab; if it is already here and the presser is in it, asks where to. */
	static void press(ServerPlayer player, BlockPos button) {
		ServerLevel level = player.serverLevel();
		LiftData data = LiftData.get(level);
		Long target = data.buttons.get(button.asLong());
		BlockPos floor = target == null ? null : BlockPos.of(target);
		LiftCar car = floor == null || !level.getBlockState(floor).is(ELEVATOR) ? null : car(level, floor);
		if (car == null) {
			say(player, "msr3railmod.lift.no_floor");
			return;
		}
		if (!car.moving() && car.getY() == floor.getY() + 1) {
			if (floor.equals(standingOn(level, player, false))) {
				open(player, floor);
			} else {
				say(player, "msr3railmod.lift.here");
			}
			return;
		}
		car.call(floor.getY());
		light(level, data, floor, true);
		say(player, "msr3railmod.lift.called");
	}

	/** The floor screen. */
	static void open(ServerPlayer player, BlockPos floor) {
		ServerLevel level = player.serverLevel();
		LiftData data = LiftData.get(level);
		List<Integer> floors = floors(level, floor);
		if (car(level, floor) == null || !floors.contains(floor.getY())) {
			return;
		}
		ListTag list = new ListTag();
		for (int y : floors) {
			CompoundTag t = new CompoundTag();
			t.putInt("y", y);
			t.putString("name", name(data, floor, floors, y));
			list.add(t);
		}
		CompoundTag out = new CompoundTag();
		out.put("floors", list);
		out.putBoolean("edit", RailPermissions.can(player, RailPermissions.TRACK_EDIT));
		ServerPlayNetworking.send(player, new LiftPayload(floor, out));
	}

	private static void chosen(ServerPlayer player, LiftPayload payload) {
		ServerLevel level = player.serverLevel();
		BlockPos floor = payload.pos();
		CompoundTag in = payload.data();
		if (in == null || !level.isLoaded(floor) || player.distanceToSqr(floor.getCenter()) > 36
				|| !level.getBlockState(floor).is(ELEVATOR)) {
			return;
		}
		if (in.contains("name")) {
			if (!RailPermissions.can(player, RailPermissions.TRACK_EDIT)) {
				return;
			}
			LiftData data = LiftData.get(level);
			String name = in.getString("name").strip();
			if (name.isEmpty()) {
				data.names.remove(floor.asLong());
			} else {
				data.names.put(floor.asLong(), name.substring(0, Math.min(8, name.length())));
			}
			data.setDirty();
			open(player, floor);
		} else if (floor.equals(standingOn(level, player, false))) {
			ride(level, floor, in.getInt("y"));
		}
	}

	private static void say(ServerPlayer player, String key, Object... args) {
		player.displayClientMessage(Component.translatable(key, args), true);
	}

	/** Whoever walks onto an escalator is carried to its end. */
	private static void escalate(ServerLevel level, ServerPlayer player) {
		if (player.isPassenger() || player.isSpectator() || player.isShiftKeyDown() || player.getAbilities().flying) {
			return;
		}
		BlockPos pos = BlockPos.containing(player.getX(), player.getY() - 0.1, player.getZ());
		var state = level.getBlockState(pos);
		if (!state.is(ESCALATOR)) {
			return;
		}
		var facing = state.getValue(EscalatorBlock.FACING);
		boolean down = state.getValue(EscalatorBlock.DOWN);
		EscalatorBlock block = (EscalatorBlock) state.getBlock();
		BlockPos start = pos;
		for (int i = 0; i < REACH && block.before(level, start, facing) != null; i++) {
			start = block.before(level, start, facing);
		}
		StringBuilder shape = new StringBuilder();
		int index = 0;
		for (BlockPos at = start; at != null && shape.length() < REACH * 2;) {
			BlockPos next = block.next(level, at, facing);
			if (at.equals(pos)) {
				index = shape.length();
			}
			shape.append(next == null ? level.getBlockState(at).getValue(EscalatorBlock.FLAT) ? 'F' : 'S'
					: next.getY() > at.getY() ? 'U' : 'F');
			at = next;
		}
		double dx = player.getX() - pos.getX() - 0.5;
		double dz = player.getZ() - pos.getZ() - 0.5;
		double along = index + dx * facing.getStepX() + dz * facing.getStepZ() + 0.5;
		// at the end it carries towards there is nothing left to ride
		if (down ? along < 0.3 : along > shape.length() - 0.3) {
			return;
		}
		var right = facing.getClockWise();
		double aside = dx * right.getStepX() + dz * right.getStepZ();
		EscalatorRide ride = new EscalatorRide(RIDE, level);
		ride.set(start, facing, shape.toString(), (float) Math.max(0, Math.min(shape.length(), along)),
				(float) Math.max(-0.35, Math.min(0.35, aside)), down);
		level.addFreshEntity(ride);
		player.startRiding(ride, true);
	}

}
