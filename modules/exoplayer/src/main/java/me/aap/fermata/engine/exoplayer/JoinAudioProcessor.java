package me.aap.fermata.engine.exoplayer;

import androidx.annotation.NonNull;
import androidx.media3.common.C;
import androidx.media3.common.audio.BaseAudioProcessor;
import androidx.media3.common.util.UnstableApi;

import java.nio.ByteBuffer;
import java.util.Arrays;

/**
 * What makes a queue of songs sound like one: every song at the same loudness ("Same volume for all songs", see
 * {@link me.aap.fermata.media.engine.loudness.Loudness}), and with gapless playback one song running into the next.
 * <p>
 * ExoPlayer joins two tracks without a pause only when both have the same sample rate and channels: for anything else it plays
 * the first one out and opens a new sound output, which is heard.
 * And most files carry a little silence at either end (what the encoder padded, what the song was mastered with). So, while
 * gapless playback is on, all songs of a run leave here in the format of the first one, and where one song joins the next, the
 * near-silence at the end of the one and the start of the other is left out.
 * <p>
 * Most songs also die away, which is a gap to the ear however well they are joined: the last seconds of such a song are held back
 * here and mixed with the first ones of the next (crossfade). A song that is loud to its very end goes straight on: its
 * recording does too (a live album, a mix), or there is no gap to cover.
 * <p>
 * Songs of the same format with sound up to their very ends pass through sample for sample. Everything but the setters runs on
 * the player's own thread.
 */
@UnstableApi
final class JoinAudioProcessor extends BaseAudioProcessor {
	/** What counts as silence: about -60 dB. */
	private static final int QUIET = 32;
	private static final int MAX_TAIL_MS = 2000;
	/** Not final only for a test that makes the player's clock lag as far as a phone's decoder does (AfterTheJoinTest). */
	static int maxHeadMs = 1000;
	/** Left of the silence, so that a decay or an attack is not cut hard. */
	private static final int KEEP_TAIL_MS = 10;
	private static final int KEEP_HEAD_MS = 5;
	/** A song whose last moments (END_MS) are louder than this (about -32 dB) does not die away: no crossfade. */
	private static final double LOUD_END = 820;
	private static final int END_MS = 50;

	private volatile boolean convert;
	private volatile boolean level;
	private volatile boolean fresh = true;
	private volatile boolean join;
	private volatile int crossMs;
	// The gain of the song that comes in here now, and of the one that joins it.
	private volatile float gain = 1f;
	private volatile float nextGain = 1f;
	// The song that joins comes in here already, though the one before it is still heard.
	private volatile boolean crossed;
	private volatile long headMs;
	private volatile long tailMs;
	private volatile long mixedMs;
	private AudioFormat run = AudioFormat.NOT_SET;
	// The song after this one can't be brought to the same format.
	private boolean breaks;
	// The last input ended with another song to follow: that song's start is trimmed.
	private volatile boolean joining;
	private boolean trimHead;
	// Something of the song came in since the last flush.
	private boolean got;
	private int headFrames;
	private float g = 1f;
	private short[] in = new short[0];
	// Samples not passed on yet, held[heldFrom..heldTo): the end of the song, if that is what they turn out to be.
	private short[] held = new short[0];
	private int heldFrom;
	private int heldTo;
	// So many of the last samples were quiet.
	private int quietRun;
	// The end of the last song, in the run's format, to be mixed with what comes, and how far that is.
	private short[] tail = new short[0];
	private int tailLen;
	private int mixed;
	private short[] out = new short[0];
	private int outLen;
	private Resampler resampler;

	// The loudest sample that came in since it was last asked for; -1: none did.
	private volatile int peak = -1;

	/** The loudest sample decoded since the last call; -1 if none went through here. */
	int takePeak() {
		int p = peak;
		peak = -1;
		return p;
	}

	float getGain() {
		return gain;
	}

	/** A song that starts by itself: the run of joined songs, and its format, begin with it. */
	void start(boolean gapless, boolean level, float gain) {
		convert = gapless;
		this.level = level;
		fresh = true;
		join = joining = crossed = false;
		headMs = tailMs = mixedMs = 0;
		this.gain = nextGain = gain;
	}

	/** Another song follows the one being played, without a pause. */
	void join(float gain) {
		convert = true;
		nextGain = gain;
		crossMs = 0;
		join = true;
	}

	/**
	 * The song that follows is open and will come: from now on the end of this one is held back for the mix. Not sooner: with a
	 * file that can't be read, or takes its time, those seconds would be missing when they are to be heard.
	 */
	void crossfade(int ms) {
		crossMs = ms;
	}

	/** No longer; {@code gain}: of the song that is heard, which may be decoded again from here. */
	void cancel(float gain) {
		join = false;
		seeked(gain);
	}

