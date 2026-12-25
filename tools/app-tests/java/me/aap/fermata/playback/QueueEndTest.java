package me.aap.fermata.playback;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.os.SystemClock;

import org.junit.Test;

import java.io.File;
import java.nio.file.Files;

/** Repeat, the sleep timer and a broken file at the end of a song. */
public class QueueEndTest extends QueueTest {
	@Test
	public void repeatOneTurnedOnNearTheEnd() {
		start(2, true);
		untilLeft(4000);
		r.queue.getPrefs().setRepeatItemPref(t.get(0).getId());
		r.run(5000);
		assertEquals(t.get(0).getId(), r.playing());
		assertTrue(r.cb.isPlaying());
		assertTrue(r.position() < 3000);
	}

	@Test
	public void sleepTimerLetsTheSongFinish() {
		start(2, true);
		r.cb.setPlaybackTimer(1, true);
		r.run(2 * LEN);
		assertFalse(r.cb.isPlaying());
		assertEquals(0, r.heard.get(r.heard.size() - 1)[1]);
	}

	@Test
	public void nextFileIsBroken() throws Exception {
		r.gapless(true);
		files = r.album(3, LEN);
		t = r.queue(files);
		Files.write(new File(r.dir, "track2.wav").toPath(), new byte[100]);
		r.cb.playItem(t.get(0), 0);
		r.until("the first song", 60_000, () -> r.cb.isPlaying());
		long begin = SystemClock.uptimeMillis() + 1000;
		untilLeft(300);
		assertEquals("the song before it plays to its end", t.get(0).getId(), r.playing());
		assertEquals(0, r.longestSilence(begin, 0.02f));
		// The broken one is left out, the music goes on.
		untilSong(2);
	}
}
