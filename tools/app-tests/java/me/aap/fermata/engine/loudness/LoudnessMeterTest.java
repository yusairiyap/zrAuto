package me.aap.fermata.engine.loudness;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

import org.junit.Test;

import java.io.File;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Random;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import me.aap.fermata.media.engine.loudness.LoudnessMeter;

/** The signals of EBU Tech 3341, and music-like noise against ffmpeg's own meter where there is one. */
public class LoudnessMeterTest {
	/** Stereo, 1 kHz: {dBFS, seconds} after each other. */
	private static double tone(int rate, double... parts) {
		LoudnessMeter m = new LoudnessMeter(rate, 2);
		for (int p = 0; p < parts.length; p += 2) {
			int n = (int) (parts[p + 1] * rate);
			float[] s = new float[2 * n];
			double a = Math.pow(10, parts[p] / 20);
			for (int i = 0; i < n; i++) s[2 * i] = s[2 * i + 1] = (float) (a * Math.sin(2 * Math.PI * 1000 * i / rate));
			m.add(s, n);
		}
		return m.getLoudness();
	}

	@Test
	public void standardSignals() {
		assertEquals(-23, tone(48000, -23, 20), 0.1);
		assertEquals(-33, tone(44100, -33, 20), 0.1);
		assertEquals(-23, tone(48000, -36, 10, -23, 60, -36, 10), 0.1);
		assertEquals(-23, tone(48000, -72, 10, -36, 10, -23, 60, -36, 10, -72, 10), 0.1);
		assertTrue(Double.isInfinite(tone(48000, -200, 5)));
	}

	@Test
	public void likeFfmpeg() throws Exception {
		File ff = new File("/usr/local/bin/ffmpeg");
		assumeTrue(ff.canExecute());
		for (int rate : new int[]{22050, 44100, 48000}) {
			for (int ch = 1; ch <= 2; ch++) {
				int n = rate * 20;
				float[] s = new float[n * ch];
				Random r = new Random(rate + ch);
				double[] low = new double[ch];
				for (int i = 0; i < n; i++) {
					double env = 0.15 + 0.35 * Math.abs(Math.sin(i * 0.7 / rate)) * ((i / rate % 7 < 5) ? 1 : 0.05);
					for (int c = 0; c < ch; c++) {
						low[c] += (r.nextGaussian() - low[c]) * 0.2;
						s[i * ch + c] = (float) Math.max(-1, Math.min(1, env * low[c]));
					}
				}
				LoudnessMeter m = new LoudnessMeter(rate, ch);
				m.add(s, n);
				double ref = ffmpeg(ff, s, rate, ch) + ((ch == 1) ? 10 * Math.log10(2) : 0);
				System.out.println("LOUDNESS " + rate + "/" + ch + ": " + m.getLoudness() + ", ffmpeg " + ref);
				assertEquals(ref, m.getLoudness(), 0.2);
			}
		}
	}

	private static double ffmpeg(File ff, float[] s, int rate, int ch) throws Exception {
		File log = File.createTempFile("ebur", ".txt");
		Process p = new ProcessBuilder(ff.getPath(), "-hide_banner", "-nostats", "-f", "f32le", "-ar", "" + rate, "-ac", "" + ch, "-i", "-",
				"-af", "ebur128=framelog=quiet", "-f", "null", "-").redirectErrorStream(true).redirectOutput(log).start();
		ByteBuffer b = ByteBuffer.allocate(s.length * 4).order(ByteOrder.LITTLE_ENDIAN);
		for (float f : s) b.putFloat(f);
		try (OutputStream o = p.getOutputStream()) {
			o.write(b.array());
		}
		p.waitFor();
		String out = new String(java.nio.file.Files.readAllBytes(log.toPath()));
		log.delete();
		Matcher m = Pattern.compile("I:\\s+(-?[\\d.]+) LUFS").matcher(out);
		assertTrue(out, m.find());
		return Double.parseDouble(m.group(1));
	}
}
