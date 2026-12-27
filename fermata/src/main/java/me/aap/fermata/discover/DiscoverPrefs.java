package me.aap.fermata.discover;

import me.aap.fermata.ui.activity.MainActivityPrefs;
import me.aap.utils.function.BooleanSupplier;
import me.aap.utils.function.Supplier;
import me.aap.utils.pref.PreferenceStore;
import me.aap.utils.pref.PreferenceStore.Pref;

/** The settings of what is found and remembered for the user: play history, New releases, radio and Android Auto's media screen. */
public interface DiscoverPrefs {
	/** Show what was played in Recently played. Never in Private Mode. */
	Pref<BooleanSupplier> HISTORY = Pref.b("PLAY_HISTORY", true);
	/** Count how often each song is played: Most played, and what the genres, moods and New releases learn from. Never in Private Mode. */
	Pref<BooleanSupplier> COUNT_PLAYS = Pref.b("COUNT_PLAYS", true);
	/** Look for new releases by itself only where data is free; asked for by hand it always does. */
	Pref<BooleanSupplier> NEW_WIFI_ONLY = Pref.b("NEW_RELEASES_WIFI_ONLY", true);
	/** The mood stations are made of what the user listens to; off, of what is popular for the mood. */
	Pref<BooleanSupplier> MOODS_MINE = Pref.b("RADIO_MOODS_MINE", true);
	/** The pictures of the moods and genres are fetched over mobile data too, not only where data is free. */
	Pref<BooleanSupplier> COVERS_MOBILE = Pref.b("RADIO_COVERS_MOBILE", false);
	/** The moods and genres the user does not want to see, by name (see {@link Mood#isShown}). */
	Pref<Supplier<String[]>> MOODS_HIDDEN = Pref.sa("RADIO_MOODS_HIDDEN");
	/** A song a radio is started from is kept among the user's stations. */
	Pref<BooleanSupplier> KEEP_STATIONS = Pref.b("RADIO_KEEP_STATIONS", true);
	/** The rows of the Home tab of Android Auto's media screen, in order, and the ones not shown. */
	Pref<Supplier<String[]>> CAR_ROWS = Pref.sa("CAR_MEDIA_ROWS");
	Pref<Supplier<String[]>> CAR_ROWS_HIDDEN = Pref.sa("CAR_MEDIA_ROWS_HIDDEN");
	/** The rows shown as a list rather than large covers side by side, see {@link CarRow#isList}. */
	Pref<Supplier<String[]>> CAR_ROWS_LIST = Pref.sa("CAR_MEDIA_ROWS_LIST");
	/** The one switch there was for all of them: only read, off means all are lists until one is chosen. */
	Pref<BooleanSupplier> CAR_COVERS = Pref.b("CAR_MEDIA_COVERS", true);
	Pref<BooleanSupplier> CAR_TAB_RECENT = Pref.b("CAR_MEDIA_TAB_RECENT", true);
	Pref<BooleanSupplier> CAR_TAB_BROWSE = Pref.b("CAR_MEDIA_TAB_BROWSE", true);
	/** The media screen as it was before: the library's own folders. */
	Pref<BooleanSupplier> CAR_CLASSIC = Pref.b("CAR_MEDIA_CLASSIC", false);
	/** The card on Android Auto's screen has the last track, ready to play, before anything was played; off, it stays empty. */
	Pref<BooleanSupplier> CAR_LAST = Pref.b("CAR_MEDIA_LAST", true);

	/** The buttons of the screen of what plays that Android Auto draws, see {@link CarButton}. */
	Pref<Supplier<String>> CAR_BUTTONS = Pref.s("CAR_MEDIA_BUTTONS", (String) null);
	/** The id of the playlist its Add to playlist button adds to; none: the one last added to. */
	Pref<Supplier<String>> CAR_PLAYLIST = Pref.s("CAR_MEDIA_PLAYLIST", (String) null);

	static PreferenceStore store() {
		return MainActivityPrefs.get();
	}

	static boolean is(Pref<BooleanSupplier> p) {
		return store().getBooleanPref(p);
	}
}
