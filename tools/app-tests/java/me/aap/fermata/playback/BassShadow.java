package me.aap.fermata.playback;

import android.media.audiofx.AudioEffect;
import android.media.audiofx.BassBoost;

import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowAudioEffect;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Optional;
import java.util.UUID;

/** A phone with bass boost and a loudness boost, and no virtualizer (as from Android 15 on). */
@Implements(BassBoost.class)
public class BassShadow extends ShadowAudioEffect {
	@Override
	protected Optional<ByteBuffer> getDefaultParameter(ByteBuffer parameter) {
		// "Is the strength supported?" is asked with 0.
		if (parameter.duplicate().order(ByteOrder.nativeOrder()).getInt() != BassBoost.PARAM_STRENGTH_SUPPORTED) return Optional.empty();
		return Optional.of(ByteBuffer.wrap(ByteBuffer.allocate(4).order(ByteOrder.nativeOrder()).putInt(1).array()));
	}

	public static void phone() {
		for (UUID type : new UUID[]{AudioEffect.EFFECT_TYPE_BASS_BOOST, AudioEffect.EFFECT_TYPE_LOUDNESS_ENHANCER}) {
			ShadowAudioEffect.addEffect(new AudioEffect.Descriptor(type.toString(), UUID.randomUUID().toString(), AudioEffect.EFFECT_INSERT, "effect", "test"));
		}
	}
}
