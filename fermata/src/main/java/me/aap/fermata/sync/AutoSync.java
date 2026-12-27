package me.aap.fermata.sync;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.Nullable;
import androidx.annotation.StringRes;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import me.aap.fermata.FermataApplication;
import me.aap.fermata.R;
import me.aap.fermata.media.lib.MediaLib;
import me.aap.fermata.media.lib.MediaLib.Item;
import me.aap.fermata.media.lib.MediaLib.Playlist;
import me.aap.fermata.spotify.SpotifyPlaylistSync;
import me.aap.fermata.ui.activity.MainActivityDelegate;
import me.aap.fermata.ui.fragment.MediaLibFragment;
import me.aap.fermata.ui.fragment.PlaylistsFragment;
import me.aap.fermata.ui.view.SyncPickCard;
import me.aap.fermata.ui.view.TopToast;
import me.aap.utils.function.Supplier;
import me.aap.utils.log.Log;
import me.aap.utils.pref.PreferenceStore.Pref;

/**
 * Playlists kept up to date from Spotify and/or the other phones on the network. There is no
 * background job: a check runs when the app opens and every minute while it is in front. How
 * often a playlist is checked is its period: Auto (on opening, at most every 10 minutes), every
 * minute, every hour or every day. Each sync shows a notification with Cancel (see {@link SyncJob}).
 * What came from Spotify is all added, and told once at the end ({@link #tellAdded}): its button lets
 * the user pick which songs to keep, left alone everything stays.
 */
public final class AutoSync {
	public static final int PERIOD_AUTO = 0;
	public static final int PERIOD_MINUTE = 1;
	public static final int PERIOD_HOUR = 2;
	public static final int PERIOD_DAY = 3;

	private static final long TICK_MS = 60_000L;
	private static final Pref<Supplier<String>> CONFIG = Pref.s("AUTO_SYNC_PLAYLISTS", "");
	private static final Handler main = new Handler(Looper.getMainLooper());
	private static final Runnable TICK = new Runnable() {
		@Override
		public void run() {
			runDue();
			main.postDelayed(this, TICK_MS);
		}
	};

	private static List<Entry> entries;
	/** When a source was last tried (also the ones that failed), so a failing one is not retried each minute. */
	private static final Map<String, Long> tried = new HashMap<>();
	private static boolean busy;
	/** Auto playlists already checked since the app started (keys "s:name" / "d:name"). */
	private static final java.util.Set<String> launchChecked = new java.util.HashSet<>();
	/** Set by Cancel: the queue run stops after the sync that was cancelled. */
	private static volatile boolean queueStop;
	/** Long enough to read which playlists, and to reach for the button. */
	private static final long ADDED_TOAST_MS = 12_000;

	/** What one playlist got from Spotify in this run of the queue. */
	private record Added(Playlist playlist, List<SpotifyPlaylistSync.Added> songs) {
	}

	private static final List<Added> addedNow = new ArrayList<>();

	private AutoSync() {
	}

	/** One playlist's settings and when each source last brought it up to date. */
	public static final class Entry {
		public final String name;
		public boolean spotify;
		public boolean devices;
		public int period;
		public long spotifyAt;
		public long deviceAt;
		public String deviceFrom = "";
		/** Off: kept with its sources and frequency, but not checked on its own. */
		public boolean enabled = true;

		Entry(String name) {
			this.name = name;
		}
	}

	// ---- Settings ----

	private static synchronized List<Entry> all() {
		if (entries == null) {
			entries = new ArrayList<>();
			String s = FermataApplication.get().getPreferenceStore().getStringPref(CONFIG);
			try {
				JSONArray arr = new JSONArray((s == null) || s.isEmpty() ? "[]" : s);
				for (int i = 0; i < arr.length(); i++) {
					JSONObject o = arr.getJSONObject(i);
					Entry e = new Entry(o.getString("name"));
					e.spotify = o.optBoolean("spotify");
					e.devices = o.optBoolean("devices");
					e.period = o.optInt("period", PERIOD_AUTO);
					// "Every minute" is no longer offered; saved ones check every hour.
					if (e.period == PERIOD_MINUTE) e.period = PERIOD_HOUR;
					e.spotifyAt = o.optLong("spotifyAt");
					e.deviceAt = o.optLong("deviceAt");
					e.deviceFrom = o.optString("deviceFrom");
					e.enabled = o.optBoolean("enabled", true);
					entries.add(e);
				}
			} catch (JSONException ex) {
				Log.e(ex, "Auto sync: could not read the settings");
			}
		}
		return entries;
	}

