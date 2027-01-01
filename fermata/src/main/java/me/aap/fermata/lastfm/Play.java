package me.aap.fermata.lastfm;

/**
 * One song being played, as far as Last.fm's rule for a scrobble goes: longer than 30 seconds, and half of it or 4 minutes were heard.
 * What counts is how long it played, not where it is: jumping to its end does not make it heard. The times are handed in.
 */
final class Play {
	static final long SHORTEST_MS = 30_000;
	static final long ENOUGH_MS = 4 * 60_000;
	/** A mix or a podcast is not a song. */
	static final long LONGEST_MS = 20 * 60_000;
	/** Back at its beginning, after it counted (or was not to be told): it is played again. */
	private static final long BEGINNING_MS = 5000;
	final String key;
	/** Wall clock, in seconds: what Last.fm lists it under. */
	final long began;
	private long heard;
	private long pos;
	private long at;
	private float speed;
	private boolean playing;
	/** Something was switched off while it played: not told at all. */
	private boolean secret;
	private boolean done;

	Play(String key, long wallMs) {
		this.key = key;
		began = wallMs / 1000;
	}

	/** The player is at {@code pos} now ({@code now}: any clock that only goes forward). */
	void update(boolean playing, long pos, float speed, long now) {
		heard = heard(now);
		this.playing = playing;
		this.pos = pos;
		this.speed = (speed > 0) ? speed : 1;
		at = now;
	}

	/** Whether a player that is at {@code pos} has begun the same song again. */
	boolean isAgain(long pos, long now) {
		return (done || secret) && (pos < BEGINNING_MS) && (this.pos + (playing ? (long) ((now - at) * speed) : 0) > pos + 2 * BEGINNING_MS);
	}

	/** How much of the song was played. */
	long heard(long now) {
		return heard + (playing ? (long) (Math.max(0, now - at) * speed) : 0);
	}

	void setSecret() {
		secret = true;
	}

	boolean isSecret() {
		return secret;
	}

	boolean isPlaying() {
		return playing;
	}

	boolean isDone() {
		return done;
	}

	void setDone() {
		done = true;
	}

	/** How long (on the clock) until it counts, 0: now, -1: never. {@code duration}: 0 when nobody knows it. */
	long left(long duration, long now) {
		if (done || secret || ((duration > 0) && ((duration <= SHORTEST_MS) || (duration > LONGEST_MS)))) return -1;
		long need = (duration > 0) ? Math.min(ENOUGH_MS, duration / 2) : ENOUGH_MS;
		return Math.max(0, (long) Math.ceil((need - heard(now)) / speed));
	}
}
