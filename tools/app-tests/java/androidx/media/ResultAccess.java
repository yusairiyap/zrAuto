package androidx.media;

import java.util.concurrent.atomic.AtomicReference;

/** What a media browser (Android Auto) is answered. */
public final class ResultAccess<T> extends MediaBrowserServiceCompat.Result<T> {
	public final AtomicReference<T> sent = new AtomicReference<>();
	public volatile boolean done;

	public ResultAccess() {
		super("test");
	}

	@Override
	void onResultSent(T result) {
		sent.set(result);
		done = true;
	}

	@Override
	void onErrorSent(android.os.Bundle extras) {
		done = true;
	}
}