	private static synchronized void save() {
		JSONArray arr = new JSONArray();
		try {
			for (Entry e : all()) {
				JSONObject o = new JSONObject();
				o.put("name", e.name);
				o.put("spotify", e.spotify);
				o.put("devices", e.devices);
				o.put("period", e.period);
				o.put("spotifyAt", e.spotifyAt);
				o.put("deviceAt", e.deviceAt);
				o.put("deviceFrom", e.deviceFrom);
				o.put("enabled", e.enabled);
				arr.put(o);
			}
		} catch (JSONException ex) {
			Log.e(ex, "Auto sync: could not write the settings");
			return;
		}
		FermataApplication.get().getPreferenceStore().applyStringPref(CONFIG, arr.toString());
	}

	@Nullable
	public static synchronized Entry find(String name) {
		for (Entry e : all()) {
			if (e.name.equals(name)) return e;
		}
		return null;
	}

	/** Makes exactly {@code names} auto-synced with these settings; keeps the times of the ones already there. */
	public static synchronized void setSelection(List<String> names, boolean spotify, boolean devices,
																							 int period, boolean enabled) {
		List<Entry> list = all();
		list.removeIf(e -> !names.contains(e.name));
		for (String n : names) {
			Entry e = find(n);
			if (e == null) {
				e = new Entry(n);
				list.add(e);
			}
			e.spotify = spotify;
			e.devices = devices;
			e.period = period;
			e.enabled = enabled;
		}
		save();
	}

	/** The manual entry's text: "Sync" when both sources are on, "Sync from devices" for devices only, else Spotify. */
	@StringRes
	public static int manualLabel(String name) {
		Entry e = find(name);
		if ((e != null) && e.devices && e.spotify) return R.string.sync_both;
		if ((e != null) && e.devices) return R.string.sync_from_devices;
		return R.string.spotify_sync;
	}

	/** The manual sync the menu entry means: whatever {@link #manualLabel} says. */
	public static void syncNow(MainActivityDelegate a, Playlist pl) {
		int label = manualLabel(pl.getName());
		if (label == R.string.sync_from_devices) {
			pullDevices(a, pl, true, null);
		} else if (label == R.string.sync_both) {
			// The devices first: the Spotify sync then adds to what is there, one after the other.
			pullDevices(a, pl, true, () -> PlaylistsFragment.syncWithSpotify(a, pl));
		} else {
			PlaylistsFragment.syncWithSpotify(a, pl);
		}
	}

	// ---- Running ----

	/** The app came to the front: check now, and every minute while it stays there. */
	public static void onAppVisible() {
		main.removeCallbacks(TICK);
		runDue();
		main.postDelayed(TICK, TICK_MS);
	}

	public static void onAppHidden() {
		main.removeCallbacks(TICK);
	}

	private static long intervalMs(int period) {
		switch (period) {
			case PERIOD_MINUTE:
				return 60_000L;
			case PERIOD_HOUR:
				return 3_600_000L;
			case PERIOD_DAY:
				return 86_400_000L;
			default:
				return 3_600_000L;
		}
	}

	private static final class Task {
		final Entry entry;
		final boolean devices;

		Task(Entry entry, boolean devices) {
			this.entry = entry;
			this.devices = devices;
		}
	}

