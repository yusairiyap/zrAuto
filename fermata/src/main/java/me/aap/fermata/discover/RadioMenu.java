package me.aap.fermata.discover;

import androidx.annotation.Nullable;

import me.aap.fermata.R;
import me.aap.fermata.media.lib.MediaLib.PlayableItem;
import me.aap.fermata.ui.activity.MainActivityDelegate;
import me.aap.fermata.ytdl.YtDownloads;
import me.aap.utils.ui.menu.OverlayMenu;

/** "Start radio", in every menu of a YouTube song: one place for all of them. */
public final class RadioMenu {
	private RadioMenu() {
	}

	/** Adds the entry if {@code pi} is a YouTube video (streamed or downloaded) and radio can play. */
	public static void addTo(OverlayMenu.Builder b, MainActivityDelegate a, @Nullable PlayableItem pi) {
		addTo(b, a, pi, null);
	}

	/** @param started run once the radio was started from the entry */
	public static void addTo(OverlayMenu.Builder b, MainActivityDelegate a, @Nullable PlayableItem pi, @Nullable Runnable started) {
		if ((YtDownloads.videoIdOf(pi) == null) || !RadioPlayer.isAvailable()) return;
		b.addItem(R.id.radio_start, R.drawable.radio, R.string.radio_start).setHandler(i -> {
			// Posted: this menu is still closing.
			a.post(() -> {
				if (RadioPlayer.get().start(a.getMediaSessionCallback(), pi) && (started != null)) started.run();
			});
			return true;
		});
	}

	/** The radio of a video only known by its id and, perhaps, its title. */
	public static void start(MainActivityDelegate a, String videoId, @Nullable String title) {
		RadioPlayer.get().start(a.getMediaSessionCallback(),
				new Song(YtDownloads.ID_PREFIX + videoId, (title == null) ? videoId : title, null, 0, 0));
	}
}
