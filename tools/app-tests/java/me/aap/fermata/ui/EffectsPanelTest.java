package me.aap.fermata.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.view.View;
import android.view.ViewGroup;
import android.widget.CompoundButton;
import android.widget.TextView;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.lang.reflect.Proxy;

import me.aap.fermata.FermataApplication;
import me.aap.fermata.R;
import me.aap.fermata.addon.music.MusicAddon;
import me.aap.fermata.addon.web.yt.YoutubeVideoItem;
import me.aap.fermata.media.engine.AudioEffects;
import me.aap.fermata.media.engine.MediaEngine;
import me.aap.fermata.media.lib.DefaultMediaLib;
import me.aap.fermata.media.lib.MediaLib.PlayableItem;
import me.aap.fermata.media.pref.MediaPrefs;
import me.aap.fermata.media.service.MediaSessionCallback;
import me.aap.fermata.playback.BassShadow;
import me.aap.fermata.ui.view.AudioEffectsView;
import me.aap.fermata.ui.view.StepSeekBar;
import me.aap.utils.async.Completed;
import me.aap.utils.async.FutureSupplier;
import me.aap.utils.pref.PreferenceStore;

/** What is set in the audio effects panel is kept, on a phone that lacks some of the effects (Android 15 and later have no virtualizer). */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, application = FermataApplication.class, shadows = {BassShadow.class, BassShadow.Eq.class, BassShadow.Hall.class}, instrumentedPackages = {"androidx.media3", "me.aap"})
public class EffectsPanelTest extends ScreenTest {
	private MediaSessionCallback cb;
	private PlayableItem song;
	private AudioEffects fx;
	/** How much of the sound the player sends to Live Hall. */
	private float sent = -1;

	@Before
	public void effects() {
		BassShadow.phone();
	}

