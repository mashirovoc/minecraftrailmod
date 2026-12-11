package msr3.railmod.vehicle;

import msr3.railmod.rtm.RtmPacks;
import msr3.railmod.RailMod;
import msr3.railmod.rtm.MqoParser;
import msr3.railmod.rtm.ObjParser;
import msr3.railmod.rtm.PackFiles;
import msr3.railmod.rtm.RtmVehicle;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** The visible, rideable form of one car. The server's train simulation moves it. */
public final class CarEntity extends Entity implements Walkable {
	private static final EntityDataAccessor<Float> LENGTH =
			SynchedEntityData.defineId(CarEntity.class, EntityDataSerializers.FLOAT);
	private static final EntityDataAccessor<Boolean> DOOR_LEFT =
			SynchedEntityData.defineId(CarEntity.class, EntityDataSerializers.BOOLEAN);
	private static final EntityDataAccessor<Boolean> DOOR_RIGHT =
			SynchedEntityData.defineId(CarEntity.class, EntityDataSerializers.BOOLEAN);

	private static final EntityDataAccessor<Integer> DRIVER =
			SynchedEntityData.defineId(CarEntity.class, EntityDataSerializers.INT);
	private static final EntityDataAccessor<Integer> CAB_END =
			SynchedEntityData.defineId(CarEntity.class, EntityDataSerializers.INT);

	private static final EntityDataAccessor<String> MODEL =
			SynchedEntityData.defineId(CarEntity.class, EntityDataSerializers.STRING);
	private static final EntityDataAccessor<Boolean> REVERSED =
			SynchedEntityData.defineId(CarEntity.class, EntityDataSerializers.BOOLEAN);
	/** Height of an RTM model's origin above the track. */
	public static final double MODEL_HEIGHT = 1.25;

	private static final EntityDataAccessor<Float> SPEED =
			SynchedEntityData.defineId(CarEntity.class, EntityDataSerializers.FLOAT);
	private static final EntityDataAccessor<Integer> NOTCH =
			SynchedEntityData.defineId(CarEntity.class, EntityDataSerializers.INT);
	private static final EntityDataAccessor<Boolean> LEAD =
			SynchedEntityData.defineId(CarEntity.class, EntityDataSerializers.BOOLEAN);

	/** Where each rider is in the car, by entity id: {x, z, seated}. */
	private static final EntityDataAccessor<CompoundTag> RIDERS =
			SynchedEntityData.defineId(CarEntity.class, EntityDataSerializers.COMPOUND_TAG);
	/** Half the width a rider can walk in. */
	public static final double AISLE = 1.4;
	/** Interiors by vehicle id and length; read from the model once. */
	private static final Map<String, CarInterior> INTERIORS = new ConcurrentHashMap<>();

	private static final Map<String, Double> FLOORS = new ConcurrentHashMap<>();

	/** For after the packs are read again. */
	public static void forgetInteriors() {
		INTERIORS.clear();
		FLOORS.clear();
	}

	private CarInterior interior() {
		RtmVehicle vehicle = vehicle();
		double length = carLength();
		return INTERIORS.computeIfAbsent((vehicle == null ? "" : vehicle.id()) + "/" + length, key -> {
			if (vehicle != null) {
				try {
					String text = PackFiles.text(PackFiles.read(vehicle.pack(), vehicle.body().modelFile()));
					return CarInterior.of(vehicle.body().modelFile().toLowerCase(Locale.ROOT).endsWith(".obj")
							? ObjParser.parse(text) : MqoParser.parse(text), floorHeight() - MODEL_HEIGHT, length);
				} catch (IOException | RuntimeException e) {
					RailMod.LOGGER.warn("Cannot read the inside of {}: {}", vehicle.id(), e.toString());
				}
			}
			return CarInterior.builtIn(length);
		});
	}

