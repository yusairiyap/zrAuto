package me.aap.fermata.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.view.View;
import android.view.ViewGroup;

import androidx.activity.BackEventCompat;
import androidx.recyclerview.widget.RecyclerView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

import me.aap.fermata.R;
import me.aap.fermata.ui.activity.MainActivity;
import me.aap.fermata.ui.activity.MainActivityPrefs;
import me.aap.fermata.ui.home.HomeWidgetView;
import me.aap.fermata.ui.home.RowArrows;
import me.aap.fermata.ui.view.Glass;
import me.aap.fermata.ui.welcome.WelcomeWizard;

/** The back gesture under the finger, the bars over web pages, and Home's cards of covers. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "w411dp-h891dp-xhdpi")
public class BackAndCardsTest extends ScreenTest {
	private MainActivity activity;

	private void home(String items) {
		MainActivityPrefs p = MainActivityPrefs.get();
		p.applyBooleanPref(WelcomeWizard.DONE, true);
		p.applyStringPref(MainActivityPrefs.HOME_LAYOUT, "{\"next\":99,\"cells\":[{\"id\":1,\"w\":4,\"h\":1,\"items\":[" + items + "]}]}");
		open(MainActivity.class);
		activity = (MainActivity) a.getAppActivity();
		a.showFragment(R.id.home_fragment);
		run(4000);
	}

	private void back(float... at) {
		var d = activity.getOnBackPressedDispatcher();
		d.dispatchOnBackStarted(new BackEventCompat(0, 500, 0, BackEventCompat.EDGE_LEFT));
		for (float f : at) d.dispatchOnBackProgressed(new BackEventCompat(100 * f, 500, f, BackEventCompat.EDGE_LEFT));
	}

	private static <T extends View> T find(View v, Class<T> type) {
		if (type.isInstance(v)) return type.cast(v);
		if (v instanceof ViewGroup g) {
			for (int i = 0; i < g.getChildCount(); i++) {
				T t = find(g.getChildAt(i), type);
				if (t != null) return t;
			}
		}
		return null;
	}

	@Test
	public void aSettingsPageFollowsTheFinger() {
		home("{\"id\":\"w\",\"type\":\"radio\",\"o\":{}}");
		var d = activity.getOnBackPressedDispatcher();
		// A tab's own page: Back would leave the app, nothing moves.
		back(0.5f);
		assertEquals(1f, a.getActiveFragment().getView().getScaleX(), 0f);
		d.dispatchOnBackCancelled();

		a.showFragment(R.id.discover_fragment);
		run(1000);
		View page = a.getActiveFragment().getView();
		back(0.2f, 0.6f);
		assertTrue(page.getScaleX() < 0.97f);
		assertTrue(page.getTranslationX() > 0f);
		d.dispatchOnBackCancelled();
		run(600);
		assertEquals(1f, page.getScaleX(), 0f);
		assertEquals(0f, page.getTranslationX(), 0f);
		assertEquals(R.id.discover_fragment, a.getActiveFragment().getFragmentId());

		back(0.6f);
		d.onBackPressed();
		run(1000);
		assertTrue(a.getActiveFragment().getFragmentId() != R.id.discover_fragment);
		assertEquals(1f, page.getScaleX(), 0f);
		assertEquals(1f, a.getActiveFragment().getView().getScaleX(), 0f);
	}

	@Test
	public void aCardFollowsTheFinger() {
		home("{\"id\":\"w\",\"type\":\"radio\",\"o\":{}}");
		me.aap.fermata.ui.view.SleepGuide.show(a);
		run(1000);
		ViewGroup root = a.findViewById(R.id.main_activity);
		View card = ReflectionHelpers.callStaticMethod(me.aap.fermata.ui.view.PredictiveBack.class, "topCard", ClassParameter.from(ViewGroup.class, root));
		assertNotNull(card);
		back(0.6f);
		assertTrue(card.getScaleX() < 0.97f);
		assertEquals(1f, a.getActiveFragment().getView().getScaleX(), 0f);
		activity.getOnBackPressedDispatcher().onBackPressed();
		run(1000);
		assertTrue(card.getParent() == null || !card.isAttachedToWindow());
	}

	@Test
	public void barsAreSolidOverAWebPageOnly() {
		home("{\"id\":\"w\",\"type\":\"radio\",\"o\":{}}");
		// (Without a frame in between, which would see Home.)
		assertEquals(0f, solid(), 0f);
		solid(true);
		long now = android.os.SystemClock.uptimeMillis();
		ReflectionHelpers.setStaticField(Glass.class, "solidStart", now - 60);
		assertTrue("glides: " + solid(), (solid() > 0f) && (solid() < 1f));
		ReflectionHelpers.setStaticField(Glass.class, "solidStart", now - 1000);
		assertEquals(1f, solid(), 0f);
		// The page blurs itself: the bars stay glass.
		MainActivityPrefs.get().applyBooleanPref(MainActivityPrefs.GLASS_WEB, true);
		solid(true);
		ReflectionHelpers.setStaticField(Glass.class, "solidStart", now - 1000);
		assertEquals(0f, solid(), 0f);
	}

	private static float solid() {
		return ReflectionHelpers.<Float>callStaticMethod(Glass.class, "solid");
	}

	private static void solid(boolean page) {
		ReflectionHelpers.callStaticMethod(Glass.class, "setOverWebPage", ClassParameter.from(boolean.class, page));
	}

	@Test
	public void theButtonsScrollTheRow() {
		home("{\"id\":\"w\",\"type\":\"radio\",\"o\":{}}");
		RowArrows r = find(a.getActiveFragment().getView(), RowArrows.class);
		RecyclerView list = (RecyclerView) r.getChildAt(0);
		assertTrue(list.getChildCount() > 2);
		View left = r.getChildAt(1), right = r.getChildAt(2);
		assertEquals(View.INVISIBLE, left.getVisibility());
		assertEquals(View.VISIBLE, right.getVisibility());
		right.performClick();
		run(1500);
		assertTrue(list.computeHorizontalScrollOffset() > list.getWidth() / 2);
		assertEquals(View.VISIBLE, left.getVisibility());
		for (int i = 0; i < 12; i++) {
			right.performClick();
			run(1000);
		}
		assertEquals("at the end", View.INVISIBLE, right.getVisibility());
	}

	/** A list that lost its rows gets them back. */
	@Test
	public void aCardIsNotLeftEmpty() {
		home("{\"id\":\"w\",\"type\":\"radio\",\"o\":{}}");
		HomeWidgetView w = find(a.getActiveFragment().getView(), HomeWidgetView.class);
		RecyclerView list = find(w, RecyclerView.class);
		assertTrue(list.getChildCount() > 2);
		list.removeAllViewsInLayout();
		run(300);
		assertEquals("nothing else brings them back", 0, list.getChildCount());
		ReflectionHelpers.callInstanceMethod(HomeWidgetView.class, w, "checkBlank");
		run(1000);
		assertTrue("covers " + list.getChildCount(), list.getChildCount() > 2);
	}
}
