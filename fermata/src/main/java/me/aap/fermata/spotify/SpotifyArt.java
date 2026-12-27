package me.aap.fermata.spotify;

import static me.aap.utils.async.Completed.completed;
import static me.aap.utils.async.Completed.completedNull;

import android.content.Context;
import android.graphics.Bitmap;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.net.URLEncoder;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

import me.aap.fermata.FermataApplication;
import me.aap.fermata.spotify.SpotifyImportModel.Track;
import me.aap.utils.app.App;
import me.aap.utils.async.FutureSupplier;

/**
 * The album cover of a Spotify track. The Web API gives its address with the track; the public embed page only the track's
 * uri, whose cover Spotify's oEmbed (no key, no login) tells.
 */
public final class SpotifyArt {
	/** uri to the cover's address, for this run of the app. */
	private static final Map<String, String> covers = Collections.synchronizedMap(new LinkedHashMap<>(16, 0.75f, true) {
		@Override
		protected boolean removeEldestEntry(Map.Entry<String, String> eldest) {
			return size() > 256;
		}
	});

	private SpotifyArt() {
	}

	/** Whether there may be a cover to show for {@code t}. */
	public static boolean has(@Nullable Track t) {
		return (t != null) && ((t.imageUrl != null) || (trackUrl(t.uri) != null));
	}

	/** Main thread. Gives null if there is none, or it can't be had now. */
	@NonNull
	public static FutureSupplier<Bitmap> load(Context ctx, Track t) {
		if (t.imageUrl != null) return bitmap(ctx, t.imageUrl);
		String page = trackUrl(t.uri);
		if (page == null) return completedNull();
		String known = covers.get(t.uri);
		if (known != null) return bitmap(ctx, known);
		return App.get().getExecutor().submitTask(() -> lookUp(page)).main().then(url -> {
			if (url == null) return completedNull();
			covers.put(t.uri, url);
			return bitmap(ctx, url);
		});
	}

	private static FutureSupplier<Bitmap> bitmap(Context ctx, String url) {
		return FermataApplication.get().getBitmapCache().getBitmap(ctx, url, false, false).main()
				.ifFail(err -> null).then(bm -> (bm == null) ? completedNull() : completed(bm));
	}

	@Nullable
	private static String lookUp(String page) throws IOException, JSONException {
		Http.Response r = Http.get("https://open.spotify.com/oembed?url=" + URLEncoder.encode(page, "UTF-8"), null);
		if (!r.isOk()) return null;
		String url = new JSONObject(r.body).optString("thumbnail_url");
		return url.startsWith("https://") ? url : null;
	}

	/** {@code spotify:track:<id>} to its page's address; null for anything else (a local file in a playlist has none). */
	@Nullable
	static String trackUrl(@Nullable String uri) {
		if ((uri == null) || !uri.matches("spotify:track:[A-Za-z0-9]{10,40}")) return null;
		return "https://open.spotify.com/track/" + uri.substring("spotify:track:".length());
	}
}