	/** Just outside each open door, in the world. */
	public List<Vec3> doorSpots() {
		int turn = reversed() && vehicle() != null ? -1 : 1;
		List<Vec3> spots = new ArrayList<>();
		for (double[] door : interior().doors()) {
			double z = (door[0] + door[1]) / 2 * turn;
			for (int side : new int[] {1, -1}) {
				if (doorOpen(side > 0)) {
					spots.add(toWorld(side * 1.7, floorHeight(), z));
				}
			}
		}
		return spots;
	}

	/** Whether a rider can be at this place in car coordinates, with the doors as they are. */
	public boolean canStand(double x, double z) {
		int turn = reversed() && vehicle() != null ? -1 : 1;
		return interior().free(x * turn, z * turn, doorOpen(turn > 0), doorOpen(turn < 0));
	}

	/** Whether (x, z) is out through a door that is open. */
	public boolean throughDoor(double x, double z) {
		int turn = reversed() && vehicle() != null ? -1 : 1;
		return Math.abs(x) > CarInterior.OUTSIDE && interior().inDoorway(z * turn, 0.05) && doorOpen(x > 0);
	}

	/** The nearest place to stand, in car coordinates. */
	public double[] standingPlace(double x, double z) {
		int turn = reversed() && vehicle() != null ? -1 : 1;
		double[] free = interior().nearestFree(x * turn, z * turn);
		return new double[] {free[0] * turn, free[1] * turn};
	}


	/** A rider's place in car coordinates (+z towards the first car, +x its left). */
	public record Rider(float x, float z, boolean seated) {
	}

	// on a client, the local player's own place: it moves at once, without waiting for the server
	private int ownRider = -1;
	private Rider ownPlace;

	// client-side door animation for the built-in car, 0 shut to 1 open
	private float leftDoor;
	private float leftDoorBefore;
	private float rightDoor;
	private float rightDoorBefore;

	// the vanilla entity packets round angles to 1.4 degrees, which shows on a 20 m car
	private static final EntityDataAccessor<Float> YAW =
			SynchedEntityData.defineId(CarEntity.class, EntityDataSerializers.FLOAT);
	private static final EntityDataAccessor<Float> PITCH =
			SynchedEntityData.defineId(CarEntity.class, EntityDataSerializers.FLOAT);
	private static final EntityDataAccessor<Integer> END =
			SynchedEntityData.defineId(CarEntity.class, EntityDataSerializers.INT);
	/** Which train the car belongs to, so that a train sounds as one thing; 0 when unknown. */
	private static final EntityDataAccessor<Boolean> RELEASING =
			SynchedEntityData.defineId(CarEntity.class, EntityDataSerializers.BOOLEAN);

	/** The brakes are letting go, which is heard just before the train moves. */
	public boolean releasing() {
		return entityData.get(RELEASING);
	}

	public void setReleasing(boolean releasing) {
		entityData.set(RELEASING, releasing);
	}

	private static final EntityDataAccessor<Boolean> LIGHTS =
			SynchedEntityData.defineId(CarEntity.class, EntityDataSerializers.BOOLEAN);
	private static final EntityDataAccessor<Boolean> PANTOGRAPH =
			SynchedEntityData.defineId(CarEntity.class, EntityDataSerializers.BOOLEAN);

	/** Interior lights on. */
	public boolean lights() {
		return entityData.get(LIGHTS);
	}

	public boolean pantographUp() {
		return entityData.get(PANTOGRAPH);
	}

	public void setEquipment(boolean lights, boolean pantograph) {
		entityData.set(LIGHTS, lights);
		entityData.set(PANTOGRAPH, pantograph);
	}

	private static final EntityDataAccessor<Integer> TRAIN =
			SynchedEntityData.defineId(CarEntity.class, EntityDataSerializers.INT);

	public int train() {
		return entityData.get(TRAIN);
	}

	public void setTrain(int train) {
		entityData.set(TRAIN, train);
	}

	private static final EntityDataAccessor<Integer> SIGN =
			SynchedEntityData.defineId(CarEntity.class, EntityDataSerializers.INT);
	private boolean turned;
	// metres rolled along the car's heading, for the wheels (client only)
	private double rolled;
	private double rolledBefore;

