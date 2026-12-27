package me.aap.fermata.ui;

import static org.junit.Assert.assertTrue;

import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;

import org.junit.Test;
import org.robolectric.annotation.Config;

import java.util.Map;
import java.util.TreeMap;

import me.aap.fermata.R;
import me.aap.fermata.ui.activity.MainActivity;
import me.aap.fermata.ui.view.Glass;

/** What is drawn again while a song plays on Home: the player's wave, and not the whole screen for it. */
public class HomeDrawsTest extends Pictures {
	private final Map<String, Integer> who = new TreeMap<>();
	private int frames;
	private int layouts;

	@Test
	@Config(qualifiers = "w1365dp-h853dp-land-night-300dpi")
	public void onlyTheWave() throws Exception {
		java.io.File dir = new java.io.File(System.getenv("SHOTS"), "covers");
		dir.mkdirs();
		for (String n : "midnight-exit paper-lanterns saturn-radio slow-morning neon-umbrella salt-and-static greenhouse left-lane-disco far-north-fm sugar-cloud".split(" ")) {
			android.graphics.Bitmap b = android.graphics.Bitmap.createBitmap(1280, 720, android.graphics.Bitmap.Config.ARGB_8888);
			b.eraseColor(0xFF000000 | n.hashCode());
			try (java.io.OutputStream o = new java.io.FileOutputStream(new java.io.File(dir, n + ".jpg"))) {
				b.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, o);
			}
		}
		looks(Glass.FROSTED, 1);
		start(MainActivity.class, "media 4 2", "lyrics 2 2", "ambience 2 2", "pages 4 1", "queue 2 3", "timer 2 1", "sleep 2 2",
				"youtube 2 2", "power 2 2", "new 4 2", "most 4 3");
		a.showFragment(R.id.home_fragment);
		run(8000);
		String s = "PICKER home playing " + measure();
		System.out.println(s);
		// The wave runs; the bars, drawn on a view as big as the screen, are only drawn again for what else changes.
		assertTrue(s, who.getOrDefault("Seek", 0) > 40);
		assertTrue(s, who.getOrDefault("FloatingBarsView", 0) < who.get("Seek") / 4);
		a.getMediaSessionCallback().onPause();
		run(3000);
		s = "PICKER home paused " + measure();
		System.out.println(s);
		assertTrue(s, frames < 25);
	}

	private String measure() {
		View root = a.getAppActivity().getWindow().getDecorView();
		who.clear();
		frames = 0;
		layouts = 0;
		boolean[] due = {false};
		ViewTreeObserver.OnPreDrawListener d = () -> {
			due[0] = true;
			return true;
		};
		ViewTreeObserver.OnGlobalLayoutListener g = () -> layouts++;
		root.getViewTreeObserver().addOnPreDrawListener(d);
		root.getViewTreeObserver().addOnGlobalLayoutListener(g);
		android.graphics.Bitmap bm = android.graphics.Bitmap.createBitmap(root.getWidth(), root.getHeight(), android.graphics.Bitmap.Config.ARGB_8888);
		android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());
		for (int i = 0; i < 250; i++) {
			run(20);
			if (!due[0]) continue;
			due[0] = false;
			frames++;
			dirty(root);
			// The view tree is drawn (and its loops go on) only when somebody looks.
			android.view.PixelCopy.request(a.getAppActivity().getWindow(), bm, c -> {}, h);
		}
		root.getViewTreeObserver().removeOnPreDrawListener(d);
		root.getViewTreeObserver().removeOnGlobalLayoutListener(g);
		return "5 s: frames=" + frames + " layouts=" + layouts + " " + who;
	}

	private boolean dirty(View v) {
		if ((v.getVisibility() != View.VISIBLE) || !v.isDirty()) return false;
		boolean in = false;
		if (v instanceof ViewGroup vg) for (int i = 0; i < vg.getChildCount(); i++) in |= dirty(vg.getChildAt(i));
		if (!in) {
			String n = v.getClass().getSimpleName();
			for (View p = v; (p.getParent() instanceof View q) && (p != null); p = q) {
				if (p.getClass().getName().contains(".home.widget.") || p.getClass().getSimpleName().endsWith("View")) {
					if (p != v) n = p.getClass().getSimpleName() + ">" + n;
					break;
				}
			}
			who.merge(n, 1, Integer::sum);
		}
		return true;
	}
}
