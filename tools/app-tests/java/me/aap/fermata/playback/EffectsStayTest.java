package me.aap.fermata.playback;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.media.audiofx.BassBoost;

import org.junit.Before;
import org.junit.Test;
import org.robolectric.annotation.Config;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;
import java.nio.file.Files;
import java.util.List;

import me.aap.fermata.addon.music.MusicPlayer;
import me.aap.fermata.addon.web.yt.YoutubeAddon;
import me.aap.fermata.addon.web.yt.YoutubeVideoItem;
import me.aap.fermata.media.engine.EffectsControls;
import me.aap.fermata.media.lib.MediaLib.PlayableItem;
import me.aap.fermata.media.pref.MediaLibPrefs;
import me.aap.fermata.media.pref.MediaPrefs;
import me.aap.fermata.ytdl.YtDownloads;

/** Audio effects stay as they were set, from song to song (Home's Effects card, on the app's real player). */
@Config(shadows = {BassShadow.class, BassShadow.Eq.class, BassShadow.Hall.class})
public class EffectsStayTest extends QueueTest {
	@Before
	public void effects() {
		BassShadow.phone();
	}

	private EffectsControls fx() {
		EffectsControls fx = MusicPlayer.effectsOf(r.cb);
		assertNotNull(fx);
		return fx;
	}

	private void assertBass(boolean on, float level) {
		assertEquals(on, fx().isOn(EffectsControls.BASS));
		assertEquals(level, fx().level(EffectsControls.BASS), 0.01f);
	}

	/** What the phone really does to the sound. */
	private BassBoost bass() {
		BassBoost b = r.cb.getEngine().ensureAudioEffects().getBassBoost();
		assertNotNull(b);
		return b;
	}

	@Test
	public void bassStaysForTheNextSongs() {
		start(3, false);
		assertFalse(fx().has(EffectsControls.VIRT));
		assertBass(false, 0);
		fx().setOn(EffectsControls.BASS, true);
		fx().setLevel(EffectsControls.BASS, 0.6f);
		assertTrue(bass().getEnabled());
		assertEquals(600, bass().getRoundedStrength());

		r.cb.onSkipToNext();
		untilSong(1);
		r.run(500);
		assertBass(true, 0.6f);
		assertTrue(bass().getEnabled());
		assertEquals(600, bass().getRoundedStrength());

		// Off keeps the strength, over songs too.
		fx().setOn(EffectsControls.BASS, false);
		assertBass(false, 0.6f);
		assertFalse(bass().getEnabled());
		r.cb.onSkipToNext();
		untilSong(2);
		r.run(500);
		assertBass(false, 0.6f);
		fx().setOn(EffectsControls.BASS, true);
		assertTrue(bass().getEnabled());
		assertEquals(600, bass().getRoundedStrength());
	}

	/** What ExoPlayer itself says right after it is made. */
	private static int freshSession() throws Exception {
		Object b = Class.forName("androidx.media3.exoplayer.ExoPlayer$Builder").getConstructor(android.content.Context.class)
				.newInstance(me.aap.fermata.FermataApplication.get());
		Object p = b.getClass().getMethod("build").invoke(b);
		return (int) Class.forName("androidx.media3.exoplayer.ExoPlayer").getMethod("getAudioSessionId").invoke(p);
	}

	/** "Same volume for all songs" has ExoPlayer play the files: bass boost, set before, is on that player's own sound from the first song on. */
	@Test
	public void bassWithSameVolume() throws Exception {
		System.out.println("SESSION fresh ExoPlayer: " + freshSession());
		r.lib.getPrefs().setAudioEnginePref(MediaPrefs.MEDIA_ENG_MP);
		r.lib.getPrefs().applyBooleanPref(MediaLibPrefs.NORMALIZE, true);
		r.cb.getPlaybackControlPrefs().applyBooleanPref(MediaPrefs.AE_ENABLED, true);
		r.cb.getPlaybackControlPrefs().applyBooleanPref(MediaPrefs.BASS_ENABLED, true);
		r.cb.getPlaybackControlPrefs().applyIntPref(MediaPrefs.BASS_STRENGTH, 500);
		start(2, false);
		Object eng = r.cb.getEngine();
		assertEquals(MediaPrefs.MEDIA_ENG_EXO, r.cb.getEngine().getId());
		int own = (int) Class.forName("androidx.media3.exoplayer.ExoPlayer").getMethod("getAudioSessionId")
				.invoke(ReflectionHelpers.getField(eng, "player"));
		BassShadow b = Shadow.extract(bass());
		System.out.println("SESSION player=" + own + " bass=" + b.session);
		assertTrue(own > 0);
		assertEquals(own, b.session);
		assertTrue(bass().getEnabled());
		assertEquals(500, bass().getRoundedStrength());
		assertBass(true, 0.5f);
		r.cb.onSkipToNext();
		untilSong(1);
		b = Shadow.extract(bass());
		assertEquals(own, b.session);
		assertTrue(bass().getEnabled());
	}

	/** What an older version stored for one song alone becomes the setting for all of them. */
	@Test
	public void anOldSettingOfOneSongDoesNotComeBack() {
		start(2, false);
		PlayableItem i = r.cb.getEngine().getSource();
		i.getPrefs().applyBooleanPref(MediaPrefs.AE_ENABLED, true);
		i.getPrefs().applyBooleanPref(MediaPrefs.BASS_ENABLED, true);
		i.getPrefs().applyIntPref(MediaPrefs.BASS_STRENGTH, 300);
		assertBass(true, 0.3f);
		fx().setLevel(EffectsControls.BASS, 0.8f);
		assertFalse(i.getPrefs().getBooleanPref(MediaPrefs.AE_ENABLED));
		assertBass(true, 0.8f);
		r.cb.onSkipToNext();
		untilSong(1);
		assertBass(true, 0.8f);
	}

	/** A downloaded YouTube song sounds with YouTube's effects: these are shown, not Android's own, which are off. */
	@Test
	public void aDownloadedYoutubeSongShowsWhatIsHeard() throws Exception {
		new YoutubeAddon();
		EffectsControls yt = MusicPlayer.getYoutubeEffects();
		assertNotNull(yt);
		yt.setOn(EffectsControls.BASS, true);
		yt.setLevel(EffectsControls.BASS, 0.7f);

		String id = "effectsvid1";
		r.files(1, LEN);
		File f = new File(r.dir, "dl");
		Files.copy(new File(r.dir, "track1.wav").toPath(), f.toPath());
		assertTrue(YtDownloads.get().importFile(id, id, "Channel", LEN, 0, f));
		t = r.queue(List.of(new YoutubeVideoItem(id, r.queue)));
		r.cb.playItem(t.get(0), 0);
		// Android's own, set for other songs, are not laid over them.
		r.cb.getPlaybackControlPrefs().applyBooleanPref(MediaPrefs.AE_ENABLED, true);
		r.cb.getPlaybackControlPrefs().applyBooleanPref(MediaPrefs.BASS_ENABLED, true);
		r.cb.getPlaybackControlPrefs().applyIntPref(MediaPrefs.BASS_STRENGTH, 900);
		r.cb.reconcileAudioEffects();
		r.until("the song", 60_000, () -> r.cb.isPlaying());
		org.junit.Assert.assertNull("bass boost twice", r.cb.getEngine().getAudioEffects());
		assertEquals(MediaPrefs.MEDIA_ENG_EXO, r.cb.getEngine().getId());
		assertBass(true, 0.7f);
	}
}