	// client-side smoothing of server positions
	private int lerpSteps;
	private double lerpX;
	private double lerpY;
	private double lerpZ;
	private float lerpYaw;
	private float lerpPitch;

	public CarEntity(EntityType<? extends CarEntity> type, Level level) {
		super(type, level);
		this.noPhysics = true;
		setNoGravity(true);
	}

	@Override
	protected void defineSynchedData(SynchedEntityData.Builder builder) {
		builder.define(LENGTH, 20f);
		builder.define(DOOR_LEFT, false);
		builder.define(DOOR_RIGHT, false);
		builder.define(DRIVER, -1);
		builder.define(CAB_END, 1);
		builder.define(MODEL, "");
		builder.define(REVERSED, false);
		builder.define(SPEED, 0f);
		builder.define(NOTCH, 0);
		builder.define(LEAD, false);
		builder.define(YAW, 0f);
		builder.define(PITCH, 0f);
		builder.define(END, 0);
		builder.define(SIGN, 0);
		builder.define(TRAIN, 0);
		builder.define(RELEASING, false);
		builder.define(LIGHTS, true);
		builder.define(PANTOGRAPH, true);
		builder.define(RIDERS, new CompoundTag());
	}

	/** The rider sitting in the cab (entity id or -1), and which end the cab is at (1 or -1). */
	public void setDriver(int entity, int end) {
		entityData.set(DRIVER, entity);
		entityData.set(CAB_END, end);
	}

	/** Pack vehicle id (empty for the built-in car) and whether it is turned round. */
	public void setModel(String model, boolean reversed) {
		entityData.set(MODEL, model);
		entityData.set(REVERSED, reversed);
	}

	public String model() {
		return entityData.get(MODEL);
	}

	public boolean reversed() {
		return entityData.get(REVERSED);
	}

	/** Speed in km/h, notch and whether this car leads, for sounds and animation. */
	public void setMotion(float speed, int notch, boolean lead) {
		entityData.set(SPEED, speed);
		entityData.set(NOTCH, notch);
		entityData.set(LEAD, lead);
	}

	public float speed() {
		return entityData.get(SPEED);
	}

	public int notch() {
		return entityData.get(NOTCH);
	}

	public boolean lead() {
		return entityData.get(LEAD);
	}

	public float doorProgress(boolean left, float partialTick) {
		return left ? Mth.lerp(partialTick, leftDoorBefore, leftDoor) : Mth.lerp(partialTick, rightDoorBefore, rightDoor);
	}

	public void setHeading(float yaw, float pitch) {
		entityData.set(YAW, yaw);
		entityData.set(PITCH, pitch);
	}

	/** end: 1 for the first car, -1 for the last, 0 between; sign is the destination shown. */
	public void setFront(int end, int sign) {
		entityData.set(END, end);
		entityData.set(SIGN, sign);
	}

	public int end() {
		return entityData.get(END);
	}

	public int sign() {
		return entityData.get(SIGN);
	}

	public double rolled(float partialTick) {
		return Mth.lerp((double) partialTick, rolledBefore, rolled);
	}

	public float carLength() {
		return entityData.get(LENGTH);
	}

	public void setCarLength(float length) {
		entityData.set(LENGTH, length);
	}

	public boolean doorOpen(boolean left) {
		return entityData.get(left ? DOOR_LEFT : DOOR_RIGHT);
	}

	public void setDoors(boolean left, boolean right) {
		entityData.set(DOOR_LEFT, left);
		entityData.set(DOOR_RIGHT, right);
	}

