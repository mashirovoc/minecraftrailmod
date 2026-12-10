package msr3.railmod.schedule;

/**
 * How a train's cars are set up on a trip: interior lights and pantograph (1 on or up, 0 off or down) and the
 * destination sign (its number on the vehicle). -1 leaves it to the route, and then to the default: lights on,
 * pantograph up, the formation's own sign.
 */
public record CarState(int lights, int pantograph, int sign) {
	public static final CarState UNSET = new CarState(-1, -1, -1);

	/** This setting, with what it leaves open taken from 'base'. */
	public CarState over(CarState base) {
		return new CarState(lights >= 0 ? lights : base.lights, pantograph >= 0 ? pantograph : base.pantograph,
				sign >= 0 ? sign : base.sign);
	}

	public boolean lightsOn() {
		return lights != 0;
	}

	public boolean pantographUp() {
		return pantograph != 0;
	}

	public boolean valid() {
		return lights >= -1 && lights <= 1 && pantograph >= -1 && pantograph <= 1 && sign >= -1 && sign < 256;
	}

	public int[] toArray() {
		return new int[] {lights, pantograph, sign};
	}

	public static CarState of(int[] values) {
		return values.length == 3 ? new CarState(values[0], values[1], values[2]) : UNSET;
	}
}
