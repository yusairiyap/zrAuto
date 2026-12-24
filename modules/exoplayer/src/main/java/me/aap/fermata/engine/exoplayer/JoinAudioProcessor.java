package me.aap.fermata.engine.exoplayer;

import androidx.annotation.NonNull;
import androidx.media3.common.C;
import androidx.media3.common.audio.AudioProcessor;
import androidx.media3.common.audio.BaseAudioProcessor;
import androidx.media3.common.util.UnstableApi;

import java.nio.ByteBuffer;
import java.util.Arrays;

/**
 * Gapless playback of songs that are not cut from one recording. ExoPlayer joins two tracks without a pause only when both have
 * the same sample rate and channels: for anything else it plays the first one out and opens a new sound output, which is heard.
 * And most files carry a little silence at either end (what the encoder padded, what the song was mastered with). So, while
 * gapless playback is on, all songs of a run leave here in the format of the first one, and where one song joins the next, the
 * near-silence at the end of the one and the start of the other is left out.
 * <p>
 * Songs of the same format with sound up to their very ends pass through sample for sample. Everything but the setters runs on
 * the player's own thread.
 */
@UnstableApi
final class JoinAudioProcessor extends BaseAudioProcessor {
	/** What counts as silence: about -60 dB. */
	private static final int QUIET = 32;
	private static final int MAX_TAIL_MS = 2000;
	private static final int MAX_HEAD_MS = 1000;
	/** Left of the silence, so that a decay or an attack is not cut hard. */
	private static final int KEEP_TAIL_MS = 10;
	private static final int KEEP_HEAD_MS = 5;

	private volatile boolean on;
	private volatile boolean fresh = true;
	private volatile boolean join;
	private volatile long headMs;
	private AudioFormat run = AudioFormat.NOT_SET;
	// The last input ended with another song to follow: that song's start is trimmed.
	private volatile boolean joining;
	private boolean trimHead;
	private int headFrames;
	private short[] in = new short[0];
	// Quiet samples not passed on yet: the end of the song, if nothing louder follows.
	private short[] held = new short[0];
	private int heldLen;
	private short[] out = new short[0];
	private int outLen;
	private Resampler resampler;

	/** A song that starts by itself: the run of joined songs, and its format, begin with it. */
	void start(boolean gapless) {
		on = gapless;
		fresh = true;
		join = joining = false;
		headMs = 0;
	}

	/** Whether another song follows the one being played without a pause. */
	void setJoin(boolean join) {
		if (join) on = true;
		this.join = join;
	}

	/** Moved to another place in the song: nothing there is a join. */
	void seeked() {
		joining = false;
	}

	/** How much of the start of the song joined last was left out, ms: the player's clock does not know. */
	long getHeadMs() {
		return headMs;
	}

	@NonNull
	@Override
	protected AudioFormat onConfigure(@NonNull AudioFormat f) {
		boolean first = fresh;
		fresh = false;
		if (!on || (f.encoding != C.ENCODING_PCM_16BIT) || (f.channelCount > 2)) {
			run = f;
			return AudioFormat.NOT_SET;
		}
		// Not the format of a poor recording for all that follow it.
		if (first || (run.encoding != C.ENCODING_PCM_16BIT) || (run.channelCount != 2) || (run.sampleRate < 44100)) {
			run = new AudioFormat((f.sampleRate < 44100) ? 48000 : f.sampleRate, 2, C.ENCODING_PCM_16BIT);
		}
		return run;
	}

	@Override
	protected void onFlush(@NonNull StreamMetadata metadata) {
		heldLen = 0;
		trimHead = joining;
		headFrames = 0;
		if (trimHead) headMs = 0;
		if (!isActive() || (inputAudioFormat.sampleRate == outputAudioFormat.sampleRate)) {
			resampler = null;
		} else {
			resampler = new Resampler(inputAudioFormat.sampleRate, outputAudioFormat.sampleRate);
		}
	}

	@Override
	protected void onReset() {
		in = held = out = new short[0];
		heldLen = 0;
		resampler = null;
	}

	@Override
	public void queueInput(@NonNull ByteBuffer b) {
		int ch = inputAudioFormat.channelCount;
		int n = b.remaining() / 2;
		if (n == 0) return;
		if (in.length < n) in = new short[n];
		b.asShortBuffer().get(in, 0, n);
		b.position(b.limit());
		outLen = 0;
		int from = 0;

		if (trimHead) {
			int max = MAX_HEAD_MS * inputAudioFormat.sampleRate / 1000;
			int loud = 0;
			while ((loud < n) && isQuiet(in[loud])) loud++;
			loud /= ch;
			int frames = Math.min(loud, Math.max(0, max - headFrames));
			if (frames < n / ch) {
				trimHead = false;
				frames = Math.max(0, frames - KEEP_HEAD_MS * inputAudioFormat.sampleRate / 1000);
			}
			headFrames += frames;
			headMs = headFrames * 1000L / inputAudioFormat.sampleRate;
			from = frames * ch;
		}
		// Its start is through: a seek or another flush from here on is not a join.
		if (!trimHead) joining = false;

		if (join) {
			int end = n;
			while ((end > from) && isQuiet(in[end - 1])) end--;
			end = Math.min(n, (end + ch - 1) / ch * ch);
			if (end > from) {
				pass(held, 0, heldLen);
				heldLen = 0;
				pass(in, from, end);
			}
			hold(Math.max(from, end), n);
		} else {
			pass(held, 0, heldLen);
			heldLen = 0;
			pass(in, from, n);
		}
		flushOut();
	}

