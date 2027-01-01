package me.aap.fermata.playback;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.support.v4.media.session.PlaybackStateCompat;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

import java.io.File;
import java.nio.file.Files;
import java.util.List;

import me.aap.fermata.addon.music.MusicPlayer;
import me.aap.fermata.addon.web.yt.YoutubeVideoItem;
import me.aap.fermata.discover.Mood;
import me.aap.fermata.discover.RadioPlayer;
import me.aap.fermata.media.lib.MediaLib.PlayableItem;
import me.aap.fermata.util.NetworkState;
import me.aap.fermata.ytdl.OfflineFallback;
import me.aap.fermata.ytdl.YtDownloads;

/** No connection, with only Android Auto's own media screen there (no window of the app). */
public class NoConnectionTest extends QueueTest {
	private static int ids;
	private Object addresses;

	@Before
	public void setUp() {
		ReflectionHelpers.setStaticField(MusicPlayer.class, "youtube", java.lang.reflect.Proxy.newProxyInstance(getClass().getClassLoader(),
				new Class<?>[]{MusicPlayer.YoutubeHooks.class}, (o, m, args) ->
						(m.getReturnType() == boolean.class) ? (Object) false : (m.getReturnType() == int.class) ? (Object) 0 : null));
		connected(false);
	}

	@After
	public void tearDown() {
		if (addresses != null) me.aap.fermata.ytdl.YtDirectTest.use(addresses);
		connected(true);
		stall(false);
		MusicPlayer.setYoutubeHooks(null);
	}

	private static void connected(boolean on) {
		// (Offline mode by hand: no probe changes it behind the test's back.)
		ReflectionHelpers.setStaticField(NetworkState.class, "forced", !on);
		for (String f : new String[]{"online", "told", "callbackOnline"}) ReflectionHelpers.setStaticField(NetworkState.class, f, on);
		ReflectionHelpers.setStaticField(NetworkState.class, "probeDown", false);
	}

	private static void stall(boolean on) {
		OfflineFallback.prefs().applyBooleanPref(OfflineFallback.ON_STALL, on);
	}

	private PlayableItem song(int n) {
		String id = "nonet" + ++ids;
		if (n > 0) {
			try {
				r.files(n, LEN);
				File f = new File(r.dir, "nn" + n);
				Files.copy(new File(r.dir, "track" + n + ".wav").toPath(), f.toPath());
				assertTrue(YtDownloads.get().importFile(id, id, "Channel", LEN, 0, f));
			} catch (java.io.IOException ex) {
				throw new AssertionError(ex);
			}
		}
		return new YoutubeVideoItem(id, r.queue);
	}

	private int state() {
		return r.cb.getPlaybackState().getState();
	}

	private void playFirst(PlayableItem... l) {
		t = r.queue(List.of(l));
		r.cb.playItem(t.get(0), 0);
		r.until("the first song", 60_000, () -> r.cb.isPlaying());
	}

	@Test
	public void theNextIsNotDownloaded() {
		playFirst(song(1), song(0));
		r.until("the pause at the end", LEN + 1500, () -> state() == PlaybackStateCompat.STATE_PAUSED);
		assertEquals(t.get(0).getId(), r.playing());
		// Still nothing: Play plays the song there is, and it ends the same way.
		r.cb.onPlay();
		r.run(1500);
		assertTrue(r.cb.isPlaying());
		assertTrue("not heard", r.heard.get(r.heard.size() - 1)[1] > 500);
		r.until("the pause at the end", 3 * LEN, () -> state() == PlaybackStateCompat.STATE_PAUSED);
		// Connected again: Play goes on with the next one (which, being made up, YouTube does not have: it waits, paused).
		connected(true);
		r.cb.onPlay();
		assertEquals(PlaybackStateCompat.STATE_CONNECTING, state());
		r.until("the next song asked for", 30_000, () -> t.get(1).equals(r.cb.getResumeItem()) || t.get(1).getId().equals(r.playing()));
	}

	@Test
	public void nextPressedLeavesTheSongPlaying() {
		playFirst(song(1), song(0));
		r.run(1000);
		r.cb.onSkipToNext();
		r.run(4000);
		assertEquals(t.get(0).getId(), r.playing());
		assertTrue(r.cb.isPlaying());
		assertTrue("left muted", r.heard.get(r.heard.size() - 1)[1] > 500);
	}

	@Test
	public void theDownloadedOnesFollowIfThatIsOn() {
		stall(true);
		playFirst(song(1), song(0), song(2));
		String third = t.get(2).getVideoId();
		r.until("the downloaded song", 3 * LEN, () -> r.cb.isPlaying() && (r.cb.getCurrentItem() instanceof me.aap.fermata.addon.music.MusicTrackItem m) &&
				third.equals(m.getVideoId()));
		r.run(1000);
		assertTrue(r.heard.get(r.heard.size() - 1)[1] > 500);
	}

	private void streamThatFails() {
		t = r.queue(List.of(song(0), song(1)));
		// (Refused at once: the real YouTube, asked from a machine with a connection, took longer than the test waits now and then.)
		if (addresses == null) addresses = me.aap.fermata.ytdl.YtDirectTest.use(me.aap.fermata.ytdl.YtDirectTest.source(0, 0, new java.util.ArrayList<>()));
		r.cb.playItem(t.get(0), 5000);
		// Its address is asked for in real time, which the test's clock runs far ahead of: that wait is not part of what is tested.
		r.get(t.get(0).prepareSource());
	}