	private static void runDue() {
		MainActivityDelegate a = MainActivityDelegate.getUiDelegate();
		if ((a == null) || busy) return;
		long now = System.currentTimeMillis();
		List<Task> tasks = new ArrayList<>();
		synchronized (AutoSync.class) {
			for (Entry e : all()) {
				if (!e.enabled) continue;
				if (e.spotify && isDue(e, false, now)) tasks.add(new Task(e, false));
				if (e.devices && isDue(e, true, now)) tasks.add(new Task(e, true));
			}
		}
		if (tasks.isEmpty()) return;
		busy = true;
		queueStop = false;
		addedNow.clear();
		next(a, tasks, 0);
	}

	/**
	 * Auto: once, when the app starts. The other periods: when their time since the last try is up.
	 * Marks an Auto check as done when it is returned as due.
	 */
	private static synchronized boolean isDue(Entry e, boolean devices, long now) {
		String key = (devices ? "d:" : "s:") + e.name;
		if (e.period == PERIOD_AUTO) {
			if (launchChecked.contains(key)) return false;
			launchChecked.add(key);
			return true;
		}
		long at = devices ? e.deviceAt : e.spotifyAt;
		return (now - lastTry(e.name, at, !devices)) >= intervalMs(e.period);
	}

	private static synchronized long lastTry(String name, long at, boolean spotify) {
		Long t = tried.get((spotify ? "s:" : "d:") + name);
		return Math.max(at, (t == null) ? 0L : t);
	}

	private static synchronized void markTried(String name, boolean spotify) {
		tried.put((spotify ? "s:" : "d:") + name, System.currentTimeMillis());
	}

	private static void next(MainActivityDelegate a, List<Task> tasks, int i) {
		if (queueStop || (i >= tasks.size())) {
			busy = false;
			tellAdded(a, new ArrayList<>(addedNow));
			return;
		}
		Task t = tasks.get(i);
		Context ctx = a.getContext();
		MediaLib lib = a.getLib();
		lib.getPlaylists().getUnsortedChildren().main().onCompletion((children, err) -> {
			Playlist pl = (err == null) ? findPlaylist(children, t.entry.name) : null;
			if (pl == null) {
				next(a, tasks, i + 1);
				return;
			}
			if (t.devices) {
				markTried(t.entry.name, false);
				pullDevices(a, pl, false, () -> next(a, tasks, i + 1));
			} else {
				markTried(t.entry.name, true);
				SyncJob job = SyncJob.start(ctx, ctx.getString(R.string.sync_notif_auto, t.entry.name));
				SpotifyPlaylistSync s = SpotifyPlaylistSync.start(lib, pl, new SpotifyPlaylistSync.Callback() {
					@Override
					public void onProgress(String text, int done, int total) {
						job.update(text, done, total);
					}

					@Override
					public void onFinished(SpotifyPlaylistSync.Result r) {
						main.post(() -> {
							if ((r.status == SpotifyPlaylistSync.Result.DONE) ||
									(r.status == SpotifyPlaylistSync.Result.UP_TO_DATE)) {
								Entry e = find(t.entry.name);
								if (e != null) e.spotifyAt = System.currentTimeMillis();
								save();
							}
							if (r.added > 0) {
								if (!r.list.isEmpty()) addedNow.add(new Added(pl, r.list));
								reload(a);
							}
							job.finish(r.getMessage(ctx, t.entry.name));
							next(a, tasks, i + 1);
						});
					}
				});
				job.onCancel(() -> {
					queueStop = true;
					s.cancel();
				});
			}
		});
	}

	private static void tellAdded(MainActivityDelegate a, List<Added> added) {
		if (added.isEmpty()) return;
		Context ctx = a.getContext();
		int n = 0;
		List<String> names = new ArrayList<>(added.size());
		for (Added l : added) {
			n += l.songs().size();
			names.add(l.playlist().getName());
		}
		TopToast.show(R.drawable.playlist_import, ctx.getResources().getQuantityString(R.plurals.auto_sync_added, n, n),
				String.join(", ", names), R.string.sync_pick, () -> pick(added), ADDED_TOAST_MS);
	}

