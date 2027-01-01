package me.aap.fermata.addon.web.yt;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.support.v4.media.session.PlaybackStateCompat;
import android.webkit.ValueCallback;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import me.aap.fermata.FermataApplication;
import me.aap.fermata.R;
import me.aap.fermata.addon.music.MusicPlayer;
import me.aap.fermata.addon.music.MusicTrackItem;
import me.aap.fermata.media.engine.MediaEngine;
import me.aap.fermata.media.lib.MediaLib.PlayableItem;
import me.aap.fermata.media.pref.MediaPrefs;
import me.aap.fermata.media.service.FermataMediaService;
import me.aap.fermata.media.service.MediaSessionCallback;
import me.aap.fermata.ui.activity.MainActivity;
import me.aap.fermata.ui.activity.MainActivityDelegate;
import me.aap.fermata.ui.activity.MainActivityPrefs;
import me.aap.fermata.ui.fragment.MainActivityFragment;
import me.aap.fermata.ui.welcome.WelcomeWizard;
import me.aap.fermata.util.NetworkState;
import me.aap.fermata.ytdl.YtDownloads;
import me.aap.fermata.ytdl.YtOffline;
import me.aap.utils.async.Completed;
import me.aap.utils.async.FutureSupplier;
import me.aap.utils.async.Promise;
import me.aap.utils.ui.activity.ActivityDelegate;

