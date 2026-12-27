package me.aap.fermata.ui;

import org.junit.Test;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

import java.util.ArrayList;
import java.util.List;

import me.aap.fermata.R;
import me.aap.fermata.discover.NewReleases;
import me.aap.fermata.discover.PlayHistory;
import me.aap.fermata.discover.RadioPlayer;
import me.aap.fermata.discover.Song;
import me.aap.fermata.media.lib.MediaLib.PlayableItem;
import me.aap.fermata.ui.activity.MainActivity;

/** See {@link Pictures}: the cards and the page of radio, new releases and what was played.
 * One at a time ({@code --tests "*DiscoverShotsTest.phone"}): a second screen in the same process does not start playing. */
public class DiscoverShotsTest extends Pictures {
	private void fill() {
		long now = System.currentTimeMillis();
		List<Song> l = new ArrayList<>();
		for (PlayableItem i : songs) {
			Song s = Song.of(i);
			l.add(new Song(s.id, s.title, s.artist, now - l.size() * 30 * 3600_000L, l.size() % 4 + 1));
		}
		ClassParameter<?> p = ClassParameter.from(List.class, l);
		ReflectionHelpers.callInstanceMethod(PlayHistory.get(), "save", p);
		ReflectionHelpers.callInstanceMethod(NewReleases.get(), "save", p);
		ReflectionHelpers.callInstanceMethod(RadioPlayer.get(), "save", ClassParameter.from(List.class, l.subList(3, 6)));
		// The covers of the moods' songs.
		var e = me.aap.utils.app.App.get().getSharedPreferences("radio_stations", 0).edit();
		int n = 0;
		for (var m : me.aap.fermata.discover.Mood.values()) {
			StringBuilder b = new StringBuilder();
			for (int k = 0; k < 4; k++) b.append((k == 0) ? "" : ",").append(songs.get((n * 3 + k * 2 + k / 2) % songs.size()).getId().replaceAll(".*:", ""));
			e.putString("art:" + m.name(), b.toString());
			n++;
		}
		// The genres some of what was played is of.
		for (int i = 0; i < 6; i++) e.putString("kind:" + l.get(i).videoId(), (i % 3 == 0) ? "KPOP,PARTY" : "ROCK");
		e.apply();
	}

	@Test
	@Config(qualifiers = "w411dp-h891dp-night-xhdpi")
	public void phone() throws Exception {
		start(MainActivity.class, "new 4 2", "radio 4 2", "recent 4 2 \"look\":1", "new 2 2", "radio 2 2 \"look\":1");
		fill();
		a.showFragment(R.id.home_fragment);
		picture("discover-phone");
	}

	@Test
	@Config(qualifiers = "w411dp-h2000dp-night-xhdpi")
	public void page() throws Exception {
		start(MainActivity.class, "new 4 2");
		a.showFragment(R.id.car_media_fragment);
		picture("discover-page");
	}

	/** Rows of the library being started, and the buttons of a row of covers half way through it. */
	@Test
	@Config(qualifiers = "w411dp-h891dp-xhdpi")
	public void rows() throws Exception {
		start(MainActivity.class, "radio 4 1", "queue 4 2", "favorites 4 2", "playlists 4 2");
		fill();
		a.showFragment(R.id.home_fragment);
		run(4000);
		rows(a.getActiveFragment().getView());
		run(900);
		draw("rows-loading");
	}

	private void rows(android.view.View v) {
		if (v instanceof me.aap.fermata.ui.home.RowArrows r) r.getChildAt(2).performClick();
		if (v.getClass().getSimpleName().matches("QueueWidget|FavoritesWidget|PlaylistsWidget")) {
			List<?> l = ReflectionHelpers.getField(v, "rows");
			for (Object row : l.subList(1, 2)) {
				String id = ReflectionHelpers.callStaticMethod(v.getClass().getSuperclass(), "idOf", ClassParameter.from(row.getClass(), row));
				ReflectionHelpers.callInstanceMethod(v.getClass().getSuperclass(), v, "setPending", ClassParameter.from(String.class, id));
			}
		}
		if (v instanceof android.view.ViewGroup g) for (int i = 0; i < g.getChildCount(); i++) rows(g.getChildAt(i));
	}

	/** New releases looked for by itself, which can take minutes, stays as it is; asked for with its button, the old ones step back. */
	@Test
	@Config(qualifiers = "w411dp-h891dp-xhdpi")
	public void onlyAskedForIsDimmed() throws Exception {
		start(MainActivity.class, "new 4 2");
		fill();
		a.showFragment(R.id.home_fragment);
		run(3000);
		android.view.View w = named(a.getActiveFragment().getView(), "NewReleasesWidget");
		Class<?> songs = w.getClass().getSuperclass();
		android.view.View list = ReflectionHelpers.getField(w, "list");
		looking(true);
		org.junit.Assert.assertEquals("greyed out by itself", 1f, list.getAlpha(), 0.01f);
		ReflectionHelpers.setField(w, "asked", true);
		ReflectionHelpers.callInstanceMethod(songs, w, "render");
		run(600);
		org.junit.Assert.assertEquals(0.45f, list.getAlpha(), 0.01f);
		looking(false);
		org.junit.Assert.assertEquals("left dimmed", 1f, list.getAlpha(), 0.01f);
		looking(true);
		org.junit.Assert.assertEquals("the next look by itself", 1f, list.getAlpha(), 0.01f);
		looking(false);
	}

