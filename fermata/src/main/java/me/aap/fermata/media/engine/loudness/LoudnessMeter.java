package me.aap.fermata.media.engine.loudness;

import java.util.Arrays;

/**
 * How loud a piece of music is as a listener hears it: integrated loudness after ITU-R BS.1770 / EBU R 128 (K-weighting, 400 ms
 * blocks every 100 ms, quiet passages gated out), in LUFS, and its highest sample. The same measure YouTube levels its videos by.
 */
public final class LoudnessMeter {
	private final int channels;
	private final int step;
	// Two filters in a row, {b0, b1, b2, a1, a2} each, and their state per channel.
	private final double[] pre;
	private final double[] rlb;
	private final double[][] z;
	private double sum;
	private int n;
	private double[] energy = new double[4096];
	private int steps;
	private float peak;

	public LoudnessMeter(int rate, int channels) {
		this.channels = channels;
		step = rate / 10;
		z = new double[channels][4];
		double k = Math.tan(Math.PI * 1681.974450955533 / rate), q = 0.7071752369554196;
		double vh = Math.pow(10, 3.999843853973347 / 20), vb = Math.pow(vh, 0.4996667741545416);
		double a0 = 1 + k / q + k * k;
		pre = new double[]{(vh + vb * k / q + k * k) / a0, 2 * (k * k - vh) / a0, (vh - vb * k / q + k * k) / a0,
				2 * (k * k - 1) / a0, (1 - k / q + k * k) / a0};
		k = Math.tan(Math.PI * 38.13547087602444 / rate);
		q = 0.5003270373238773;
		a0 = 1 + k / q + k * k;
		rlb = new double[]{1, -2, 1, 2 * (k * k - 1) / a0, (1 - k / q + k * k) / a0};
	}

	/** {@code frames} frames of interleaved samples, 1 is full scale. */
	public void add(float[] s, int frames) {
		for (int f = 0, i = 0; f < frames; f++) {
			for (int c = 0; c < channels; c++, i++) {
				float x = s[i];
				peak = Math.max(peak, Math.abs(x));
				double[] t = z[c];
				double y = pre[0] * x + t[0];
				t[0] = pre[1] * x - pre[3] * y + t[1];
				t[1] = pre[2] * x - pre[4] * y;
				double w = rlb[0] * y + t[2];
				t[2] = rlb[1] * y - rlb[3] * w + t[3];
				t[3] = rlb[2] * y - rlb[4] * w;
				sum += w * w;
			}
			if (++n == step) {
				if (steps == energy.length) energy = Arrays.copyOf(energy, steps * 2);
				// One channel is played by both speakers.
				energy[steps++] = sum / step * ((channels == 1) ? 2 : 1);
				sum = 0;
				n = 0;
			}
		}
	}

	/** What follows is from elsewhere in the song: no block goes over the cut. */
	public void cut() {
		if (steps == energy.length) energy = Arrays.copyOf(energy, steps * 2);
		energy[steps++] = Double.NaN;
		sum = 0;
		n = 0;
	}

	public float getPeak() {
		return peak;
	}

	/** Integrated loudness, LUFS; negative infinity for silence. */
	public double getLoudness() {
		double all = mean(db(-70));
		if (all <= 0) return Double.NEGATIVE_INFINITY;
		double m = mean(Math.max(db(-70), all / 10));
		return (m <= 0) ? Double.NEGATIVE_INFINITY : 10 * Math.log10(m) - 0.691;
	}

	private static double db(double lufs) {
		return Math.pow(10, (lufs + 0.691) / 10);
	}

	/** The mean energy of the blocks louder than {@code gate}. */
	private double mean(double gate) {
		double s = 0;
		int c = 0;
		for (int i = 3; i < steps; i++) {
			double e = (energy[i - 3] + energy[i - 2] + energy[i - 1] + energy[i]) / 4;
			if (e > gate) {
				s += e;
				c++;
			}
		}
		return (c == 0) ? 0 : s / c;
	}
}
