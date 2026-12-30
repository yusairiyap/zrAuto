package me.aap.fermata.playback;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.robolectric.annotation.Config;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import me.aap.fermata.addon.music.MusicPlayer;
import me.aap.fermata.addon.web.yt.YoutubeAddon;
import me.aap.fermata.addon.web.yt.YoutubeVideoItem;
import me.aap.fermata.media.engine.AudioEffects;
import me.aap.fermata.media.engine.EffectsControls;
import me.aap.fermata.media.engine.stage.FxParams;
import me.aap.fermata.media.engine.stage.FxSettings;
import me.aap.fermata.media.engine.stage.SoundStage;
import me.aap.fermata.media.engine.stage.StageParams;
import me.aap.fermata.media.lib.MediaLib.PlayableItem;
import me.aap.fermata.media.pref.MediaLibPrefs;
import me.aap.fermata.media.pref.MediaPrefs;
import me.aap.fermata.ytdl.YtDownloads;

/** Every effect, not only bass boost, stays as it was set: over songs, off and on again, and with "Same volume for all songs" on. */
@Config(shadows = {BassShadow.class, BassShadow.Virt.class, BassShadow.Eq.class, BassShadow.Hall.class}, instrumentedPackages = "me.aap.withvirtualizer")
public class AllEffectsStayTest extends QueueTest {
	private static final int[] KINDS = {EffectsControls.EQ, EffectsControls.BASS, EffectsControls.VIRT, EffectsControls.EXTRA};
	private static int ids;

	@Before
	public void effects() {
		BassShadow.olderPhone();
		r.lib.getPrefs().setAudioEnginePref(MediaPrefs.MEDIA_ENG_MP);
		r.lib.getPrefs().applyBooleanPref(MediaLibPrefs.NORMALIZE, true);
	}

	@After
	public void off() {
		SoundStage.get().update(p -> StageParams.OFF);
		MusicPlayer.setYoutubeHooks(null);
	}

	private EffectsControls fx() {
		EffectsControls fx = MusicPlayer.effectsOf(r.cb);
		assertNotNull(fx);
		return fx;
	}

	private void assertSet(boolean on) {
		EffectsControls c = fx();
		for (int k : KINDS) {
			assertTrue("missing " + k, c.has(k));
			assertEquals("kind " + k, on, c.isOn(k));
		}
		assertEquals(0.6f, c.level(EffectsControls.BASS), 0.01f);
		assertEquals(0.4f, c.level(EffectsControls.VIRT), 0.01f);
		assertEquals(0.5f, c.level(EffectsControls.EXTRA), 0.01f);
	}

	/** What the phone does to the sound, and to whose. */
	private AudioEffects heard() throws Exception {
		AudioEffects a = r.cb.getEngine().getAudioEffects();
		assertNotNull("no effects on the sound", a);
		int own = (int) Class.forName("androidx.media3.exoplayer.ExoPlayer").getMethod("getAudioSessionId")
				.invoke(ReflectionHelpers.getField(r.cb.getEngine(), "player"));
		assertTrue(own > 0);
		assertEquals(own, Shadow.<BassShadow>extract(a.getBassBoost()).session);
		assertEquals(own, Shadow.<BassShadow.Eq>extract(a.getEqualizer()).session);
		assertEquals(own, Shadow.<BassShadow.Virt>extract(a.getVirtualizer()).session);
		// The one that a player sends its sound to.
		assertEquals(0, Shadow.<BassShadow.Hall>extract(a.getPresetReverb()).session);
		return a;
	}

	private void assertHeard() throws Exception {
		AudioEffects a = heard();
		assertTrue(a.getEqualizer().getEnabled());
		assertTrue(a.getBassBoost().getEnabled());
		assertEquals(600, a.getBassBoost().getRoundedStrength());
		assertTrue(a.getVirtualizer().getEnabled());
		assertEquals(400, a.getVirtualizer().getRoundedStrength());
		assertTrue(a.getLoudnessEnhancer().getEnabled());
		assertEquals(500, (int) a.getLoudnessEnhancer().getTargetGain());
	}

	private void next(int i) {
		r.cb.onSkipToNext();
		untilSong(i);
		r.run(500);
	}

