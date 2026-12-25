package me.aap.fermata.ui;

import org.junit.Test;
import org.robolectric.annotation.Config;

import me.aap.fermata.R;
import me.aap.fermata.addon.music.MusicPlayer;
import me.aap.fermata.ui.activity.MainActivity;
import me.aap.fermata.ui.activity.MainActivityPrefs;

/** See {@link Pictures}. */
public class PhonePicturesTest extends Pictures {
	@Test
	@Config(qualifiers = "w411dp-h891dp-night-xhdpi")
	public void phone() throws Exception {
		start(MainActivity.class, "media 4 2", "pages 4 1", "favorites 2 2", "playlists 2 2 \"openlast\":false", "ambience 4 2 \"style\":3", "data 2 2", "power 2 2");
		a.getPrefs().applyBooleanPref(MainActivityPrefs.LYRICS_ON, true);
		// Another song than the car's: Home takes its colours from the cover.
		MusicPlayer.play(a, songs, 1);
		a.getNavBar().findViewById(R.id.home_fragment).performClick();
		picture("phone-home");
		MusicPlayer.play(a, songs, 0);
		picture("phone-lyrics");
	}
}