	@Override
	public void tick() {
		super.tick();
		if (level().isClientSide) {
			leftDoorBefore = leftDoor;
			rightDoorBefore = rightDoor;
			leftDoor = Mth.approach(leftDoor, doorOpen(true) ? 1 : 0, 1 / 24f);
			rightDoor = Mth.approach(rightDoor, doorOpen(false) ? 1 : 0, 1 / 24f);
		}
		if (level().isClientSide) {
			float yaw = entityData.get(YAW);
			float pitch = entityData.get(PITCH);
			float part = turned ? 0.5f : 1;
			turned = true;
			// a car taken over by a train running the other way is turned at once, not swung round
			if (Math.abs(Mth.wrapDegrees(yaw - getYRot())) > 90) {
				part = 1;
				yRotO = yaw;
				setYRot(yaw);
			}
			setYRot(getYRot() + Mth.wrapDegrees(yaw - getYRot()) * part);
			setXRot(getXRot() + (pitch - getXRot()) * part);
		}
		double fromX = getX();
		double fromZ = getZ();
		if (level().isClientSide && lerpSteps > 0) {
			double t = 1.0 / lerpSteps;
			setPos(getX() + (lerpX - getX()) * t, getY() + (lerpY - getY()) * t, getZ() + (lerpZ - getZ()) * t);
			lerpSteps--;
		}
		if (level().isClientSide) {
			float radians = getYRot() * Mth.DEG_TO_RAD;
			rolledBefore = rolled;
			rolled += -(getX() - fromX) * Mth.sin(radians) + (getZ() - fromZ) * Mth.cos(radians);
		} else if ((leftDoorOpen() || doorOpen(false)) && getPassengers().size() < seatsLeft()) {
			boardWalkers();
		}
	}

	private boolean leftDoorOpen() {
		return doorOpen(true);
	}

	private int seatsLeft() {
		RtmVehicle vehicle = RtmPacks.vehicles().get(model());
		return (vehicle == null ? VehicleSpec.BUILT_IN : vehicle.spec()).seats();
	}

	/** Nobody walks back on in the first seconds after getting off: game time by entity id. */
	private static final Map<Integer, Long> NO_BOARDING = new ConcurrentHashMap<>();

	@Override
	protected void removePassenger(Entity passenger) {
		super.removePassenger(passenger);
		NO_BOARDING.put(passenger.getId(), level().getGameTime() + 50);
	}

	/** Players who walk into an open doorway of a standing car get on, instead of falling between. */
	private void boardWalkers() {
		if (speed() > 1) {
			return;
		}
		int turn = reversed() && vehicle() != null ? -1 : 1;
		for (Player player : level().players()) {
			if (player.isPassenger() || player.isSpectator() || player.isShiftKeyDown()
					|| NO_BOARDING.getOrDefault(player.getId(), 0L) > level().getGameTime()
					|| player.distanceTo(this) > carLength() / 2 + 3) {
				continue;
			}
			Vec3 at = toLocal(player.position());
			double height = player.getY() - (getY() + floorHeight());
			if (Math.abs(at.x) > 1.0 && Math.abs(at.x) < 2.6 && height > -1.3 && height < 1.6
					&& interior().inDoorway(at.z * turn, 0.1) && doorOpen(at.x > 0)) {
				double[] range = walkRange();
				double[] spot = standingPlace(Math.signum(at.x) * 0.9, Mth.clamp(at.z, range[0], range[1]));
				setRider(player.getId(), (float) spot[0], (float) spot[1], false);
				player.startRiding(this);
			}
		}
	}

	@Override
	public void lerpTo(double x, double y, double z, float yaw, float pitch, int steps) {
		lerpX = x;
		lerpY = y;
		lerpZ = z;
		lerpYaw = yaw;
		lerpPitch = pitch;
		lerpSteps = 3;
		// no train moves this far in a step: it is a car put somewhere else, not one to be slid there
		if (distanceToSqr(x, y, z) > 64) {
			setPos(x, y, z);
			xo = x;
			yo = y;
			zo = z;
			lerpSteps = 0;
		}
	}

	@Override
	public double lerpTargetX() {
		return lerpSteps > 0 ? lerpX : getX();
	}

	@Override
	public double lerpTargetY() {
		return lerpSteps > 0 ? lerpY : getY();
	}

	@Override
	public double lerpTargetZ() {
		return lerpSteps > 0 ? lerpZ : getZ();
	}

	@Override
	public float lerpTargetYRot() {
		return lerpSteps > 0 ? lerpYaw : getYRot();
	}

