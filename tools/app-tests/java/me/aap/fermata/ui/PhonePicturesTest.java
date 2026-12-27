package me.aap.fermata.ui;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;

import org.junit.Test;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

import me.aap.fermata.R;
import me.aap.fermata.addon.music.MusicPlayer;
import me.aap.fermata.ui.activity.MainActivity;
import me.aap.fermata.ui.activity.MainActivityPrefs;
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
		MusicPlayer.play(a, songs, 2);
		a.showFragment(R.id.favorites_fragment);
		run(600);
		a.showFragment(R.id.home_fragment);
		picture("phone-home");
		HomeScreen.startEditing(a);
		run(1500);
		draw("phone-edit");
	}

	/** The player beside a cover full of words, in the two themes: the song's name must be the one that is read. */
	@Test
	@Config(qualifiers = "w411dp-h500dp-xhdpi")
	public void wordyCoverLight() throws Exception {
		MainActivityPrefs.get().applyIntPref(MainActivityPrefs.THEME_MAIN, MainActivityPrefs.THEME_LIGHT);
		wordy("player-wordy-light");
	}

	@Test
	@Config(qualifiers = "w411dp-h500dp-night-xhdpi")
	public void wordyCoverDark() throws Exception {
		wordy("player-wordy-dark");
	}

	private void wordy(String name) throws Exception {
		looks(Glass.FROSTED, 1);
		start(MainActivity.class, "media 4 2");
		a.showFragment(R.id.home_fragment);
		run(3000);
		Bitmap b = Bitmap.createBitmap(600, 600, Bitmap.Config.ARGB_8888);
		Canvas c = new Canvas(b);
		c.drawColor(0xFF1A1A1A);
		Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
		p.setColor(0xFFD9D2C0);
		c.drawRect(0, 0, 170, 600, p);
		p.setColor(Color.WHITE);
		p.setTextSize(46);
		for (int i = 0; i < 10; i++) c.drawText("0" + i + ". Angin Malam", 200, 60 + i * 58, p);
		View w = named(a.getActiveFragment().getView());
		View art = ReflectionHelpers.getField(w, "art");
		ReflectionHelpers.callInstanceMethod(art, "set", ClassParameter.from(Drawable.class, new BitmapDrawable(a.getContext().getResources(), b)));
		run(1200);
		draw(name);
	}

	private static View named(View v) {
		if (v.getClass().getSimpleName().equals("MediaWidget")) return v;
		if (v instanceof ViewGroup g) for (int i = 0; i < g.getChildCount(); i++) {
			View f = named(g.getChildAt(i));
			if (f != null) return f;
		}
		return null;
	}
}
