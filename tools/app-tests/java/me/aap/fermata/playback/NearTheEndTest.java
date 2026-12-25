package me.aap.fermata.playback;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** The next song waits in the player already, and then something is pressed. */
public class NearTheEndTest extends QueueTest {
	@Test
	public void queueChangedInTheLastSeconds() {
		start(3, true);
		untilLeft(4000);
		assertTrue(r.queue.moveAfter(t.get(0), t.get(2)));
		untilSong(2);
		untilSong(1);
	}

	@Test
	public void skipWhileTheNextIsWaiting() {
		start(3, true);
		untilLeft(3000);
		r.cb.onSkipToNext();
		untilSong(1);
		assertTrue(r.position() < 1500);
		untilSong(2);
		untilLeft(500);
	}

	@Test
	public void pausedNearTheEndAndResumed() {
		start(2, true);
		untilLeft(1500);
		r.cb.onPause();
		r.run(6000);
		assertFalse(r.cb.isPlaying());
		assertEquals(t.get(0).getId(), r.playing());
		r.cb.onPlay();
		untilSong(1);
		r.run(1500);
		assertTrue(r.heard.get(r.heard.size() - 1)[1] > 950);
	}

	@Test
	public void seekBackFromTheEnd() {
		start(2, true);
		untilLeft(1500);
		r.cb.onSeekTo(2000);
		r.run(1000);
		assertEquals(t.get(0).getId(), r.playing());
		assertTrue(r.position() < 4000);
		untilSong(1);
	}
}
