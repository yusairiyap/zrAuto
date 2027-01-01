package me.aap.fermata.ui;

import static android.support.v4.media.MediaMetadataCompat.METADATA_KEY_ARTIST;
import static android.support.v4.media.MediaMetadataCompat.METADATA_KEY_TITLE;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

import java.io.File;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import me.aap.fermata.FermataApplication;
import me.aap.fermata.R;
import me.aap.fermata.addon.AddonManager;
import me.aap.fermata.addon.VideoTitleCache;
import me.aap.fermata.addon.music.MusicPlayer;
import me.aap.fermata.discover.VideoItem;
import me.aap.fermata.media.lib.MediaLib;
import me.aap.fermata.media.lib.MediaLib.PlayableItem;
import me.aap.fermata.playback.Speaker;
import me.aap.fermata.spotify.SpotifyImportModel.Video;
import me.aap.fermata.ui.activity.MainActivityPrefs;
import me.aap.fermata.ui.welcome.WelcomeWizard;
import me.aap.fermata.ytdl.YtDownloads;

/** What Home's Now playing card says of a song the YouTube addon has not heard of (one of a radio): not its video's id. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, shadows = Speaker.class, qualifiers = "w411dp-h891dp-xhdpi")
public class NowPlayingWordsTest extends ScreenTest {
	private static final String ID = "_LfGOeoyf8Q";

	private static void texts(View v, List<String> to) {
		if (v.getVisibility() != View.VISIBLE) return;
		if ((v instanceof TextView t) && (t.length() > 0)) to.add(t.getText().toString());
		if (v instanceof ViewGroup g) for (int i = 0; i < g.getChildCount(); i++) texts(g.getChildAt(i), to);
	}

	private List<String> card() {
		List<String> l = new ArrayList<>();
		texts(a.getAppActivity().getWindow().getDecorView(), l);
		return l;
	}

	private static VideoTitleCache addon() {
		return (VideoTitleCache) AddonManager.get().getAddon(VideoTitleCache.YOUTUBE_ADDON_CLASS);
	}

	@Test
	public void songOfARadioHasItsTitleAndChannel() throws Exception {
		MainActivityPrefs p = MainActivityPrefs.get();
		p.applyBooleanPref(WelcomeWizard.DONE, true);
		p.applyStringPref(MainActivityPrefs.HOME_LAYOUT,
				"{\"next\":9,\"cells\":[{\"id\":1,\"w\":4,\"h\":3,\"items\":[{\"id\":\"w0\",\"type\":\"media\",\"o\":{}}]}]}");
		open();
		a.showFragment(R.id.home_fragment);
		run(500);
		// Played from a file, as YouTube's page cannot be opened here; what the card is told is the same.
		File f = new File(FermataApplication.get().getFilesDir(), ID);
		int n = 8000 * 2 * 60;
		Files.write(f.toPath(), ByteBuffer.allocate(44 + n).order(ByteOrder.LITTLE_ENDIAN).put("RIFF".getBytes()).putInt(36 + n)
				.put("WAVEfmt ".getBytes()).putInt(16).putShort((short) 1).putShort((short) 1).putInt(8000).putInt(16000).putShort((short) 2)
				.putShort((short) 16).put("data".getBytes()).putInt(n).array());
		assertTrue(YtDownloads.get().importFile(ID, "Suay", null, 60_000, 0, f));
		assertEquals(ID, get(a.getLib().getItem("youtube:" + ID)).getName());
		List<Video> v = List.of(new Video(ID, "Suay", "No Good - Topic", null, 169_000), new Video("abcdefghijk", "Other", "Someone", null, 100_000));
		List<PlayableItem> l = ReflectionHelpers.callStaticMethod(VideoItem.class, "list", ClassParameter.from(MediaLib.class, a.getLib()),
				ClassParameter.from(List.class, v), ClassParameter.from(String.class, "Radio"), ClassParameter.from(boolean.class, true));
		MusicPlayer.play(a, l, 0);
		for (int i = 0; (i < 100) && !a.getMediaSessionCallback().isPlaying(); i++) run(50);
		// Playing opened the Music tab.
		a.showFragment(R.id.home_fragment);
		for (int i = 0; i < 40; i++) {
			run(50);
			assertFalse(card().toString(), card().contains(ID));
		}
		assertEquals(R.id.home_fragment, a.getActiveFragment().getFragmentId());
		assertTrue(card().toString(), card().contains("Suay"));
		assertTrue(card().toString(), card().contains("No Good"));
	}

	@Test
	public void itemIsReadAgainOnceItsTitleIsKnown() {
		open();
		String id = "zyxwvutsrqp";
		PlayableItem i = (PlayableItem) get(a.getLib().getItem("youtube:" + id));
		assertEquals(id, get(i.getMediaData()).getString(METADATA_KEY_TITLE));
		addon().cacheVideoInfo(Map.of(id, new VideoTitleCache.VideoInfo("A song", "Its channel", null, -1)));
		assertEquals("A song", get(i.getMediaData()).getString(METADATA_KEY_TITLE));
		assertEquals("Its channel", get(i.getMediaData()).getString(METADATA_KEY_ARTIST));
	}
}
