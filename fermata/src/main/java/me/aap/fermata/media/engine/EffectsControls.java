package me.aap.fermata.media.engine;

import android.content.Context;
import android.media.audiofx.AudioEffect;
import android.media.audiofx.BassBoost;
import android.media.audiofx.Equalizer;
import android.media.audiofx.LoudnessEnhancer;
import android.media.audiofx.Virtualizer;

import androidx.annotation.Nullable;
import androidx.annotation.StringRes;

import me.aap.fermata.R;
import me.aap.fermata.media.pref.MediaPrefs;
import me.aap.fermata.media.service.MediaSessionCallback;
import me.aap.utils.function.BooleanSupplier;
import me.aap.utils.pref.PreferenceStore;
import me.aap.utils.pref.PreferenceStore.Pref;

/**
 * The few audio effects a card can switch without the full effects screen: the equalizer (its bands
 * to show, its preset to step), bass boost, the virtualizer, and a fourth that is the reverb for
 * YouTube's own equalizer and the loudness boost for the platform's. One of these is made for the
 * player that plays (see {@link #of}) or for YouTube's, which keeps its settings whether or not it plays.
 */
public interface EffectsControls {
	int EQ = 0;
	int BASS = 1;
	int VIRT = 2;
	int EXTRA = 3;
	/** The loudness boost's top gain in millibels (its slider's full scale). */
	int LOUDNESS_MAX_MB = 1000;

	/** Whether this kind of effect exists here at all. */
	boolean has(int kind);

	boolean isOn(int kind);

	void setOn(int kind, boolean on);

	@StringRes
	int label(int kind);

	/** The equalizer's bands as heights from 0 to 1 (null: none to show). */
	@Nullable
	float[] bands();

	/** The name of the equalizer preset in use, null for a manual curve. */
	@Nullable
	String preset(Context ctx);

	/** Steps to the next equalizer preset. */
	void nextPreset();

	/** Whether {@code kind} has a strength to set (the equalizer has bands instead, see {@link #setBand}). */
	default boolean hasLevel(int kind) {
		return false;
	}

	/** The strength of {@code kind} from 0 to 1. */
	default float level(int kind) {
		return 0f;
	}

	/** Sets the strength of {@code kind} from 0 to 1. */
	default void setLevel(int kind, float v) {
	}

	/** Sets one equalizer band to a height from 0 to 1 (a curve of one's own, no preset any more). */
	default void setBand(int band, float v) {
	}

	/** The platform effects of {@code eng}, which plays in {@code cb}, or null when it has none. */
	@Nullable
	static EffectsControls of(MediaSessionCallback cb, @Nullable MediaEngine eng) {
		return ((eng == null) || (eng.ensureAudioEffects() == null)) ? null : new Platform(cb, eng);
	}

	/**
	 * Controls for the audio effects of Android itself. What is set is stored at once ({@link EffectsPrefs}) and read back from there:
	 * the effects themselves come and go with the songs, and what was set only on them was gone with the next one.
	 */
	final class Platform implements EffectsControls {
		private final MediaSessionCallback cb;
		private final MediaEngine eng;

		Platform(MediaSessionCallback cb, MediaEngine eng) {
			this.cb = cb;
			this.eng = eng;
		}

		@Nullable
		private AudioEffect effect(int kind) {
			AudioEffects fx = eng.ensureAudioEffects();
			if (fx == null) return null;
			return switch (kind) {
				case EQ -> fx.getEqualizer();
				case BASS -> fx.getBassBoost();
				case VIRT -> fx.getVirtualizer();
				default -> fx.getLoudnessEnhancer();
			};
		}

		private static Pref<BooleanSupplier> enabled(int kind) {
			return switch (kind) {
				case EQ -> MediaPrefs.EQ_ENABLED;
				case BASS -> MediaPrefs.BASS_ENABLED;
				case VIRT -> MediaPrefs.VIRT_ENABLED;
				default -> MediaPrefs.VOL_BOOST_ENABLED;
			};
		}

		/** What is set now. */
		private PreferenceStore prefs() {
			return EffectsPrefs.of(eng.getSource(), cb.getPlaybackControlPrefs());
		}

		/** Where a change goes. */
		private PreferenceStore change() {
			PreferenceStore all = cb.getPlaybackControlPrefs();
			EffectsPrefs.unify(eng.getSource(), all);
			return all;
		}

		@Override
		public boolean has(int kind) {
			return effect(kind) != null;
		}

		@Override
		public boolean isOn(int kind) {
			PreferenceStore s = prefs();
			return s.getBooleanPref(MediaPrefs.AE_ENABLED) && s.getBooleanPref(enabled(kind)) && has(kind);
		}

