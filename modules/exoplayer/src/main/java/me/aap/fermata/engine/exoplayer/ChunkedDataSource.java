package me.aap.fermata.engine.exoplayer;

import android.net.Uri;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import androidx.media3.common.C;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.DataSource;
import androidx.media3.datasource.DataSpec;
import androidx.media3.datasource.TransferListener;

import java.io.IOException;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Reads a YouTube stream as YouTube's own apps do: a part at a time, each with its range. One request for all of a song is
 * slowed down, or refused outright (403), by its servers. The address says how long the stream is ({@code clen}); without
 * that it is read in one go.
 */
@OptIn(markerClass = UnstableApi.class)
final class ChunkedDataSource implements DataSource {
	static final long CHUNK = 4L * 1024 * 1024;
	private final DataSource src;
	@Nullable
	private DataSpec spec;
	/** Where the next part starts, and where the last one ends, in the stream. */
	private long next;
	private long end;
	private boolean open;

	ChunkedDataSource(DataSource src) {
		this.src = src;
	}

	/** Whether {@code uri} is of a YouTube stream's server. */
	static boolean isStream(Uri uri) {
		String h = uri.getHost();
		return (h != null) && h.endsWith(".googlevideo.com");
	}

	@Override
	public void addTransferListener(@NonNull TransferListener l) {
		src.addTransferListener(l);
	}

	@Override
	public long open(@NonNull DataSpec s) throws IOException {
		spec = null;
		long len = length(s.uri);
		if (len <= 0) {
			open = true;
			return src.open(s);
		}
		if (s.position >= len) throw new androidx.media3.datasource.DataSourceException(androidx.media3.common.PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE);
		end = (s.length == C.LENGTH_UNSET) ? len : Math.min(len, s.position + s.length);
		next = s.position;
		spec = s;
		openPart();
		return end - s.position;
	}

	private void openPart() throws IOException {
		long n = Math.min(CHUNK, end - next);
		open = true;
		// (subrange() counts from the start of the spec it is asked of.)
		src.open(spec.subrange(next - spec.position, n));
		next += n;
	}

	@Override
	public int read(@NonNull byte[] buffer, int offset, int length) throws IOException {
		int n = src.read(buffer, offset, length);
		if ((n != C.RESULT_END_OF_INPUT) || (spec == null) || (next >= end)) return n;
		src.close();
		open = false;
		openPart();
		return src.read(buffer, offset, length);
	}

	@Nullable
	@Override
	public Uri getUri() {
		return src.getUri();
	}

	@NonNull
	@Override
	public Map<String, List<String>> getResponseHeaders() {
		return open ? src.getResponseHeaders() : Collections.emptyMap();
	}

	@Override
	public void close() throws IOException {
		spec = null;
		if (!open) return;
		open = false;
		src.close();
	}

	private static long length(Uri uri) {
		try {
			String s = uri.getQueryParameter("clen");
			return (s == null) ? -1 : Long.parseLong(s);
		} catch (RuntimeException ex) {
			return -1;
		}
	}
}
