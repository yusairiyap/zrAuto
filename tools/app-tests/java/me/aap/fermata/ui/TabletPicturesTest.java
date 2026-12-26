package me.aap.fermata.ui;

import org.junit.Test;
import org.robolectric.annotation.Config;

import me.aap.fermata.R;
import me.aap.fermata.addon.music.MusicPlayer;
import me.aap.fermata.ui.activity.MainActivity;
import me.aap.fermata.ui.view.Glass;

/** See {@link Pictures}. */
public class TabletPicturesTest extends Pictures {
	@Test
	@Config(qualifiers = "w1180dp-h820dp-land-night-xhdpi")
	public void tablet() throws Exception {
		looks(Glass.FROSTED, 1);
		start(MainActivity.class, "media 4 2", "queue 2 3 \"remove\":false,\"handle\":false", "ambience 2 2", "radio 4 2", "power 2 2", "data 2 2", "favorites 2 2", "playlists 2 2", "aio 2 1", "fuel 2 1");
		MusicPlayer.play(a, songs, 8);
		a.showFragment(R.id.favorites_fragment);
		run(600);
		a.showFragment(R.id.home_fragment);
		picture("tablet-home");
	}
}