	/** The song that joined is the one heard now. */
	void joined() {
		join = crossed = false;
	}

	/** Moved to another place in the song that is heard: nothing there is a join. */
	void seeked(float gain) {
		joining = crossed = false;
		this.gain = gain;
	}

	/** The gain of the song that is heard has become known. */
	void setGain(float gain) {
		if (!crossed) this.gain = gain;
	}

	/** The gain of the song that joins has become known. */
	void setNextGain(float gain) {
		if (crossed) this.gain = gain;
		else nextGain = gain;
	}

	/** How much of the start of the song joined last was left out, ms: the player's clock does not know. */
	long getHeadMs() {
		return headMs;
	}

	/** The silence left out at the end of the song before it, ms. */
	long getTailMs() {
		return tailMs;
	}

	/** How long the two were mixed, ms. */
	long getMixedMs() {
		return mixedMs;
	}

	@NonNull
	@Override
	protected AudioFormat onConfigure(@NonNull AudioFormat f) {
		AudioFormat was = run;
		boolean first = fresh;
		fresh = false;
		if ((!convert && !level) || (f.encoding != C.ENCODING_PCM_16BIT) || (f.channelCount > 2)) {
			run = f;
			breaks = true;
			return AudioFormat.NOT_SET;
		}
		if (!convert) {
			run = f;
		} else if (first || (run.encoding != C.ENCODING_PCM_16BIT) || (run.channelCount != 2) || (run.sampleRate < 44100)) {
			// Not the format of a poor recording for all that follow it.
			run = new AudioFormat((f.sampleRate < 44100) ? 48000 : f.sampleRate, 2, C.ENCODING_PCM_16BIT);
		}
		breaks = !run.equals(was);
		return run;
	}

	@Override
	protected void onFlush(@NonNull StreamMetadata metadata) {
		breaks = got = false;
		heldFrom = heldTo = quietRun = 0;
		mixed = 0;
		trimHead = joining;
		headFrames = 0;
		if (trimHead) {
			headMs = 0;
			gain = nextGain;
			crossed = true;
		} else {
			tailLen = 0;
		}
		g = gain;
		if (!isActive() || (inputAudioFormat.sampleRate == outputAudioFormat.sampleRate)) {
			resampler = null;
		} else {
			resampler = new Resampler(inputAudioFormat.sampleRate, outputAudioFormat.sampleRate);
		}
	}

	@Override
	protected void onReset() {
		in = held = out = tail = new short[0];
		heldFrom = heldTo = tailLen = 0;
		resampler = null;
	}

	@Override
	public void queueInput(@NonNull ByteBuffer b) {
		int ch = inputAudioFormat.channelCount;
		int n = b.remaining() / 2;
		if (n == 0) return;
		got = true;
		if (in.length < n) in = new short[n];
		b.asShortBuffer().get(in, 0, n);
		b.position(b.limit());
		int top = Math.max(0, peak);
		for (int i = 0; i < n; i += 7) top = Math.max(top, Math.abs(in[i]));
		peak = top;
		outLen = 0;
		int from = 0;

		if (trimHead) {
			int max = ms(maxHeadMs);
			int loud = 0;
			while ((loud < n) && isQuiet(in[loud])) loud++;
			loud /= ch;
			int frames = Math.min(loud, Math.max(0, max - headFrames));
			if (frames < n / ch) {
				trimHead = false;
				frames = Math.max(0, frames - ms(KEEP_HEAD_MS));
			}
			headFrames += frames;
			headMs = headFrames * 1000L / inputAudioFormat.sampleRate;
			from = frames * ch;
		}
		// Its start is through: a seek or another flush from here on is not a join.
		if (!trimHead) joining = false;

		applyGain(from, n, ch);
		hold(from, n);
		release(join ? toKeep() : 0, n - from, ch);
		flushOut();
	}

	/** So many frames are {@code ms}, of the input. */
	private int ms(int ms) {
		return (int) ((long) ms * inputAudioFormat.sampleRate / 1000);
	}

	private void applyGain(int from, int to, int ch) {
		float target = gain;
		if ((g == 1f) && (target == 1f)) return;
		// A gain that becomes known mid-song: there within a second or so.
		float k = 1f / (0.35f * inputAudioFormat.sampleRate);
		for (int i = from; i < to; ) {
			if (g != target) {
				g += (target - g) * k;
				if (Math.abs(target - g) < 0.0005f) g = target;
			}
			for (int c = 0; (c < ch) && (i < to); c++, i++) in[i] = clip(in[i] * g);
		}
	}

	/** The samples that may turn out to be the end of the song: its last seconds, and the silence after them. */
	private int toKeep() {
		int ch = inputAudioFormat.channelCount;
		return Math.min(quietRun, ms(MAX_TAIL_MS) * ch) / ch * ch + ms(crossMs) * ch;
	}

