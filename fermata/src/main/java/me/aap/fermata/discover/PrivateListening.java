package me.aap.fermata.discover;

import android.net.Uri;

import androidx.annotation.Nullable;

import me.aap.fermata.R;
import me.aap.fermata.ui.activity.MainActivityPrefs;
import me.aap.fermata.ui.view.TopToast;
import me.aap.utils.function.BooleanSupplier;
import me.aap.utils.pref.PreferenceStore.Pref;

/**
 * One switch for everything that follows what the user listens to, like Spotify's private session: nothing played while it is on goes
 * into Recently played, Most played, the stations and the taste they are made from, Last.fm, or YouTube's own watch history and
 * recommendations. Unlike Private Mode the user stays signed in to YouTube, and playlists, Favorites and downloads work as always.
 * It stays on until it is switched off; a message says so when the app comes up.
 */
public final class PrivateListening {
	public static final Pref<BooleanSupplier> ON = Pref.b("PRIVATE_LISTENING", false);
	private static boolean reminded;

	private PrivateListening() {
	}

	/** Whether the user's own switch is on. */
	public static boolean isSwitchedOn() {
		return MainActivityPrefs.get().getBooleanPref(ON);
	}

	/** Whether nothing may be remembered of what plays now: this switch, or Private Mode. */
	public static boolean isActive() {
		MainActivityPrefs p = MainActivityPrefs.get();
		return p.getBooleanPref(ON) || p.isPrivateModeEnabled();
	}

	public static void toggle() {
		set(!isSwitchedOn());
	}

	public static void set(boolean on) {
		MainActivityPrefs.get().applyBooleanPref(ON, on);
		reminded = true;
		TopToast.show(R.drawable.private_listening, on ? R.string.private_listening_on : R.string.private_listening_off);
	}

	/** Once after the app's start, so that it is not left on by mistake. */
	public static void remind() {
		if (reminded) return;
		reminded = true;
		if (isSwitchedOn()) TopToast.show(R.drawable.private_listening, R.string.private_listening_still_on);
	}

	/**
	 * Whether a request of YouTube's page is the one that tells YouTube what is watched, and for how long: it is not let out while the
	 * switch is on. That is what its watch history and its recommendations are made from; the video itself does not need it.
	 */
	public static boolean isWatchReport(@Nullable Uri u) {
		if (u == null) return false;
		String host = u.getHost();
		String path = u.getPath();
		if ((host == null) || (path == null) || !(host.equals("youtube.com") || host.endsWith(".youtube.com"))) return false;
		return path.startsWith("/api/stats/playback") || path.startsWith("/api/stats/watchtime") || path.startsWith("/api/stats/delayplay") ||
				path.startsWith("/youtubei/v1/log_event");
	}
}
