package me.aap.fermata.ui;

import org.junit.Test;
import org.robolectric.annotation.Config;

import me.aap.fermata.R;
import me.aap.fermata.addon.music.MusicPlayer;
import me.aap.fermata.ui.activity.MainActivity;
import me.aap.fermata.ui.home.HomeScreen;
import me.aap.fermata.ui.view.Glass;

/** See {@link Pictures}. */
public class PhonePicturesTest extends Pictures {
	@Test
	@Config(qualifiers = "w411dp-h891dp-night-xhdpi")
	public void phone() throws Exception {
		looks(Glass.FROSTED, 1);
		start(MainActivity.class, "media 4 2", "pages 4 1", "favorites 2 2", "playlists 2 2 \"openlast\":false", "ambience 4 2 \"style\":3", "data 2 2", "power 2 2");
		// Another song than the car's and the tablet's: Home takes its colours from the cover.
		MusicPlayer.play(a, songs, 1);
		a.showFragment(R.id.favorites_fragment);
		run(600);
		a.showFragment(R.id.home_fragment);
		picture("phone-home");
		HomeScreen.startEditing(a);
		run(1500);
		draw("phone-edit");
	}
}
