package me.aap.fermata.ui;

import static org.robolectric.Shadows.shadowOf;

import android.content.ComponentName;
import android.content.pm.ActivityInfo;

import org.junit.Test;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import me.aap.fermata.R;
import me.aap.fermata.ui.activity.MainActivity;
import me.aap.fermata.ui.activity.MainActivityPrefs;

/** See {@link Pictures}. */
public class CarPicturesTest extends Pictures {
	/** The app on the car's screen: the same main screen, told so. */
	public static class Car extends MainActivity {
		@Override
		public boolean isCarActivity() {
			return true;
		}
	}

	/** The app's screen as Android Auto shows it, known to the system. */
	static void addActivity() throws Exception {
		String app = RuntimeEnvironment.getApplication().getPackageName();
		ActivityInfo i = new ActivityInfo(RuntimeEnvironment.getApplication().getPackageManager().getActivityInfo(
				new ComponentName(app, MainActivity.class.getName()), 0));
		i.name = Car.class.getName();
		shadowOf(RuntimeEnvironment.getApplication().getPackageManager()).addOrUpdateActivity(i);
	}

	private void car(String name) throws Exception {
		addActivity();
		looks(me.aap.fermata.ui.view.Glass.FROSTED, 1);
		// Three rows, sideways: the cards of two and three rows stand beside each other.
		MainActivityPrefs.get().applyIntPref(MainActivityPrefs.HOME_COLUMNS_AA, 3);
		start(Car.class, "media 4 2", "fuel 2 1", "aio 2 1", "queue 3 3 \"remove\":false,\"handle\":false", "lyrics 2 2", "data 2 1", "power 2 2", "ambience 2 1", "favorites 3 3");
		// Home takes its colours from the cover: on all three screens one that goes with the app's own blue and teal.
		me.aap.fermata.addon.music.MusicPlayer.play(a, songs, 5);
		a.showFragment(R.id.favorites_fragment);
		run(600);
		a.showFragment(R.id.home_fragment);
		picture(name);
	}

	/** The bars and the window's edge on a light screen, where a white line is not to be seen. */
	@Test
	@Config(qualifiers = "w1280dp-h480dp-land-notnight-xhdpi")
	public void light() throws Exception {
		MainActivityPrefs.get().applyIntPref(MainActivityPrefs.THEME_MAIN, MainActivityPrefs.THEME_LIGHT);
		MainActivityPrefs.get().applyIntPref(MainActivityPrefs.THEME_AA, MainActivityPrefs.THEME_LIGHT);
		car("car-light");
	}

	/** As in the user's car: the nav bar beside Android Auto's own, on the right. */
	@Test
	@Config(qualifiers = "w764dp-h480dp-land-notnight-hdpi")
	public void side() throws Exception {
		MainActivityPrefs.get().applyIntPref(MainActivityPrefs.THEME_MAIN, MainActivityPrefs.THEME_LIGHT);
		MainActivityPrefs.get().applyIntPref(MainActivityPrefs.THEME_AA, MainActivityPrefs.THEME_LIGHT);
		MainActivityPrefs.get().applyIntPref(MainActivityPrefs.NAV_BAR_POS_AA, me.aap.utils.ui.view.NavBarView.POSITION_RIGHT);
		car("car-side");
		a.showFragment(me.aap.fermata.R.id.layout_settings_fragment);
		run(1500);
		picture("car-side-settings");
	}

	@Test
	// Wide and low, as in many a dashboard (1920 x 720): nobody takes it for the tablet.
	@Config(qualifiers = "w1280dp-h480dp-land-night-xhdpi")
	public void car() throws Exception {
		car("car-home");
	}
}
