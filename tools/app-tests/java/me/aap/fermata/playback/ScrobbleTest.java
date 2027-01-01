package me.aap.fermata.playback;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import me.aap.fermata.FermataApplication;
import me.aap.fermata.addon.music.MusicTrackItem;
import me.aap.fermata.discover.PrivateListening;
import me.aap.fermata.lastfm.LastFmPrefs;
import me.aap.fermata.media.lib.MediaLib.PlayableItem;
import me.aap.fermata.util.NetworkState;

/** Songs the app really plays, as Last.fm would be told of them. Without a connection, so that nothing leaves: they wait in the queue. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class ScrobbleTest {
	private Rig r;
	private List<MusicTrackItem> t;

	private static SharedPreferences prefs(String name) {
		return FermataApplication.get().getSharedPreferences(name, Context.MODE_PRIVATE);
	}

	private static JSONArray waiting() throws Exception {
		return new JSONArray(prefs("lastfm_queue").getString("songs", "[]"));
	}

	@Before
	public void setUp() throws Exception {
		NetworkState.setForcedOffline(true);
		prefs("lastfm_queue").edit().clear().commit();
		prefs("lastfm_auth").edit().putString("session", "nobody").commit();
		LastFmPrefs.store().applyBooleanPref(LastFmPrefs.SCROBBLE, true);
		r = new Rig();
		r.run(3000);
		assertTrue(!NetworkState.isOnline());
		r.files(2, 40_000);
		String[] names = {"Nora Vale - Paper Boats.wav", "Nora Vale - Salt and Static.wav"};
		for (int i = 0; i < names.length; i++) {
			Files.move(new File(r.dir, "track" + (i + 1) + ".wav").toPath(), new File(r.dir, names[i]).toPath(), StandardCopyOption.REPLACE_EXISTING);
		}
		// The folder gives them in whatever order the disk has.
		List<PlayableItem> l = new ArrayList<>(r.folder());
		l.sort(Comparator.comparing(PlayableItem::getName));
		t = r.queue(l);
	}

	@After
	public void tearDown() {
		prefs("lastfm_auth").edit().clear().commit();
		PrivateListening.set(false);
		NetworkState.setForcedOffline(false);
		r.run(2000);
	}

	private void play(int i) {
		r.cb.playItem(t.get(i), 0);
		r.until("the song", 60_000, () -> r.cb.isPlaying() && t.get(i).getId().equals(r.playing()));
	}

	@Test
	public void whatWasHeardIsToldOnce() throws Exception {
		play(0);
		r.run(15_000);
		assertEquals("not half of it yet", 0, waiting().length());
		r.run(8000);
		assertEquals(1, waiting().length());
		JSONObject o = waiting().getJSONObject(0);
		assertEquals("Nora Vale / Paper Boats / 40", o.optString("a") + " / " + o.optString("t") + " / " + o.optLong("d"));
		// The next one, skipped after a moment, is not; the first one again is.
		play(1);
		r.run(5000);
		play(0);
		r.run(23_000);
		assertEquals(2, waiting().length());
		assertEquals("Paper Boats", waiting().getJSONObject(1).optString("t"));
	}

	@Test
	public void nothingIsToldInPrivateOrWhilePaused() throws Exception {
		play(0);
		r.run(5000);
		PrivateListening.set(true);
		r.run(1000);
		PrivateListening.set(false);
		r.run(20_000);
		assertEquals("private for a part of it", 0, waiting().length());
		LastFmPrefs.store().applyBooleanPref(LastFmPrefs.SCROBBLE, false);
		play(1);
		r.run(23_000);
		assertEquals("paused", 0, waiting().length());
		LastFmPrefs.store().applyBooleanPref(LastFmPrefs.SCROBBLE, true);
		play(0);
		r.run(32_000);
		assertEquals("on again", 1, waiting().length());
	}
}
