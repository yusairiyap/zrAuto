package me.aap.fermata.discover;

import androidx.annotation.DrawableRes;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;

import me.aap.fermata.R;

/** The ready-made radio stations: a search finds a song to start from (another one each time), and its radio goes on. */
public enum Mood {
	CHILL(R.string.mood_chill, "chill songs", R.drawable.mood_chill, 0xFF1E8E7E),
	ROAD(R.string.mood_road, "road trip songs", R.drawable.car, 0xFFD9822B),
	WORKOUT(R.string.mood_workout, "workout music songs", R.drawable.mood_workout, 0xFFC93C4B),
	PARTY(R.string.mood_party, "party dance hits", R.drawable.mood_party, 0xFF9B3FD0),
	FOCUS(R.string.mood_focus, "lofi beats", R.drawable.ambience_window, 0xFF3F6FD0),
	HAPPY(R.string.mood_happy, "feel good songs", R.drawable.thumb_up, 0xFFB8860B),
	LOVE(R.string.mood_love, "love songs", R.drawable.favorite_filled, 0xFFC2407F),
	ACOUSTIC(R.string.mood_acoustic, "acoustic pop songs", R.drawable.music, 0xFF8A5A3C),
	THROWBACK(R.string.mood_throwback, "2000s hits official video", R.drawable.refresh, 0xFF5C6BC0),
	CALM(R.string.mood_calm, "calm piano music", R.drawable.sleep, 0xFF455A9A);

	@StringRes
	public final int title;
	final String query;
	@DrawableRes
	public final int icon;
	public final int color;

	Mood(int title, String query, int icon, int color) {
		this.title = title;
		this.query = query;
		this.icon = icon;
		this.color = color;
	}

	@Nullable
	public static Mood find(String name) {
		for (Mood m : values()) if (m.name().equals(name)) return m;
		return null;
	}
}
