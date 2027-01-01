package me.aap.fermata.lastfm;

import me.aap.fermata.ui.activity.MainActivityPrefs;
import me.aap.utils.function.BooleanSupplier;
import me.aap.utils.function.Supplier;
import me.aap.utils.pref.PreferenceStore;
import me.aap.utils.pref.PreferenceStore.Pref;

/** Settings of Last.fm, with the app's own (Settings &gt; Add-ons &gt; Last.fm). The login itself is not here, see {@link LastFm}. */
public final class LastFmPrefs {
	/** The user's own, from last.fm/api; neither they nor the login go into a backup (BackupPart). */
	public static final Pref<Supplier<String>> API_KEY = Pref.s("LASTFM_API_KEY", "");
	public static final Pref<Supplier<String>> API_SECRET = Pref.s("LASTFM_API_SECRET", "");
	/** Off: paused, the user stays logged in. */
	public static final Pref<BooleanSupplier> SCROBBLE = Pref.b("LASTFM_SCROBBLE", true);
	/** Songs watched as a video, too, not only what the Music tab and the library play. */
	public static final Pref<BooleanSupplier> VIDEOS = Pref.b("LASTFM_VIDEOS", true);
	/** Mirrors whether {@link LastFm} holds a session, for Settings to show Log in or Log out. */
	public static final Pref<BooleanSupplier> LOGGED_IN = Pref.b("LASTFM_LOGGED_IN", false);

	private LastFmPrefs() {
	}

	public static PreferenceStore store() {
		return MainActivityPrefs.get();
	}

	static String text(Pref<Supplier<String>> p) {
		String s = store().getStringPref(p);
		return (s == null) ? "" : s.trim();
	}
}
