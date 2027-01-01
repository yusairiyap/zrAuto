package me.aap.fermata.discover;

import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import me.aap.fermata.R;

/**
 * The buttons beside play, previous and next on the screen of what plays that Android Auto draws. Saved by name in one setting,
 * the user's order, a removed one with a minus: never rename one.
 */
public enum CarButton {
	REWIND(R.string.rewind, 0, R.drawable.rw, true),
	FORWARD(R.string.fast_forward, 0, R.drawable.ff, true),
	FAVORITE(R.string.favorites_add, 0, R.drawable.favorite, true),
	PLAYLIST(R.string.playlist_add, R.string.car_button_playlist_sub, R.drawable.playlist_add, true),
	SHUFFLE(R.string.shuffle, 0, R.drawable.car_shuffle, true),
	REPEAT(R.string.repeat, 0, R.drawable.car_repeat, true),
	RADIO(R.string.radio_start, R.string.car_button_radio_sub, R.drawable.radio, true),
	TIMER(R.string.car_button_timer, R.string.car_button_timer_sub, R.drawable.timer, false),
	SPEED(R.string.car_button_speed, R.string.car_button_speed_sub, R.drawable.speed, false);

	@StringRes
	public final int title;
	/** 0 when the name says it all. */
	@StringRes
	public final int sub;
	@DrawableRes
	public final int icon;
	private final boolean first;

	CarButton(int title, int sub, int icon, boolean first) {
		this.title = title;
		this.sub = sub;
		this.icon = icon;
		this.first = first;
	}

	/** All of them in the user's order, each with whether it is shown. */
	@NonNull
	public static Map<CarButton, Boolean> all() {
		return parse(DiscoverPrefs.store().getStringPref(DiscoverPrefs.CAR_BUTTONS));
	}

	@NonNull
	static Map<CarButton, Boolean> parse(@Nullable String saved) {
		Map<CarButton, Boolean> m = new LinkedHashMap<>();
		if (saved != null) {
			for (String s : saved.split(",")) {
				boolean off = s.startsWith("-");
				String n = off ? s.substring(1) : s;
				for (CarButton b : values()) if (b.name().equals(n)) m.putIfAbsent(b, !off);
			}
		}
		// One added by an update goes last.
		for (CarButton b : values()) m.putIfAbsent(b, b.first);
		return m;
	}

	@NonNull
	public static List<CarButton> shown() {
		List<CarButton> l = new ArrayList<>();
		for (var e : all().entrySet()) if (e.getValue()) l.add(e.getKey());
		return l;
	}

	public static void setShown(CarButton b, boolean show) {
		Map<CarButton, Boolean> m = all();
		m.put(b, show);
		save(m);
	}

	public static void setOrder(List<String> names) {
		Map<CarButton, Boolean> was = all();
		Map<CarButton, Boolean> m = new LinkedHashMap<>();
		for (String n : names) {
			CarButton b = valueOf(n);
			m.put(b, was.get(b));
		}
		for (var e : was.entrySet()) m.putIfAbsent(e.getKey(), e.getValue());
		save(m);
	}

	private static void save(Map<CarButton, Boolean> m) {
		StringBuilder sb = new StringBuilder();
		for (var e : m.entrySet()) {
			if (sb.length() > 0) sb.append(',');
			if (!e.getValue()) sb.append('-');
			sb.append(e.getKey().name());
		}
		DiscoverPrefs.store().applyStringPref(DiscoverPrefs.CAR_BUTTONS, sb.toString());
	}
}
