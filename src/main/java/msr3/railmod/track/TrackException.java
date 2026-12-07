package msr3.railmod.track;

public final class TrackException extends Exception {
	private final TrackError error;

	public TrackException(TrackError error) {
		super(error.name());
		this.error = error;
	}

	public TrackError error() {
		return error;
	}
}
