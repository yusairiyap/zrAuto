package me.aap.fermata.playback;

import org.junit.After;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.List;

import me.aap.fermata.FermataApplication;
import me.aap.fermata.addon.music.MusicTrackItem;
import me.aap.fermata.media.lib.MediaLib.PlayableItem;
import me.aap.fermata.util.DiagnosticLog;

/** Songs of the Music tab's queue one after another, on the app's real service, queue and ExoPlayer engine. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, application = FermataApplication.class, shadows = Speaker.class,
		instrumentedPackages = {"androidx.media3", "me.aap"})
public abstract class QueueTest {
	static final int LEN = 9000;
	final Rig r = new Rig();
	List<PlayableItem> files;
	List<MusicTrackItem> t;

	void start(int n, boolean gapless) {
		r.gapless(gapless);
		files = r.album(n, LEN);
		t = r.queue(files);
		r.cb.playItem(t.get(0), 0);
		r.until("the first song", 60_000, () -> r.cb.isPlaying());
	}

	void untilSong(int i) {
		r.until("song " + (i + 1), 2 * LEN, () -> t.get(i).getId().equals(r.playing()) && r.cb.isPlaying());
	}

	void untilLeft(long ms) {
		r.until("the end coming near", 2 * LEN, () -> r.position() > LEN - ms);
	}

	@After
	public void log() {
		System.out.println(DiagnosticLog.dump());
		r.cb.onStop();
		r.run(500);
	}
}
