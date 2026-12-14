package me.aap.fermata.sync;

import android.os.Handler;
import android.os.Looper;

import androidx.annotation.Nullable;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import me.aap.fermata.R;
import me.aap.fermata.addon.AddonManager;
import me.aap.fermata.addon.VideoTitleCache;
import me.aap.fermata.media.lib.MediaLib;
import me.aap.fermata.media.lib.MediaLib.Item;
import me.aap.fermata.media.lib.MediaLib.PlayableItem;
import me.aap.fermata.media.lib.MediaLib.Playlist;
import me.aap.fermata.share.ShareManager;
import me.aap.fermata.ui.activity.MainActivityDelegate;
import me.aap.fermata.ytdl.YtDownloads;
import me.aap.utils.async.Async;
import me.aap.utils.log.Log;

/**
 * Silent pull of a playlist from the other phones on the same network, the way Share finds them.
 * Only the YouTube songs travel: a request carries the playlist's name, the other phone answers
 * with the video ids and titles it has under that name, and the songs missing here are added.
 * Local files are not sent (they would need the whole file transfer of Share).
 */
public final class DeviceSync {
	/** Discovery needs a few seconds before it knows who is on the network. */
	private static final long FIND_MS = 3500L;
	private static final long WAIT_S = 30L;
	private static final Handler main = new Handler(Looper.getMainLooper());
	private static final ExecutorService io = Executors.newSingleThreadExecutor();

	private DeviceSync() {
	}

	public interface Callback {
		/**
		 * @param added number of songs added here
		 * @param from  the phone that had the playlist, or null when none did
		 * @param found whether a phone had a playlist of that name
		 */
		void onDone(int added, @Nullable String from, boolean found);
	}

	/** Asks the phones in range for their playlist named like {@code pl}, then adds what is missing. */
	public static void pull(MediaLib lib, Playlist pl, Callback cb) {
		pull(lib, pl, null, cb);
	}

	/** As {@link #pull(MediaLib, Playlist, Callback)}, with progress and Cancel through {@code job}. */
	public static void pull(MediaLib lib, Playlist pl, @Nullable SyncJob job, Callback cb) {
		ShareManager m = ShareManager.get();
		String name = pl.getName();
		if (job != null) job.update(lib.getContext().getString(R.string.sync_notif_phones), 0, 0);
		m.startDiscovery();
		main.postDelayed(() -> {
			List<ShareManager.Peer> peers = new ArrayList<>(m.getPeers());
			m.stopDiscovery();
			io.execute(() -> {
				String json = null;
				String from = null;
				for (ShareManager.Peer p : peers) {
					if ((job != null) && job.isCancelled()) break;
					String answer = m.requestPlaylist(p, name);
					if (answer != null) {
						json = answer;
						from = p.name;
						break;
					}
				}
				if ((json == null) || ((job != null) && job.isCancelled())) {
					String none = null;
					boolean found = (json != null) && !((job != null) && job.isCancelled());
					main.post(() -> cb.onDone(0, none, found));
					return;
				}
				String body = json;
				String peer = from;
				main.post(() -> merge(lib, pl, body, peer, job, cb));
			});
		}, FIND_MS);
	}

	/** The answer for a request: the YouTube songs of this phone's playlist {@code name}, or null. */
	@Nullable
	public static String playlistJson(String name) {
		MainActivityDelegate a = MainActivityDelegate.getUiDelegate();
		if (a == null) return null;
		MediaLib lib = a.getLib();
		List<Item> lists = lib.getPlaylists().getUnsortedChildren().get(() -> null, WAIT_S, TimeUnit.SECONDS);
		if (lists == null) return null;
		Playlist found = null;
		for (Item i : lists) {
			if ((i instanceof Playlist p) && name.equals(p.getName())) {
				found = p;
				break;
			}
		}
		if (found == null) return null;
		List<PlayableItem> songs = found.getPlayableChildren(true).get(() -> null, WAIT_S, TimeUnit.SECONDS);
		if (songs == null) return null;
		JSONArray arr = new JSONArray();
		for (PlayableItem pi : songs) {
			String id = YtDownloads.videoIdOf(pi);
			if ((id == null) || id.isEmpty()) continue;
			try {
				JSONObject o = new JSONObject();
				o.put("v", id);
				o.put("n", pi.getName());
				arr.put(o);
			} catch (JSONException ex) {
				Log.e(ex, "Device sync: could not write a song");
			}
		}
		return arr.toString();
	}

	private static void merge(MediaLib lib, Playlist pl, String json, @Nullable String from,
														@Nullable SyncJob job, Callback cb) {
		pl.getPlayableChildren(true).main().onSuccess(local -> {
			Set<String> have = new HashSet<>();
			for (PlayableItem pi : local) {
				String id = YtDownloads.videoIdOf(pi);
				if ((id != null) && !id.isEmpty()) have.add(id);
			}
			Map<String, String> want = new LinkedHashMap<>();
			try {
				JSONArray arr = new JSONArray(json);
				for (int i = 0; i < arr.length(); i++) {
					JSONObject o = arr.getJSONObject(i);
					String id = o.optString("v");
					if (!id.isEmpty() && !have.contains(id)) want.put(id, o.optString("n"));
				}
			} catch (JSONException ex) {
				Log.e(ex, "Device sync: bad answer");
			}
			if (want.isEmpty() || ((job != null) && job.isCancelled())) {
				cb.onDone(0, from, true);
				return;
			}
			if (job != null) job.update(lib.getContext().getString(R.string.sync_notif_adding), 0, want.size());

			List<PlayableItem> items = new ArrayList<>();
			AddonManager.get().getOrInstallAddon(VideoTitleCache.YOUTUBE_ADDON_CLASS).main()
					.then(addon -> {
						if (addon instanceof VideoTitleCache c) c.cacheVideoTitles(want);
						return Async.forEach(id -> lib.getItem("youtube:" + id).main().onSuccess(i -> {
							if (i instanceof PlayableItem p) items.add(p);
						}), new ArrayList<>(want.keySet()));
					})
					.then(v -> pl.addItems(items))
					.main()
					.onCompletion((v, err) -> {
						if (err != null) {
							Log.e(err, "Device sync: failed to add the songs");
							cb.onDone(0, from, true);
							return;
						}
						cb.onDone(items.size(), from, true);
					});
		});
	}
}
