package me.aap.fermata.media.engine.loudness;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioFormat;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import me.aap.fermata.media.lib.MediaLib.PlayableItem;
import me.aap.fermata.util.DiagnosticLog;
import me.aap.fermata.util.LogCat;
import me.aap.utils.app.App;

/**
 * "Same volume for all songs" for files on the phone: each is measured once (decoded in the background, a second or two for a
 * song), remembered, and played with one gain from its start to its end, so nothing pumps. The reference is YouTube's own, which
 * its page levels streamed videos to (see youtube_fade.js), so a song is as loud streamed as it is downloaded.
 */
public final class Loudness {
	/** YouTube's reference level, LUFS. */
	public static final double REFERENCE = -14;
	/** A quiet song is raised by this much at most (dB), and never so that it clips. */
	public static final double MAX_BOOST = 6;
	/** For the first seconds of a song not measured yet, dB: what today's music needs, so the correction is small. */
	private static final double GUESS = -5;
	/** Longer than this (ms) only parts of it are measured: a film, a mix. */
	private static final long WHOLE_MS = 15 * 60_000L;
	private static final int PARTS = 12;
	private static final long PART_US = 15_000_000L;
	private static final int MAX_KNOWN = 4000;
	private static final Loudness instance = new Loudness();

	private final Handler main = new Handler(Looper.getMainLooper());
	private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
		Thread t = new Thread(() -> {
			Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND);
			r.run();
		}, "loudness");
		t.setDaemon(true);
		return t;
	});
	// Could not be measured: they play as they are. Only until the app starts again, it may have been the moment (a file still being
	// written, no decoder free).
	private final Set<String> failed = ConcurrentHashMap.newKeySet();
	// Being measured, with who waits for it. Main thread only.
	private final Map<String, List<Runnable>> waiting = new HashMap<>();

	private Loudness() {
	}

	public static Loudness get() {
		return instance;
	}

	private static SharedPreferences store() {
		return App.get().getSharedPreferences("song_loudness", Context.MODE_PRIVATE);
	}

	/** The file {@code i} plays from, as it is remembered; null if it is not one on the phone. */
	@Nullable
	private static String keyOf(PlayableItem i) {
		if (i.isStream() || i.isNetResource()) return null;
		Uri u = i.getLocation();
		if ("file".equals(u.getScheme()) && (u.getPath() != null)) return u.getPath() + '|' + new File(u.getPath()).length();
		return "content".equals(u.getScheme()) ? u.toString() : null;
	}

	/**
	 * The factor to play {@code i} with. If it is not known yet that is a guess, {@code i} is measured, and {@code known} is
	 * called on the main thread when it is (asked again, this then gives the real one).
	 */
	public float gainOf(PlayableItem i, @Nullable Runnable known) {
		String key = keyOf(i);
		if (key == null) return 1f;
		String v = store().getString(key, null);
		if (v != null) return parse(v);
		if (failed.contains(key)) return 1f;
		measure(key, i, known);
		return factor(GUESS);
	}

	/** Measures {@code i} ahead of time. */
	public void prefetch(PlayableItem i) {
		gainOf(i, null);
	}

	/** Remembers a measurement: loudness in LUFS and the highest sample (1 is full scale). */
	public void put(PlayableItem i, double lufs, float peak) {
		String key = keyOf(i);
		if (key != null) put(key, lufs, peak);
	}

	private void put(String key, double lufs, float peak) {
		SharedPreferences s = store();
		SharedPreferences.Editor e = s.edit();
		if (s.getAll().size() >= MAX_KNOWN) e.clear();
		e.putString(key, lufs + "|" + peak).apply();
	}

	private static float parse(String v) {
		try {
			int i = v.indexOf('|');
			return factor(gainDb(Double.parseDouble(v.substring(0, i)), Float.parseFloat(v.substring(i + 1))));
		} catch (RuntimeException ex) {
			return 1f;
		}
	}

	/** What brings a song to the reference, dB. */
	public static double gainDb(double lufs, float peak) {
		if (Double.isInfinite(lufs) || Double.isNaN(lufs) || Float.isNaN(peak)) return 0;
		double db = REFERENCE - lufs;
		if (db <= 0) return Math.max(db, -24);
		double room = -1 - 20 * Math.log10(Math.max(peak, 1e-4));
		return Math.max(0, Math.min(MAX_BOOST, Math.min(db, room)));
	}

	private static float factor(double db) {
		return (float) Math.pow(10, db / 20);
	}

	private void measure(String key, PlayableItem i, @Nullable Runnable known) {
		List<Runnable> l = waiting.get(key);
		if (l != null) {
			if (known != null) l.add(known);
			return;
		}
		l = new ArrayList<>(2);
		if (known != null) l.add(known);
		waiting.put(key, l);
		Uri u = i.getLocation();
		worker.execute(() -> {
			long t = SystemClock.elapsedRealtime();
			try {
				LoudnessMeter m = decode(App.get(), u);
				double lufs = m.getLoudness();
				float peak = m.getPeak();
				put(key, lufs, peak);
				DiagnosticLog.log(LogCat.ENGINE, "loudness measured", "file=" + u.getLastPathSegment(), "lufs=" + round(lufs),
						"peak=" + round(20 * Math.log10(Math.max(peak, 1e-4))), "gainDb=" + round(gainDb(lufs, peak)),
						"took=" + (SystemClock.elapsedRealtime() - t) + "ms");
			} catch (Throwable ex) {
				DiagnosticLog.w(LogCat.ENGINE, "loudness not measured", "file=" + u.getLastPathSegment(), ex);
				failed.add(key);
			}
			main.post(() -> {
				List<Runnable> w = waiting.remove(key);
				if (w != null) for (Runnable r : w) r.run();
			});
		});
	}

	private static double round(double d) {
		return (Double.isNaN(d) || Double.isInfinite(d)) ? d : Math.round(d * 10) / 10.0;
	}

	@NonNull
	private static LoudnessMeter decode(Context ctx, Uri u) throws IOException {
		MediaExtractor ex = new MediaExtractor();
		MediaCodec codec = null;
		try {
			ex.setDataSource(ctx, u, null);
			MediaFormat f = null;
			for (int i = 0; (i < ex.getTrackCount()) && (f == null); i++) {
				MediaFormat tf = ex.getTrackFormat(i);
				String mime = tf.getString(MediaFormat.KEY_MIME);
				if ((mime == null) || !mime.startsWith("audio/")) continue;
				ex.selectTrack(i);
				f = tf;
			}
			if (f == null) throw new IOException("No sound in it");
			codec = MediaCodec.createDecoderByType(f.getString(MediaFormat.KEY_MIME));
			codec.configure(f, null, null, 0);
			codec.start();
			long dur = f.containsKey(MediaFormat.KEY_DURATION) ? f.getLong(MediaFormat.KEY_DURATION) : 0;
			Pcm pcm = new Pcm(f);

			if (dur <= WHOLE_MS * 1000) {
				run(ex, codec, pcm, Long.MAX_VALUE);
			} else {
				for (int p = 0; p < PARTS; p++) {
					long at = dur / PARTS * p + dur / PARTS / 2;
					ex.seekTo(at, MediaExtractor.SEEK_TO_CLOSEST_SYNC);
					// Not right after start(): the decoder would lose the set-up data it has just been given.
					if (p > 0) codec.flush();
					if (pcm.meter != null) pcm.meter.cut();
					run(ex, codec, pcm, at + PART_US);
				}
			}
			if (pcm.meter == null) throw new IOException("Nothing decoded");
			return pcm.meter;
		} finally {
			if (codec != null) codec.release();
			ex.release();
		}
	}

	private static void run(MediaExtractor ex, MediaCodec codec, Pcm pcm, long endUs) throws IOException {
		MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
		boolean fed = false;
		long idleSince = SystemClock.elapsedRealtime();

		for (; ; ) {
			if (!fed) {
				int in = codec.dequeueInputBuffer(5000);
				if (in >= 0) {
					int n = ex.readSampleData(codec.getInputBuffer(in), 0);
					if ((n < 0) || (ex.getSampleTime() > endUs)) {
						codec.queueInputBuffer(in, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
						fed = true;
					} else {
						codec.queueInputBuffer(in, 0, n, ex.getSampleTime(), 0);
						ex.advance();
					}
				}
			}
			int out = codec.dequeueOutputBuffer(info, fed ? 10_000 : 0);
			if (out == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
				pcm.format(codec.getOutputFormat());
			} else if (out >= 0) {
				if (info.size > 0) {
					ByteBuffer b = codec.getOutputBuffer(out);
					b.position(info.offset).limit(info.offset + info.size);
					pcm.add(b);
				}
				codec.releaseOutputBuffer(out, false);
				idleSince = SystemClock.elapsedRealtime();
				if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) return;
			} else if (SystemClock.elapsedRealtime() - idleSince > 5000) {
				throw new IOException("The decoder does not answer");
			}
		}
	}

	/** Decoded sound of whatever sample format, to the meter. */
	private static final class Pcm {
		private int rate;
		private int channels;
		private boolean isFloat;
		private float[] buf = new float[0];
		LoudnessMeter meter;

		Pcm(MediaFormat f) {
			format(f);
		}

		void format(MediaFormat f) {
			int r = f.getInteger(MediaFormat.KEY_SAMPLE_RATE), c = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
			isFloat = f.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
					(f.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT);
			if ((r == rate) && (c == channels)) return;
			rate = r;
			channels = c;
			// The container may be wrong about it (AAC with SBR): nothing was decoded by then.
			meter = null;
		}

		void add(ByteBuffer b) {
			if (meter == null) meter = new LoudnessMeter(rate, channels);
			b = b.slice().order(ByteOrder.nativeOrder());
			int n = b.remaining() / (isFloat ? 4 : 2);
			if (buf.length < n) buf = new float[n];
			if (isFloat) b.asFloatBuffer().get(buf, 0, n);
			else for (int i = 0; i < n; i++) buf[i] = b.getShort(2 * i) / 32768f;
			meter.add(buf, n / channels);
		}
	}
}
