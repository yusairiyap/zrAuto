package me.aap.fermata.playback;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Test;

import me.aap.fermata.media.engine.loudness.Loudness;
import me.aap.fermata.media.pref.MediaLibPrefs;
import me.aap.fermata.media.pref.MediaPrefs;
import me.aap.utils.app.App;

/** "Same volume for all songs": what comes out of the speaker for songs of known loudness. The page's part: tools/page-tests. */
public class SameVolumeTest extends QueueTest {
	private static final float PEAK = 20000f / 32768;
	// The test tone at a gain of 1, as Speaker tells it (it stops at 1).
	private static final float TONE = 20000f / 19000;

	@Before
	public void on() {
		r.lib.getPrefs().applyBooleanPref(MediaLibPrefs.NORMALIZE, true);
		// As installed.
		r.lib.getPrefs().setAudioEnginePref(MediaPrefs.MEDIA_ENG_MP);
	}

	private void begin(boolean gapless, double... lufs) {
		r.lib.getPrefs().applyIntPref(MediaLibPrefs.CROSSFADE, 0);
		r.gapless(gapless);
		files = r.folder();
		for (int i = 0; i < lufs.length; i++) Loudness.get().put(files.get(i), lufs[i], PEAK);
		t = r.queue(files);
		r.cb.playItem(t.get(0), 0);
		r.until("the first song", 60_000, () -> r.cb.isPlaying());
	}

	private void levels(boolean gapless) {
		r.song(1, 44100, 2, LEN, 0, 0);
		r.song(2, 44100, 2, LEN, 0, 0);
		r.song(3, 48000, 1, LEN, 0, 0);
		// 6 dB and 12 dB over the reference, and one at it.
		begin(gapless, -8, -2, -14);
		r.run(2500);
		assertEquals(TONE * 0.501f, r.levelAgo(100), 0.02f);
		untilSong(1);
		r.run(2500);
		assertEquals(TONE * 0.251f, r.levelAgo(100), 0.02f);
		untilSong(2);
		r.run(2500);
		assertEquals(1f, r.levelAgo(100), 0.02f);
	}

	@Test
	public void everySongAtItsOwnGain() {
		levels(false);
	}

	@Test
	public void theGainChangesAtTheJoin() {
		levels(true);
		assertEquals("sound outputs", 1, Speaker.all.size());
	}

	@Test
	public void aSongNotMeasuredYet() {
		// Nothing can be decoded here: it plays carefully first, then, once that is known, as it is.
		r.song(1, 44100, 2, LEN, 0, 0);
		begin(false);
		r.run(4000);
		assertEquals(1f, r.levelAgo(100), 0.02f);
		// Not remembered as if it had been measured: it is tried again another time.
		assertTrue(App.get().getSharedPreferences("song_loudness", 0).getAll().isEmpty());
	}

	@Test
	public void theGain() {
		assertEquals(-6, Loudness.gainDb(-8, 1f), 0.001);
		assertEquals("never clips", 0, Loudness.gainDb(-20, 1f), 0.001);
		assertEquals("up to -1 dB", 3, Loudness.gainDb(-20, (float) Math.pow(10, -4 / 20.)), 0.01);
		assertEquals("not more than 6", 6, Loudness.gainDb(-40, 0.01f), 0.001);
		assertEquals("silence", 0, Loudness.gainDb(Double.NEGATIVE_INFINITY, 0f), 0.001);
		assertTrue(Loudness.gainDb(Double.NaN, 1f) == 0);
	}
}
