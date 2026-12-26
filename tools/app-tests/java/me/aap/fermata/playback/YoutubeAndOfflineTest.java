package me.aap.fermata.playback;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.os.SystemClock;

import org.junit.Test;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import me.aap.fermata.addon.web.yt.YoutubeVideoItem;
import me.aap.fermata.media.engine.MediaEngine;
import me.aap.fermata.media.lib.MediaLib.PlayableItem;
import me.aap.fermata.media.pref.MediaPrefs;
import me.aap.fermata.media.service.MediaSessionCallbackAssistant;
import me.aap.fermata.ui.view.VideoView;
import me.aap.fermata.util.NetworkState;
import me.aap.fermata.ytdl.YtDownloads;
import me.aap.utils.async.Completed;
import me.aap.utils.async.FutureSupplier;

/** Streamed YouTube videos and downloaded ones after each other. YouTube's page is a stand-in here: only what the session asks of it counts. */
public class YoutubeAndOfflineTest extends QueueTest {
	/** YouTube's page: goes on sounding when it is closed, as the real one does, until it is told to give way. */
	private final class Page implements MediaEngine {
		final List<PlayableItem> asked = new ArrayList<>();
		PlayableItem item;
		/** The video behind a stand-in {@link #item}, as the real engine tells it. */
		PlayableItem real;
		boolean sounds;
		int yields;

		void plays(PlayableItem i) {
			item = i;
			sounds = true;
			r.cb.setEngine(this);
			r.cb.onEngineStarted(this);
		}

		@Override
		public int getId() {
			return MediaPrefs.MEDIA_ENG_YT;
		}

		@Override
		public void prepare(PlayableItem source) {
			asked.add(source);
			item = source;
		}

		@Override
		public void yieldToLocal() {
			if (sounds) yields++;
			sounds = false;
		}

		@Override
		public void start() {
		}

		@Override
		public void stop() {
		}

		@Override
		public void pause() {
			sounds = false;
		}

		@Override
		public PlayableItem getSource() {
			return item;
		}

		@Override
		public PlayableItem getQueueItem() {
			return item;
		}

		@Override
		public PlayableItem getFavoritableItem() {
			return (real != null) ? real : item;
		}

		@Override
		public FutureSupplier<Long> getDuration() {
			return Completed.completed((long) LEN);
		}

		@Override
		public FutureSupplier<Long> getPosition() {
			return Completed.completed(0L);
		}

		@Override
		public void setPosition(long position) {
		}

		@Override
		public FutureSupplier<Float> getSpeed() {
			return Completed.completed(1f);
		}

		@Override
		public void setSpeed(float speed) {
		}

		@Override
		public void setVideoView(VideoView view) {
		}

		@Override
		public float getVideoWidth() {
			return 0;
		}

		@Override
		public float getVideoHeight() {
			return 0;
		}

		@Override
		public void close() {
		}
	}

	private final Page page = new Page();
	// The downloads are kept by the process, not by the test: no id twice.
	private static int ids;

	/** A YouTube song, its sound downloaded if {@code n} (its part of the album) is not 0. */
	private PlayableItem song(int n) {
		String id = "video" + ++ids;
		if (n > 0) {
			try {
				r.files(n, LEN);
				File f = new File(r.dir, "dl" + n);
				Files.copy(new File(r.dir, "track" + n + ".wav").toPath(), f.toPath());
				assertTrue(YtDownloads.get().importFile(id, id, "Channel", LEN, 0, f));
			} catch (java.io.IOException ex) {
				throw new AssertionError(ex);
			}
		}
		return new YoutubeVideoItem(id, r.queue);
	}

	@Test
	public void streamedThenDownloaded() {
		t = r.queue(List.of(song(0), song(1)));
		assertFalse(t.get(0).isDownloaded());
		assertTrue(t.get(1).isDownloaded());
		page.plays(t.get(0));
		r.run(500);
		long end = SystemClock.uptimeMillis();
		r.cb.onEngineEnded(page);
		untilSong(1);
		r.run(1500);
		assertFalse("both are heard", page.sounds);
		assertNotSame(page, r.cb.getEngine());
		assertTrue("no sound from the file", r.heard.get(r.heard.size() - 1)[1] > 500);
		long gap = r.longestSilence(end, 0.02f);
		System.out.println("SILENCE streamed to downloaded: " + gap + " ms");
		assertTrue("silence of " + gap, gap < 700);
	}

	private String heart() {
		for (var b : r.cb.getPlaybackState().getCustomActions()) {
			if (b.getAction().contains("favorites")) return b.getAction().substring(b.getAction().lastIndexOf('.') + 1);
		}
		return null;
	}

