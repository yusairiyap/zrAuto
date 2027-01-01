package me.aap.fermata.playback;

import static org.robolectric.Shadows.shadowOf;

import android.net.Uri;
import android.os.Looper;
import android.os.SystemClock;

import org.robolectric.Robolectric;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import me.aap.fermata.FermataApplication;
import me.aap.fermata.addon.music.MusicAddon;
import me.aap.fermata.addon.music.MusicQueue;
import me.aap.fermata.addon.music.MusicTrackItem;
import me.aap.fermata.media.lib.DefaultMediaLib;
import me.aap.fermata.media.lib.MediaLib.BrowsableItem;
import me.aap.fermata.media.lib.MediaLib.PlayableItem;
import me.aap.fermata.media.pref.MediaLibPrefs;
import me.aap.fermata.media.pref.MediaPrefs;
import me.aap.fermata.media.service.FermataMediaService;
import me.aap.fermata.media.service.MediaSessionCallback;
import me.aap.fermata.media.service.TestAccess;
import me.aap.utils.async.FutureSupplier;

/** The app's real media service, library, music queue and ExoPlayer engine, with what they send to the speaker recorded. */
final class Rig {
	static final int RATE = 44100;
	final DefaultMediaLib lib;
	final MediaSessionCallback cb;
	final MusicQueue queue;
	/** How loud the speaker was every 10 ms of the app's time: {time, loudness * 1000}. */
	final List<long[]> heard = new ArrayList<>();
	final File dir;

	Rig() {
		me.aap.fermata.ui.activity.MainActivityPrefs.get().applyBooleanPref(me.aap.fermata.ui.activity.MainActivityPrefs.DEBUG_LOG_ENABLED, true);
		FermataMediaService s = Robolectric.setupService(FermataMediaService.class);
		lib = (DefaultMediaLib) s.getLib();
		cb = TestAccess.callback(s);
		queue = new MusicAddon().getQueue(lib);
		// The library's database opens behind the app's start. The first time in a process that is a second or more of real time here
		// (SQLite is loaded), much more on the app's clock, which run() drives far faster (System.nanoTime() follows it too: hence the count).
		FutureSupplier<String> db = lib.getMetadataRetriever().queryId("none");
		int waits = 0;
		for (; !db.isDone(); waits++) {
			if (waits > 6000) throw new AssertionError("The metadata database does not open");
			try {
				Thread.sleep(5);
			} catch (InterruptedException ex) {
				throw new AssertionError(ex);
			}
		}
		db.getOrThrow();
		if (waits > 100) System.out.println("RIG waited for the database: " + waits + " x 5 ms");
		dir = new File(FermataApplication.get().getFilesDir(), "album");
		dir.mkdirs();
		Speaker.all.clear();
		if (!lib.getMediaEngineManager().isExoPlayerSupported()) throw new AssertionError("No ExoPlayer");
		lib.getPrefs().setAudioEnginePref(MediaPrefs.MEDIA_ENG_EXO);
	}

	/** One continuous tone cut into {@code n} files of {@code ms}, as the tracks of a live album are. */
	List<PlayableItem> album(int n, int ms) {
		files(n, ms);
		return folder();
	}

	/** Its files: track1.wav, track2.wav ... in {@link #dir}. */
	void files(int n, int ms) {
		try {
			int frames = (int) ((long) RATE * ms / 1000);
			for (int f = 0; f < n; f++) {
				ByteBuffer b = ByteBuffer.allocate(44 + frames * 4).order(ByteOrder.LITTLE_ENDIAN);
				b.put("RIFF".getBytes()).putInt(36 + frames * 4).put("WAVEfmt ".getBytes()).putInt(16).putShort((short) 1)
						.putShort((short) 2).putInt(RATE).putInt(RATE * 4).putShort((short) 4).putShort((short) 16)
						.put("data".getBytes()).putInt(frames * 4);
				for (int i = 0; i < frames; i++) {
					short v = sample((long) f * frames + i);
					b.putShort(v).putShort(v);
				}
				Files.write(new File(dir, "track" + (f + 1) + ".wav").toPath(), b.array());
			}
		} catch (IOException ex) {
			throw new AssertionError(ex);
		}
	}

	/** track{@code n}.wav: a tone with silence before and after it, as an MP3 or a YouTube download has once decoded. */
	void song(int n, int rate, int ch, int ms, int quietHead, int quietTail) {
		song(n, rate, ch, ms, quietHead, quietTail, 0);
	}