	private void hold(int from, int to) {
		int n = to - from;
		if (n <= 0) return;
		if (heldTo + n > held.length) {
			int len = heldTo - heldFrom;
			short[] a = (held.length < 2 * (len + n)) ? new short[Math.max(2 * (len + n), 16384)] : held;
			System.arraycopy(held, heldFrom, a, 0, len);
			held = a;
			heldFrom = 0;
			heldTo = len;
		}
		System.arraycopy(in, from, held, heldTo, n);
		heldTo += n;
		int quiet = to;
		while ((quiet > from) && isQuiet(in[quiet - 1])) quiet--;
		quietRun = (quiet == from) ? (quietRun + n) : (to - quiet);
	}

	/** Passes on what is held beyond {@code keep} samples; {@code added} came just now. */
	private void release(int keep, int added, int ch) {
		int len = heldTo - heldFrom;
		int n = len - keep;
		// The seconds for a crossfade are put by a little at a time, or nothing would reach the speaker meanwhile.
		if ((n < added / 2) && (len - added < keep - quietRun)) n = added / 2;
		n = Math.min(len, n / ch * ch);
		if (n <= 0) return;
		pass(held, heldFrom, heldFrom + n);
		heldFrom += n;
		if (heldFrom == heldTo) heldFrom = heldTo = 0;
	}

	@Override
	protected void onQueueEndOfStream() {
		if (!got) {
			// The sound output ends and flushes once more before the first sound of the next song: the held end is still for that.
			joining |= join;
			return;
		}
		outLen = 0;
		int ch = inputAudioFormat.channelCount;
		joining = join;
		tailLen = 0;
		int end = heldTo, mix = end;
		if (joining) {
			int cut = Math.max(0, Math.min(quietRun, heldTo - heldFrom) / ch - ms(KEEP_TAIL_MS));
			cut = Math.min(cut, ms(MAX_TAIL_MS));
			end -= cut * ch;
			tailMs = cut * 1000L / inputAudioFormat.sampleRate;
			mix = end;
			if (!breaks && (crossMs > 0) && diesAway(end)) mix = Math.max(heldFrom, end - ms(crossMs) * ch);
		}
		pass(held, heldFrom, mix);
		int mark = outLen;
		pass(held, mix, end);
		if (resampler != null) {
			ensureOut(resampler.maxOut(0));
			outLen += resampler.end(out, outLen);
		}
		if (mix < end) {
			tailLen = outLen - mark;
			if (tail.length < tailLen) tail = new short[tailLen];
			System.arraycopy(out, mark, tail, 0, tailLen);
			outLen = mark;
		}
		if (joining) mixedMs = (tailLen == 0) ? 0 : (tailLen / 2 * 1000L / outputAudioFormat.sampleRate);
		heldFrom = heldTo = quietRun = 0;
		flushOut();
	}

	private boolean diesAway(int end) {
		int from = Math.max(heldFrom, end - (ms(KEEP_TAIL_MS) + ms(END_MS)) * inputAudioFormat.channelCount);
		double sum = 0;
		for (int i = from; i < end; i++) sum += (double) held[i] * held[i];
		return (end > from) && (Math.sqrt(sum / (end - from)) < LOUD_END);
	}

	/** The start of a song over the end of the one before it: both keep the loudness of the whole even. */
	private void mix() {
		if ((tailLen == 0) || (mixed >= tailLen) || (outputAudioFormat.channelCount != 2)) return;
		double step = Math.PI / tailLen;
		for (int i = 0; (i + 1 < outLen) && (mixed + 1 < tailLen); i += 2, mixed += 2) {
			double a = (mixed + 1) * step / 2;
			float up = (float) Math.sin(a), down = (float) Math.cos(a);
			out[i] = clip(out[i] * up + tail[mixed] * down);
			out[i + 1] = clip(out[i + 1] * up + tail[mixed + 1] * down);
		}
	}

	private static short clip(float f) {
		return (short) Math.max(-32768, Math.min(32767, Math.round(f)));
	}

	private static boolean isQuiet(short s) {
		return (s <= QUIET) && (s >= -QUIET);
	}

	/** {@code a[from..to)}, in the input's format, to the output in the run's. */
	private void pass(short[] a, int from, int to) {
		if (to <= from) return;
		int ch = inputAudioFormat.channelCount;
		if (resampler != null) {
			ensureOut(resampler.maxOut((to - from) / ch));
			outLen += resampler.process(a, from, (to - from) / ch, ch, out, outLen);
		} else if (ch == outputAudioFormat.channelCount) {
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
		if (!joining) mix();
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
	}
}
