package me.aap.fermata.engine.exoplayer;

import android.net.Uri;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.DataSource;
import androidx.media3.datasource.DataSpec;
import androidx.media3.datasource.TransferListener;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/** YouTube's streams through {@link ChunkedDataSource}, everything else as before. */
@OptIn(markerClass = UnstableApi.class)
final class SwitchingDataSource implements DataSource {
	private final DataSource.Factory plain;
	private final DataSource.Factory youtube;
	private final List<TransferListener> listeners = new ArrayList<>(1);
	@Nullable
	private DataSource src;

	SwitchingDataSource(DataSource.Factory plain, DataSource.Factory youtube) {
		this.plain = plain;
		this.youtube = youtube;
	}

	@Override
	public void addTransferListener(@NonNull TransferListener l) {
		listeners.add(l);
	}

	@Override
	public long open(@NonNull DataSpec spec) throws IOException {
		src = (ChunkedDataSource.isStream(spec.uri) ? youtube : plain).createDataSource();
		for (TransferListener l : listeners) src.addTransferListener(l);
		return src.open(spec);
	}

	@Override
	public int read(@NonNull byte[] buffer, int offset, int length) throws IOException {
		return src.read(buffer, offset, length);
	}

	@Nullable
	@Override
	public Uri getUri() {
		return (src == null) ? null : src.getUri();
	}

	@NonNull
	@Override
	public Map<String, List<String>> getResponseHeaders() {
		return (src == null) ? Collections.emptyMap() : src.getResponseHeaders();
	}

	@Override
	public void close() throws IOException {
		DataSource s = src;
		src = null;
		if (s != null) s.close();
	}
}
