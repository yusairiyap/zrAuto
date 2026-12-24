package me.aap.fermata.playback;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import android.support.v4.media.session.PlaybackStateCompat;

import org.junit.Test;

import me.aap.fermata.media.pref.PlaybackControlPrefs;

/** Previous from the car, a headset or the screen: to the start of the song first, then to the one before. */
public class PreviousTest extends QueueTest {
	private void startSecond(boolean restarts) {
		r.cb.getPlaybackControlPrefs().applyBooleanPref(PlaybackControlPrefs.PREV_RESTARTS, restarts);
		files = r.album(3, LEN);
		t = r.queue(files);
		r.cb.playItem(t.get(1), 0);
		r.until("the second song", 60_000, () -> r.cb.isPlaying());
	}

	private boolean carHasPrevious() {
		return (r.cb.getPlaybackState().getActions() & PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS) != 0;
	}

	@Test
	public void firstTheStartThenTheSongBefore() {
		startSecond(true);
		r.run(5000);
		r.cb.onSkipToPrevious();
		r.run(500);
		assertEquals(t.get(1).getId(), r.playing());
		assertTrue("at " + r.position(), r.position() < 1500);
		assertTrue(r.cb.isPlaying());
		r.cb.onSkipToPrevious();
		untilSong(0);
	}

	@Test
	public void onlyJustBegun() {
		startSecond(true);
		r.run(1000);
		r.cb.onSkipToPrevious();
		untilSong(0);
	}

	@Test
	public void switchedOff() {
		startSecond(false);
		r.run(5000);
		r.cb.onSkipToPrevious();
		untilSong(0);
		r.run(5000);
		assertFalse("nothing before the first song", carHasPrevious());
		long pos = r.position();
		r.cb.onSkipToPrevious();
		r.run(500);
		assertTrue(r.position() > pos);
	}

	@Test
	public void pausedStaysPaused() {
		startSecond(true);
		r.run(5000);
		r.cb.onPause();
		r.run(1000);
		r.cb.onSkipToPrevious();
		r.run(500);
		assertEquals(t.get(1).getId(), r.playing());
		assertFalse(r.cb.isPlaying());
		assertTrue("at " + r.position(), r.position() < 100);
	}

	@Test
	public void firstSongStartsOver() {
		start(2, false);
		r.cb.getPlaybackControlPrefs().applyBooleanPref(PlaybackControlPrefs.PREV_RESTARTS, true);
		r.run(5000);
		assertTrue("the car's button is dead", carHasPrevious());
		r.cb.onSkipToPrevious();
		r.run(500);
		assertEquals(t.get(0).getId(), r.playing());
		assertTrue("at " + r.position(), r.position() < 1500);
	}

	@Test
	public void swipedBackIsAlwaysTheSongBefore() {
		startSecond(true);
		r.run(5000);
		r.cb.skipToPreviousTrack();
		untilSong(0);
		assertNotEquals(t.get(1).getId(), r.playing());
	}

	@Test
	public void pressedTwiceAtOnce() {
		startSecond(true);
		r.run(5000);
		// Pressed twice at once: a restart and a skip.
		r.cb.onSkipToPrevious();
		r.cb.onSkipToPrevious();
		r.run(3000);
		assertTrue(r.cb.isPlaying());
		assertNotEquals(t.get(2).getId(), r.playing());
	}
}