		@Override
		public void setOn(int kind, boolean on) {
			try {
				PreferenceStore s = change();
				if (on && (kind == EQ) && (s.getIntPref(MediaPrefs.EQ_PRESET) == 0) && (s.getIntArrayPref(MediaPrefs.EQ_BANDS) == null) &&
						(effect(EQ) instanceof Equalizer eq)) {
					s.applyIntArrayPref(MediaPrefs.EQ_BANDS, EffectsPrefs.bands(eq));
				}
				EffectsPrefs.setOn(s, enabled(kind), on);
				cb.reconcileAudioEffects();
			} catch (RuntimeException ex) {
				me.aap.utils.log.Log.w(ex, "Could not switch an audio effect");
			}
		}

		@Override
		public int label(int kind) {
			return switch (kind) {
				case EQ -> R.string.equalier;
				case BASS -> R.string.bass_boost;
				case VIRT -> R.string.virtualizer;
				default -> R.string.vol_boost;
			};
		}

		@Nullable
		@Override
		public float[] bands() {
			try {
				if (!(effect(EQ) instanceof Equalizer eq)) return null;
				short n = eq.getNumberOfBands();
				short[] range = eq.getBandLevelRange();
				float span = Math.max(1, range[1] - range[0]);
				float[] lv = new float[n];
				for (short i = 0; i < n; i++) lv[i] = (eq.getBandLevel(i) - range[0]) / span;
				return lv;
			} catch (RuntimeException ex) {
				return null;
			}
		}

		@Nullable
		@Override
		public String preset(Context ctx) {
			try {
				int p = prefs().getIntPref(MediaPrefs.EQ_PRESET);
				if (p < 0) {
					String[] own = cb.getPlaybackControlPrefs().getStringArrayPref(MediaPrefs.EQ_USER_PRESETS);
					return (-p <= own.length) ? MediaPrefs.getUserPresetName(own[-p - 1]) : null;
				}
				return ((p > 0) && (effect(EQ) instanceof Equalizer eq) && (p <= eq.getNumberOfPresets())) ?
						eq.getPresetName((short) (p - 1)) : null;
			} catch (RuntimeException ex) {
				return null;
			}
		}

		@Override
		public boolean hasLevel(int kind) {
			return (kind != EQ) && has(kind);
		}

		@Override
		public float level(int kind) {
			PreferenceStore s = prefs();
			return switch (kind) {
				case BASS -> s.getIntPref(MediaPrefs.BASS_STRENGTH) / 1000f;
				case VIRT -> s.getIntPref(MediaPrefs.VIRT_STRENGTH) / 1000f;
				case EXTRA -> Math.min(1f, s.getIntPref(MediaPrefs.VOL_BOOST_STRENGTH) * 10f / LOUDNESS_MAX_MB);
				default -> 0f;
			};
		}

		@Override
		public void setLevel(int kind, float v) {
			v = Math.max(0f, Math.min(1f, v));
			try {
				PreferenceStore s = change();
				AudioEffect e = effect(kind);
				switch (kind) {
					case BASS -> {
						s.applyIntPref(MediaPrefs.BASS_STRENGTH, Math.round(v * 1000));
						if (e instanceof BassBoost b) b.setStrength((short) Math.round(v * 1000));
					}
					case VIRT -> {
						s.applyIntPref(MediaPrefs.VIRT_STRENGTH, Math.round(v * 1000));
						if (e instanceof Virtualizer b) b.setStrength((short) Math.round(v * 1000));
					}
					case EXTRA -> {
						int gain = Math.round(v * LOUDNESS_MAX_MB / 10f);
						s.applyIntPref(MediaPrefs.VOL_BOOST_STRENGTH, gain);
						if (e instanceof LoudnessEnhancer b) b.setTargetGain(gain * 10);
					}
					default -> {
					}
				}
			} catch (RuntimeException ex) {
				me.aap.utils.log.Log.w(ex, "Could not set an audio effect strength");
			}
		}

		@Override
		public void setBand(int band, float v) {
			try {
				if (!(effect(EQ) instanceof Equalizer eq) || (band < 0) || (band >= eq.getNumberOfBands())) return;
				short[] range = eq.getBandLevelRange();
				float c = Math.max(0f, Math.min(1f, v));
				eq.setBandLevel((short) band, (short) Math.round(range[0] + c * (range[1] - range[0])));
				PreferenceStore s = change();
				s.applyIntArrayPref(MediaPrefs.EQ_BANDS, EffectsPrefs.bands(eq));
				s.applyIntPref(MediaPrefs.EQ_PRESET, 0);
			} catch (RuntimeException ex) {
				me.aap.utils.log.Log.w(ex, "Could not set an equalizer band");
			}
		}

		@Override
		public void nextPreset() {
			try {
				if (!(effect(EQ) instanceof Equalizer eq)) return;
				short n = eq.getNumberOfPresets();
				if (n <= 0) return;
				PreferenceStore s = change();
				int p = s.getIntPref(MediaPrefs.EQ_PRESET);
				p = ((p > 0) && (p < n)) ? (p + 1) : 1;
				s.applyIntPref(MediaPrefs.EQ_PRESET, p);
				eq.usePreset((short) (p - 1));
			} catch (RuntimeException ex) {
				me.aap.utils.log.Log.w(ex, "Could not change the equalizer preset");
			}
		}
	}
}
