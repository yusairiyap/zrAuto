package me.aap.fermata.media.engine;

import android.media.audiofx.BassBoost;
import android.media.audiofx.Equalizer;
import android.media.audiofx.LoudnessEnhancer;
import android.media.audiofx.PresetReverb;
import android.media.audiofx.Virtualizer;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.List;

import me.aap.fermata.media.lib.MediaLib.PlayableItem;
import me.aap.fermata.media.pref.MediaPrefs;
import me.aap.fermata.util.DiagnosticLog;
import me.aap.fermata.util.LogCat;
import me.aap.utils.function.BooleanSupplier;
import me.aap.utils.function.IntSupplier;
import me.aap.utils.pref.PreferenceStore;
import me.aap.utils.pref.PreferenceStore.Pref;

/**
 * Where the settings of Android's own audio effects are kept: one set for everything that plays, in the playback control's
 * preferences. The {@link AudioEffects} themselves are let go of and made anew as songs change, so nothing set only on them lasts.
 * An effect switched off keeps its strength.
 */
public final class EffectsPrefs {
	private static final List<Pref<BooleanSupplier>> SWITCHES = List.of(MediaPrefs.EQ_ENABLED, MediaPrefs.VIRT_ENABLED,
			MediaPrefs.BASS_ENABLED, MediaPrefs.VOL_BOOST_ENABLED, MediaPrefs.REVERB_ENABLED);
	private static final List<Pref<IntSupplier>> VALUES = List.of(MediaPrefs.EQ_PRESET, MediaPrefs.VIRT_MODE, MediaPrefs.VIRT_STRENGTH,
			MediaPrefs.BASS_STRENGTH, MediaPrefs.VOL_BOOST_STRENGTH, MediaPrefs.REVERB_STRENGTH);

	private EffectsPrefs() {
	}

	/** The settings {@code i} plays with: what an older version stored for it or its folder comes before {@code all}. */
	@NonNull
	public static PreferenceStore of(@Nullable PlayableItem i, @NonNull PreferenceStore all) {
		if (i == null) return all;
		if (i.getPrefs().getBooleanPref(MediaPrefs.AE_ENABLED)) return i.getPrefs();
		if (i.getParent().getPrefs().getBooleanPref(MediaPrefs.AE_ENABLED)) return i.getParent().getPrefs();
		return all;
	}

	/** Before a change: what was stored for {@code i} or its folder alone becomes the one setting, so it can't override the change. */
	static void unify(@Nullable PlayableItem i, @NonNull PreferenceStore all) {
		PreferenceStore s = of(i, all);
		if (s == all) return;
		try (PreferenceStore.Edit e = all.editPreferenceStore()) {
			for (Pref<BooleanSupplier> p : SWITCHES) e.setBooleanPref(p, s.getBooleanPref(p));
			for (Pref<IntSupplier> p : VALUES) e.setIntPref(p, s.getIntPref(p));
			int[] bands = s.getIntArrayPref(MediaPrefs.EQ_BANDS);
			if (bands != null) e.setIntArrayPref(MediaPrefs.EQ_BANDS, bands);
			e.setBooleanPref(MediaPrefs.AE_ENABLED, true);
		}
		clear(i);
	}

	/** Drops what an older version stored for {@code i} and its folder. */
	public static void clear(@Nullable PlayableItem i) {
		if (i == null) return;
		clear(i.getPrefs());
		clear(i.getParent().getPrefs());
	}

	private static void clear(PreferenceStore ps) {
		try (PreferenceStore.Edit e = ps.editPreferenceStore()) {
			e.removePref(MediaPrefs.AE_ENABLED);
			for (Pref<?> p : SWITCHES) e.removePref(p);
			for (Pref<?> p : VALUES) e.removePref(p);
			e.removePref(MediaPrefs.EQ_BANDS);
		}
	}

	static void setOn(@NonNull PreferenceStore all, @NonNull Pref<BooleanSupplier> effect, boolean on) {
		boolean any = on;
		for (Pref<BooleanSupplier> p : SWITCHES) if ((p != effect) && all.getBooleanPref(p)) any = true;
		try (PreferenceStore.Edit e = all.editPreferenceStore()) {
			e.setBooleanPref(effect, on);
			e.setBooleanPref(MediaPrefs.AE_ENABLED, any);
		}
	}