	@Override
	protected void onQueueEndOfStream() {
		outLen = 0;
		joining = join;
		int len = heldLen;
		if (joining) len = Math.min(len, KEEP_TAIL_MS * inputAudioFormat.sampleRate / 1000 * inputAudioFormat.channelCount);
		pass(held, 0, len);
		heldLen = 0;
		if (resampler != null) {
			ensureOut(resampler.maxOut(0));
			outLen += resampler.end(out, outLen);
		}
		flushOut();
	}

	private static boolean isQuiet(short s) {
		return (s <= QUIET) && (s >= -QUIET);
	}

	private void hold(int from, int to) {
		int n = to - from;
		if (n <= 0) return;
		int max = MAX_TAIL_MS * inputAudioFormat.sampleRate / 1000 * inputAudioFormat.channelCount;
		int over = heldLen + n - max;
		if (over > 0) {
			// Longer than what is left out at most: the oldest goes on.
			int old = Math.min(over, heldLen);
			pass(held, 0, old);
			System.arraycopy(held, old, held, 0, heldLen - old);
			heldLen -= old;
			if (over > old) {
				pass(in, from, from + over - old);
				from += over - old;
				n = to - from;
			}
		}
		if (held.length < heldLen + n) held = Arrays.copyOf(held, Math.min(max, Math.max(heldLen + n, held.length * 2)));
		System.arraycopy(in, from, held, heldLen, n);
		heldLen += n;
	}

	/** {@code a[from..to)}, in the input's format, to the output in the run's. */
	private void pass(short[] a, int from, int to) {
		if (to <= from) return;
		int ch = inputAudioFormat.channelCount;
		if (resampler != null) {
			ensureOut(resampler.maxOut((to - from) / ch));
			outLen += resampler.process(a, from, (to - from) / ch, ch, out, outLen);
		} else if (ch == 2) {
			ensureOut(to - from);
			System.arraycopy(a, from, out, outLen, to - from);
			outLen += to - from;
		} else {
			ensureOut(2 * (to - from));
			for (int i = from; i < to; i++) out[outLen++] = out[outLen++] = a[i];
		}
	}

	private void ensureOut(int more) {
		if (out.length < outLen + more) out = Arrays.copyOf(out, Math.max(outLen + more, out.length * 2));
	}

	private void flushOut() {
		if (outLen == 0) return;
		ByteBuffer b = replaceOutputBuffer(outLen * 2);
		b.asShortBuffer().put(out, 0, outLen);
		b.position(0).limit(outLen * 2);
		outLen = 0;
	}

	/** Sample rate conversion of 16-bit sound to stereo, with a windowed sinc filter: {@code to / from = up / down}. */
	static final class Resampler {
		private static final int ZEROS = 24;
		private static final int MAX_PHASES = 1024;
		private final int up;
		private final int down;
		private final int half;
		private final int phases;
		private final float[] coef;
		private float[] buf;
		private int frames;
		// Where the next output frame is: buf's frame half - 1 + at, and phase / up of the way to the one after it.
		private int at;
		private int phase;

		Resampler(int from, int to) {
			int a = from, b = to;
			while (b != 0) {
				int t = a % b;
				a = b;
				b = t;
			}
			up = to / a;
			down = from / a;
			double cut = Math.min(1.0, (double) to / from) * 0.96;
			half = (int) Math.ceil(ZEROS / cut);
			phases = Math.min(up, MAX_PHASES);
			coef = new float[phases * 2 * half];
			double[] c = new double[2 * half];
			for (int p = 0; p < phases; p++) {
				double sum = 0;
				for (int i = 0; i < c.length; i++) {
					double x = i - (half - 1) - (double) p / phases;
					double w = x / half;
					double win = (Math.abs(w) >= 1) ? 0 : 0.42 + 0.5 * Math.cos(Math.PI * w) + 0.08 * Math.cos(2 * Math.PI * w);
					double y = Math.PI * x * cut;
					c[i] = win * ((Math.abs(y) < 1e-9) ? 1 : Math.sin(y) / y);
					sum += c[i];
				}
				for (int i = 0; i < c.length; i++) coef[p * c.length + i] = (float) (c[i] / sum);
			}
			buf = new float[2 * (8192 + 2 * half)];
			frames = half - 1;
		}

		/** Samples that {@code in} more frames can give at most. */
		int maxOut(int in) {
			return 2 * (int) ((long) (in + 2 * half) * up / down + 2);
		}

		int process(short[] a, int off, int n, int ch, short[] out, int o) {
			grow(n);
			for (int i = 0, d = 2 * frames; i < n; i++) {
				buf[d++] = a[off + i * ch];
				buf[d++] = a[off + i * ch + ch - 1];
			}
			frames += n;
			return run(out, o);
		}

		/** What the filter still holds. */
		int end(short[] out, int o) {
			grow(half);
			Arrays.fill(buf, 2 * frames, 2 * (frames + half), 0f);
			frames += half;
			return run(out, o);
		}

		private void grow(int n) {
			if (buf.length < 2 * (frames + n)) buf = Arrays.copyOf(buf, 2 * (frames + n));
		}

		private int run(short[] out, int o) {
			int begin = o, taps = 2 * half;
			while (at + taps <= frames) {
				int k = (int) ((long) phase * phases / up) * taps;
				float l = 0, r = 0;
				for (int i = 0, s = 2 * at; i < taps; i++, k++) {
					l += buf[s++] * coef[k];
					r += buf[s++] * coef[k];
				}
				out[o++] = clip(l);
				out[o++] = clip(r);
				phase += down;
				at += phase / up;
				phase %= up;
			}
			int used = Math.min(at, frames);
			System.arraycopy(buf, 2 * used, buf, 0, 2 * (frames - used));
			frames -= used;
			at -= used;
			return o - begin;
		}

		private static short clip(float f) {
			int v = Math.round(f);
			return (short) Math.max(-32768, Math.min(32767, v));
		}
	}
}