	@Test
	public void filesOnThePhone() throws Exception {
		start(5, false);
		assertEquals(MediaPrefs.MEDIA_ENG_EXO, r.cb.getEngine().getId());
		for (int k : KINDS) fx().setOn(k, true);
		fx().setLevel(EffectsControls.BASS, 0.6f);
		fx().setLevel(EffectsControls.VIRT, 0.4f);
		fx().setLevel(EffectsControls.EXTRA, 0.5f);
		fx().nextPreset();
		fx().nextPreset();
		assertSet(true);
		assertHeard();

		next(1);
		assertSet(true);
		assertHeard();
		assertEquals("Preset 2", fx().preset(me.aap.fermata.FermataApplication.get()));
		assertEquals(1, heard().getEqualizer().getCurrentPreset());

		for (int k : KINDS) fx().setOn(k, false);
		assertSet(false);
		next(2);
		assertSet(false);
		assertNull(r.cb.getEngine().getAudioEffects() == null ? null : r.cb.getEngine().getAudioEffects().getBassBoost().getEnabled() ? "on" : null);
		for (int k : KINDS) fx().setOn(k, true);
		assertSet(true);
		assertHeard();
		assertEquals("Preset 2", fx().preset(me.aap.fermata.FermataApplication.get()));

		// A curve of one's own.
		fx().setBand(1, 0.8f);
		next(3);
		assertEquals(900, heard().getEqualizer().getBandLevel((short) 1));
		assertNull(fx().preset(me.aap.fermata.FermataApplication.get()));
		fx().setOn(EffectsControls.EQ, false);
		next(4);
		fx().setOn(EffectsControls.EQ, true);
		assertEquals(900, heard().getEqualizer().getBandLevel((short) 1));
		assertHeard();
	}

	/** Live Hall is only in the panel (see EffectsPanelTest): here what was stored by it. */
	@Test
	public void liveHall() throws Exception {
		var p = r.cb.getPlaybackControlPrefs();
		p.applyBooleanPref(MediaPrefs.AE_ENABLED, true);
		p.applyBooleanPref(MediaPrefs.REVERB_ENABLED, true);
		p.applyIntPref(MediaPrefs.REVERB_STRENGTH, 700);
		start(2, false);
		assertTrue(heard().getPresetReverb().getEnabled());
		next(1);
		assertTrue(heard().getPresetReverb().getEnabled());
		// Another one switched on Home's card leaves it alone.
		fx().setOn(EffectsControls.BASS, true);
		fx().setOn(EffectsControls.BASS, false);
		assertTrue(heard().getPresetReverb().getEnabled());
		assertEquals(700, p.getIntPref(MediaPrefs.REVERB_STRENGTH));
	}

	private PlayableItem downloaded(int n) throws Exception {
		String id = "alleffect" + String.format("%02d", ++ids);
		r.files(n, LEN);
		File f = new File(r.dir, "dl" + n);
		Files.copy(new File(r.dir, "track" + n + ".wav").toPath(), f.toPath());
		assertTrue(YtDownloads.get().importFile(id, id, "Channel", LEN, 0, f));
		return new YoutubeVideoItem(id, r.queue);
	}

	private void assertYoutube(boolean on) {
		assertSet(on);
		FxParams p = FxSettings.get().getParams();
		assertEquals(on, p.eqOn);
		assertEquals(on, p.bassOn);
		assertEquals(on, p.virtOn);
		assertEquals(on, p.reverbOn);
		assertEquals(600, p.bass);
		assertEquals(400, p.virt);
		assertEquals(750, p.reverb);
		assertEquals(960, p.bands[3]);
	}

	@Test
	public void downloadedYoutubeSongs() throws Exception {
		new YoutubeAddon();
		List<PlayableItem> l = new ArrayList<>();
		for (int i = 1; i <= 3; i++) l.add(downloaded(i));
		t = r.queue(l);
		r.cb.playItem(t.get(0), 0);
		r.until("the song", 60_000, () -> r.cb.isPlaying());
		for (int k : KINDS) fx().setOn(k, true);
		fx().setLevel(EffectsControls.BASS, 0.6f);
		fx().setLevel(EffectsControls.VIRT, 0.4f);
		fx().setLevel(EffectsControls.EXTRA, 0.5f);
		fx().setBand(3, 0.9f);
		assertYoutube(true);
		next(1);
		assertYoutube(true);
		for (int k : KINDS) fx().setOn(k, false);
		next(2);
		assertYoutube(false);
		for (int k : KINDS) fx().setOn(k, true);
		assertYoutube(true);
	}

	@Test
	public void soundStage() {
		SoundStage.get().update(p -> p.withWidth(true, 150).withDiff(true, 70, 12).withPosition(true, 30, -40, 20, 50));
		StageParams set = SoundStage.get().getParams();
		start(2, false);
		next(1);
		assertEquals(set, SoundStage.get().getParams());
		// As the app reads it when it starts.
		assertEquals(set, ReflectionHelpers.callStaticMethod(SoundStage.class, "load"));
		SoundStage.get().disableAll();
		StageParams off = ReflectionHelpers.callStaticMethod(SoundStage.class, "load");
		assertArrayEquals(new int[]{150, 70, 12, 30, -40, 20, 50}, new int[]{off.width, off.diffStrength, off.diffDelayMs, off.posX, off.posY, off.spread, off.orbit});
	}
}