	/**
	 * Stores what {@code fx} are set to. A device may lack any of them (Android 15 and later have no virtualizer).
	 *
	 * @param preset the equalizer's preset as {@link MediaPrefs#EQ_PRESET} has it
	 */
	public static void save(@NonNull PreferenceStore all, @NonNull AudioEffects fx, int preset, int virtMode, int reverbLevel) {
		Equalizer eq = fx.getEqualizer();
		Virtualizer virt = fx.getVirtualizer();
		BassBoost bass = fx.getBassBoost();
		LoudnessEnhancer le = fx.getLoudnessEnhancer();
		PresetReverb reverb = fx.getPresetReverb();
		boolean eqOn = (eq != null) && eq.getEnabled();
		boolean virtOn = (virt != null) && virt.getEnabled();
		boolean bassOn = (bass != null) && bass.getEnabled();
		boolean leOn = (le != null) && le.getEnabled();
		boolean reverbOn = (reverb != null) && reverb.getEnabled();
		int bassStrength = (bass == null) ? 0 : bass.getRoundedStrength();

		try (PreferenceStore.Edit e = all.editPreferenceStore()) {
			e.setBooleanPref(MediaPrefs.EQ_ENABLED, eqOn);
			e.setBooleanPref(MediaPrefs.VIRT_ENABLED, virtOn);
			e.setBooleanPref(MediaPrefs.BASS_ENABLED, bassOn);
			e.setBooleanPref(MediaPrefs.VOL_BOOST_ENABLED, leOn);
			e.setBooleanPref(MediaPrefs.REVERB_ENABLED, reverbOn);
			e.setBooleanPref(MediaPrefs.AE_ENABLED, eqOn || virtOn || bassOn || leOn || reverbOn);
			if (eq != null) {
				e.setIntPref(MediaPrefs.EQ_PRESET, preset);
				if (preset == 0) e.setIntArrayPref(MediaPrefs.EQ_BANDS, bands(eq));
			}
			if (virt != null) e.setIntPref(MediaPrefs.VIRT_MODE, virtMode);
			// 0 of one that is off is what a new effect has, not a choice of the user's.
			keep(e, MediaPrefs.VIRT_STRENGTH, virtOn, (virt == null) ? 0 : virt.getRoundedStrength());
			keep(e, MediaPrefs.BASS_STRENGTH, bassOn, bassStrength);
			keep(e, MediaPrefs.VOL_BOOST_STRENGTH, leOn, (le == null) ? 0 : (int) (le.getTargetGain() / 10));
			keep(e, MediaPrefs.REVERB_STRENGTH, reverbOn, reverbLevel);
		}
		DiagnosticLog.log(LogCat.ENGINE, "audio effects saved", "eq=" + eqOn, "bass=" + bassOn + ' ' + bassStrength, "virt=" + virtOn,
				"boost=" + leOn, "reverb=" + reverbOn);
	}

	private static void keep(PreferenceStore.Edit e, Pref<IntSupplier> p, boolean on, int v) {
		if (on || (v > 0)) e.setIntPref(p, v);
	}

	/** Gives {@code fx}' switched off effects the strengths they had, for the sliders to show and the switches to bring back. */
	public static void restoreOff(@NonNull PreferenceStore s, @NonNull AudioEffects fx) {
		try {
			BassBoost bass = fx.getBassBoost();
			if ((bass != null) && !bass.getEnabled()) bass.setStrength((short) s.getIntPref(MediaPrefs.BASS_STRENGTH));
			Virtualizer virt = fx.getVirtualizer();
			if ((virt != null) && !virt.getEnabled()) virt.setStrength((short) s.getIntPref(MediaPrefs.VIRT_STRENGTH));
			LoudnessEnhancer le = fx.getLoudnessEnhancer();
			if ((le != null) && !le.getEnabled()) le.setTargetGain(s.getIntPref(MediaPrefs.VOL_BOOST_STRENGTH) * 10);
			Equalizer eq = fx.getEqualizer();
			int[] bands = s.getIntArrayPref(MediaPrefs.EQ_BANDS);
			if ((eq != null) && !eq.getEnabled() && (bands != null) && (s.getIntPref(MediaPrefs.EQ_PRESET) == 0)) {
				for (short n = eq.getNumberOfBands(), i = 0; (i < n) && (i < bands.length); i++) eq.setBandLevel(i, (short) bands[i]);
			}
		} catch (RuntimeException ex) {
			me.aap.utils.log.Log.w(ex, "Could not restore the strengths of audio effects");
		}
	}

	static int[] bands(Equalizer eq) {
		int[] b = new int[eq.getNumberOfBands()];
		for (short i = 0; i < b.length; i++) b[i] = eq.getBandLevel(i);
		return b;
	}
}
