package me.aap.fermata.ui;

import android.graphics.Bitmap;
import android.os.Handler;
import android.os.Looper;
import android.view.PixelCopy;
import android.view.Window;

import org.junit.Assume;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;

import me.aap.fermata.R;
import me.aap.fermata.ui.activity.MainActivityPrefs;
import me.aap.fermata.ui.fragment.SettingsFragment;
import me.aap.fermata.ui.welcome.WelcomeWizard;

/** Not a test: draws the settings pages, only with SHOTS set to the folder they go to. */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 34)
public class SettingsShotsTest extends ScreenTest {
	private static final String OUT = System.getenv("SHOTS");
	private static final int[] PAGES = {R.id.layout_settings_fragment, R.id.network_settings_fragment, R.id.car_media_fragment};

	@Test
	@Config(qualifiers = "w411dp-h891dp-night-xhdpi")
	public void phone() throws Exception {
		shots("phone");
	}

	@Test
	@Config(qualifiers = "w1067dp-h600dp-land-night-xhdpi")
	public void wide() throws Exception {
		shots("wide");
	}

	/** Pages where a picture took the place of a paragraph. */
	@Test
	@Config(qualifiers = "w384dp-h832dp-night-xhdpi")
	public void hints() throws Exception {
		Assume.assumeNotNull(OUT);
		System.setProperty("robolectric.pixelCopyRenderMode", "hardware");
		MainActivityPrefs.get().applyBooleanPref(WelcomeWizard.DONE, true);
		open();
		for (int p : new int[]{R.id.diagnostic_log_fragment, R.id.power_settings_fragment, R.id.sleep_settings_fragment}) {
			a.showFragment(p);
			String n = a.getContext().getResources().getResourceEntryName(p);
			picture("hints-" + n);
			scrollTo(a.getAppActivity().getWindow().getDecorView(), R.string.power_tip_music, R.string.sleep_score_regular);
			picture("hints-" + n + "-down");
		}
		me.aap.fermata.ui.view.ShareSheet.show(a, new me.aap.fermata.share.ShareOffer("Phone", "A song", me.aap.fermata.share.ShareOffer.KIND_ITEM,
				java.util.List.of(new me.aap.fermata.share.ShareEntry(me.aap.fermata.share.ShareEntry.YOUTUBE, "abcdefghijk", "A song", "Artist", 1000, false, 0, 0))));
		picture("hints-share");
	}

	private void scrollTo(android.view.View v, int... texts) {
		if (v instanceof android.widget.TextView t) {
			for (int i : texts) {
				if (t.getText().toString().equals(a.getContext().getString(i))) t.requestRectangleOnScreen(new android.graphics.Rect(0, 0, t.getWidth(), t.getHeight() + 500), true);
			}
		} else if (v instanceof android.view.ViewGroup g) {
			for (int i = 0; i < g.getChildCount(); i++) scrollTo(g.getChildAt(i), texts);
		}
	}

	private void shots(String name) throws Exception {
		Assume.assumeNotNull(OUT);
		System.setProperty("robolectric.pixelCopyRenderMode", "hardware");
		MainActivityPrefs.get().applyBooleanPref(WelcomeWizard.DONE, true);
		open();
		a.showFragment(R.id.settings_fragment);
		picture(name + "-root");
		SettingsFragment f = (SettingsFragment) a.getActiveFragment();
		for (Object s : new Object[]{SettingsFragment.SHOW_KEY_BINDINGS, SettingsFragment.SHOW_DIM_SETTINGS}) {
			f.setInput(s);
			picture(name + "-" + s);
		}
		for (int p : PAGES) {
			a.showFragment(p);
			picture(name + "-" + a.getContext().getResources().getResourceEntryName(p));
		}
		a.showFragment(R.id.search_settings_fragment);
		run(800);
		android.widget.EditText et = find(a.getAppActivity().getWindow().getDecorView());
		picture(name + "-search-empty");
		for (String q : new String[]{"dark", "steering wheel", "gaples", "crossfade"}) {
			et.setText(q);
			picture(name + "-search-" + q.replace(' ', '_'));
		}
	}

	private static android.widget.EditText find(android.view.View v) {
		if ((v instanceof android.widget.EditText e) && v.isShown()) return e;
		if (v instanceof android.view.ViewGroup g) {
			for (int i = 0; i < g.getChildCount(); i++) {
				android.widget.EditText e = find(g.getChildAt(i));
				if (e != null) return e;
			}
		}
		return null;
	}

	private void picture(String name) throws Exception {
		run(1500);
		Window w = a.getAppActivity().getWindow();
		Bitmap bm = Bitmap.createBitmap(w.getDecorView().getWidth(), w.getDecorView().getHeight(), Bitmap.Config.ARGB_8888);
		for (int i = 0; i < 6; i++) {
			PixelCopy.request(w, bm, c -> {
			}, new Handler(Looper.getMainLooper()));
			run(60);
		}
		try (OutputStream o = new FileOutputStream(new File(OUT, name + ".png"))) {
			bm.compress(Bitmap.CompressFormat.PNG, 100, o);
		}
	}
}
