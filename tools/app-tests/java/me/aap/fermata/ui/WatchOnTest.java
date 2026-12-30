package me.aap.fermata.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.util.List;

import me.aap.fermata.FermataApplication;
import me.aap.fermata.R;
import me.aap.fermata.addon.music.MusicPlayer;
import me.aap.fermata.addon.music.MusicTrackItem;
import me.aap.fermata.media.engine.MediaEngine;
import me.aap.fermata.media.lib.MediaLib.PlayableItem;
import me.aap.fermata.media.pref.MediaPrefs;
import me.aap.fermata.ui.activity.MainActivityPrefs;
import me.aap.fermata.ui.fragment.HomeFragment;
import me.aap.fermata.ui.welcome.WelcomeWizard;
import me.aap.fermata.util.NetworkState;
import me.aap.fermata.ytdl.YtDownloads;
import me.aap.fermata.ytdl.YtOffline;
import me.aap.utils.async.Completed;
import me.aap.utils.async.FutureSupplier;
import me.aap.utils.ui.activity.ActivityDelegate;

/** A YouTube video is watched and the next song is on the phone as sound only: it is watched too, not sent to the Music tab. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "w411dp-h891dp-xhdpi", shadows = WatchOnTest.Tab.class, instrumentedPackages = "me.aap.fermata.ui.fragment")
public class WatchOnTest extends ScreenTest {
	/** YouTube's tab cannot be opened here: Home passes for it once {@link #youtube} is set. */
	@Implements(HomeFragment.class)
	public static class Tab {
		static boolean youtube;

		@Implementation
		public int getFragmentId() {
			return youtube ? R.id.youtube_fragment : R.id.home_fragment;
		}
	}

	// The downloads are kept by the process: no id twice.
	private static int ids;
	private List<MusicTrackItem> t;
	private MediaEngine page;
	private int onPage;

	@Before
	public void setUp() throws Exception {
		MainActivityPrefs.get().applyBooleanPref(WelcomeWizard.DONE, true);
		open();
		String next = String.format("watchonsn%02d", ++ids);
		File f = new File(FermataApplication.get().getFilesDir(), next);
		Files.write(f.toPath(), new byte[1000]);
		assertTrue(YtDownloads.get().importFile(next, "Next", "Channel", 60_000, 0, f));
		t = MusicPlayer.getQueue(a).replace(List.of((PlayableItem) get(a.getLib().getItem("youtube:abcdefghijk")),
				(PlayableItem) get(a.getLib().getItem("youtube:" + next))), 0);
		assertTrue(t.get(1).isAudioOnlyDownload() && t.get(1).isDownloaded());
		page = (MediaEngine) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{MediaEngine.class}, (o, m, args) -> {
			if (m.getName().equals("getId")) return MediaPrefs.MEDIA_ENG_YT;
			if (m.getName().equals("getSource") || m.getName().equals("getQueueItem") || m.getName().equals("getFavoritableItem")) return t.get(onPage);
			if (m.getName().equals("hashCode")) return 1;
			if (m.getName().equals("equals")) return o == args[0];
			if (m.getName().equals("getSpeed")) return Completed.completed(1f);
			if (FutureSupplier.class.isAssignableFrom(m.getReturnType())) return Completed.completed(0L);
			Class<?> r = m.getReturnType();
			return (r == boolean.class) ? (Object) false : (r == int.class) ? (Object) 0 : (r == float.class) ? (Object) 0f :
					(r == long.class) ? (Object) 0L : null;
		});
		MusicPlayer.setYoutubeHooks((MusicPlayer.YoutubeHooks) Proxy.newProxyInstance(getClass().getClassLoader(),
				new Class<?>[]{MusicPlayer.YoutubeHooks.class}, (o, m, args) ->
						(m.getReturnType() == boolean.class) ? (Object) false : (m.getReturnType() == int.class) ? (Object) 0 : null));
		a.showFragment(R.id.home_fragment);
		run(300);
		youtubeTab(true);
		assertEquals(R.id.youtube_fragment, a.getActiveFragment().getFragmentId());
		MusicPlayer.setYoutubeAudioMode(false);
	}

	@After
	public void leave() {
		youtubeTab(false);
		MusicPlayer.setYoutubeHooks(null);
		YtOffline.clearForcedStream();
	}

	private void youtubeTab(boolean on) {
		if (Tab.youtube == on) return;
		Tab.youtube = on;
		ReflectionHelpers.setField(ActivityDelegate.class, a, "activeFragmentId", on ? R.id.youtube_fragment : R.id.home_fragment);
	}

	private static void online(boolean on) {
		// Tests have no internet, which the app may have found out by now.
		for (String f : new String[]{"online", "told"}) ReflectionHelpers.setStaticField(NetworkState.class, f, on);
		ReflectionHelpers.setStaticField(NetworkState.class, "probeDown", false);
	}

	private MediaEngine next(boolean online) {
		online(online);
		try {
			return t.get(1).getMediaEngine(page, a.getMediaSessionCallback());
		} finally {
			// Nothing is to be fetched in a test.
			online(false);
		}
	}

	private void fromTheFile(boolean online) {
		MediaEngine e = next(online);
		assertTrue("streamed", (e == null) || (e.getId() != MediaPrefs.MEDIA_ENG_YT));
		assertFalse(YtOffline.isForcedStream(t.get(1).getVideoId()));
		run(100);
	}

	private void stalls() {
		var cb = a.getMediaSessionCallback();
		onPage = 0;
		cb.setEngine(page);
		cb.onEngineStarted(page);
		me.aap.fermata.ytdl.OfflineFallback.prefs().applyBooleanPref(me.aap.fermata.ytdl.OfflineFallback.ON_STALL, true);
		assertTrue(me.aap.fermata.ytdl.OfflineFallback.onStall(a));
		run(300);
		MediaEngine now = cb.getEngine();
		assertTrue("still the page", (now == null) || (now.getId() != MediaPrefs.MEDIA_ENG_YT));
	}

	/** YouTube stalls and a downloaded song takes over by itself: the tab stays, unless YouTube's own page was what was shown. */
	@Test
	public void aStallDoesNotChangeTheTab() {
		youtubeTab(false);
		a.showFragment(R.id.home_fragment);
		run(300);
		MusicPlayer.setYoutubeAudioMode(true);
		stalls();
		assertEquals("sent to another tab", R.id.home_fragment, a.getActiveFragment().getFragmentId());
	}

	@Test
	public void aStallOnYoutubesPageShowsTheMusicTab() {
		stalls();
		youtubeTab(false);
		assertEquals(R.id.music_addon, a.getActiveFragment().getFragmentId());
	}

	/** On one screen, one after the other: each new one in a process asks the image cache the last one closed. */
	@Test
	public void onlyWhatIsWatchedGoesOnAsVideo() {
		// Offline: nothing to stream.
		fromTheFile(false);
		// Listened to, YouTube's tab in front or not.
		youtubeTab(false);
		a.showFragment(R.id.home_fragment);
		run(300);
		youtubeTab(true);
		MusicPlayer.setYoutubeAudioMode(true);
		fromTheFile(true);
		// Watched.
		youtubeTab(false);
		a.showFragment(R.id.home_fragment);
		run(300);
		youtubeTab(true);
		MusicPlayer.setYoutubeAudioMode(false);
		assertSame("the page did not go on with it", page, next(true));
		assertFalse(MusicPlayer.isYoutubeAudioMode());
		assertTrue(YtOffline.isForcedStream(t.get(1).getVideoId()));
		run(300);
		assertEquals("sent to another tab", R.id.youtube_fragment, a.getActiveFragment().getFragmentId());
		YtOffline.clearForcedStream();
		// Tapped in the Music tab.
		youtubeTab(false);
		a.showFragment(R.id.music_addon);
		run(300);
		MusicPlayer.setYoutubeAudioMode(false);
		assertEquals(R.id.music_addon, a.getActiveFragment().getFragmentId());
		fromTheFile(true);
		// The page is stuck with a song that is on the phone: "Playing the downloaded copy" is the file, not that page again.
		a.showFragment(R.id.home_fragment);
		run(300);
		youtubeTab(true);
		onPage = 1;
		var cb = a.getMediaSessionCallback();
		cb.setEngine(page);
		cb.onEngineStarted(page);
		online(true);
		YtOffline.switchToDownloaded(a, t.get(1), 5000);
		online(false);
		run(200);
		MediaEngine now = cb.getEngine();
		assertTrue("still the page", (now == null) || (now.getId() != MediaPrefs.MEDIA_ENG_YT));
		assertTrue(MusicPlayer.isYoutubeAudioMode());
		assertFalse(YtOffline.isForcedStream(t.get(1).getVideoId()));
	}
}
