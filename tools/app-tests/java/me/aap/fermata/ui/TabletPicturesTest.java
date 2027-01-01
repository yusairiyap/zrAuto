package me.aap.fermata.ui;

import static org.junit.Assert.assertTrue;

import android.graphics.BitmapFactory;
import android.widget.FrameLayout;
import android.widget.ImageView;

import org.junit.Test;
import org.robolectric.annotation.Config;

import me.aap.fermata.R;
import me.aap.fermata.action.Action;
import me.aap.fermata.addon.music.MusicPlayer;
import me.aap.fermata.ui.activity.MainActivity;
import me.aap.fermata.ui.activity.MainActivityPrefs;
import me.aap.fermata.ui.view.BodyLayout;
import me.aap.fermata.ui.view.Glass;
import me.aap.fermata.ui.view.VideoView;

/** See {@link Pictures}. A video in fullscreen, just tapped: its title, the buttons, the floating ones and the panel. */
public class TabletPicturesTest extends Pictures {
	@Test
	@Config(qualifiers = "w960dp-h600dp-land-night-xhdpi")
	public void tablet() throws Exception {
		looks(Glass.FROSTED, 1);
		MainActivityPrefs p = MainActivityPrefs.get();
		Action[] fabs = {Action.FULLSCREEN_TOGGLE, Action.LYRICS, Action.YOUTUBE_COMMENTS, Action.FAVORITE_ADD, Action.DOWNLOAD_CURRENT, Action.ALL_IN_ONE};
		p.applyIntPref(MainActivityPrefs.FAB_COUNT, fabs.length);
		for (int i = 0; i < fabs.length; i++) {
			p.applyBooleanPref(MainActivityPrefs.fabEnabled(i + 2), true);
			p.applyIntPref(MainActivityPrefs.fabAction(i + 2), fabs[i].ordinal());
		}
		start(MainActivity.class, "media 4 2");
		MusicPlayer.play(a, songs, 8);
		a.showFragment(R.id.favorites_fragment);
		run(3000);
		a.getBody().setMode(BodyLayout.Mode.VIDEO);
		run(2000);
		VideoView v = a.getActiveVideoView();
		// There is no decoder here: a still of the video, where its frames would be, under everything drawn on them.
		ImageView still = new ImageView(v.getContext());
		still.setImageBitmap(BitmapFactory.decodeFile(System.getenv("SHOTS") + "/covers/video.jpg"));
		still.setScaleType(ImageView.ScaleType.CENTER_CROP);
		v.addView(still, 2, new FrameLayout.LayoutParams(-1, -1));
		a.getMediaSessionCallback().onSeekTo(83_000);
		run(8000);
		var cp = a.getControlPanel();
		if (cp.getVisibility() != android.view.View.VISIBLE) cp.onTouch(v);
		run(1200);
		assertTrue(v.getControls().isTitleShown());
		draw("tablet-video");
	}
}
