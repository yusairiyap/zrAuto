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

	@Test
	@Config(qualifiers = "w1067dp-h600dp-land-night-xhdpi")
	public void wide() throws Exception {
		start(MainActivity.class, "new 4 3", "radio 4 3", "recent 8 2");
		fill();
		a.showFragment(R.id.home_fragment);
		picture("discover-wide");
	}

	@Test
	@Config(qualifiers = "w411dp-h891dp-night-xhdpi")
	public void discovery() throws Exception {
		start(MainActivity.class, "ambience 2 1");
		a.showFragment(R.id.discover_fragment);
		picture("discovery-page");
	}
}
