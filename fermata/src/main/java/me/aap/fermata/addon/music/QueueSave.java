package me.aap.fermata.addon.music;

import android.content.Context;

import java.util.ArrayList;
import java.util.List;

import me.aap.fermata.R;
import me.aap.fermata.media.lib.MediaLib.PlayableItem;
import me.aap.fermata.ui.activity.MainActivityDelegate;
import me.aap.fermata.ui.fragment.MediaLibFragment;
import me.aap.fermata.ui.view.TopToast;
import me.aap.utils.ui.UiUtils;

/** Saves the Music queue as a playlist: the songs in play order, under a name the user gives. */
public final class QueueSave {
	private QueueSave() {
	}

	public static void saveAsPlaylist(MainActivityDelegate a, MusicQueue q) {
		Context ctx = a.getContext();
		List<MusicTrackItem> order = q.getPlayOrder();
		if (order.isEmpty()) {
			TopToast.show(R.drawable.playlist_add, R.string.queue_save_empty);
			return;
		}
		UiUtils.queryText(ctx, R.string.playlist_name, R.drawable.playlist_add, ctx.getString(R.string.music_queue))
				.onSuccess(name -> {
					String n = (name == null) ? "" : name.trim();
					if (n.isEmpty()) return;
					List<PlayableItem> items = new ArrayList<>(order);
					a.getLib().getPlaylists().addItem(n).main()
							.then(pl -> pl.addItems(items))
							.onFailure(err -> UiUtils.showAlert(ctx, err.getMessage()))
							.onSuccess(v -> {
								MediaLibFragment f = a.getMediaLibFragment(R.id.playlists_fragment);
								if (f != null) f.reload();
								TopToast.show(R.drawable.playlist_add, R.string.queue_saved, items.size(), n);
							});
				});
	}
}