	private static void looking(boolean on) {
		ReflectionHelpers.setField(NewReleases.get(), "loading", on);
		ReflectionHelpers.callInstanceMethod(NewReleases.get(), "changed");
		run(600);
	}

	private static android.view.View named(android.view.View v, String name) {
		if (v.getClass().getSimpleName().equals(name)) return v;
		if (v instanceof android.view.ViewGroup g) for (int i = 0; i < g.getChildCount(); i++) {
			android.view.View f = named(g.getChildAt(i), name);
			if (f != null) return f;
		}
		return null;
	}

	/** Every small size: one cell high in three widths, and one cell. */
	@Test
	@Config(qualifiers = "w411dp-h891dp-night-xhdpi")
	public void small() throws Exception {
		start(MainActivity.class, "radio 3 1", "new 1 1", "new 4 1", "recent 2 1", "most 2 1", "most 1 1", "radio 1 2", "recent 2 2", "most 4 2", "most 4 2 \"look\":1");
		fill();
		a.showFragment(R.id.home_fragment);
		picture("discover-small");
	}

	/** A mood being started, then playing; New releases looked for again. */
	@Test
	@Config(qualifiers = "w411dp-h891dp-night-xhdpi")
	public void states() throws Exception {
		start(MainActivity.class, "radio 4 2", "radio 3 1", "recent 4 2", "new 4 2");
		fill();
		a.showFragment(R.id.home_fragment);
		run(3000);
		ReflectionHelpers.setField(RadioPlayer.get(), "loading", "mood:CHILL");
		ReflectionHelpers.setField(NewReleases.get(), "loading", true);
		ReflectionHelpers.callInstanceMethod(RadioPlayer.get(), "changed");
		ReflectionHelpers.callInstanceMethod(NewReleases.get(), "changed");
		run(900);
		draw("discover-loading");
		ReflectionHelpers.setField(RadioPlayer.get(), "loading", null);
		ReflectionHelpers.setField(NewReleases.get(), "loading", false);
		me.aap.utils.app.App.get().getSharedPreferences("radio_stations", 0).edit().putBoolean("active", true)
				.putString("station", "{\"i\":\"mood:CHILL\",\"t\":\"CHILL\"}").apply();
		ReflectionHelpers.callInstanceMethod(RadioPlayer.get(), "changed");
		ReflectionHelpers.callInstanceMethod(NewReleases.get(), "changed");
		run(2500);
		draw("discover-playing");
	}

	@Test
	@Config(qualifiers = "w1067dp-h600dp-land-night-xhdpi")
	public void wide() throws Exception {
		start(MainActivity.class, "new 4 3", "radio 4 3", "recent 8 2");
		fill();
		a.showFragment(R.id.home_fragment);
		picture("discover-wide");
	}

	/** All the moods and genres. */
	@Test
	@Config(qualifiers = "w411dp-h1200dp-night-xhdpi")
	public void genres() throws Exception {
		start(MainActivity.class, "radio 4 6");
		fill();
		a.showFragment(R.id.home_fragment);
		picture("discover-genres");
	}

	@Test
	@Config(qualifiers = "w411dp-h891dp-night-xhdpi")
	public void discovery() throws Exception {
		start(MainActivity.class, "ambience 2 1");
		a.showFragment(R.id.discover_fragment);
		picture("discovery-page");
	}

	/** The rows of Android Auto's media screen, some of them lists. */
	@Test
	@Config(qualifiers = "w1000dp-h900dp-land-night-xhdpi")
	public void carRowsTablet() throws Exception {
		carRows("car-rows-tablet");
	}

	@Test
	@Config(qualifiers = "w384dp-h1100dp-night-xhdpi")
	public void carRowsPhone() throws Exception {
		carRows("car-rows-phone");
	}

	private void carRows(String name) throws Exception {
		start(MainActivity.class, "ambience 2 1");
		me.aap.fermata.discover.CarRow.RECENT.setList(true);
		me.aap.fermata.discover.CarRow.MOODS.setList(true);
		a.showFragment(R.id.car_media_fragment);
		picture(name);
	}

	/** Long press on a mood. */
	@Test
	@Config(qualifiers = "w411dp-h891dp-night-xhdpi")
	public void moodMenu() throws Exception {
		start(MainActivity.class, "radio 4 2", "radio 3 1", "most 4 2 \"look\":1");
		fill();
		a.showFragment(R.id.home_fragment);
		run(2500);
		android.view.View v = tile(a.getAppActivity().getWindow().getDecorView());
		v.performLongClick();
		run(1200);
		draw("discover-menu");
	}

	private static android.view.View tile(android.view.View v) {
		if (v.isLongClickable() && "Rock".contentEquals(String.valueOf(v.getContentDescription()))) return v;
		if (v instanceof android.view.ViewGroup g) {
			for (int i = 0; i < g.getChildCount(); i++) {
				android.view.View f = tile(g.getChildAt(i));
				if (f != null) return f;
			}
		}
		return null;
	}
}
