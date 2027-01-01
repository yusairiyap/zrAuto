package me.aap.fermata.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.PictureInPictureParams;
import android.app.RemoteAction;
import android.content.ComponentName;
import android.content.pm.ActivityInfo;
import android.view.View;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.lang.reflect.Proxy;
import java.util.List;
import java.util.stream.Collectors;

import me.aap.fermata.R;
import me.aap.fermata.addon.music.MusicPlayer;
import me.aap.fermata.addon.music.MusicTrackItem;
import me.aap.fermata.media.engine.MediaEngine;
import me.aap.fermata.media.lib.MediaLib.PlayableItem;
import me.aap.fermata.media.pref.MediaPrefs;
import me.aap.fermata.media.service.MediaSessionCallback;
import me.aap.fermata.ui.activity.MainActivity;
import me.aap.fermata.ui.activity.MainActivityPrefs;
import me.aap.fermata.ui.activity.PipButtons;
import me.aap.fermata.ui.welcome.WelcomeWizard;
import me.aap.utils.async.Completed;
import me.aap.utils.async.FutureSupplier;

/** The picture-in-picture window's buttons, and "play in background": the window goes, the video plays on as music. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "w411dp-h891dp-xhdpi")
public class PipButtonsTest extends ScreenTest {
	/** Android's side of it: how many buttons it shows, which ones, and whether the window was closed. */
	public static class Pip extends MainActivity {
		static Pip it;
		static int most = 3;
		static int closed;
		static List<RemoteAction> buttons;

		@Override
		protected void onCreate(android.os.Bundle b) {
			it = this;
			super.onCreate(b);
		}

		@Override
		public int getMaxNumPictureInPictureActions() {
			return most;
		}

		@Override
		public void setPictureInPictureParams(PictureInPictureParams p) {
			buttons = ReflectionHelpers.getField(p, "mUserActions");
		}

		@Override
		public boolean moveTaskToBack(boolean nonRoot) {
			closed++;
			return true;
		}
	}

	private int paused;
	private int started;

	@After
	public void leave() {
		MusicPlayer.setYoutubeHooks(null);
		MusicPlayer.setYoutubeAudioMode(false);
	}

	private static List<String> titles() {
		return Pip.buttons.stream().map(b -> b.getTitle().toString()).collect(Collectors.toList());
	}

	private static void press(String title) throws Exception {
		for (RemoteAction b : Pip.buttons) {
			if (!b.getTitle().toString().equals(title)) continue;
			b.getActionIntent().send();
			run(100);
			return;
		}
		throw new AssertionError(title + " is not in " + titles());
	}

	private static List<String> shownOf(int most) {
		Pip.most = most;
		PictureInPictureParams.Builder b = new PictureInPictureParams.Builder();
		PipButtons.add(Pip.it, me.aap.fermata.ui.activity.MainActivityDelegate.get(Pip.it), b);
		Pip.it.setPictureInPictureParams(b.build());
		Pip.most = 3;
		return titles();
	}

	@Test
	public void playsOnInTheBackground() throws Exception {
		MainActivityPrefs.get().applyBooleanPref(WelcomeWizard.DONE, true);
		var pm = RuntimeEnvironment.getApplication().getPackageManager();
		ActivityInfo i = new ActivityInfo(pm.getActivityInfo(
				new ComponentName(RuntimeEnvironment.getApplication().getPackageName(), MainActivity.class.getName()), 0));
		i.name = Pip.class.getName();
		shadowOf(pm).addOrUpdateActivity(i);
		open(Pip.class);
		List<MusicTrackItem> t = MusicPlayer.getQueue(a).replace(List.of((PlayableItem) get(a.getLib().getItem("youtube:abcdefghijk"))), 0);
		MediaEngine page = (MediaEngine) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{MediaEngine.class}, (o, m, args) -> {
			switch (m.getName()) {
				case "getId": return MediaPrefs.MEDIA_ENG_YT;
				case "getSource": case "getQueueItem": case "getFavoritableItem": return t.get(0);
				case "canPause": case "requestAudioFocus": return true;
				case "pause": paused++; return null;
				case "start": started++; return null;
				case "hashCode": return 1;
				case "equals": return o == args[0];
				case "getSpeed": return Completed.completed(1f);
				default:
			}
			if (FutureSupplier.class.isAssignableFrom(m.getReturnType())) {
				return m.getGenericReturnType().toString().contains("Long") ? Completed.completed(0L) :
						m.getGenericReturnType().toString().contains("List") ? Completed.completed(List.of()) : Completed.completedNull();
			}
			if (List.class.isAssignableFrom(m.getReturnType())) return List.of();
			Class<?> r = m.getReturnType();
			return (r == boolean.class) ? (Object) false : (r == int.class) ? (Object) 0 : (r == float.class) ? (Object) 0f :
					(r == long.class) ? (Object) 0L : null;
		});
		MusicPlayer.setYoutubeHooks((MusicPlayer.YoutubeHooks) Proxy.newProxyInstance(getClass().getClassLoader(),
				new Class<?>[]{MusicPlayer.YoutubeHooks.class}, (o, m, args) ->
						(m.getReturnType() == boolean.class) ? (Object) false : (m.getReturnType() == int.class) ? (Object) 0 : null));
		a.showFragment(R.id.home_fragment);
		run(300);
		MusicPlayer.setYoutubeAudioMode(false);
		MediaSessionCallback cb = a.getMediaSessionCallback();
		cb.setEngine(page);
		cb.onEngineStarted(page);
		run(100);
		assertTrue(cb.isPlaying());

		// As many as Android shows.
		assertEquals(List.of("Previous", "Pause", "Next", "Play in background"), shownOf(5));
		assertEquals(List.of("Play in background", "Pause", "Next"), shownOf(3));
		assertEquals(List.of("Play in background", "Pause"), shownOf(2));
		assertEquals(List.of("Pause"), shownOf(1));

		// Play and pause follow what it does.
		var cfg = Pip.it.getResources().getConfiguration();
		shownOf(3);
		Pip.it.onPictureInPictureModeChanged(true, cfg);
		press("Pause");
		assertEquals(1, paused);
		assertFalse(cb.isPlaying());
		assertEquals(List.of("Play in background", "Play", "Next"), titles());

		// Paused, it plays on too.
		View root = Pip.it.findViewById(R.id.main_activity);
		int before = started;
		press("Play in background");
		run(300);
		assertTrue(started > before);
		assertTrue(cb.isPlaying());
		assertTrue("still a video", MusicPlayer.isPlayingAsMusic(cb));
		assertEquals(R.id.music_addon, a.getActiveFragment().getFragmentId());
		assertEquals("closed", 1, Pip.closed);
		assertNotNull("the tab shows in the small window", root.getForeground());

		// The window is gone, with its buttons.
		Pip.it.onPictureInPictureModeChanged(false, cfg);
		assertNull(root.getForeground());
		press("Pause");
		assertTrue(cb.isPlaying());
		assertEquals(1, paused);
	}
}
