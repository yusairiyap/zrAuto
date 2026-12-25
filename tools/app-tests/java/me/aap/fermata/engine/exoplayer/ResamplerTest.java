package me.aap.fermata.engine.exoplayer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** The sample rate conversion of joined songs: what comes out against the same tone made at the new rate. */
public class ResamplerTest {
	/** Signal to error, dB, of a tone of {@code hz} fed in uneven pieces. */
	private static double quality(int from, int to, double hz) {
		int n = from;
		short[] a = new short[2 * n];
		for (int i = 0; i < n; i++) {
			a[2 * i] = (short) Math.round(20000 * Math.sin(2 * Math.PI * hz * i / from));
			a[2 * i + 1] = (short) -a[2 * i];
		}
		JoinAudioProcessor.Resampler r = new JoinAudioProcessor.Resampler(from, to);
		short[] out = new short[4 * to + 10_000];
		int len = 0;
		for (int off = 0, step = 1; off < n; off += step, step = Math.min(n - off, step * 3 % 5000 + 1)) {
			assertTrue(r.maxOut(step) >= 0);
			int got = r.process(a, 2 * off, step, 2, out, len);
			assertTrue(got <= r.maxOut(step));
			len += got;
			if (off + step >= n) break;
		}
		len += r.end(out, len);
		assertEquals("frames", to, len / 2, 2);
		double sig = 0, err = 0;
		for (int i = to / 10; i < to * 9 / 10; i++) {
			double want = 20000 * Math.sin(2 * Math.PI * hz * i / to);
			sig += want * want;
			err += Math.pow(out[2 * i] - want, 2) + Math.pow(out[2 * i + 1] + want, 2);
		}
		return 10 * Math.log10(2 * sig / err);
	}

	@Test
	public void tonesStayTones() {
		int[][] rates = {{44100, 48000}, {48000, 44100}, {22050, 48000}, {96000, 44100}, {32000, 48000}, {11025, 44100}};
		for (int[] r : rates) {
			for (double hz : new double[]{100, 1000, 4000, 0.4 * Math.min(r[0], r[1])}) {
				double q = quality(r[0], r[1], hz);
				System.out.printf("QUALITY %d to %d, %.0f Hz: %.0f dB%n", r[0], r[1], hz, q);
				assertTrue(r[0] + " to " + r[1] + " at " + hz + ": " + q, q > 70);
			}
		}
	}

	@Test
	public void fastEnoughForAPhone() {
		long t = System.nanoTime();
		for (int i = 0; i < 10; i++) quality(44100, 48000, 1000);
		long ms = (System.nanoTime() - t) / 1_000_000;
		System.out.println("QUALITY 10 s of music converted in " + ms + " ms");
		assertTrue("" + ms, ms < 3000);
	}
}
