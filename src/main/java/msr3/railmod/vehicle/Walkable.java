package msr3.railmod.vehicle;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/** A vehicle one walks about in while riding it: train cars and buses. Places are in its own coordinates. */
public interface Walkable {
	/** The vehicle as an entity. */
	default Entity self() {
		return (Entity) this;
	}

	float speed();

	boolean isDriver(Entity entity);

	double floorHeight();

	float carLength();

	Vec3 toLocal(Vec3 world);

	Vec3 toWorld(double x, double y, double z);

	boolean canStand(double x, double z);

	boolean throughDoor(double x, double z);

	double[] standingPlace(double x, double z);

	double[] walkRange();

	List<Vec3> seatPlaces();

	CarEntity.Rider rider(int entity);

	void setRider(int entity, float x, float z, boolean seated);

	void setOwnRider(int entity, CarEntity.Rider place);
}
