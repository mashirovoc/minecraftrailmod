package msr3.railmod.people;

import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.level.Level;
import net.minecraft.nbt.CompoundTag;

/** A passenger: only to be looked at. The crowd moves them; they have no mind of their own. */
public final class PassengerEntity extends PathfinderMob {
	private static final EntityDataAccessor<Integer> SKIN =
			SynchedEntityData.defineId(PassengerEntity.class, EntityDataSerializers.INT);

	public PassengerEntity(EntityType<? extends PassengerEntity> type, Level level) {
		super(type, level);
		setNoAi(true);
		noPhysics = true;
		setSilent(true);
	}

	public int skin() {
		return entityData.get(SKIN);
	}

	public void setSkin(int skin) {
		entityData.set(SKIN, skin);
	}

	@Override
	protected void defineSynchedData(SynchedEntityData.Builder builder) {
		super.defineSynchedData(builder);
		builder.define(SKIN, 0);
	}

	@Override
	public boolean hurtServer(ServerLevel level, DamageSource source, float amount) {
		return false;
	}

	@Override
	public boolean isPushable() {
		return false;
	}

	@Override
	public boolean shouldBeSaved() {
		return false;
	}

	@Override
	public boolean saveAsPassenger(CompoundTag tag) {
		return false;
	}
}
