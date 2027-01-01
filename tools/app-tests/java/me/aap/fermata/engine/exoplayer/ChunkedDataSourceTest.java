package me.aap.fermata.engine.exoplayer;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.net.Uri;

import androidx.media3.common.C;
import androidx.media3.datasource.ByteArrayDataSource;
import androidx.media3.datasource.DataSource;
import androidx.media3.datasource.DataSpec;
import androidx.media3.datasource.TransferListener;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** A YouTube stream is asked for a part at a time, never all at once. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class ChunkedDataSourceTest {
	private final byte[] data = new byte[(int) (ChunkedDataSource.CHUNK * 5 / 2)];
	private final List<long[]> asked = new ArrayList<>();
	private int opened;

	private final DataSource server = new DataSource() {
		private final ByteArrayDataSource src = new ByteArrayDataSource(data);

		@Override
		public void addTransferListener(TransferListener l) {
		}

		@Override
		public long open(DataSpec s) throws IOException {
			asked.add(new long[]{s.position, s.length});
			opened++;
			return src.open(s);
		}

		@Override
		public int read(byte[] b, int off, int len) {
			return src.read(b, off, len);
		}

		@Override
		public Uri getUri() {
			return src.getUri();
		}

		@Override
		public void close() {
			opened--;
			src.close();
		}
	};

	private byte[] read(DataSpec spec, long expected) throws IOException {
		for (int i = 0; i < data.length; i++) data[i] = (byte) (i * 31 + (i >> 9));
		ChunkedDataSource d = new ChunkedDataSource(server);
		assertEquals(expected, d.open(spec));
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		byte[] b = new byte[50_000];
		for (int n; (n = d.read(b, 0, b.length)) != C.RESULT_END_OF_INPUT; ) out.write(b, 0, n);
		d.close();
		d.close();
		assertEquals(0, opened);
		return out.toByteArray();
	}

	private Uri uri(String q) {
		return Uri.parse("https://rr1---sn-x.googlevideo.com/videoplayback?mime=audio%2Fmp4" + q);
	}

	@Test
	public void allOfItInParts() throws IOException {
		assertTrue(ChunkedDataSource.isStream(uri("")));
		long c = ChunkedDataSource.CHUNK;
		assertArrayEquals(data, read(new DataSpec(uri("&clen=" + data.length)), data.length));
		assertEquals(3, asked.size());
		assertArrayEquals(new long[]{0, c}, asked.get(0));
		assertArrayEquals(new long[]{c, c}, asked.get(1));
		assertArrayEquals(new long[]{2 * c, data.length - 2 * c}, asked.get(2));
	}

	@Test
	public void fromTheMiddle() throws IOException {
		int from = (int) ChunkedDataSource.CHUNK + 1234;
		byte[] b = read(new DataSpec(uri("&clen=" + data.length), from, C.LENGTH_UNSET), data.length - from);
		assertArrayEquals(Arrays.copyOfRange(data, from, data.length), b);
		assertEquals(2, asked.size());
		assertEquals(from, asked.get(0)[0]);
	}

	@Test
	public void inOneGoWithoutALength() throws IOException {
		assertArrayEquals(data, read(new DataSpec(uri("")), data.length));
		assertEquals(1, asked.size());
	}
}
