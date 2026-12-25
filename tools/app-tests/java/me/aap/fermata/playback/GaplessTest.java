package me.aap.fermata.playback;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.os.SystemClock;

import org.junit.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.ShortBuffer;

/** What is heard from one song to the next. */
public class GaplessTest extends QueueTest {
	@Test
	public void joinedSongsAreOneSound() {
		start(3, true);
		long begin = SystemClock.uptimeMillis() + 1000;
		untilSong(1);
		assertTrue("the clock starts over", r.position() < 200);
		assertTrue("the session's clock too", r.cb.getPlaybackState().getPosition() < 200);
		untilSong(2);
		untilLeft(2000);
		assertEquals("silence between the songs: " + r.loudness(begin), 0, r.longestSilence(begin, 0.95f));
		r.until("the end", LEN, () -> !r.cb.isPlaying());
		assertEquals("sound outputs opened", 1, Speaker.all.size());
		isTone(Speaker.all.get(0).sound(), 3L * LEN * Rig.RATE / 1000);
	}

	@Test
	public void switchedOffSongsFadeAsBefore() {
		start(2, false);
		long begin = SystemClock.uptimeMillis() + 1000;
		untilSong(1);
		r.run(1500);
		long gap = r.longestSilence(begin, 0.05f);
		System.out.println("SILENCE between two songs that are not joined: " + gap + " ms");
		assertTrue("silence of " + gap, (gap > 0) && (gap < 1000));
	}

	@Test
	public void lastSongOfTheQueueStops() {
		start(1, true);
		r.run(LEN + 3000);
		assertFalse(r.cb.isPlaying());
	}

	/** What reached the speaker is the very tone the files were cut from: nothing missing, added or repeated. */
	private static void isTone(byte[] sound, long frames) {
		ShortBuffer s = ByteBuffer.wrap(sound).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer();
		assertEquals("frames", frames, s.remaining() / 2);
		// From 50 ms on: the player eases its very first moments in by itself.
		for (int i = Rig.RATE / 20; i < frames; i++) {
			assertTrue("frame " + i + " of " + frames, Math.abs(s.get(i * 2) - Rig.sample(i)) <= 1);
		}
	}
}
