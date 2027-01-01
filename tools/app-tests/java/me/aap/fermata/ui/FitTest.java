package me.aap.fermata.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.graphics.Rect;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import me.aap.fermata.R;
import me.aap.fermata.ui.activity.MainActivityPrefs;
import me.aap.fermata.ui.fragment.SettingsFragment;
import me.aap.utils.pref.PreferenceView;

/** Nothing in a settings row runs through something else, a long menu stays a card, the panel follows its size. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "w384dp-h832dp-xhdpi")
public class FitTest extends ScreenTest {
	private int dp(float v) {
		return Math.round(v * a.getContext().getResources().getDisplayMetrics().density);
	}

	private static void rows(View v, List<PreferenceView> to) {
		if (!v.isShown()) return;
		if (v instanceof PreferenceView p) to.add(p);
		else if (v instanceof ViewGroup g) for (int i = 0; i < g.getChildCount(); i++) rows(g.getChildAt(i), to);
	}

	private static Rect at(View v) {
		return new Rect(v.getLeft(), v.getTop(), v.getRight(), v.getBottom());
	}

	@Test
	public void rowsDoNotRunIntoEachOther() {
		open();
		Set<String> pages = new HashSet<>();
		Set<Integer> own = new HashSet<>();
		for (int p : new int[]{R.id.home_settings_fragment, R.id.theme_settings_fragment, R.id.glass_settings_fragment, R.id.layout_settings_fragment,
				R.id.fab_settings_fragment, R.id.info_overlay_fragment, R.id.car_media_fragment, R.id.car_buttons_fragment, R.id.discover_fragment,
				R.id.network_settings_fragment, R.id.privacy_settings_fragment, R.id.power_settings_fragment, R.id.sleep_settings_fragment}) {
			own.addAll(me.aap.fermata.ui.fragment.SettingsAccess.titles(p));
		}
		List<String> wrong = new ArrayList<>();
		int seen = 0;
		int sliders = 0;
		for (var e : SettingsFragment.buildSearchIndex(a)) {
			// Pages of their own (some with a moving preview, slow here) have other rows.
			if (own.contains(e.item.id()) || !pages.add(String.valueOf(e.item.path()))) continue;
			// The add-on modules' own texts are not in this build.
			if (String.valueOf(e.item.path()).startsWith(a.getContext().getString(R.string.addons))) continue;
			// (Moves for as long as it is open: the simulated clock never gets through it.)
			if ("Welcome and setup".contentEquals(e.item.title())) {
				pages.remove(String.valueOf(e.item.path()));
				continue;
			}
			long t = System.nanoTime();
			e.item.open().run();
			run(100);
			long ms = (System.nanoTime() - t) / 1000000;
			if (ms > 700) System.out.println("FIT slow page " + e.item.path() + " " + ms + "ms " + a.getActiveFragment().getClass().getSimpleName());
			if (!(a.getActiveFragment() instanceof SettingsFragment f) || (f.getView() == null)) continue;
			List<PreferenceView> l = new ArrayList<>();
			rows(f.getView(), l);
			for (PreferenceView r : l) {
				if (r.getHeight() == 0) continue;
				seen++;
				String name = e.item.path() + " > " + r.getTitleView().getText();
				List<View> parts = new ArrayList<>();
				for (int i = 0; i < r.getChildCount(); i++) {
					View c = r.getChildAt(i);
					if ((c.getVisibility() == View.VISIBLE) && (c.getWidth() > 0) && (c.getHeight() > 0)) parts.add(c);
				}
				if (r.findViewById(me.aap.utils.R.id.pref_footer) instanceof android.widget.SeekBar) sliders++;
				for (int i = 0; i < parts.size(); i++) {
					for (int k = i + 1; k < parts.size(); k++) {
						Rect x = at(parts.get(i));
						if (x.intersect(at(parts.get(k))) && (x.width() > 1) && (x.height() > dp(6))) {
							wrong.add(name + ": " + x + " of " + parts.get(i).getClass().getSimpleName() + " and " + parts.get(k).getClass().getSimpleName());
						}
					}
				}
				View value = r.findViewById(me.aap.utils.R.id.pref_value);
				if ((value instanceof android.widget.CompoundButton) && value.isShown()) {
					for (TextView x : new TextView[]{r.getTitleView(), r.getSubtitleView()}) {
						if (x.isShown() && (value.getLeft() - x.getRight() < dp(8))) wrong.add(name + ": text against the switch");
					}
				}
			}
		}
		// (The last page may have a picture that moves for as long as it shows: the next test would wait for it.)
		a.showFragment(R.id.favorites_fragment);
		run(1000);
		System.out.println("FIT rows " + seen + " sliders " + sliders + " pages " + pages.size());
		assertTrue("rows " + seen + ", sliders " + sliders, (seen > 60) && (sliders > 5));
		assertTrue(String.join("\n", wrong), wrong.isEmpty());
	}

	@Test
	public void aLongMenuIsACard() {
		open();
		a.showFragment(R.id.favorites_fragment);
		run(300);
		var m = (me.aap.utils.ui.menu.OverlayMenuView) a.getContextMenu();
		m.show(b -> {
			for (int i = 0; i < 60; i++) b.addItem(1000 + i, R.drawable.play, "Entry " + i);
		});
		run(600);
		View parent = (View) m.getParent();
		assertTrue(m.getHeight() + " of " + parent.getHeight(), m.getHeight() <= parent.getHeight() * 0.7f);
		assertTrue(m.getHeight() > parent.getHeight() * 0.4f);
		assertTrue("scrolls", m.canScrollVertically(1));
		assertTrue(m.isVerticalFadingEdgeEnabled());
		m.scrollTo(0, 5000);
		run(100);
		m.hide();
		run(600);
		m.show(b -> {
			for (int i = 0; i < 3; i++) b.addItem(1000 + i, R.drawable.play, "Entry " + i);
		});
		run(600);
		assertEquals(0, m.getScrollY());
		assertTrue("as tall as its entries", m.getHeight() < parent.getHeight() * 0.3f);
	}

	/** Opened on a row or on the panel's own button, long or short, a menu keeps a gap to the control panel. */
	@Test
	public void aMenuKeepsOffThePanel() {
		open();
		a.showFragment(R.id.favorites_fragment);
		run(300);
		var cp = a.getControlPanel();
		cp.findViewById(R.id.seek_bar).setEnabled(true);
		cp.setVisibility(View.VISIBLE);
		run(600);
		int[] at = new int[2];
		cp.getLocationOnScreen(at);
		int panel = at[1];
		for (int id : new int[]{R.id.context_menu, R.id.control_menu}) {
			for (float y : new float[]{-1f, 200f, panel - 20f, panel + 20f}) {
				for (int n : new int[]{3, 40}) {
					var m = (me.aap.utils.ui.menu.OverlayMenuView) a.findViewById(id);
					if (y >= 0) me.aap.fermata.ui.view.MenuStyle.recordTouch(android.view.MotionEvent.obtain(0, 0, android.view.MotionEvent.ACTION_DOWN, 300f, y, 0));
					m.show(b -> {
						for (int i = 0; i < n; i++) b.addItem(1000 + i, R.drawable.play, "Entry " + i);
					});
					run(600);
					m.getLocationOnScreen(at);
					String what = "touch " + y + ", " + n + " entries: " + at[1] + " to " + (at[1] + m.getHeight()) + ", panel at " + panel;
					assertTrue(what, at[1] + m.getHeight() <= panel - dp(11));
					assertTrue(what, at[1] >= dp(11));
					m.hide();
					run(2000);
				}
			}
		}
	}

	@Test
	public void thePanelFollowsItsSize() {
		open();
		a.showFragment(R.id.favorites_fragment);
		run(300);
		var cp = a.getControlPanel();
		cp.findViewById(R.id.seek_bar).setEnabled(true);
		cp.setVisibility(View.VISIBLE);
		run(600);
		int before = 0;
		int button = 0;
		for (float f = 0.5f; f < 2.01f; f += 0.1f) {
			a.getPrefs().applyFloatPref(MainActivityPrefs.CONTROL_PANEL_SIZE, f);
			run(300);
			View play = cp.findViewById(R.id.control_play_pause);
			System.out.println("FIT panel " + f + " height " + cp.getHeight() + " play " + play.getWidth() + "x" + play.getHeight() + " seek " +
					cp.findViewById(R.id.seek_bar).getWidth());
			assertTrue("size " + f + ": " + cp.getHeight() + " after " + before, cp.getHeight() > before);
			assertTrue("size " + f, play.getHeight() > button);
			assertTrue("room to seek at " + f, cp.findViewById(R.id.seek_bar).getWidth() >= dp(48));
			assertTrue(cp.findViewById(R.id.control_next).getRight() <= cp.getWidth());
			before = cp.getHeight();
			button = play.getHeight();
		}
		a.getPrefs().removePref(MainActivityPrefs.CONTROL_PANEL_SIZE);
	}

	@Test
	public void theTransitionEditorHasTheScreen() {
		open();
		a.showFragment(R.id.favorites_fragment);
		run(300);
		var cp = a.getControlPanel();
		cp.setVisibility(View.VISIBLE);
		run(600);
		View nb = a.getNavBar();
		assertTrue(nb.isShown() && cp.isShown());
		a.showFragment(R.id.transition_settings_fragment);
		run(900);
		assertTrue("nav bar", !nb.isShown());
		assertTrue("panel", !cp.isShown());
		assertTrue("tool bar", a.getToolBar().isShown());
		a.showFragment(R.id.favorites_fragment);
		run(900);
		assertTrue("nav bar back", nb.isShown() && (nb.getAlpha() == 1f));
		// (Nothing plays here, so it is not on screen: only no longer kept away.)
		assertTrue("panel back", !cp.isSuppressed());
		a.showFragment(R.id.transition_settings_fragment);
		run(900);
		a.showFragment(R.id.home_fragment);
		run(900);
		assertTrue("nav bar on Home", nb.isShown());
		assertTrue("no panel on Home", !cp.isShown());
	}

	/** Left in the middle of its own entrance, Home stayed on screen behind the pages after it. */
	@Test
	public void homeLeftEarlyIsGone() {
		open();
		a.showFragment(R.id.home_fragment);
		run(30);
		a.showFragment(R.id.music_addon);
		run(1500);
		a.showFragment(R.id.settings_fragment);
		run(1500);
		int hidden = 0;
		for (var f : a.getSupportFragmentManager().getFragments()) {
			if (!f.isHidden() || (f.getView() == null)) continue;
			hidden++;
			assertEquals(f.getClass().getSimpleName(), View.GONE, f.getView().getVisibility());
		}
		assertTrue("" + hidden, hidden >= 1);
	}
}