/**
 * A song started in the phone's YouTube page, then Android Auto connects: what is asked for from then on is played by the
 * car's page. And what becomes of a video still on its way when something else is started. YouTube itself can't be opened here: only what the pages are asked for counts.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "w764dp-h480dp-land-hdpi")
public class PhoneToCarTest {
	private static final String ONE = "abcdefghijk";
	private static final String TWO = "bcdefghijkl";

	/** Passes for YouTube's tab, which cannot be opened here. */
	public static class Tab extends MainActivityFragment {
		@Override
		public int getFragmentId() {
			return R.id.youtube_fragment;
		}

		@Override
		public CharSequence getTitle() {
			return "YouTube";
		}
	}

	public static class Car extends MainActivity {
		@Override
		public boolean isCarActivity() {
			return true;
		}
	}

	/** The phone's page, 62 s into its video. */
	private static final class Page extends YoutubeWebView {
		final YoutubeAddon addon = new YoutubeAddon();
		int played;
		int paused;
		int replayed;
		/** What the page says when it is looked into after a pause. */
		String looksLike;
		/** The page's answer when it takes its time. */
		Promise<Long> answers;
		PageState state = PageState.parse("1|0|0|62000|" + ONE);

		Page(Context ctx) {
			super(ctx);
		}

		@Override
		public YoutubeAddon getAddon() {
			return addon;
		}

		@Override
		FutureSupplier<Long> getPosition() {
			return (answers != null) ? answers : Completed.completed(62_000L);
		}

		@Override
		FutureSupplier<PageState> getPageState() {
			return Completed.completed(state);
		}

		@Override
		FutureSupplier<Long> getDuration() {
			return Completed.completed(200_000L);
		}

		@Override
		FutureSupplier<Float> getSpeed() {
			return Completed.completed(1f);
		}

		@Override
		void play() {
			played++;
		}

		@Override
		void pause() {
			paused++;
		}

		@Override
		public void loadUrl(String url) {
		}

		@Override
		void replay() {
			replayed++;
		}

		@Override
		public boolean postDelayed(Runnable r, long ms) {
			// (A view that is not on a screen keeps them until it is.)
			return (looksLike == null) ? super.postDelayed(r, ms) : new Handler(Looper.getMainLooper()).postDelayed(r, ms);
		}

		@Override
		public void evaluateJavascript(String js, ValueCallback<String> done) {
			if (looksLike != null) done.onReceiveValue('"' + looksLike + '"');
			else super.evaluateJavascript(js, done);
		}
	}

	private final List<String> asked = new ArrayList<>();
	private final List<String> shown = new ArrayList<>();
	private ActivityController<MainActivity> phoneCtrl;
	private ActivityController<Car> carCtrl;
	private MainActivityDelegate phone;
	private MainActivityDelegate car;
	private MediaSessionCallback cb;
	private Page page;
	private YoutubeMediaEngine eng;

	private static void run(long ms) {
		for (long i = 0; i < ms; i += 10) {
			try {
				shadowOf(Looper.getMainLooper()).idleFor(10, TimeUnit.MILLISECONDS);
			} catch (IllegalStateException ex) {
				// The songs' covers: the app's connections are kept by the process, their timer ended with the first test's app.
				if (!"CacheMap is closed".equals(ex.getMessage())) throw ex;
			}
			try {
				Thread.sleep(1);
			} catch (InterruptedException ex) {
				throw new AssertionError(ex);
			}
		}
	}

	private static <T> T get(FutureSupplier<T> f) {
		for (int i = 0; (i < 1000) && !f.isDone(); i++) run(10);
		return f.getOrThrow();
	}

	@Before
	public void setUp() throws Exception {
		MainActivityPrefs.get().applyBooleanPref(WelcomeWizard.DONE, true);
		FermataMediaService s = Robolectric.setupService(FermataMediaService.class);
		shadowOf((Application) FermataApplication.get()).setComponentNameAndServiceForBindService(
				new ComponentName(s, FermataMediaService.class),
				s.onBind(new Intent(FermataMediaService.ACTION_MEDIA_SERVICE).putExtra(FermataMediaService.INTENT_ATTR_NOTIF_COLOR, 0)));
		phoneCtrl = Robolectric.buildActivity(MainActivity.class).setup();
		phone = (MainActivityDelegate) get(phoneCtrl.get().getActivityDelegate());
		cb = phone.getMediaSessionCallback();
		online();

		page = new Page(phoneCtrl.get());
		eng = new YoutubeMediaEngine(page, phone);
		MusicPlayer.setYoutubeHooks((MusicPlayer.YoutubeHooks) Proxy.newProxyInstance(getClass().getClassLoader(),
				new Class<?>[]{MusicPlayer.YoutubeHooks.class}, (o, m, args) -> switch (m.getName()) {
					case "play" -> {
						String id = ((MusicTrackItem) args[1]).getVideoId();
						asked.add(((args[0] == car) ? "car " : "phone ") + id + ' ' + MusicPlayer.takeVideoStartPosition(id) / 1000 +
								(MusicPlayer.isYoutubeAudioMode() ? " music" : " video"));
						// (True shows the YouTube tab when its video is watched: there is none here.)
						yield MusicPlayer.isYoutubeAudioMode();
					}
					case "showVideo" -> {
						shown.add((args[0] == car) ? "car" : "phone");
						yield null;
					}
					case "giveWay" -> {
						eng.yieldToLocal();
						yield null;
					}
					case "isLeftOnPhone" -> (args[0] == eng) && eng.isLeftOnPhone();
					case "moveToCar" -> (args[0] == eng) && eng.moveToCar("test");
					default -> (m.getReturnType() == boolean.class) ? (Object) false : (m.getReturnType() == int.class) ? (Object) 0 : null;
				}));

		List<MusicTrackItem> q = MusicPlayer.getQueue(phone).replace(List.of(
				(PlayableItem) get(phone.getLib().getItem("youtube:" + ONE)), (PlayableItem) get(phone.getLib().getItem("youtube:" + TWO))), 0);
		MusicPlayer.setYoutubeAudioMode(true);
		page.addon.setQueueItem(q.get(0));
		pagePlays();
		assertSame(eng, cb.getEngine());
		assertTrue("not playing: " + cb.getPlaybackState(), cb.isPlaying());
		assertEquals("silenced with no car there", 0, page.paused);
	}

	@After
	public void tearDown() {
		YtOffline.clearForcedStream();
		ReflectionHelpers.setStaticField(MainActivityDelegate.class, "carActivityActive", false);
		MusicPlayer.setYoutubeHooks(null);
		MusicPlayer.setYoutubeAudioMode(false);
		// (Not destroyed: with the last screen gone the app closes what the next test needs.)
		if (carCtrl != null) carCtrl.get().finish();
		phoneCtrl.get().finish();
	}

	/** What the page reports when its video starts or goes on. */
	private void pagePlays() {
		eng.playing(ONE + "|0|Song|Channel|blob:1");
		run(100);
	}

	private void carConnects() throws Exception {
		var pm = RuntimeEnvironment.getApplication().getPackageManager();
		ActivityInfo i = new ActivityInfo(pm.getActivityInfo(
				new ComponentName(RuntimeEnvironment.getApplication().getPackageName(), MainActivity.class.getName()), 0));
		i.name = Car.class.getName();
		shadowOf(pm).addOrUpdateActivity(i);
		phoneCtrl.pause().stop();
		carCtrl = Robolectric.buildActivity(Car.class).setup();
		car = (MainActivityDelegate) get(carCtrl.get().getActivityDelegate());
		run(300);
		assertNotSame(phone, car);
		assertTrue(phone.isPlaybackOnCar());
		assertSame("the car only connected", eng, cb.getEngine());
		assertTrue(cb.isPlaying());
	}

	/** Home's "Switch to video" on the car: its video there, from where the song is; the phone's page showed nothing and stopped. */
	@Test
	public void switchToVideo() throws Exception {
		carConnects();
		MusicPlayer.watchCurrent(car);
		run(300);
		assertEquals(List.of("car " + ONE + " 62 video"), asked);
		assertTrue("the car's own page, which has another video", shown.isEmpty());
		assertTrue("the phone's page plays on", page.paused > 0);
		assertNotSame(eng, cb.getEngine());
		// It picks up again by itself: silent, and nobody asks twice.
		int p = page.paused;
		pagePlays();
		assertTrue(page.paused > p);
		assertEquals(List.of("car " + ONE + " 62 video"), asked);
		assertNotSame(eng, cb.getEngine());
	}

	/** Every Play after that was heard for half a second. */
	@Test
	public void pauseThenPlay() throws Exception {
		carConnects();
		cb.onPause();
		eng.paused();
		run(100);
		assertFalse(cb.isPlaying());
		assertTrue(asked.isEmpty());
		int p = page.played;
		cb.onPlay();
		run(300);
		assertEquals(List.of("car " + ONE + " 62 music"), asked);
		assertEquals("the phone's page asked to play", p, page.played);
	}

	/** The page reports 'playing' again after it buffered: it was paused for good. */
	@Test
	public void goesOnAfterBuffering() throws Exception {
		carConnects();
		pagePlays();
		run(300);
		assertEquals(List.of("car " + ONE + " 62 music"), asked);
	}

	@Test
	public void next() throws Exception {
		carConnects();
		cb.onSkipToNext();
		run(1000);
		assertEquals(List.of("car " + TWO + " 0 music"), asked);
		assertTrue("the phone's page plays on", page.paused > 0);
	}

	/** Paused in the car, and the hidden page starts by itself: quiet, as before. */
	@Test
	public void staysPaused() throws Exception {
		carConnects();
		cb.onPause();
		eng.paused();
		run(100);
		int p = page.paused;
		pagePlays();
		assertTrue(page.paused > p);
		assertTrue(asked.isEmpty());
		assertFalse(cb.isPlaying());
	}

	/** The page's Next was asked for, 16 s ago: it is on its way, behind an ad. */
	private void nextBehindAnAd() {
		page.addon.setQueueItem(null);
		cb.onSkipToNext();
		run(500);
		assertFalse("on its way: " + cb.getPlaybackState(), cb.isPlaying());
		eng.adShowing();
		ReflectionHelpers.setField(eng, "switchStartedAt", SystemClock.elapsedRealtime() - 16_000);
	}

	private static MediaEngine player() {
		return (MediaEngine) Proxy.newProxyInstance(PhoneToCarTest.class.getClassLoader(), new Class<?>[]{MediaEngine.class}, (o, m, args) -> {
			if (m.getName().equals("getId")) return MediaPrefs.MEDIA_ENG_EXO;
			if (m.getName().equals("getPosition")) return Completed.completed(4000L);
			if (m.getName().equals("getDuration")) return Completed.completed(200_000L);
			if (m.getName().equals("getSpeed")) return Completed.completed(1f);
			if (m.getName().equals("hashCode")) return 1;
			if (m.getName().equals("equals")) return o == args[0];
			if (FutureSupplier.class.isAssignableFrom(m.getReturnType())) return Completed.completedNull();
			Class<?> r = m.getReturnType();
			return (r == boolean.class) ? (Object) false : (r == int.class) ? (Object) 0 : (r == float.class) ? (Object) 0f :
					(r == long.class) ? (Object) 0L : null;
		});
	}

	/** A song was started meanwhile: the video that comes up after its ad doesn't cut into it. */
	@Test
	public void theVideoOnItsWayGivesWay() {
		nextBehindAnAd();
		// As the session does it for a song from the phone.
		MediaEngine song = player();
		cb.setEngine(song);
		eng.yieldToLocal();
		int p = page.paused;
		eng.adEnded();
		eng.playing(TWO + "|0|Another|Channel|blob:2");
		run(100);
		assertSame("cut into the song", song, cb.getEngine());
		assertTrue(page.paused > p);
	}

	/** The same for a queue's video that the page was only just asked for. */
	@Test
	public void aStartGivesWay() {
		MusicTrackItem two = MusicPlayer.getQueue(phone).getPlayOrder().get(1);
		cb.setEngine(null);
		cb.playItem(two, 0);
		run(300);
		MediaEngine start = cb.getEngine();
		assertNotSame(eng, start);
		assertEquals(1, asked.size());
		page.addon.setPendingVideoId(TWO);
		MediaEngine song = player();
		cb.setEngine(song);
		start.yieldToLocal();
		eng.playing(TWO + "|0|Another|Channel|blob:2");
		run(100);
		assertSame("cut into the song", song, cb.getEngine());
	}

	/** Paused in a long ad (the tab was left): not said to be paused, and played on. */
	@Test
	public void aPauseInTheAd() {
		nextBehindAnAd();
		int p = page.played;
		page.state = YoutubeWebView.PageState.parse("1|1|0|25900|" + ONE);
		eng.paused();
		run(100);
		assertNotEquals(PlaybackStateCompat.STATE_PAUSED, cb.getPlaybackState().getState());
		run(2000);
		assertEquals(p + 1, page.played);
		// The user's own pause stays.
		cb.onPause();
		eng.paused();
		run(2000);
		assertEquals(p + 1, page.played);
		assertEquals(PlaybackStateCompat.STATE_PAUSED, cb.getPlaybackState().getState());
	}

	private static void online() {
		// Tests have no internet, which the app may have found out by now.
		for (String f : new String[]{"online", "told"}) ReflectionHelpers.setStaticField(NetworkState.class, f, true);
		ReflectionHelpers.setStaticField(NetworkState.class, "probeDown", false);
	}

	/** The page goes on with a video that the app did not choose. */
	private void pageGoesOnWith(String id) {
		online();
		eng.playing(id + "|0|Next|Channel|blob:" + id);
	}

	private void showYoutubeTab() {
		phone.getSupportFragmentManager().beginTransaction().add(new Tab(), "youtube").commitNow();
		ReflectionHelpers.setField(ActivityDelegate.class, phone, "activeFragmentId", R.id.youtube_fragment);
		assertEquals(R.id.youtube_fragment, phone.getActiveFragment().getFragmentId());
	}

	/** On the phone as sound only. */
	private static void downloaded(String id) throws Exception {
		File f = new File(FermataApplication.get().getFilesDir(), id);
		Files.write(f.toPath(), new byte[1000]);
		assertTrue(YtDownloads.get().importFile(id, "Next", "Channel", 60_000, 0, f));
		assertTrue(YtOffline.useLocal(id));
	}

	private void watched(String id, int paused) {
		run(300);
		assertSame("left the page", eng, cb.getEngine());
		assertTrue(cb.isPlaying());
		assertEquals("the page was stopped", paused, page.paused);
		assertTrue(YtOffline.isForcedStream(id));
		assertFalse(MusicPlayer.isYoutubeAudioMode());
		assertEquals("sent to another tab", R.id.youtube_fragment, phone.getActiveFragment().getFragmentId());
	}

	/** Watching a video of YouTube's own list, whose next ones are on the phone as sound only: they are watched too. */
	@Test
	public void whatThePageGoesOnWithIsWatched() throws Exception {
		downloaded("pagenext001");
		downloaded("pagenext002");
		page.addon.setQueueItem(null);
		MusicPlayer.setYoutubeAudioMode(false);
		phone.showFragment(R.id.home_fragment);
		run(300);
		showYoutubeTab();
		pagePlays();
		// Next.
		cb.onSkipToNext();
		run(500);
		int p = page.paused;
		pageGoesOnWith("pagenext001");
		watched("pagenext001", p);
		// It says so again after buffering.
		pageGoesOnWith("pagenext001");
		watched("pagenext001", p);
		// YouTube's autoplay.
		pageGoesOnWith("pagenext002");
		watched("pagenext002", p);
		// Listened to from here on: the file, not the page's stream.
		MusicPlayer.playCurrentAsMusic(phone);
		run(100);
		assertNotSame("still the page", eng, cb.getEngine());
		assertTrue(page.paused > p);
		assertFalse(YtOffline.isForcedStream("pagenext002"));
		assertEquals("youtube:pagenext002", MusicPlayer.getQueue(phone).getPlayOrder().get(0).getSourceId());
	}

	/** Listening, from Home: the file, and Home stays. */
	@Test
	public void whatThePageGoesOnWithIsHeard() throws Exception {
		downloaded("pagenext003");
		page.addon.setQueueItem(null);
		phone.showFragment(R.id.home_fragment);
		run(300);
		assertEquals(R.id.home_fragment, phone.getActiveFragmentId());
		int p = page.paused;
		pageGoesOnWith("pagenext003");
		run(100);
		assertNotSame("still the page", eng, cb.getEngine());
		assertTrue(page.paused > p);
		assertTrue(MusicPlayer.isYoutubeAudioMode());
		assertEquals("sent to another tab", R.id.home_fragment, phone.getActiveFragmentId());
	}

	private void repeatTheSong() {
		MusicTrackItem t = MusicPlayer.getQueue(phone).getPlayOrder().get(0);
		t.getParent().getPrefs().setRepeatItemPref(t.getId());
		// A pause right after the start is the page's own trouble, played over: told by the real time.
		run(6000);
		ReflectionHelpers.setField(eng, "lastActivePlayTime", 0L);
	}

	/** Picture-in-picture starts: the page pauses and plays on at once, before it said where it paused. */
	@Test
	public void aPauseThePagePlaysOverIsNone() {
		ReflectionHelpers.setField(eng, "lastActivePlayTime", 0L);
		page.answers = new Promise<>();
		eng.paused();
		eng.playing(ONE + "|0|Song|Channel|blob:1");
		page.answers.complete(62_000L);
		run(300);
		assertTrue("paused, and it plays: " + cb.getPlaybackState(), cb.isPlaying());
		// One that holds.
		ReflectionHelpers.setField(eng, "lastActivePlayTime", 0L);
		page.answers = new Promise<>();
		eng.paused();
		page.answers.complete(62_000L);
		run(300);
		assertFalse(cb.isPlaying());
	}

	/** The user's own pause holds, whatever the page says meanwhile. */
	@Test
	public void thePauseAskedForHolds() {
		page.answers = new Promise<>();
		cb.onPause();
		eng.playing(ONE + "|0|Song|Channel|blob:1");
		eng.paused();
		page.answers.complete(62_000L);
		run(300);
		assertFalse(cb.isPlaying());
	}

	/** The song on repeat: it pauses at its end, ends and is played again. The look at that pause, half a second later, is not one more end. */
	@Test
	public void onRepeatItBeginsOnce() {
		repeatTheSong();
		page.looksLike = "1|0|0|0|0.1|205|1|1|0";
		eng.paused();
		eng.ended();
		run(50);
		assertEquals(1, page.replayed);
		pagePlays();
		eng.contentPlaying();
		assertSame(eng, cb.getEngine());
		run(3000);
		assertEquals("begun again", 1, page.replayed);
		assertTrue(cb.isPlaying());
	}

	/** One that stopped with no end told is taken for over, as before. */
	@Test
	public void aStopAtTheEndIsAnEnd() {
		repeatTheSong();
		page.looksLike = "2|0|0|1|0.0|205|1|1|0";
		eng.paused();
		run(1000);
		assertEquals(1, page.replayed);
	}

	/** Without a car the video is the page's own, as ever. */
	@Test
	public void withoutACar() {
		MusicPlayer.watchCurrent(phone);
		run(300);
		assertEquals(List.of("phone"), shown);
		assertTrue(asked.isEmpty());
		assertSame(eng, cb.getEngine());
		assertEquals(0, page.paused);
	}
}
