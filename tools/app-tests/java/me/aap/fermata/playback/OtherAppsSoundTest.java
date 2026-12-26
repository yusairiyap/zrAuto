package me.aap.fermata.playback;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.media.AudioManager;

import org.junit.Before;
import org.junit.Test;

import me.aap.fermata.FermataApplication;
import me.aap.fermata.media.service.FermataMediaService;

/** Android 17 silences an app that plays off screen and is not in the foreground, where it can't get back to from there. */
public class OtherAppsSoundTest extends QueueTest {

	@Before
	public void notifications() {
		shadowOf((Application) FermataApplication.get()).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS);
	}

	@Test
	public void staysInTheForegroundWhileAnotherAppHasTheSound() {
		start(2, false);
		r.run(500);
		assertTrue(FermataMediaService.isForeground());
		r.cb.onAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT);
		r.run(5000);
		assertFalse(r.cb.isPlaying());
		assertTrue("left the foreground", FermataMediaService.isForeground());
		r.cb.onAudioFocusChange(AudioManager.AUDIOFOCUS_GAIN);
		r.run(1000);
		assertTrue(r.cb.isPlaying());
		assertTrue(r.levelAgo(100) > 0.9f);
		// The user's own pause: not kept, and not undone by another app.
		r.cb.onPause();
		r.run(1000);
		assertFalse(FermataMediaService.isForeground());
		r.cb.onAudioFocusChange(AudioManager.AUDIOFOCUS_GAIN);
		r.run(1000);
		assertFalse(r.cb.isPlaying());
	}

	@Test
	public void aStopLeavesIt() {
		start(2, false);
		r.run(500);
		r.cb.onStop();
		r.run(2500);
		assertFalse(FermataMediaService.isForeground());
	}
}
