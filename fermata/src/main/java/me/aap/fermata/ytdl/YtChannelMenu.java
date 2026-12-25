package me.aap.fermata.ytdl;

import androidx.annotation.Nullable;

import me.aap.fermata.R;
import me.aap.fermata.action.Action;
import me.aap.fermata.addon.music.MusicPlayer;
import me.aap.fermata.media.lib.MediaLib.PlayableItem;
import me.aap.fermata.ui.activity.MainActivityDelegate;
import me.aap.fermata.ui.view.TopToast;
import me.aap.fermata.util.DiagnosticLog;
import me.aap.fermata.util.LogCat;
import me.aap.fermata.util.NetworkState;
import me.aap.utils.ui.menu.OverlayMenu;

/**
 * "Go to channel": the YouTube channel of a video or song, in the YouTube tab. One place for every item menu, the control
 * panel's menu and the GO_TO_CHANNEL action.
 */
public final class YtChannelMenu {
	private YtChannelMenu() {
	}

	/** Adds the entry if {@code pi} is a YouTube video (streamed or downloaded) and the YouTube tab is there. */
	public static void addTo(OverlayMenu.Builder b, MainActivityDelegate a, @Nullable PlayableItem pi) {
		addTo(b, a, YtDownloads.videoIdOf(pi));
	}

	public static void addTo(OverlayMenu.Builder b, MainActivityDelegate a, @Nullable String videoId) {
		if ((videoId == null) || !MusicPlayer.hasYoutube()) return;
		b.addItem(R.id.youtube_channel, R.drawable.account, R.string.youtube_channel).setHandler(i -> {
			// Posted: this menu is still closing.
			a.post(() -> open(a, videoId));
			return true;
		});
	}

	/** The GO_TO_CHANNEL action: the channel of what plays now. */
	public static void openCurrent(MainActivityDelegate a) {
		String id = YtDownloads.videoIdOf(Action.getFavoritableItem(a));
		if ((id == null) || !MusicPlayer.hasYoutube()) TopToast.show(R.drawable.account, R.string.youtube_channel_none);
		else open(a, id);
	}

	public static void open(MainActivityDelegate a, String videoId) {
		if (!NetworkState.isOnline()) {
			TopToast.show(R.drawable.network_off, R.string.youtube_channel_failed);
			return;
		}
		DiagnosticLog.log(LogCat.YT, "go to channel", "id=" + videoId);
		MusicPlayer.openYoutubeChannel(a, videoId);
	}
}
