package me.aap.fermata.ui;

import org.junit.Test;
import org.robolectric.annotation.Config;

import me.aap.fermata.R;
import me.aap.fermata.ui.activity.MainActivity;
import me.aap.fermata.ui.activity.MainActivityPrefs;
import me.aap.fermata.ui.view.Glass;

/** The app's screens in one go, to look at a change of style. See {@link Pictures}. */
public class ExpressiveShotsTest extends Pictures {
	@Test
	@Config(qualifiers = "w411dp-h891dp-night-xhdpi")
	public void normal() throws Exception {
		tour("normal", Glass.NORMAL);
	}

	@Test
	@Config(qualifiers = "w411dp-h891dp-night-xhdpi")
	public void glass() throws Exception {
		tour("glass", Glass.FROSTED);
	}

	private void tour(String name, int style) throws Exception {
		Glass.applyStyle(MainActivityPrefs.get(), style);
		start(MainActivity.class, "media 4 2", "favorites 2 2", "playlists 2 2 \"openlast\":false", "data 2 2", "power 2 2");
		shot(name + "-music");
		for (int id : new int[]{R.id.home_fragment, R.id.favorites_fragment, R.id.playlists_fragment, R.id.audio_effects_fragment, R.id.settings_fragment,
				R.id.network_settings_fragment}) {
			a.showFragment(id);
			shot(name + "-" + a.getContext().getResources().getResourceEntryName(id));
		}
	}

	private void shot(String name) throws Exception {
		run(900);
		draw(name);
	}
}
