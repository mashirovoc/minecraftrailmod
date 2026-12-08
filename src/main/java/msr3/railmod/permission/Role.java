package msr3.railmod.permission;

/**
 * VISITOR may look and ride, BUILDER may also lay track and markers, ADMIN (the server's
 * operators, and the owner of a single-player world) may do everything.
 */
public enum Role {
	VISITOR, BUILDER, ADMIN;

	public boolean atLeast(Role other) {
		return compareTo(other) >= 0;
	}
}