	@Override
	public float lerpTargetXRot() {
		return lerpSteps > 0 ? lerpPitch : getXRot();
	}

	@Override
	public InteractionResult interact(Player player, InteractionHand hand) {
		// aboard with the master key in hand, a click is for the key, not for moving to another car
		boolean keyAboard = player.getVehicle() instanceof CarEntity
				&& player.getItemInHand(hand).is(msr3.railmod.item.RailItems.MASTER_KEY);
		if (keyAboard || player.isSecondaryUseActive() || !canAddPassenger(player)) {
			return InteractionResult.PASS;
		}
		if (!level().isClientSide) {
			// get on standing, at the nearest place to where the player was
			Vec3 near = toLocal(player.position());
			double[] range = walkRange();
			double[] spot = standingPlace(Mth.clamp(near.x, -1.0, 1.0), Mth.clamp(near.z, range[0], range[1]));
			setRider(player.getId(), (float) spot[0], (float) spot[1], false);
			player.startRiding(this);
		}
		return InteractionResult.SUCCESS;
	}

	@Override
	public boolean isPickable() {
		return !isRemoved();
	}

	@Override
	protected boolean canAddPassenger(Entity passenger) {
		RtmVehicle vehicle = RtmPacks.vehicles().get(model());
		return getPassengers().size() < (vehicle == null ? VehicleSpec.BUILT_IN : vehicle.spec()).seats();
	}

	/** World position to car coordinates. */
	public Vec3 toLocal(Vec3 world) {
		return world.subtract(position()).yRot(getYRot() * Mth.DEG_TO_RAD);
	}

	public Vec3 toWorld(double x, double y, double z) {
		return position().add(new Vec3(x, y, z).yRot(-getYRot() * Mth.DEG_TO_RAD));
	}

	private RtmVehicle vehicle() {
		return RtmPacks.vehicles().get(model());
	}

	/** Height of the floor above the track. */
	public double floorHeight() {
		RtmVehicle vehicle = vehicle();
		if (vehicle == null) {
			return 1.15;
		}
		return FLOORS.computeIfAbsent(vehicle.pack() + "!" + vehicle.body().modelFile(), key -> {
			try {
				String file = vehicle.body().modelFile();
				String text = PackFiles.text(PackFiles.read(vehicle.pack(), file));
				double found = CarInterior.floor(file.toLowerCase(Locale.ROOT).endsWith(".obj") ? ObjParser.parse(text)
						: MqoParser.parse(text));
				if (!Double.isNaN(found)) {
					return MODEL_HEIGHT + found;
				}
			} catch (IOException | RuntimeException e) {
				RailMod.LOGGER.warn("Cannot read the floor of {}: {}", vehicle.id(), e.toString());
			}
			// a model with no floor to be seen: guess from where its seats are
			double seat = vehicle.seats().isEmpty() ? 0.2 : vehicle.seats().get(0).y();
			return MODEL_HEIGHT + Math.max(0, Math.min(0.6, seat)) + 0.04;
		});
	}

	/** How far a rider can walk towards each end: {back, front}. A cab is not walked into. */
	public double[] walkRange() {
		double half = carLength() / 2 - 0.3;
		double back = -half;
		double front = half;
		RtmVehicle vehicle = vehicle();
		if (end() != 0) {
			double cab = vehicle == null ? end() * (half - 1.5)
					: vehicle.cab().z() * (reversed() ? -1 : 1);
			if (cab > 0) {
				front = Math.min(front, cab - 0.9);
			} else {
				back = Math.max(back, cab + 0.9);
			}
		}
		return new double[] {back, front};
	}

	/** The passenger seats, in car coordinates. */
	public List<Vec3> seatPlaces() {
		List<Vec3> places = new ArrayList<>();
		RtmVehicle vehicle = vehicle();
		int turn = reversed() ? -1 : 1;
		if (vehicle != null && !vehicle.seats().isEmpty()) {
			vehicle.seats().forEach(s -> places.add(new Vec3(s.x() * turn, 0, s.z() * turn)));
		} else {
			for (int i = 0; i < 16; i++) {
				places.add(new Vec3(i % 2 == 0 ? 0.85 : -0.85, 0, (i / 2) * 1.8 - 6.3));
			}
		}
		return places;
	}

