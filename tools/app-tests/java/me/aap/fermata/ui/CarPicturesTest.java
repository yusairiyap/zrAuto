package me.aap.fermata.ui;

import static org.robolectric.Shadows.shadowOf;

import android.content.ComponentName;
import android.content.pm.ActivityInfo;

import org.junit.Test;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import me.aap.fermata.R;
import me.aap.fermata.ui.activity.MainActivity;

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

	@Test
	@Config(qualifiers = "w1067dp-h600dp-land-night-xhdpi")
	public void car() throws Exception {
		addActivity();
		looks(me.aap.fermata.ui.view.Glass.FROSTED, 1);
		start(Car.class, "media 4 2", "queue 2 3 \"remove\":false,\"handle\":false", "lyrics 2 2", "fuel 2 1", "aio 2 1", "data 2 1", "favorites 2 2", "playlists 2 2", "ambience 2 2", "power 2 2");
		// Home takes its colours from the cover: on all three screens one that goes with the app's own blue and teal.
		me.aap.fermata.addon.music.MusicPlayer.play(a, songs, 5);
		a.showFragment(R.id.favorites_fragment);
		run(600);
		a.showFragment(R.id.home_fragment);
		picture("car-home");
	}
}
