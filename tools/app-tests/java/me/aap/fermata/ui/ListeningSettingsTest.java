package me.aap.fermata.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import me.aap.fermata.FermataApplication;
import me.aap.fermata.R;
import me.aap.fermata.action.Action;
import me.aap.fermata.discover.PrivateListening;
import me.aap.fermata.lastfm.LastFm;
import me.aap.fermata.lastfm.LastFmPrefs;
import me.aap.fermata.ui.activity.MainActivityPrefs;
import me.aap.fermata.ui.fragment.SettingsFragment;
import me.aap.fermata.ui.welcome.WelcomeWizard;

/** Where lyrics come from, private listening and Last.fm: their settings and their switches. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "w384dp-h1000dp-night-xhdpi")
public class ListeningSettingsTest extends Pictures {
	/** The pictures are only an extra here (with SHOTS set). */
	@Override
	@Before
	public void setUp() {
		if (System.getenv("SHOTS") != null) System.setProperty("robolectric.pixelCopyRenderMode", "hardware");
		MainActivityPrefs.get().applyBooleanPref(WelcomeWizard.DONE, true);
		login(false);
	}

	@After
	public void out() {
		login(false);
		PrivateListening.set(false);
		MainActivityPrefs.get().applyIntPref(MainActivityPrefs.LYRICS_SOURCE, 0);
	}

	private static void login(boolean in) {
		var e = FermataApplication.get().getSharedPreferences("lastfm_auth", Context.MODE_PRIVATE).edit().clear();
		if (in) e.putString("session", "nobody").putString("user", "nora");
		e.commit();
		LastFmPrefs.store().applyBooleanPref(LastFmPrefs.LOGGED_IN, in);
	}

	private View find(View v, String text) {
		if ((v instanceof TextView t) && t.isShown() && text.contentEquals(t.getText())) return v;
		if (v instanceof ViewGroup g) {
			for (int i = g.getChildCount() - 1; i >= 0; i--) {
				View f = find(g.getChildAt(i), text);
				if (f != null) return f;
			}
		}
		return null;
	}

	private View find(int text) {
		return find(a.findViewById(R.id.main_activity).getRootView(), a.getContext().getString(text));
	}

	/** What a finger on the text would press. */
	private void tap(int text) {
		View v = find(text);
		assertNotNull(a.getContext().getString(text), v);
		while (!v.isClickable()) v = (View) v.getParent();
		v.performClick();
		run(600);
	}

	private void shot(String name) throws Exception {
		run(900);
		if (System.getenv("SHOTS") != null) draw(name);
	}

	@Test
	public void theLyricsSourceIsChosen() throws Exception {
		open();
		a.showFragment(R.id.lyrics_fragment);
		shot("listening-lyrics");
		tap(R.string.lyrics_source_lrclib);
		assertEquals(2, a.getPrefs().getIntPref(MainActivityPrefs.LYRICS_SOURCE));
	}

	@Test
	public void privateListeningIsOneSwitch() throws Exception {
		open();
		a.showFragment(R.id.privacy_settings_fragment);
		run(600);
		tap(R.string.private_listening);
		assertTrue(PrivateListening.isActive());
		shot("listening-private");
		Action.PRIVATE_LISTENING.getHandler().handle(a.getMediaSessionCallback(), a, SystemClock.uptimeMillis());
		assertFalse(PrivateListening.isActive());
	}

	@Test
	public void lastFmIsPausedAndResumed() throws Exception {
		open();
		boolean found = false;
		for (var e : SettingsFragment.buildSearchIndex(a)) {
			if (found || !"Last.fm".contentEquals(e.item.title())) continue;
			found = true;
			e.item.open().run();
		}
		assertTrue(found);
		shot("listening-lastfm-out");
		assertNotNull(find(R.string.lastfm_login));
		assertNull(find(R.string.lastfm_logout));
		// Not logged in: there is nothing to pause.
		Action.LASTFM_TOGGLE.getHandler().handle(a.getMediaSessionCallback(), a, SystemClock.uptimeMillis());
		assertTrue(LastFmPrefs.store().getBooleanPref(LastFmPrefs.SCROBBLE));
		login(true);
		run(6000);
		shot("listening-lastfm-in");
		assertNotNull(find(R.string.lastfm_scrobble));
		assertNotNull(find(R.string.lastfm_logout));
		assertNull(find(R.string.lastfm_login));
		assertTrue(LastFm.isScrobbling());
		Action.LASTFM_TOGGLE.getHandler().handle(a.getMediaSessionCallback(), a, SystemClock.uptimeMillis());
		assertFalse(LastFm.isScrobbling());
		assertTrue(LastFm.isLoggedIn());
		Action.LASTFM_TOGGLE.getHandler().handle(a.getMediaSessionCallback(), a, SystemClock.uptimeMillis());
		assertTrue(LastFm.isScrobbling());
	}
}
