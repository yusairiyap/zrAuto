package me.aap.fermata.playback;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Intent;
import android.media.AudioManager;
import android.os.SystemClock;
import android.support.v4.media.session.PlaybackStateCompat;

import org.junit.Test;

import java.util.ArrayList;

import me.aap.fermata.FermataApplication;
import me.aap.fermata.util.DiagnosticLog;

/** A Bluetooth speaker comes or goes: what was written for the one before and not heard yet is lost, and the player's clock is behind by that. */
public class AnotherSpeakerTest extends QueueTest {
	private static final int SONG = 30_000;

	private void play(int rate, int ms) {
		r.song(1, rate, 1, ms, 0, 0);
		r.song(2, 44100, 2, 10_000, 0, 0);
		r.gapless(false);
		files = r.folder();
		t = r.queue(files);
		r.cb.playItem(t.get(0), 0);
		r.until("the first song", 60_000, () -> r.cb.isPlaying());
		r.run(2000);
	}

	/** The player's clock is behind what is heard by a little more each time. */
	private void speakerComesAndGoes() {
		for (int i = 0; i < 4; i++) {
			switchOutput();
			r.run(500);
		}
	}

	private static void switchOutput() {
		for (Speaker s : new ArrayList<>(Speaker.all)) s.switchOutput();
	}

	/** A file is read a megabyte (65 seconds of this one) at a time. By a clock that is behind, the next one was asked for too late. */
	@Test
	public void noPausesInTheSong() {
		play(8000, 80_000);
		r.cb.onSeekTo(50_000);
		r.run(2000);
		speakerComesAndGoes();
		long from = SystemClock.uptimeMillis();
		r.run(20_000);
		assertTrue("silent for " + r.longestSilence(from, 0.1f) + " ms: " + r.loudness(from), r.longestSilence(from, 0.1f) < 200);
		assertFalse(DiagnosticLog.dump(), DiagnosticLog.dump().contains("no progress"));
	}

	/** The speaker goes: paused. Play goes on from there and skips nothing. */
	@Test
	public void goesOnWhereItWas() {
		play(44100, SONG);
		speakerComesAndGoes();
		long at = r.position();
		FermataApplication.get().sendBroadcast(new Intent(AudioManager.ACTION_AUDIO_BECOMING_NOISY));
		switchOutput();
		r.run(1000);
		assertEquals(PlaybackStateCompat.STATE_PAUSED, r.cb.getPlaybackState().getState());
		switchOutput();
		long from = SystemClock.uptimeMillis();
		r.cb.onPlay();
		r.until("the next song", SONG, () -> t.get(1).getId().equals(r.playing()) && r.cb.isPlaying());
		// (Loading takes the real time it takes, which is long on the tests' clock: only what was heard counts.)
		long heard = 0;
		for (long[] h : r.heard) if ((h[0] >= from) && (h[1] > 50)) heard += 10;
		long left = SONG - at;
		if (true) throw new AssertionError("TMP heard " + heard + " of " + left + " at " + at + " silent " + r.longestSilence(from, 0.1f) + " " + r.loudness(from));
		assertTrue("heard " + heard + " of " + left, (heard > left - 400) && (heard < left + 700));
	}
}
