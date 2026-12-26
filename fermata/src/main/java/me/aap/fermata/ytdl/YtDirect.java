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
	private final long until;

	private YtDirect(Uri uri, String userAgent) {
		this.uri = uri;
		this.userAgent = userAgent;
		until = SystemClock.elapsedRealtime() + VALID_MS;
	}

	public boolean isValid() {
		return SystemClock.elapsedRealtime() < until;
	}

	/** Blocks, for a background thread. */
	public static YtDirect of(String videoId) throws IOException {
		YtStreamResolver.Result r = YtStreamResolver.resolve(videoId, false, 0, 0);
		YtStreamResolver.Stream s = (r.audio != null) ? r.audio : r.combined;
		if (s == null) throw new IOException("No sound stream");
		return new YtDirect(Uri.parse(s.url), r.userAgent);
	}
}
