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

	private YtDirect(Uri uri, String userAgent, int client) {
		this.uri = uri;
		this.userAgent = userAgent;
		this.client = client;
		until = SystemClock.elapsedRealtime() + VALID_MS;
	}

	public boolean isValid() {
		return SystemClock.elapsedRealtime() < until;
	}

	/** It plays. */
	public void works() {
		good = client;
	}

	/**
	 * Blocks, for a background thread. {@code refused} is the address its server would not play from, which happens for all of
	 * one app's addresses at a time: the next app is asked. Null for the first try.
	 */
	public static YtDirect of(String videoId, @androidx.annotation.Nullable YtDirect refused) throws IOException {
		if ((refused != null) && (refused.other != null)) return refused.other;
		int from = (refused == null) ? good : (refused.client + 1) % YtStreamResolver.CLIENT_COUNT;
		YtStreamResolver.Result r;
		try {
			r = YtStreamResolver.resolve(videoId, false, 0, from);
		} catch (IOException ex) {
			if (from == 0) throw ex;
			// Those before it, then.
			r = YtStreamResolver.resolve(videoId, false, 0, 0);
		}
		YtStreamResolver.Stream s = (r.audio != null) ? r.audio : r.combined;
		if (s == null) throw new IOException("No sound stream");
		YtDirect d = new YtDirect(Uri.parse(s.url), r.userAgent, r.client);
		if ((r.audio != null) && (r.combined != null)) d.other = new YtDirect(Uri.parse(r.combined.url), r.userAgent, r.client);
		return d;
	}
}
