package me.aap.fermata.lastfm;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import me.aap.fermata.discover.SongName;
import me.aap.utils.app.App;

/** Songs that were heard and are not at Last.fm yet, oldest first: kept until they are, also without a connection for days. */
final class ScrobbleQueue {
	/** Last.fm takes no older ones. */
	static final long OLDEST_S = 14 * 24 * 3600;
	/** As many as it takes at once. */
	static final int BATCH = 50;
	private static final int MAX = 1000;
	private static final String KEY = "songs";

	private ScrobbleQueue() {
	}

	/** {@code at}: when it began, in seconds. */
	record Scrobble(@NonNull String artist, @NonNull String title, @Nullable String album, long seconds, long at) {
		static Scrobble of(SongName s, long at) {
			return new Scrobble(s.artist(), s.title(), s.album(), s.durationMs() / 1000, at);
		}

		@Nullable
		private static Scrobble of(@Nullable JSONObject o) {
			if (o == null) return null;
			String a = o.optString("a");
			String t = o.optString("t");
			String b = o.optString("b");
			return (a.isEmpty() || t.isEmpty()) ? null : new Scrobble(a, t, b.isEmpty() ? null : b, o.optLong("d"), o.optLong("at"));
		}

		private JSONObject json() throws JSONException {
			return new JSONObject().put("a", artist).put("t", title).put("b", album).put("d", seconds).put("at", at);
		}

		/** {@code suffix}: which one of a batch it is ("[3]"). */
		Map<String, String> params(String suffix) {
			Map<String, String> m = new HashMap<>();
			m.put("artist" + suffix, artist);
			m.put("track" + suffix, title);
			if (album != null) m.put("album" + suffix, album);
			if (seconds > 0) m.put("duration" + suffix, String.valueOf(seconds));
			return m;
		}
	}

	private static SharedPreferences prefs() {
		return App.get().getSharedPreferences("lastfm_queue", Context.MODE_PRIVATE);
	}

	static synchronized List<Scrobble> list() {
		List<Scrobble> l = new ArrayList<>();
		try {
			JSONArray a = new JSONArray(prefs().getString(KEY, "[]"));
			for (int i = 0; i < a.length(); i++) {
				Scrobble s = Scrobble.of(a.optJSONObject(i));
				if (s != null) l.add(s);
			}
		} catch (JSONException ignore) {
		}
		return l;
	}

	static synchronized void add(Scrobble s) {
		List<Scrobble> l = list();
		l.add(s);
		save(l);
	}

	/** The next ones to send; those that are too old by now are dropped. */
	static synchronized List<Scrobble> next(long nowS, int max) {
		List<Scrobble> l = list();
		if (l.removeIf(s -> s.at < nowS - OLDEST_S)) save(l);
		return new ArrayList<>(l.subList(0, Math.min(max, l.size())));
	}

	static synchronized void remove(List<Scrobble> sent) {
		List<Scrobble> l = list();
		for (Scrobble s : sent) l.remove(s);
		save(l);
	}

	static synchronized void clear() {
		prefs().edit().clear().apply();
	}

	private static void save(List<Scrobble> l) {
		JSONArray a = new JSONArray();
		for (Scrobble s : l.subList(Math.max(0, l.size() - MAX), l.size())) {
			try {
				a.put(s.json());
			} catch (JSONException ignore) {
			}
		}
		prefs().edit().putString(KEY, a.toString()).apply();
	}

	/** All of them in one call of track.scrobble. */
	static Map<String, String> params(List<Scrobble> l) {
		Map<String, String> m = new HashMap<>();
		for (int i = 0; i < l.size(); i++) {
			String n = "[" + i + ']';
			m.putAll(l.get(i).params(n));
			m.put("timestamp" + n, String.valueOf(l.get(i).at()));
		}
		return m;
	}
}
