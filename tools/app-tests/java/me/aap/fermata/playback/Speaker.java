package me.aap.fermata.playback;

import android.media.AudioTrack;
import android.os.SystemClock;

import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.RealObject;
import org.robolectric.shadows.ShadowAudioTrack;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** The phone's sound output, playing what it is given at its real speed (Robolectric's own plays it the moment it is written). */
@Implements(AudioTrack.class)
public class Speaker extends ShadowAudioTrack {
	static final List<Speaker> all = Collections.synchronizedList(new ArrayList<>());
	private static final long BUFFER_MS = 1000;
	@RealObject
	private AudioTrack track;
	final java.io.ByteArrayOutputStream data = new java.io.ByteArrayOutputStream();
	private byte[] flushed = new byte[0];
	private boolean playing;
	private long playedFrames;
	private long since;
	volatile float volume = 1f;

	@Implementation
	@Override
	protected synchronized int native_write_native_bytes(ByteBuffer b, int pos, int size, int fmt, boolean blocking) {
		// Full: it takes what it has room for, as the real one does.
		size = (int) Math.min(size, (BUFFER_MS * track.getSampleRate() / 1000 - (written() - position())) * frame());
		if (size <= 0) return 0;
		ByteBuffer d = b.duplicate();
		byte[] a = new byte[size];
		d.position(pos);
		d.get(a);
		int n = super.native_write_native_bytes(d.duplicate().position(pos).limit(pos + size), pos, size, fmt, blocking);
		if (!all.contains(this)) all.add(this);
		if (n > 0) data.write(a, 0, n);
		return n;
	}

	private synchronized long written() {
		return data.size() / frame();
	}

	private int frame() {
		return 2 * track.getChannelCount();
	}

	synchronized long position() {
		if (!playing) return playedFrames;
		long now = SystemClock.uptimeMillis();
		playedFrames = Math.min(written(), playedFrames + (now - since) * track.getSampleRate() / 1000);
		since = now;
		return playedFrames;
	}

	/** The sound goes to another output: what was not heard yet is gone, and the clock never learns of it. */
	synchronized void switchOutput() {
		byte[] d = Arrays.copyOf(data.toByteArray(), (int) position() * frame());
		data.reset();
		data.write(d, 0, d.length);
	}

	/** All it was given since it was last emptied (or up to then). */
	synchronized byte[] sound() {
		return (data.size() > 0) ? data.toByteArray() : flushed;
	}

	/** Something comes out of it now, and how loud (0 to 1). */
	synchronized float loudness() {
		long at = position();
		if (!playing || (at >= written())) return 0f;
		// The loudest in the 10 ms from here, against the tests' own tone.
		byte[] d = data.toByteArray();
		int peak = 0;
		for (int i = (int) at * frame(), end = Math.min(d.length - 1, i + track.getSampleRate() / 100 * frame()); i < end; i += 2) {
			peak = Math.max(peak, Math.abs((short) ((d[i] & 0xFF) | (d[i + 1] << 8))));
		}
		return volume * Math.min(1f, peak / 19000f);
	}

	@Implementation
	@Override
	protected int getPlaybackHeadPosition() {
		return (int) position();
	}

	@Implementation
	@Override
	protected synchronized void play() {
		super.play();
		position();
		since = SystemClock.uptimeMillis();
		playing = true;
	}

	@Implementation
	protected synchronized void native_pause() {
		position();
		playing = false;
	}

	@Implementation
	@Override
	protected synchronized void flush() {
		super.flush();
		playedFrames = 0;
		if (data.size() > 0) flushed = data.toByteArray();
		data.reset();
	}

	@Implementation
	protected void native_stop() {
	}

	@Implementation
	protected void native_release() {
		playing = false;
	}

	@Implementation
	protected void native_setVolume(float l, float r) {
		volume = l;
	}
}
