package me.aap.fermata.playback;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.os.SystemClock;

import org.junit.Test;

import me.aap.fermata.media.engine.loudness.Loudness;
import me.aap.fermata.media.pref.MediaLibPrefs;
import me.aap.fermata.util.DiagnosticLog;

/** Songs that die away are mixed into the next one; those that don't run straight on (GaplessTest, DifferentSongsTest). */
public class CrossfadeTest extends QueueTest {
	private long begin(int sec) {
		r.lib.getPrefs().applyIntPref(MediaLibPrefs.CROSSFADE, sec);
		r.gapless(true);
		if (files == null) files = r.folder();
		t = r.queue(files);
		r.cb.playItem(t.get(0), 0);
		r.until("the first song", 60_000, () -> r.cb.isPlaying());
		return SystemClock.uptimeMillis() + 1000;
	}

	private void dyingSongs() {
		r.song(1, 44100, 2, LEN, 0, 400, 2000);
		r.song(2, 48000, 2, LEN, 200, 300, 2000);
		r.song(3, 44100, 1, LEN, 0, 0);
	}

	/** The longest time (ms) it was quieter than a third while going through all the songs. */
	private long dip(int sec) {
		long from = begin(sec);
		untilSong(1);
		untilSong(2);
		r.run(3000);
		return r.longestSilence(from, 0.33f);
	}

	@Test
	public void noDipBetweenSongsThatDieAway() {
		dyingSongs();
		long d = dip(2);
		System.out.println("DIP with a crossfade: " + d + " ms");
		assertTrue("quiet for " + d, d <= 100);
		assertEquals("sound outputs", 1, Speaker.all.size());
	}

	@Test
	public void theEndIsHeardUnderTheNextStart() {
		// The next song plays at a quarter: a song that is cut off, not mixed, would show as a drop.
		r.song(1, 44100, 2, LEN, 0, 400, 2000);
		r.song(2, 48000, 2, LEN, 200, 300);
		r.lib.getPrefs().applyBooleanPref(MediaLibPrefs.NORMALIZE, true);
		files = r.folder();
		Loudness.get().put(files.get(0), -14, 0.61f);
		Loudness.get().put(files.get(1), -2, 0.61f);
		long from = begin(2);
		untilSong(1);
		r.run(3000);
		assertEquals(0.264f, r.levelAgo(100), 0.02f);
		float drop = 0;
		for (int i = 10; i < r.heard.size(); i++) {
			if (r.heard.get(i)[0] < from) continue;
			long now = 0, before = 0;
			for (int k = 0; k < 5; k++) {
				now = Math.max(now, r.heard.get(i - k)[1]);
				before = Math.max(before, r.heard.get(i - 5 - k)[1]);
			}
			drop = Math.max(drop, (before - now) / 1000f);
		}
		System.out.println("DROP of the level within 50 ms: " + drop);
		assertTrue("drops by " + drop + ": " + r.loudness(from), drop < 0.15f);
		assertTrue(DiagnosticLog.dump().contains("crossfade=2000ms"));
	}

	@Test
	public void withoutItThereIsOne() {
		dyingSongs();
		long d = dip(0);
		System.out.println("DIP without a crossfade: " + d + " ms");
		assertTrue("quiet for " + d, d > 400);
	}

	@Test
	public void theSongPlaysOnToItsEndWhenTheNextIsTakenAway() {
		dyingSongs();
		begin(2);
		untilLeft(5000);
		// By now the end of song 1 is held back, for a song that does not come.
		r.queue.remove(2);
		r.queue.remove(1);
		long from = SystemClock.uptimeMillis();
		r.run(6500);
		long heard = 0;
		for (long[] h : r.heard) if ((h[0] > from) && (h[1] > 30)) heard = h[0] - from;
		assertTrue("ended after " + heard + ": " + r.loudness(from), heard > 4000);
	}

	@Test
	public void aSeekBackDuringTheMix() {
		dyingSongs();
		begin(2);
		untilSong(1);
		r.run(500);
		r.cb.onSeekTo(4000);
		r.run(1000);
		assertEquals(t.get(1).getId(), r.playing());
		assertTrue("at " + r.position(), Math.abs(r.position() - 5000) < 300);
		assertTrue("level " + r.levelAgo(100), r.levelAgo(100) > 0.95f);
		untilSong(2);
	}

	@Test
	public void aSeekBackJustBeforeTheMix() {
		dyingSongs();
		long from = begin(2);
		untilLeft(3200);
		r.cb.onSeekTo(1000);
		r.run(1000);
		assertEquals(t.get(0).getId(), r.playing());
		untilSong(1);
		r.run(3000);
		long d = r.longestSilence(from, 0.33f);
		// The seek itself is one: a new start of the output.
		assertTrue("quiet for " + d, d <= 300);
	}
}
