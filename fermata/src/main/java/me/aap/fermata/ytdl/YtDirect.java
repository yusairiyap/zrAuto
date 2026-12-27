package me.aap.fermata.ytdl;

import android.net.Uri;
import android.os.SystemClock;

import androidx.annotation.NonNull;

import java.io.IOException;

/**
 * The address of a YouTube song's sound, for the app's own player: how a song plays when there is no window of the app for
 * YouTube's page to play in (only Android Auto's own media screen is open). Good for a few hours, then it has to be asked again.
 */
public final class YtDirect {
	private static final long VALID_MS = 3 * 3600_000L;
	@NonNull
	public final Uri uri;
	/** What the stream's server expects to be told. */
	@NonNull
	public final String userAgent;
	/** Which of YouTube's apps it was asked as (see YtStreamResolver). */
	public final int client;
	private final long until;
	/** The same song's picture and sound in one, 360 lines: often let through where the sound alone is refused. */
	@androidx.annotation.Nullable
	private YtDirect other;
	/** The app whose streams were let through last: asked first. */
	private static volatile int good;

	/** The apps whose addresses for this song were refused, a bit for each. */
	private final int refused;
	private volatile boolean worked;
	/** As YouTube tells them. */
	@androidx.annotation.Nullable
	public final String title;
	@androidx.annotation.Nullable
	public final String author;

	/** Where the addresses come from. */
	interface Source {
		YtStreamResolver.Result resolve(String videoId, int first, int not) throws IOException;
	}

	private static Source source = (id, first, not) -> YtStreamResolver.resolve(id, false, 0, first, not);

	private YtDirect(YtStreamResolver.Stream s, YtStreamResolver.Result r, int refused) {
		uri = Uri.parse(s.url);
		userAgent = r.userAgent;
		client = r.client;
		title = r.title;
		author = r.author;
		this.refused = refused;
		until = SystemClock.elapsedRealtime() + VALID_MS;
	}

	public boolean isValid() {
		return SystemClock.elapsedRealtime() < until;
	}

	/** It plays. */
	public void works() {
		good = client;
		worked = true;
	}

	/** Whether it played: refused later on, it is only too old (or the connection is another one), and a new one is as good. */
	public boolean hasWorked() {
		return worked;
	}

	/**
	 * Blocks, for a background thread. {@code not} is the address its server would not play from, which happens for all of
	 * one app's addresses at a time: that app is not asked again for this song, the others are. Null for the first try. Fails
	 * when every app was refused or has nothing to give (videos made for children are given to few of them).
	 */
	public static YtDirect of(String videoId, @androidx.annotation.Nullable YtDirect not) throws IOException {
		int refused = 0;
		if ((not != null) && !not.worked) {
			if (not.other != null) return not.other;
			refused = not.refused | (1 << not.client);
		}
		int from = good;
		YtStreamResolver.Result r;
		try {
			r = source.resolve(videoId, from, refused);
		} catch (IOException ex) {
			if (from == 0) throw ex;
			// Those before it, then.
			r = source.resolve(videoId, 0, refused | (-1 << from));
		}
		YtStreamResolver.Stream s = (r.audio != null) ? r.audio : r.combined;
		if (s == null) throw new IOException("No sound stream");
		YtDirect d = new YtDirect(s, r, refused);
		if ((r.audio != null) && (r.combined != null)) d.other = new YtDirect(r.combined, r, refused);
		return d;
	}
}
