package me.aap.fermata.discover;

import static org.junit.Assert.assertTrue;

import org.junit.Assume;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

import java.util.List;

import me.aap.fermata.spotify.SpotifyImportModel.Video;
import me.aap.fermata.spotify.YoutubeMusic;

/**
 * Asks YouTube for real, to see what the moods and genres make of what was played. Only with LIVE set to the songs played:
 * {@code <videoId>=<artist>}, comma separated; MOODS to only some of them.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class LiveRadioTest {
	@Test
	public void moods() {
		String live = System.getenv("LIVE");
		Assume.assumeNotNull(live);
		for (String s : live.split(",")) {
			String[] a = s.split("=");
			PlayHistory.get().played(new Song("youtube:" + a[0], a[0], a[1], 0, 0));
			try {
				ReflectionHelpers.callInstanceMethod(RadioPlayer.get(), "setKinds", ClassParameter.from(String.class, a[0]),
						ClassParameter.from(List.class, YoutubeMusic.radio(a[0]).tags));
			} catch (java.io.IOException ex) {
				throw new AssertionError(ex);
			}
		}
		System.out.println("LIVE genres played: " + RadioPlayer.get().genres(true));
		String only = System.getenv("MOODS");
		for (Mood m : Mood.values()) {
			if ((only != null) && !List.of(only.split(",")).contains(m.name())) continue;
			long t = System.nanoTime();
			Object l = ReflectionHelpers.callInstanceMethod(RadioPlayer.get(), "moodStation", ClassParameter.from(Mood.class, m), ClassParameter.from(Taste.class, Taste.ofHistory()));
			YoutubeMusic.Station s = ReflectionHelpers.getField(l, "station");
			System.out.println("LIVE " + m + ' ' + s.videos.size() + " songs in " + (System.nanoTime() - t) / 1000_000 + " ms");
			StringBuilder b = new StringBuilder();
			for (Video v : s.videos.subList(0, Math.min(12, s.videos.size()))) b.append(v.channel).append(": ").append(v.title, 0, Math.min(28, v.title.length())).append(" / ");
			System.out.println("LIVE    " + b);
			assertTrue(m + " has " + s.videos.size(), s.videos.size() >= 5);
		}
	}
}