	/** A player of the phone's own, with its effects. */
	private MediaEngine player() {
		return (MediaEngine) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{MediaEngine.class}, (o, m, args) -> {
			switch (m.getName()) {
				case "getId": return MediaPrefs.MEDIA_ENG_MP;
				case "getSource": return song;
				case "supportsAudioEffects": return true;
				case "getAudioEffects": return fx;
				case "ensureAudioEffects":
					if (fx == null) fx = AudioEffects.create(0, 1, true);
					return fx;
				case "disposeAudioEffectsIfIdle":
					if (fx != null) fx.release();
					return fx = null;
				case "setAuxEffectSendLevel":
					sent = (float) args[0];
					return null;
				case "getSpeed": return Completed.completed(1f);
				case "getPosition", "getDuration": return Completed.completed(0L);
				case "hashCode": return 1;
				case "equals": return o == args[0];
			}
			Class<?> r = m.getReturnType();
			if (FutureSupplier.class.isAssignableFrom(r)) return Completed.completedNull();
			return (r == boolean.class) ? (Object) false : (r == int.class) ? (Object) 0 : (r == float.class) ? (Object) 0f :
					(r == long.class) ? (Object) 0L : null;
		});
	}

	private AudioEffectsView panel() {
		MediaEngine eng = cb.getEngine();
		AudioEffectsView v = new AudioEffectsView(a.getContext());
		((ViewGroup) a.getAppActivity().getWindow().getDecorView()).addView(v);
		v.init(cb, eng.ensureAudioEffects(), song);
		return v;
	}

	private void close(AudioEffectsView v) {
		v.apply(cb);
		v.cleanup();
		((ViewGroup) v.getParent()).removeView(v);
	}

	private static View row(AudioEffectsView v, int label) {
		ViewGroup rows = v.findViewById(R.id.equalizer_effects);
		String s = v.getResources().getString(label);
		for (int i = 0; i < rows.getChildCount(); i++) {
			TextView t = rows.getChildAt(i).findViewById(R.id.eq_channel_label);
			if ((t != null) && s.contentEquals(t.getText())) return rows.getChildAt(i);
		}
		throw new AssertionError("no row: " + s);
	}

	private static CompoundButton sw(View row) {
		return row.findViewById(R.id.eq_channel_switch);
	}

	private static StepSeekBar bar(View row) {
		return row.findViewById(R.id.eq_channel_seek);
	}

	@Test
	public void whatIsSetIsKept() {
		open();
		cb = a.getMediaSessionCallback();
		song = new YoutubeVideoItem("panelsong01", new MusicAddon().getQueue((DefaultMediaLib) a.getLib()));
		cb.setEngine(player());
		PreferenceStore all = cb.getPlaybackControlPrefs();

		AudioEffectsView v = panel();
		// The next song starts under the open panel, with nothing on yet: its switches still work.
		cb.reconcileAudioEffects();
		assertNotNull("let go of under the panel", fx);
		View bass = row(v, R.string.bass_boost);
		sw(bass).setChecked(true);
		for (int i = 0; i < 8; i++) bar(bass).stepBy(1);
		run(500);
		assertTrue("not kept before the panel closes", all.getBooleanPref(MediaPrefs.AE_ENABLED) && all.getBooleanPref(MediaPrefs.BASS_ENABLED));
		assertEquals(400, all.getIntPref(MediaPrefs.BASS_STRENGTH));
		close(v);
		assertTrue(fx.getBassBoost().getEnabled());

		// Looked at only, with the effects made anew meanwhile (all off): nothing is written over.
		fx.release();
		fx = AudioEffects.create(0, 1, true);
		close(panel());
		assertTrue(all.getBooleanPref(MediaPrefs.BASS_ENABLED));
		assertEquals(400, all.getIntPref(MediaPrefs.BASS_STRENGTH));
		assertTrue(fx.getBassBoost().getEnabled());

		// Switched off: the strength is there when it is switched on again.
		v = panel();
		sw(row(v, R.string.bass_boost)).setChecked(false);
		close(v);
		assertFalse(all.getBooleanPref(MediaPrefs.AE_ENABLED));
		assertEquals(400, all.getIntPref(MediaPrefs.BASS_STRENGTH));
		assertEquals("effects left on for nothing", null, fx);
		v = panel();
		bass = row(v, R.string.bass_boost);
		assertFalse(sw(bass).isChecked());
		assertEquals(400, bar(bass).getProgress());
		sw(bass).setChecked(true);
		close(v);
		assertTrue(fx.getBassBoost().getEnabled());
		assertEquals(400, fx.getBassBoost().getRoundedStrength());

		// The other rows.
		v = panel();
		View boost = row(v, R.string.vol_boost);
		View hall = row(v, R.string.live_hall);
		((CompoundButton) v.findViewById(R.id.equalizer_switch)).setChecked(true);
		bar(((ViewGroup) v.findViewById(R.id.equalizer_channels)).getChildAt(1)).stepBy(1);
		sw(boost).setChecked(true);
		for (int i = 0; i < 4; i++) bar(boost).stepBy(1);
		sw(hall).setChecked(true);
		for (int i = 0; i < 5; i++) bar(hall).stepBy(1);
		assertEquals(0.25f, sent, 0.001f);
		run(500);
		close(v);
		assertAllOn();
		// The next song, with its effects made anew.
		cb.getEngine().disposeAudioEffectsIfIdle();
		sent = -1;
		cb.reconcileAudioEffects();
		assertAllOn();

		// Off and on again, over a song.
		v = panel();
		((CompoundButton) v.findViewById(R.id.equalizer_switch)).setChecked(false);
		for (int l : new int[]{R.string.bass_boost, R.string.vol_boost, R.string.live_hall}) sw(row(v, l)).setChecked(false);
		assertEquals("still heard", 0f, sent, 0f);
		close(v);
		assertEquals("effects left on for nothing", null, fx);
		v = panel();
		assertEquals(200, bar(row(v, R.string.vol_boost)).getProgress());
		assertEquals(250, bar(row(v, R.string.live_hall)).getProgress());
		((CompoundButton) v.findViewById(R.id.equalizer_switch)).setChecked(true);
		for (int l : new int[]{R.string.bass_boost, R.string.vol_boost, R.string.live_hall}) sw(row(v, l)).setChecked(true);
		// At once, not only when the panel closes.
		assertAllOn();
		close(v);
		assertAllOn();
	}

	private void assertAllOn() {
		assertTrue(fx.getEqualizer().getEnabled());
		assertEquals(100, fx.getEqualizer().getBandLevel((short) 1));
		assertTrue(fx.getBassBoost().getEnabled());
		assertEquals(400, fx.getBassBoost().getRoundedStrength());
		assertTrue(fx.getLoudnessEnhancer().getEnabled());
		assertEquals(2000, (int) fx.getLoudnessEnhancer().getTargetGain());
		assertTrue(fx.getPresetReverb().getEnabled());
		assertEquals(0.25f, sent, 0.001f);
	}
}
