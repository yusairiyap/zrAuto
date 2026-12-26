package me.aap.fermata.playback;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.os.SystemClock;

import org.junit.Test;

import me.aap.fermata.media.pref.MediaLibPrefs;
import me.aap.fermata.util.DiagnosticLog;

/** A song that was joined to the one before plays on to its end, as one that started by itself does. */
public class AfterTheJoinTest extends QueueTest {

	/**
	 * What was left out at a song's start keeps the player's clock behind: it thinks that much is still loaded. ExoPlayer reads
	 * on in a file only with less than a second left, so with a second left out it never did, and the song froze where what it had
	 * read by then ended (on a tablet, with 998 ms and what its decoder leaves out besides). Here a little more is left out instead.
	 */
	@Test
	public void aJoinedSongPlaysToItsEnd() throws Exception {
		var max = Class.forName("me.aap.fermata.engine.exoplayer.JoinAudioProcessor").getDeclaredField("maxHeadMs");
		max.setAccessible(true);
		max.setInt(null, 1200);
		try {
			play();
		} finally {
			max.setInt(null, 1000);
		}
	}

	private void play() {
		r.song(1, 44100, 2, 20_000, 0, 2500, 2000);
		r.song(2, 44100, 2, 40_000, 1300, 2500, 2000);
		r.song(3, 44100, 2, 10_000, 998, 0);
		r.lib.getPrefs().applyIntPref(MediaLibPrefs.CROSSFADE, 2);
		r.gapless(true);
		files = r.folder();
		t = r.queue(files);
		r.cb.playItem(t.get(0), 0);
		r.until("the first song", 60_000, () -> r.cb.isPlaying());
		r.until("song 2", 60_000, () -> t.get(1).getId().equals(r.playing()));
		long from = SystemClock.uptimeMillis();
		r.run(1000);
		for (int i = 0; i < 30; i++) {
			long p = r.position();
			r.run(1000);
			assertTrue("stuck at " + p + " after " + (SystemClock.uptimeMillis() - from) + "\n" + DiagnosticLog.dump(),
					(r.position() > p + 500) || !t.get(1).getId().equals(r.playing()));
		}
		for (int i = 0; (i < 20) && !t.get(2).getId().equals(r.playing()); i++) {
			long p = r.position();
			r.run(1000);
			assertTrue("stuck near the end, at " + p, (r.position() != p));
		}
		assertEquals(t.get(2).getId(), r.playing());
		assertFalse(DiagnosticLog.dump(), DiagnosticLog.dump().contains("no progress"));
		assertTrue(r.longestSilence(from, 0.1f) < 400);
	}
}
