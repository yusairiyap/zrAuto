package me.aap.fermata.discover;

import androidx.annotation.DrawableRes;
import androidx.annotation.StringRes;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import me.aap.fermata.R;

/** The rows of the Home tab of Android Auto's media screen. Saved by name: never rename one. */
public enum CarRow {
	SHORTCUTS(R.string.car_row_shortcuts, R.string.car_row_shortcuts_sub, R.drawable.view_grid),
	NEW_RELEASES(R.string.new_releases, R.string.car_row_new_sub, R.drawable.new_releases),
	RECENT(R.string.recently_played, R.string.car_row_recent_sub, R.drawable.history),
	STATIONS(R.string.radio_recent, R.string.car_row_stations_sub, R.drawable.radio),
	MOODS(R.string.radio_moods, R.string.car_row_moods_sub, R.drawable.mood_chill),
	GENRES(R.string.radio_genres, R.string.car_row_genres_sub, R.drawable.genre_rock);

	@StringRes
	public final int title;
	@StringRes
	public final int sub;
	@DrawableRes
	public final int icon;

	CarRow(int title, int sub, int icon) {
		this.title = title;
		this.sub = sub;
		this.icon = icon;
	}

	/** All of them in the user's order, the hidden ones too. */
	public static List<CarRow> ordered() {
		return ordered(DiscoverPrefs.store().getStringArrayPref(DiscoverPrefs.CAR_ROWS));
	}

	static List<CarRow> ordered(String[] saved) {
		List<CarRow> l = new ArrayList<>();
		for (String n : saved) {
			for (CarRow r : values()) if (r.name().equals(n) && !l.contains(r)) l.add(r);
		}
		// A row added by an update keeps its own place among the ones it knows.
		for (CarRow r : values()) if (!l.contains(r)) l.add(Math.min(r.ordinal(), l.size()), r);
		return l;
	}

	public static Set<String> hidden() {
		return new HashSet<>(Arrays.asList(DiscoverPrefs.store().getStringArrayPref(DiscoverPrefs.CAR_ROWS_HIDDEN)));
	}

	public static void setShown(CarRow r, boolean show) {
		Set<String> h = hidden();
		if (show ? h.remove(r.name()) : h.add(r.name())) {
			DiscoverPrefs.store().applyStringArrayPref(DiscoverPrefs.CAR_ROWS_HIDDEN, h.toArray(new String[0]));
		}
	}

	private static Set<String> lists() {
		Set<String> l = new HashSet<>();
		if (DiscoverPrefs.is(DiscoverPrefs.CAR_COVERS)) {
			l.addAll(Arrays.asList(DiscoverPrefs.store().getStringArrayPref(DiscoverPrefs.CAR_ROWS_LIST)));
		} else {
			for (CarRow r : values()) l.add(r.name());
		}
		return l;
	}

	/** Whether it is a list; else large covers side by side. */
	public boolean isList() {
		return lists().contains(name());
	}

	public void setList(boolean list) {
		Set<String> l = lists();
		if (list ? !l.add(name()) : !l.remove(name())) return;
		try (var e = DiscoverPrefs.store().editPreferenceStore()) {
			e.setStringArrayPref(DiscoverPrefs.CAR_ROWS_LIST, l.toArray(new String[0]));
			e.removePref(DiscoverPrefs.CAR_COVERS);
		}
	}

	public static List<CarRow> shown() {
		List<CarRow> l = ordered();
		Set<String> h = hidden();
		l.removeIf(r -> h.contains(r.name()));
		return l;
	}
}