	public boolean isDriver(Entity entity) {
		return entity.getId() == entityData.get(DRIVER);
	}

	public Rider rider(int entity) {
		if (entity == ownRider && ownPlace != null) {
			return ownPlace;
		}
		CompoundTag all = entityData.get(RIDERS);
		String key = Integer.toString(entity);
		if (!all.contains(key)) {
			return new Rider(0, 0, false);
		}
		CompoundTag tag = all.getCompound(key);
		return new Rider(tag.getFloat("x"), tag.getFloat("z"), tag.getBoolean("s"));
	}

	/** Server side; the place is kept inside the car. */
	public void setRider(int entity, float x, float z, boolean seated) {
		double[] range = walkRange();
		CompoundTag all = entityData.get(RIDERS).copy();
		// drop those who have left, so the list cannot grow
		for (String key : List.copyOf(all.getAllKeys())) {
			if (getPassengers().stream().noneMatch(p -> Integer.toString(p.getId()).equals(key))) {
				all.remove(key);
			}
		}
		CompoundTag tag = new CompoundTag();
		tag.putFloat("x", Float.isFinite(x) ? (float) Mth.clamp(x, -AISLE, AISLE) : 0);
		tag.putFloat("z", Float.isFinite(z) ? (float) Mth.clamp(z, range[0], range[1]) : 0);
		tag.putBoolean("s", seated);
		all.put(Integer.toString(entity), tag);
		entityData.set(RIDERS, all);
	}

	/** Client side: the local player's place, or null to use what the server says. */
	public void setOwnRider(int entity, Rider place) {
		ownRider = entity;
		ownPlace = place;
	}

	/** Riders stand where they walked to (or sit); the driver sits in the cab. */
	@Override
	protected Vec3 getPassengerAttachmentPoint(Entity passenger, EntityDimensions dimensions, float scale) {
		RtmVehicle vehicle = vehicle();
		int turn = reversed() ? -1 : 1;
		Rider rider = rider(passenger.getId());
		// a player hangs 0.6 below the attachment point: standing, the feet are on the floor
		double x = rider.x();
		double y = floorHeight() + (rider.seated() ? 0.35 : 0.6);
		double z = rider.z();
		if (isDriver(passenger)) {
			if (vehicle != null) {
				// end cars face outwards, so the pack's first cab is the leading one
				x = vehicle.cab().x() * turn;
				y = MODEL_HEIGHT + vehicle.cab().y() + 0.05;
				z = vehicle.cab().z() * turn;
			} else {
				int end = entityData.get(CAB_END);
				x = 0.7 * end;
				y = 1.55;
				z = end * (carLength() / 2 - 1.1);
			}
		}
		return new Vec3(x, y, z).yRot(-getYRot() * Mth.DEG_TO_RAD);
	}

	/** Beside the car where the rider was, on an open door side if there is one. */
	@Override
	public Vec3 getDismountLocationForPassenger(LivingEntity passenger) {
		boolean left = doorOpen(true);
		boolean right = doorOpen(false);
		double side = left == right ? (rider(passenger.getId()).x() < 0 ? -2.3 : 2.3) : left ? 2.3 : -2.3;
		return toWorld(side, 1.2, rider(passenger.getId()).z());
	}

	@Override
	public boolean hurtServer(ServerLevel level, DamageSource source, float amount) {
		return false;
	}

	@Override
	protected void readAdditionalSaveData(CompoundTag tag) {
	}

	@Override
	protected void addAdditionalSaveData(CompoundTag tag) {
	}

	// Never saved: the train data recreates cars. (EntityType.noSave() would also forbid riding.)
	@Override
	public boolean shouldBeSaved() {
		return false;
	}

	@Override
	public boolean saveAsPassenger(CompoundTag tag) {
		return false;
	}
}