	@Test
	public void aStreamWaitsPaused() {
		streamThatFails();
		r.until("paused", 120_000, () -> state() == PlaybackStateCompat.STATE_PAUSED);
		r.run(15_000);
		assertEquals(PlaybackStateCompat.STATE_PAUSED, state());
		assertEquals(5000, r.cb.getPlaybackState().getPosition());
	}

	@Test
	public void aStreamGivesWayToTheDownloadedIfThatIsOn() {
		stall(true);
		streamThatFails();
		String second = t.get(1).getVideoId();
		r.until("the downloaded song", 120_000, () -> r.cb.isPlaying() && (r.cb.getCurrentItem() instanceof me.aap.fermata.addon.music.MusicTrackItem m) &&
				second.equals(m.getVideoId()));
	}

	@Test
	public void aStationSaysThereIsNoConnection() {
		assertFalse(RadioPlayer.get().start(r.cb, RadioPlayer.stationOf(Mood.CHILL)));
		assertEquals(PlaybackStateCompat.STATE_ERROR, state());
		assertTrue(r.cb.getPlaybackState().getErrorMessage().length() > 0);
		RadioPlayer.get().startFound(r.cb, "a song");
		assertEquals(PlaybackStateCompat.STATE_ERROR, state());
		// What plays is left alone.
		playFirst(song(1));
		RadioPlayer.get().start(r.cb, RadioPlayer.stationOf(Mood.CHILL));
		r.run(500);
		assertTrue(r.cb.isPlaying());
	}

	/** A station on its way, whose songs take their time. */
	private void loading() {
		ReflectionHelpers.setField(RadioPlayer.get(), "loading", "mood:CHILL");
		ReflectionHelpers.setField(RadioPlayer.get(), "pending", true);
	}

	private static int generation() {
		return ReflectionHelpers.getField(RadioPlayer.get(), "generation");
	}

	@Test
	public void aSlowStationGivesWay() {
		playFirst(song(1), song(2));
		loading();
		int gen = generation();
		// The list going on by itself is nothing the user asked for.
		untilSong(1);
		assertEquals("mood:CHILL", RadioPlayer.get().getLoading());
		// Nor is a pause of YouTube's page.
		r.cb.pausedByPage();
		assertEquals(gen, generation());
		r.cb.playItem(t.get(0), 0);
		assertNull(RadioPlayer.get().getLoading());
		assertTrue(generation() > gen);
		loading();
		r.cb.onPause();
		assertNull(RadioPlayer.get().getLoading());
	}

	@Test
	public void pausedWhileAStationLoadsWithNothingElse() {
		r.cb.showLookingUp();
		loading();
		r.cb.onPause();
		assertEquals(PlaybackStateCompat.STATE_STOPPED, state());
		assertNull(RadioPlayer.get().getLoading());
		// One after the other: the later one is not dropped by the earlier.
		loading();
		ReflectionHelpers.callInstanceMethod(RadioPlayer.get(), "queueReplaced", ClassParameter.from(boolean.class, false));
		assertNull(RadioPlayer.get().getLoading());
	}

	/** Every address of a streamed song is refused, and there is a connection. */
	private void refused(Runnable test) {
		connected(true);
		List<Integer> asked = new java.util.ArrayList<>();
		Object before = me.aap.fermata.ytdl.YtDirectTest.use(me.aap.fermata.ytdl.YtDirectTest.source(0b110000, 0, asked));
		try {
			test.run();
			// Each app once a song, not the same one over and over.
			assertTrue("asked " + asked, asked.size() < 60);
		} finally {
			me.aap.fermata.ytdl.YtDirectTest.use(before);
		}
	}

	@Test
	public void refusedEverywhereSaysToOpenTheApp() {
		refused(() -> {
			PlayableItem s = song(0);
			t = r.queue(List.of(s));
			r.cb.playItem(t.get(0), 0);
			r.until("the message", 40_000, () -> (state() == PlaybackStateCompat.STATE_PAUSED) && (r.cb.getPlaybackState().getErrorMessage() != null));
			assertTrue(r.cb.getPlaybackState().getErrorMessage().toString().contains("Open zrAuto"));
			assertEquals(t.get(0), r.cb.getResumeItem());
			// Its name came with the address.
			assertEquals("Title of " + t.get(0).getVideoId(), t.get(0).getName());
		});
	}

	@Test
	public void aRefusedSongGivesWayToTheNext() {
		refused(() -> {
			t = r.queue(List.of(song(0), song(1)));
			r.cb.playItem(t.get(0), 0);
			r.until("the next song", 40_000, () -> r.cb.isPlaying() && t.get(1).getId().equals(r.playing()));
		});
	}

	@Test
	public void theSongAskedForWaitsNotTheLastTried() {
		refused(() -> {
			t = r.queue(List.of(song(0), song(0), song(0), song(0), song(0)));
			r.cb.playItem(t.get(0), 0);
			r.until("the message", 90_000, () -> (state() == PlaybackStateCompat.STATE_PAUSED) && (r.cb.getPlaybackState().getErrorMessage() != null));
			assertEquals(t.get(0), r.cb.getResumeItem());
		});
	}

	@Test
	public void aVideoOutsideTheQueuePlaysAsMusic() {
		refused(() -> {
			PlayableItem v = song(0);
			r.cb.onPlayFromMediaId(v.getId(), null);
			r.until("the queue", 20_000, () -> (r.cb.getCurrentItem() instanceof me.aap.fermata.addon.music.MusicTrackItem) ||
					(r.cb.getResumeItem() instanceof me.aap.fermata.addon.music.MusicTrackItem));
		});
	}
}
