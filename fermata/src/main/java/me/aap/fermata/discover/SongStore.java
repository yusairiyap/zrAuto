package me.aap.fermata.discover;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.NonNull;

import org.json.JSONArray;
import org.json.JSONException;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import me.aap.utils.app.App;
import me.aap.utils.log.Log;

/**
 * A list of songs kept in a preferences file of its own (so backups have it), with listeners told on the main thread when it
 * changes.
 */
abstract class SongStore {
	private static final String KEY = "songs";
	private final String file;
	private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
	private List<Song> songs;

	SongStore(String file) {
		this.file = file;
	}

	final SharedPreferences prefs() {
		return App.get().getSharedPreferences(file, Context.MODE_PRIVATE);
	}

	/** A copy, in the order it is kept. */
	@NonNull
	public final synchronized List<Song> list() {
		return new ArrayList<>(load());
	}

	public final synchronized boolean isEmpty() {
		return load().isEmpty();
	}

	private List<Song> load() {
		if (songs != null) return songs;
		List<Song> l = new ArrayList<>();
		String s = prefs().getString(KEY, null);
		if (s != null) {
			try {
				JSONArray a = new JSONArray(s);
				for (int i = 0; i < a.length(); i++) {
					Song g = Song.fromJson(a.optJSONObject(i));
					if (g != null) l.add(g);
				}
			} catch (JSONException ex) {
				Log.e(ex, "Failed to read ", file);
			}
		}
		return songs = l;
	}

	/** What is stored was replaced from outside (a backup was restored). */
	final void reread() {
		synchronized (this) {
			songs = null;
		}
		changed();
	}

	final void save(List<Song> l) {
		synchronized (this) {
			songs = new ArrayList<>(l);
			JSONArray a = new JSONArray();
			try {
				for (Song s : l) a.put(s.toJson());
			} catch (JSONException ex) {
				Log.e(ex, "Failed to save ", file);
				return;
			}
			prefs().edit().putString(KEY, a.toString()).apply();
		}
		changed();
	}

	final void changed() {
		App.get().run(() -> {
			for (Runnable r : listeners) r.run();
		});
	}

	public final void addListener(Runnable r) {
		if (!listeners.contains(r)) listeners.add(r);
	}

	public final void removeListener(Runnable r) {
		listeners.remove(r);
	}
}
