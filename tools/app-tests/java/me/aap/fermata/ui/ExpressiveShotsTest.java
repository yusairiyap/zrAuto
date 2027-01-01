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

	@Test
	@Config(qualifiers = "w360dp-h640dp-night-xhdpi")
	public void small() throws Exception {
		tour("small", Glass.FROSTED);
	}

	@Test
	@Config(qualifiers = "w800dp-h1280dp-night-hdpi")
	public void tablet() throws Exception {
		tour("tablet", Glass.FROSTED);
	}

	@Test
	@Config(qualifiers = "w1280dp-h800dp-land-night-hdpi")
	public void wide() throws Exception {
		tour("wide", Glass.FROSTED);
	}

	/** A usual car screen: 1146x720 at 240 dpi. */
	@Test
	@Config(qualifiers = "w764dp-h480dp-land-night-hdpi")
	public void car() throws Exception {
		CarPicturesTest.addActivity();
		tour("car", Glass.FROSTED, CarPicturesTest.Car.class);
	}

	/** Settings rows with a slider or a box, a long menu, the panel's sizes and the transition screen's editor. */
	@Test
	@Config(qualifiers = "w384dp-h832dp-night-xhdpi")
	public void rows() throws Exception {
		rows("rows", MainActivity.class);
	}

	@Test
	@Config(qualifiers = "w764dp-h480dp-land-night-hdpi")
	public void rowsCar() throws Exception {
		CarPicturesTest.addActivity();
		rows("rowscar", CarPicturesTest.Car.class);
	}

	private void rows(String name, Class<? extends MainActivity> type) throws Exception {
		Glass.applyStyle(MainActivityPrefs.get(), Glass.FROSTED);
		start(type, "media 4 2");
		a.getMediaSessionCallback().onSeekTo(90_000);
		run(1500);
		var index = me.aap.fermata.ui.fragment.SettingsFragment.buildSearchIndex(a);
		String[] pages = {"Audio delay", "Comments width (%)", "Try to skip advertising", "Key bindings", "Control panel size"};
		for (String t : pages) {
			boolean found = false;
			for (var e : index) {
				if (!t.contentEquals(e.item.title()) || found) continue;
				found = true;
				e.item.open().run();
				shot(name + "-" + t.replaceAll("[^A-Za-z]+", "_"));
			}
			if (!found) System.out.println("FIT not found: " + t);
		}
		for (float f : new float[]{0.5f, 1f, 1.15f, 1.4f, 2f}) {
			a.getPrefs().applyFloatPref(a.isCarActivity() ? MainActivityPrefs.CONTROL_PANEL_SIZE_AA : MainActivityPrefs.CONTROL_PANEL_SIZE, f);
			shot(name + "-panel" + Math.round(f * 100));
		}
		a.getPrefs().applyFloatPref(a.isCarActivity() ? MainActivityPrefs.CONTROL_PANEL_SIZE_AA : MainActivityPrefs.CONTROL_PANEL_SIZE, 1f);
		// (Back at its usual size on the screen.)
		run(600);
		a.getContextMenu().show(b -> {
			b.setTitle("Add action");
			for (var x : me.aap.fermata.action.Action.getAll()) b.addItem(android.view.View.generateViewId(), R.drawable.play, x.getName());
		});
		shot(name + "-menu");
		((android.view.View) a.getContextMenu()).scrollBy(0, 400);
		shot(name + "-menu2");
		a.getContextMenu().hide();
		run(400);
		a.showFragment(R.id.transition_settings_fragment);
		shot(name + "-transition");
		a.showFragment(R.id.favorites_fragment);
		shot(name + "-after");
	}

	/** The settings pages that are built in code. PAGES=name,name takes only those. */
	@Test
	@Config(qualifiers = "w384dp-h1500dp-night-xhdpi")
	public void pages() throws Exception {
		pages("pages", MainActivity.class);
	}

	@Test
	@Config(qualifiers = "w764dp-h480dp-land-night-hdpi")
	public void pagesCar() throws Exception {
		CarPicturesTest.addActivity();
		pages("pagescar", CarPicturesTest.Car.class);
	}

	private void pages(String name, Class<? extends MainActivity> type) throws Exception {
		Glass.applyStyle(MainActivityPrefs.get(), Glass.FROSTED);
		start(type, "media 4 2");
		String only = System.getenv("PAGES");
		for (int id : new int[]{R.id.captions_fragment, R.id.lyrics_fragment, R.id.car_mode_fragment, R.id.all_in_one_fragment, R.id.key_tester_fragment,
				R.id.diagnostic_log_fragment, R.id.info_overlay_fragment, R.id.fab_settings_fragment, R.id.nav_tabs_fragment, R.id.search_settings_fragment,
				R.id.sleep_settings_fragment, R.id.power_settings_fragment, R.id.spotify_import_fragment, R.id.theme_settings_fragment,
				R.id.glass_settings_fragment, R.id.transition_settings_fragment}) {
			String n = a.getContext().getResources().getResourceEntryName(id).replace("_fragment", "");
			if ((only != null) && !java.util.List.of(only.split(",")).contains(n)) continue;
			a.showFragment(id);
			shot(name + "-" + n);
		}
		if (only != null) {
			a.getPrefs().applyBooleanPref(MainActivityPrefs.DEBUG_LOG_MENU, true);
			a.showFragment(R.id.favorites_fragment);
			run(600);
			new me.aap.fermata.ui.fragment.NavBarMediator().showMenu(a);
			shot(name + "-mainmenu");
		}
	}

	private void tour(String name, int style) throws Exception {
		tour(name, style, MainActivity.class);
	}

	private void tour(String name, int style, Class<? extends MainActivity> type) throws Exception {
		Glass.applyStyle(MainActivityPrefs.get(), style);
		start(type, "media 4 2", "favorites 2 2", "playlists 2 2 \"openlast\":false", "data 2 2", "power 2 2", "data 2 1", "power 2 1", "radio 4 2", "fuel 2 1",
				"aio 2 1", "ambience 2 2", "lyrics 2 2");
		// Somewhere in the song: what was played is seen.
		a.getMediaSessionCallback().onSeekTo(90_000);
		run(2500);
		shot(name + "-music");
		for (int id : new int[]{R.id.home_fragment, R.id.favorites_fragment, R.id.playlists_fragment, R.id.settings_fragment,
				R.id.network_settings_fragment, R.id.car_media_fragment, R.id.car_buttons_fragment, R.id.data_usage_addon, R.id.power_usage_addon, R.id.downloads_addon,
				R.id.ambience_addon, R.id.audio_effects_fragment}) {
			a.showFragment(id);
			shot(name + "-" + a.getContext().getResources().getResourceEntryName(id));
		}
	}

	private void shot(String name) throws Exception {
		run(900);
		draw(name);
	}
}
