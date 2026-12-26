package me.aap.fermata.ytcaptions;

import java.util.ArrayList;
import java.util.List;

/** Lyrics as YouTube would have given them, for the pictures. */
public final class DemoLyrics {
	private DemoLyrics() {
	}

	/** {@code lines} over and over, one every 6 seconds. */
	public static YtCaptions.Result of(int from, String... lines) {
		List<YtCaptions.Cue> l = new ArrayList<>();
		for (int i = 0; i < 40; i++) l.add(new YtCaptions.Cue(from + i * 6000L, from + i * 6000L + 5800, lines[i % lines.length]));
		return new YtCaptions.Result(new YtCaptions.Track("en", "English", false, "", false, null), l);
	}
}
