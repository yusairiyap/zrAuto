package me.aap.fermata.playback;

import android.media.audiofx.AudioEffect;
import android.media.audiofx.BassBoost;
import android.media.audiofx.Equalizer;
import android.media.audiofx.PresetReverb;
import android.media.audiofx.Virtualizer;

import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.RealObject;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowAudioEffect;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.UUID;

import me.aap.fermata.media.engine.AudioEffects;

/** The audio effects of a phone: what they are set to is kept as Android's own do, and which player's sound each was made for. */
@Implements(BassBoost.class)
public class BassShadow extends ShadowAudioEffect {
	@RealObject
	private BassBoost real;
	/** The sound it was made for; 0 is none in particular. */
	public int session = -1;

	@Implementation
	protected void __constructor__(int priority, int audioSession) {
		session = audioSession;
		Shadow.invokeConstructor(BassBoost.class, real, ClassParameter.from(int.class, priority), ClassParameter.from(int.class, audioSession));
	}

	@Override
	protected Optional<ByteBuffer> getDefaultParameter(ByteBuffer parameter) {
		return strength(parameter);
	}

	@Implements(Virtualizer.class)
	public static class Virt extends ShadowAudioEffect {
		@RealObject
		private Virtualizer real;
		public int session = -1;

		@Implementation
		protected void __constructor__(int priority, int audioSession) {
			session = audioSession;
			Shadow.invokeConstructor(Virtualizer.class, real, ClassParameter.from(int.class, priority), ClassParameter.from(int.class, audioSession));
		}

		@Override
		protected Optional<ByteBuffer> getDefaultParameter(ByteBuffer parameter) {
			return strength(parameter);
		}
	}

	@Implements(PresetReverb.class)
	public static class Hall extends ShadowAudioEffect {
		@RealObject
		private PresetReverb real;
		public int session = -1;

		@Implementation
		protected void __constructor__(int priority, int audioSession) {
			session = audioSession;
			Shadow.invokeConstructor(PresetReverb.class, real, ClassParameter.from(int.class, priority), ClassParameter.from(int.class, audioSession));
		}
	}

	/** Five bands of -15 to 15 dB and three presets. */
	@Implements(Equalizer.class)
	public static class Eq extends ShadowAudioEffect {
		@RealObject
		private Equalizer real;
		public int session = -1;

		@Implementation
		protected void __constructor__(int priority, int audioSession) {
			session = audioSession;
			Shadow.invokeConstructor(Equalizer.class, real, ClassParameter.from(int.class, priority), ClassParameter.from(int.class, audioSession));
		}

		@Override
		protected Optional<ByteBuffer> getDefaultParameter(ByteBuffer parameter) {
			ByteBuffer p = parameter.duplicate().order(ByteOrder.nativeOrder());
			int what = p.getInt();
			int arg = (p.remaining() >= 4) ? p.getInt() : 0;
			return switch (what) {
				case Equalizer.PARAM_NUM_BANDS -> shorts(5);
				case Equalizer.PARAM_LEVEL_RANGE -> shorts(-1500, 1500);
				case Equalizer.PARAM_BAND_LEVEL -> shorts(0);
				case Equalizer.PARAM_CENTER_FREQ -> ints(60_000 << (2 * arg));
				case Equalizer.PARAM_CURRENT_PRESET -> shorts(0);
				case Equalizer.PARAM_GET_NUM_OF_PRESETS -> shorts(3);
				case Equalizer.PARAM_GET_PRESET_NAME -> Optional.of(ByteBuffer.wrap(("Preset " + (arg + 1) + '\0').getBytes(StandardCharsets.ISO_8859_1)));
				default -> Optional.empty();
			};
		}
	}

	private static Optional<ByteBuffer> strength(ByteBuffer parameter) {
		// (The same two numbers for both.)
		return switch (parameter.duplicate().order(ByteOrder.nativeOrder()).getInt()) {
			case BassBoost.PARAM_STRENGTH_SUPPORTED -> ints(1);
			case BassBoost.PARAM_STRENGTH -> shorts(0);
			default -> Optional.empty();
		};
	}

	private static Optional<ByteBuffer> ints(int v) {
		return Optional.of(ByteBuffer.wrap(ByteBuffer.allocate(4).order(ByteOrder.nativeOrder()).putInt(v).array()));
	}

	private static Optional<ByteBuffer> shorts(int... v) {
		ByteBuffer b = ByteBuffer.allocate(2 * v.length).order(ByteOrder.nativeOrder());
		for (int i : v) b.putShort((short) i);
		return Optional.of(ByteBuffer.wrap(b.array()));
	}

	/** The app asks for the effects once, the tests of a process may each have another phone. */
	private static void supported(int bits) {
		ReflectionHelpers.setStaticField(AudioEffects.class, "supported", (byte) bits);
	}

	private static void add(UUID type) {
		ShadowAudioEffect.addEffect(new AudioEffect.Descriptor(type.toString(), UUID.randomUUID().toString(), AudioEffect.EFFECT_INSERT, "effect", "test"));
	}

	/** All but a virtualizer, which the app has none of from Android 15 on. */
	public static void phone() {
		add(AudioEffect.EFFECT_TYPE_EQUALIZER);
		add(AudioEffect.EFFECT_TYPE_BASS_BOOST);
		add(AudioEffect.EFFECT_TYPE_LOUDNESS_ENHANCER);
		add(AudioEffect.EFFECT_TYPE_PRESET_REVERB);
		supported(1 | 4 | 8 | 16);
	}

	/** With the virtualizer. */
	public static void olderPhone() {
		phone();
		add(AudioEffect.EFFECT_TYPE_VIRTUALIZER);
		supported(1 | 2 | 4 | 8 | 16);
	}
}