	/** One that dies away in its last {@code fade} ms (before the silence). */
	void song(int n, int rate, int ch, int ms, int quietHead, int quietTail, int fade) {
		// Each its own: two of the same would cancel each other out where they are mixed.
		int tone = 440 + 170 * (n - 1);
		int frames = (int) ((long) rate * ms / 1000), head = rate * quietHead / 1000, tail = rate * quietTail / 1000;
		ByteBuffer b = ByteBuffer.allocate(44 + frames * 2 * ch).order(ByteOrder.LITTLE_ENDIAN);
		b.put("RIFF".getBytes()).putInt(36 + frames * 2 * ch).put("WAVEfmt ".getBytes()).putInt(16).putShort((short) 1)
				.putShort((short) ch).putInt(rate).putInt(rate * 2 * ch).putShort((short) (2 * ch)).putShort((short) 16)
				.put("data".getBytes()).putInt(frames * 2 * ch);
		for (int i = 0; i < frames; i++) {
			// Not a digital zero: what an encoder leaves.
			short v = ((i < head) || (i >= frames - tail)) ? (short) (i % 7 - 3) : (short) (20000 * Math.sin(i * 2 * Math.PI * tone / rate) *
					Math.min(1, (fade == 0) ? 1 : (frames - tail - i) * 1000. / rate / fade));
			for (int c = 0; c < ch; c++) b.putShort(v);
		}
		try {
			Files.write(new File(dir, "track" + n + ".wav").toPath(), b.array());
		} catch (IOException ex) {
			throw new AssertionError(ex);
		}
	}

	/** The files in {@link #dir}, as a folder of the library. */
	List<PlayableItem> folder() {
		BrowsableItem folder = (BrowsableItem) get(((me.aap.fermata.media.lib.MediaLib.Folders) lib.getFolders()).addItem(Uri.fromFile(dir)));
		return get(folder.getPlayableChildren(false));
	}

	static short sample(long frame) {
		return (short) (20000 * Math.sin(frame * 2 * Math.PI * 440 / RATE));
	}

	List<MusicTrackItem> queue(List<PlayableItem> items) {
		List<MusicTrackItem> l = queue.replace(items, 0);
		// A streamed one is played by YouTube's page here: its made-up id is not to be looked up at the real YouTube.
		for (MusicTrackItem t : l) if ((t.getVideoId() == null) || t.isDownloaded()) get(t.prepareSource());
		return new ArrayList<>(l);
	}

	void gapless(boolean on) {
		lib.getPrefs().applyBooleanPref(MediaLibPrefs.GAPLESS, on);
	}

	<T> T get(FutureSupplier<T> f) {
		// What it waits for may be looked up by a thread that works in real time (a stream's address, a folder read).
		long end = System.nanoTime() + 20_000_000_000L;
		while (!f.isDone() && (System.nanoTime() < end)) run(10);
		until("a result", 10, f::isDone);
		return f.getOrThrow();
	}

	/** Lets the app's clock and threads run until {@code c}, at most {@code ms} of the app's time. */
	void until(String what, long ms, BooleanSupplier c) {
		long end = SystemClock.uptimeMillis() + ms;
		while (!c.getAsBoolean()) {
			if (SystemClock.uptimeMillis() > end) throw new AssertionError("Waited " + ms + " ms for " + what + ", state=" + cb.getPlaybackState());
			run(10);
		}
	}

	void run(long ms) {
		for (long i = 0; i < ms; i += 10) {
			shadowOf(Looper.getMainLooper()).idleFor(10, TimeUnit.MILLISECONDS);
			float loud = 0;
			for (Speaker sp : new ArrayList<>(Speaker.all)) loud = Math.max(loud, sp.loudness());
			heard.add(new long[]{SystemClock.uptimeMillis(), Math.round(loud * 1000)});
			// The player's own threads work in real time.
			try {
				Thread.sleep(1);
			} catch (InterruptedException ex) {
				throw new AssertionError(ex);
			}
		}
	}

	/** The longest silence (ms) between {@code from} (the app's time) and now; {@code level}: what counts as silent. */
	long longestSilence(long from, float level) {
		long longest = 0, since = -1;
		for (long[] h : heard) {
			if (h[0] < from) continue;
			if (h[1] > level * 1000) since = -1;
			else if (since < 0) since = h[0];
			if (since >= 0) longest = Math.max(longest, h[0] - since + 10);
		}
		return longest;
	}

	/** The loudness (0 to 1) heard {@code ms} ago, at its highest within 50 ms. */
	float levelAgo(long ms) {
		long at = SystemClock.uptimeMillis() - ms, max = 0;
		for (long[] h : heard) if (Math.abs(h[0] - at) <= 25) max = Math.max(max, h[1]);
		return max / 1000f;
	}

	/** Every change of the loudness since {@code from}, for a failed check. */
	String loudness(long from) {
		StringBuilder b = new StringBuilder();
		long last = -1;
		for (long[] h : heard) {
			if ((h[0] >= from) && (h[1] != last)) b.append(h[0]).append('=').append(last = h[1]).append(' ');
		}
		return b.toString();
	}

	/** The song is so far, by the session's own state. */
	long position() {
		return get(cb.getEngine().getPosition());
	}

	String playing() {
		PlayableItem i = cb.getCurrentItem();
		return (i == null) ? null : i.getId();
	}
}