	/** Which of the songs just added to keep: the others go again, and stay out of later syncs. */
	private static void pick(List<Added> added) {
		// The app may have moved to the other screen (Android Auto) since.
		MainActivityDelegate a = MainActivityDelegate.getUiDelegate();
		if (a == null) return;
		Context ctx = a.getContext();
		List<SyncPickCard.Section> sections = new ArrayList<>(added.size());
		int all = 0;
		for (Added l : added) {
			List<SyncPickCard.Song> songs = new ArrayList<>(l.songs().size());
			for (SpotifyPlaylistSync.Added s : l.songs()) {
				songs.add(new SyncPickCard.Song(s.track(), s, "https://i.ytimg.com/vi/" + s.videoId() + "/mqdefault.jpg", true));
			}
			all += songs.size();
			sections.add(new SyncPickCard.Section(R.drawable.playlist, l.playlist().getName(), songs));
		}
		SyncPickCard.show(a, ctx.getString(R.string.sync_pick_keep_title),
				ctx.getResources().getQuantityString(R.plurals.auto_sync_added, all, all), sections,
				(on, of) -> (on.equals(of)) ? ctx.getString(R.string.sync_pick_keep_all) :
						(on == 0) ? ctx.getString(R.string.sync_pick_remove_all) :
								ctx.getString(R.string.sync_pick_keep, on, of - on),
				done -> {
					int gone = 0;
					for (int i = 0; i < done.size(); i++) {
						List<SpotifyPlaylistSync.Added> off = new ArrayList<>();
						for (SyncPickCard.Song s : done.get(i).songs()) if (!s.on) off.add((SpotifyPlaylistSync.Added) s.what);
						if (off.isEmpty()) continue;
						gone += off.size();
						SpotifyPlaylistSync.leaveOut(added.get(i).playlist(), off).main()
								.onFailure(err -> Log.e(err, "Auto sync: could not take songs out again")).onSuccess(v -> reload(a));
					}
					if (gone > 0) {
						TopToast.show(R.drawable.playlist_remove, ctx.getResources().getQuantityString(R.plurals.sync_left_out, gone, gone));
					}
				}, () -> {
				});
	}

	@Nullable
	private static Playlist findPlaylist(@Nullable List<Item> children, String name) {
		if (children == null) return null;
		for (Item i : children) {
			if ((i instanceof Playlist p) && name.equals(p.getName())) return p;
		}
		return null;
	}

	/**
	 * Pulls from the phones in range, with a notification. {@code then} runs once it is done, also
	 * when nothing was found or it was cancelled. Only an automatic pull stops the queue on Cancel.
	 */
	private static void pullDevices(MainActivityDelegate a, Playlist pl, boolean report, @Nullable Runnable then) {
		String name = pl.getName();
		Context ctx = a.getContext();
		SyncJob job = SyncJob.start(ctx, report ? ctx.getString(R.string.sync_notif_manual, name)
				: ctx.getString(R.string.sync_notif_auto, name));
		if (!report) job.onCancel(() -> queueStop = true);
		DeviceSync.pull(a.getLib(), pl, job, (added, from, found) -> {
			Entry e = find(name);
			if (found && (e != null)) {
				e.deviceAt = System.currentTimeMillis();
				e.deviceFrom = (from == null) ? "" : from;
				save();
			}
			String msg;
			if (job.isCancelled()) {
				msg = ctx.getString(R.string.spotify_sync_cancelled);
			} else if (!found) {
				msg = ctx.getString(R.string.device_sync_none, name);
			} else if (added == 0) {
				msg = ctx.getString(R.string.device_sync_up_to_date, from);
			} else {
				msg = ctx.getString(R.string.device_sync_added, added, from);
			}
			job.finish(msg);
			if (report) {
				TopToast.show(R.drawable.refresh, msg);
			} else if (added > 0) {
				TopToast.show(R.drawable.refresh, R.string.device_sync_added, added, from);
			}
			if (added > 0) reload(a);
			if (then != null) then.run();
		});
	}

	private static void reload(MainActivityDelegate a) {
		MediaLibFragment f = a.getMediaLibFragment(R.id.playlists_fragment);
		if (f != null) f.reload();
	}
}
