package me.aap.fermata.ytbrowse;

import androidx.annotation.Nullable;

import me.aap.fermata.R;
import me.aap.fermata.addon.music.MusicPlayer;
import me.aap.fermata.media.lib.MediaLib.PlayableItem;
import me.aap.fermata.ui.activity.MainActivityDelegate;
import me.aap.fermata.ytdl.YtDownloads;
import me.aap.utils.ui.menu.OverlayMenu;

/** The "Go to channel" entry of a YouTube video's menu, wherever the video is listed. */
public final class YtChannelMenu {
	private YtChannelMenu() {
	}

	/** Adds the entry if {@code pi} is a YouTube video. */
	public static void addTo(OverlayMenu.Builder b, MainActivityDelegate a, @Nullable PlayableItem pi) {
		addTo(b, a, null, YtDownloads.videoIdOf(pi), null);
	}

	/** The channel itself when it is known, else a video of it: its channel is looked up once the entry is picked. */
	public static void addTo(OverlayMenu.Builder b, MainActivityDelegate a, @Nullable String channelId,
													 @Nullable String videoId, @Nullable String name) {
		if (((channelId == null) && (videoId == null)) || !MusicPlayer.hasYoutube()) return;
		b.addItem(R.id.youtube_go_to_channel, R.drawable.account, R.string.youtube_go_to_channel).setHandler(i -> {
			// Posted: the menu is still closing, and the tab may be about to change under it.
			a.post(() -> MusicPlayer.openYoutubeChannel(a, channelId, videoId, name));
			return true;
		});
	}
}
