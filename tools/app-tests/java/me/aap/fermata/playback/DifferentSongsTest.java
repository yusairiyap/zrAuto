package me.aap.fermata.playback;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.os.SystemClock;

import org.junit.Test;

import me.aap.fermata.media.pref.MediaPrefs;

/** Gapless playback of songs that have nothing to do with each other: other formats, and silence at their ends. */
public class DifferentSongsTest extends QueueTest {
	/** Plays all of the folder's songs; the longest pause heard from the first song to the last. */
	private long pause(int n) {
		r.gapless(true);
		files = r.folder();
		t = r.queue(files);
		r.cb.playItem(t.get(0), 0);
		r.until("the first song", 60_000, () -> r.cb.isPlaying());
		long begin = SystemClock.uptimeMillis() + 1000;
		for (int i = 1; i < n; i++) untilSong(i);
		r.run(3000);
		long p = r.longestSilence(begin, 0.05f);
		System.out.println("PAUSE between songs: " + p + " ms, sound outputs: " + Speaker.all.size());
		return p;
	}

	@Test
	public void otherSampleRatesAndMono() {
		r.song(1, 44100, 2, LEN, 0, 0);
		r.song(2, 48000, 2, LEN, 0, 0);
		r.song(3, 22050, 1, LEN, 0, 0);
		assertEquals(0, pause(3));
		assertEquals("sound outputs opened", 1, Speaker.all.size());
	}

	@Test
	public void silenceAtTheEnds() {
		r.song(1, 44100, 2, LEN, 0, 700);
		r.song(2, 44100, 2, LEN, 300, 50);
		r.song(3, 48000, 2, LEN, 25, 0);
		long p = pause(3);
		assertTrue("a pause of " + p, p <= 20);
	}

	@Test
	public void theUsualPlayerSettings() {
		// As installed: Android's own player is what local files are set to.
		r.lib.getPrefs().setAudioEnginePref(MediaPrefs.MEDIA_ENG_MP);
		r.song(1, 44100, 2, LEN, 0, 0);
		r.song(2, 44100, 2, LEN, 0, 0);
		assertEquals(0, pause(2));
	}

	@Test
	public void theClockFitsWhatIsHeard() {
		r.song(1, 44100, 2, LEN, 0, 0);
		r.song(2, 48000, 2, LEN, 600, 0);
		pause(2);
		// 3 s after its start was heard, the song is 3.6 s in: what was left out counts, or lyrics would be late.
		long pos = r.position();
		assertTrue("at " + pos, (pos > 3450) && (pos < 3850));
		r.cb.onSeekTo(1000);
		r.run(1000);
		assertTrue("after a seek at " + r.position(), Math.abs(r.position() - 2000) < 250);
	}
}