	/** The car's heart keeps the video, not the page's stand-in for it ("youtube:current", which was in Favorites with no song). */
	@Test
	public void theHeartKeepsTheVideo() {
		var fav = r.cb.getMediaLib().getFavorites();
		PlayableItem real = song(0);
		page.real = real;
		page.plays(new YoutubeVideoItem("current", r.queue));
		r.run(500);
		assertEquals("add", heart());
		r.cb.onCustomAction("me.aap.fermata.action.favorites.add", null);
		r.run(500);
		assertEquals("remove", heart());
		assertTrue(real.isFavoriteItem());
		var l = fav.getUnsortedChildren().peek();
		assertEquals(1, l.size());
		assertEquals("favorite:" + real.getOrigId(), l.get(0).getId());
		// Removed in the app: the car's heart follows.
		fav.removeItem(real);
		r.run(500);
		assertEquals("add", heart());
		assertEquals(0, fav.getUnsortedChildren().peek().size());
	}

	/** One saved by the version that did is left out. */
	@Test
	public void aStandInIsNoFavorite() {
		var yt = new me.aap.fermata.addon.web.yt.YoutubeAddon();
		var lib = (me.aap.fermata.media.lib.DefaultMediaLib) r.cb.getMediaLib();
		org.junit.Assert.assertNull(yt.getItem(lib, "youtube", "youtube:current").peek());
		assertEquals("youtube:dQw4w9WgXcQ", yt.getItem(lib, "youtube", "youtube:dQw4w9WgXcQ").peek().getId());
	}

	@Test
	public void nextFromStreamedToDownloadedAndOn() {
		t = r.queue(List.of(song(0), song(1), song(2)));
		page.plays(t.get(0));
		r.run(500);
		r.cb.onSkipToNext();
		untilSong(1);
		assertEquals("told to give way", 1, page.yields);
		r.run(2000);
		r.cb.onSkipToNext();
		untilSong(2);
		r.run(1500);
		assertTrue(r.heard.get(r.heard.size() - 1)[1] > 500);
	}

	@Test
	public void downloadedSongsAreJoinedToo() {
		r.gapless(true);
		t = r.queue(List.of(song(1), song(2)));
		r.cb.playItem(t.get(0), 0);
		r.until("the first song", 60_000, () -> r.cb.isPlaying());
		long begin = SystemClock.uptimeMillis() + 1000;
		untilSong(1);
		r.run(2000);
		assertEquals(r.loudness(begin), 0, r.longestSilence(begin, 0.5f));
	}

	@Test
	public void aDownloadedSongJoinsALocalOne() {
		r.gapless(true);
		PlayableItem dl = song(1);
		PlayableItem local = r.folder().get(0);
		t = r.queue(List.of(dl, local, song(1)));
		assertTrue(t.get(0).isDownloaded() && !t.get(1).isDownloaded() && t.get(2).isDownloaded());
		r.cb.playItem(t.get(0), 0);
		r.until("the first song", 60_000, () -> r.cb.isPlaying());
		long begin = SystemClock.uptimeMillis() + 1000;
		untilSong(1);
		untilSong(2);
		r.run(2000);
		assertEquals(r.loudness(begin), 0, r.longestSilence(begin, 0.5f));
	}

	/** A streamed video asked for while a file plays, and YouTube's page never gets to play it. */
	private void handOverThatNeverStarts(Runnable ask) {
		List<PlayableItem> handed = new ArrayList<>();
		r.cb.addAssistant(new MediaSessionCallbackAssistant() {
			@Override
			public boolean playExternal(PlayableItem i, long pos) {
				return handed.add(i);
			}

			@Override
			public FutureSupplier<PlayableItem> getNextPlayable(me.aap.fermata.media.lib.MediaLib.Item i) {
				return Completed.completed(new YoutubeVideoItem("streamed001", r.queue));
			}
		}, 0);
		files = r.album(2, 45_000);
		t = r.queue(files);
		r.cb.playItem(t.get(0), 0);
		r.until("the song", 60_000, () -> r.cb.isPlaying());
		MediaEngine eng = r.cb.getEngine();
		r.run(1000);
		// Tests have no internet, which the app may have found out by now: it would not even try.
		for (String f : new String[]{"online", "told"}) ReflectionHelpers.setStaticField(NetworkState.class, f, true);
		ReflectionHelpers.setStaticField(NetworkState.class, "probeDown", false);
		ask.run();
		r.run(6000);
		assertEquals(1, handed.size());
		assertEquals("quiet while the page gets ready", 0, r.heard.get(r.heard.size() - 1)[1]);
		r.run(27_000);
		assertSame(eng, r.cb.getEngine());
		assertTrue("left muted", r.heard.get(r.heard.size() - 1)[1] > 900);
		assertTrue("not said to be playing: " + r.cb.getPlaybackState(), r.cb.isPlaying());
	}

	@Test
	public void nextIsAStreamThatNeverStarts() {
		handOverThatNeverStarts(() -> r.cb.onSkipToNext());
	}

	@Test
	public void tappedStreamThatNeverStarts() {
		handOverThatNeverStarts(() -> r.cb.playItem(new YoutubeVideoItem("streamed001", r.queue), 0));
	}
}
