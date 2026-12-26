package me.aap.fermata.engine.exoplayer;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.media3.common.C;
import androidx.media3.common.audio.AudioProcessor;
import androidx.media3.common.util.UnstableApi;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

import me.aap.fermata.media.engine.stage.FxDsp;
import me.aap.fermata.media.engine.stage.FxParams;
import me.aap.fermata.media.engine.stage.FxSettings;
import me.aap.fermata.media.engine.stage.SoundStage;
import me.aap.fermata.media.engine.stage.StageParams;

/**
 * Runs the sound stage ({@link me.aap.fermata.media.engine.stage.StageDsp}: stereo width,
 * differential surround, 3D position) -- and, for a downloaded YouTube video, the YouTube
 * equalizer's effects ({@link FxDsp}: equalizer, bass, virtualizer, Live Hall) -- on ExoPlayer's
 * audio, in the player's own audio pipeline, so it needs no root and no system effect.
 * Takes 16-bit stereo, which is what the decoders produce here, and lets anything else through
 * untouched. Settings are read from {@link SoundStage} for every block, so changes apply at once;
 * while nothing is switched on the audio is just copied through.
 */
@UnstableApi
final class StageAudioProcessor implements AudioProcessor {
	private AudioFormat format = AudioFormat.NOT_SET;
	private ByteBuffer scratch = EMPTY_BUFFER;
	private ByteBuffer output = EMPTY_BUFFER;
	private boolean inputEnded;
	private FxDsp dsp;
	// Whether the last block went through the effects.
	private boolean processing;
	/** Whether the YouTube equalizer's effects apply to what is playing: only for a downloaded video. */
	private volatile boolean fx;
	/** The same for the song that joins the one playing; null when none does. */
	@Nullable
	private volatile Boolean nextFx;
	private volatile boolean clear;
	// Takes effect with the next flush: what is still to come of the song before is in the old format.
	private AudioFormat pending = AudioFormat.NOT_SET;
	private float[] samples = new float[0];

	// The loudest sample that left here since it was last asked for; -1: none did.
	private volatile int peak = -1;

	/** The loudest sample passed on since the last call; -1 if none went through here. */
	int takePeak() {
		int p = peak;
		peak = -1;
		return p;
	}

	/** The filters start over with the next sound. */
	void clear() {
		clear = true;
	}

	/** The YouTube equalizer's effects on or off for what plays from now on. */
	void setFx(boolean on) {
		fx = on;
	}

	/** Another song starts by itself, with nothing of the last one in the filters. */
	void start(boolean fx) {
		this.fx = fx;
		nextFx = null;
		clear = true;
	}

	void setNextFx(@Nullable Boolean on) {
		nextFx = on;
	}

	@Override
	public long getDurationAfterProcessorApplied(long durationUs) {
		return durationUs;
	}

	@NonNull
	@Override
	public AudioFormat configure(@NonNull AudioFormat inputAudioFormat) {
		if ((inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) || (inputAudioFormat.channelCount != 2)) {
			pending = AudioFormat.NOT_SET;
			return AudioFormat.NOT_SET;
		}

		pending = inputAudioFormat;
		return inputAudioFormat;
	}

	@Override
	public boolean isActive() {
		return pending != AudioFormat.NOT_SET;
	}

	@Override
	public void queueInput(@NonNull ByteBuffer input) {
		int size = input.remaining();
		if (size == 0) return;

		if (scratch.capacity() < size) {
			scratch = ByteBuffer.allocateDirect(size).order(ByteOrder.nativeOrder());
		} else {
			scratch.clear();
		}

		StageParams p = SoundStage.get().getParams();
		FxParams f = fx ? FxSettings.get().getParams() : FxParams.OFF;
		FxDsp dsp = this.dsp;
		if (clear) {
			clear = false;
			if (dsp != null) dsp.reset();
		}

		if ((dsp == null) || (!p.isActive() && !f.isActive())) {
			// Effects just switched off: what the filters and the hall still hold must not come back as
			// a burst when they are switched on again.
			if (processing && (dsp != null)) dsp.reset();
			processing = false;
			scratch.put(input);
		} else {
			processing = true;
			ByteOrder order = input.order();
			input.order(ByteOrder.nativeOrder());
			int frames = size / 4;
			if (samples.length < frames * 2) samples = new float[frames * 2];

			for (int i = 0, n = frames * 2; i < n; i++) {
				samples[i] = input.getShort() / 32768f;
			}

			dsp.process(samples, frames, f, p);
			if ((frames > 0) && (Float.isNaN(samples[2 * frames - 1]) || Float.isNaN(samples[2 * frames - 2]))) {
				// Once in a filter it never leaves it, and what comes out is silence from there on.
				dsp.reset();
				java.util.Arrays.fill(samples, 0, 2 * frames, 0f);
			}

			for (int i = 0, n = frames * 2; i < n; i++) {
				int v = Math.round(samples[i] * 32767f);
				scratch.putShort((short) Math.max(-32768, Math.min(32767, v)));
			}

			input.order(order);
			// A trailing partial frame (never expected) is passed on as it is.
			if (input.hasRemaining()) scratch.put(input);
		}

		scratch.flip();
		int top = Math.max(0, peak);
		for (int i = 0; i + 1 < size; i += 14) top = Math.max(top, Math.abs(scratch.getShort(i)));
		peak = top;
		output = scratch;
	}

	@Override
	public void queueEndOfStream() {
		inputEnded = true;
	}

	@NonNull
	@Override
	public ByteBuffer getOutput() {
		ByteBuffer o = output;
		output = EMPTY_BUFFER;
		return o;
	}

	@Override
	public boolean isEnded() {
		return inputEnded && (output == EMPTY_BUFFER);
	}

	@Override
	public void flush() {
		// The end of one song and the start of the next (not a seek): the filters and the hall go on through it.
		boolean ended = inputEnded;
		boolean goesOn = ended && pending.equals(format);
		output = EMPTY_BUFFER;
		inputEnded = false;
		if (!pending.equals(format)) {
			format = pending;
			dsp = (format == AudioFormat.NOT_SET) ? null : new FxDsp(format.sampleRate);
		} else if (!goesOn && (dsp != null)) {
			dsp.reset();
		}
		Boolean next = nextFx;
		if (ended && (next != null)) {
			fx = next;
			nextFx = null;
		}
	}

	@Override
	public void reset() {
		flush();
		scratch = EMPTY_BUFFER;
		samples = new float[0];
		dsp = null;
		format = pending = AudioFormat.NOT_SET;
	}
}
