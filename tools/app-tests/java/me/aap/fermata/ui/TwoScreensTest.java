package me.aap.fermata.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.lang.reflect.Proxy;
import java.util.EnumSet;
import java.util.List;
import java.util.concurrent.CountDownLatch;

import me.aap.fermata.FermataApplication;
import me.aap.fermata.R;
import me.aap.fermata.addon.music.MusicPlayer;
import me.aap.fermata.addon.music.MusicTrackItem;
import me.aap.fermata.backup.BackupArchive;
import me.aap.fermata.backup.BackupFlow;
import me.aap.fermata.backup.BackupPart;
import me.aap.fermata.media.engine.MediaEngine;
import me.aap.fermata.media.lib.MediaLib.PlayableItem;
import me.aap.fermata.media.pref.MediaPrefs;
import me.aap.fermata.ui.activity.MainActivity;
import me.aap.fermata.ui.activity.MainActivityDelegate;
import me.aap.fermata.ui.activity.MainActivityPrefs;
import me.aap.fermata.ui.view.BackupPartsCard;
import me.aap.fermata.ui.welcome.WelcomeWizard;
import me.aap.fermata.util.NetworkState;
import me.aap.utils.async.Completed;
import me.aap.utils.async.FutureSupplier;

/** Two of the phone's screens at once, and one made anew behind the file picker. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "w411dp-h891dp-xhdpi")
public class TwoScreensTest extends ScreenTest {
	private static MainActivityDelegate playsOn() {
		return ReflectionHelpers.callStaticMethod(MusicPlayer.class, "playbackActivity");
	}

	private static boolean shows(View v, String text) {
		if ((v instanceof TextView t) && t.getText().toString().contains(text)) return true;
		if (v instanceof ViewGroup g) for (int i = 0; i < g.getChildCount(); i++) if (shows(g.getChildAt(i), text)) return true;
		return false;
	}

	private static boolean shows(MainActivityDelegate a, String text) {
		return shows(a.getBody().getRootView(), text);
	}

	@Test
	public void theOneInFrontCounts() {
		MainActivityPrefs.get().applyBooleanPref(WelcomeWizard.DONE, true);
		ActivityController<MainActivity> first = openAnd();
		MainActivityDelegate a1 = a;
		assertSame(a1, playsOn());
		first.pause().stop();
		ActivityController<MainActivity> second = Robolectric.buildActivity(MainActivity.class).setup();
		MainActivityDelegate a2 = (MainActivityDelegate) get(second.get().getActivityDelegate());
		assertNotSame(a1, a2);
		assertSame(a2, playsOn());
		assertSame(a2, a1.getMediaSessionCallback().getAssistant());
		// Back to the first, the second still there, hidden.
		second.pause().stop();
		first.restart().start().resume();
		assertSame(a1, playsOn());
		assertSame(a1, MainActivityDelegate.getUiDelegate());
		assertSame(a1, a1.getMediaSessionCallback().getAssistant());
		// The second goes: the first still has the service.
		second.get().finish();
		second.destroy();
		assertSame(a1, playsOn());
		assertNotNull(ReflectionHelpers.getStaticField(MainActivity.class, "service"));
	}

	/** A song whose sound alone is played by the app's own player has no picture there: its video is YouTube's page, not an empty screen. */
	@Test
	public void theVideoOfASongPlayedDirectlyIsStreamed() {
		MainActivityPrefs.get().applyBooleanPref(WelcomeWizard.DONE, true);
		open();
		a.showFragment(R.id.home_fragment);
		run(300);
		var cb = a.getMediaSessionCallback();
		MusicTrackItem t = MusicPlayer.getQueue(a).replace(List.of((PlayableItem) get(a.getLib().getItem("youtube:abcdefghijk"))), 0).get(0);
		assertFalse(t.isDownloaded());
		MediaEngine direct = (MediaEngine) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{MediaEngine.class}, (o, m, args) -> {
			if (m.getName().equals("getId")) return MediaPrefs.MEDIA_ENG_EXO;
			if (m.getName().equals("getSource") || m.getName().equals("getQueueItem") || m.getName().equals("getFavoritableItem")) return t;
			if (m.getName().equals("getPosition")) return Completed.completed(4000L);
			if (m.getName().equals("getDuration")) return Completed.completed(200_000L);
			if (m.getName().equals("getSpeed")) return Completed.completed(1f);
			if (m.getName().equals("hashCode")) return 1;
			if (m.getName().equals("equals")) return o == args[0];
			if (FutureSupplier.class.isAssignableFrom(m.getReturnType())) return Completed.completedNull();
			Class<?> r = m.getReturnType();
			return (r == boolean.class) ? (Object) false : (r == int.class) ? (Object) 0 : (r == float.class) ? (Object) 0f :
					(r == long.class) ? (Object) 0L : null;
		});
		cb.setEngine(direct);
		// Tests have no internet, which the app may have found out by now.
		for (String f : new String[]{"online", "told"}) ReflectionHelpers.setStaticField(NetworkState.class, f, true);
		ReflectionHelpers.setStaticField(NetworkState.class, "probeDown", false);
		assertSame(t, MusicPlayer.getCurrentTrack(cb));
		assertTrue("the test is offline", MusicPlayer.canWatchNow(t));
		// YouTube's page cannot be opened here: only what it is asked for counts.
		String[] page = new String[1];
		MusicPlayer.setYoutubeHooks((MusicPlayer.YoutubeHooks) Proxy.newProxyInstance(getClass().getClassLoader(),
				new Class<?>[]{MusicPlayer.YoutubeHooks.class}, (o, m, args) -> {
					if (m.getName().equals("play")) page[0] = ((MusicTrackItem) args[1]).getVideoId() + " music=" + MusicPlayer.isYoutubeAudioMode();
					return (m.getReturnType() == boolean.class) ? (Object) false : (m.getReturnType() == int.class) ? (Object) 0 : null;
				}));
		MusicPlayer.switchToVideo(a);
		run(300);
		MusicPlayer.setYoutubeHooks(null);
		assertFalse("an empty video screen", a.getBody().isVideoMode());
		assertNotEquals(R.id.downloads_addon, a.getActiveFragment().getFragmentId());
		assertEquals("abcdefghijk music=false", page[0]);
	}

	private ActivityController<MainActivity> openAnd() {
		open();
		return ReflectionHelpers.getField(this, "ctrl");
	}

	@Test
	public void aFilePickedForAScreenMadeAnewIsNotLost() {
		MainActivityPrefs.get().applyBooleanPref(WelcomeWizard.DONE, true);
		ActivityController<MainActivity> c = openAnd();
		Intent[] got = new Intent[1];
		a.startActivityForResult(() -> new Intent(Intent.ACTION_OPEN_DOCUMENT)).onSuccess(i -> got[0] = i);
		var asked = shadowOf(c.get()).getNextStartedActivityForResult();
		c.recreate();
		MainActivity now = c.get();
		MainActivityDelegate b = (MainActivityDelegate) get(now.getActivityDelegate());
		assertNotSame(a, b);
		assertSame(b, MainActivityDelegate.live(a));
		ReflectionHelpers.callInstanceMethod(Activity.class, now, "onActivityResult",
				ReflectionHelpers.ClassParameter.from(int.class, asked.requestCode),
				ReflectionHelpers.ClassParameter.from(int.class, Activity.RESULT_OK),
				ReflectionHelpers.ClassParameter.from(Intent.class, new Intent().setData(Uri.parse("content://x/y"))));
		run(50);
		assertNotNull("the picked file was dropped", got[0]);
		assertEquals("content://x/y", got[0].getDataString());
	}

	/** A slow storage (Google Drive downloading the file): the card says so, and Cancel ends the wait. */
	@Test
	public void openingASlowBackupIsShown() throws Exception {
		MainActivityPrefs.get().applyBooleanPref(WelcomeWizard.DONE, true);
		open();
		File file = new File(FermataApplication.get().getCacheDir(), "slow.zip");
		assertTrue(FermataApplication.get().getSharedPreferences("fermata", 0).edit().putInt("HOME_COLUMNS", 5).commit());
		try (var out = new FileOutputStream(file)) {
			assertTrue(BackupArchive.write(FermataApplication.get(), EnumSet.of(BackupPart.SETTINGS, BackupPart.HOME), out, null));
		}
		CountDownLatch[] ready = {new CountDownLatch(1)};
		shadowOf(FermataApplication.get().getContentResolver()).registerInputStreamSupplier(Uri.fromFile(file), () -> {
			try {
				ready[0].await();
				return new FileInputStream(file);
			} catch (Exception ex) {
				throw new AssertionError(ex);
			}
		});
		BackupFlow.restore(a, Uri.fromFile(file), null);
		run(600);
		assertTrue("nothing on screen", shows(a, "Getting the backup"));
		ready[0].countDown();
		for (int i = 0; (i < 60) && !shows(a, "Replaces what is here"); i++) run(50);
		assertTrue(shows(a, "Replaces what is here"));
		run(400);
		assertFalse(shows(a, "Getting the backup"));
		assertTrue(BackupPartsCard.dismissOpen());
		run(400);

		ready[0] = new CountDownLatch(1);
		BackupFlow.restore(a, Uri.fromFile(file), null);
		run(600);
		assertTrue(shows(a, "Getting the backup"));
		click(a.getBody().getRootView(), "Cancel");
		run(400);
		assertFalse(shows(a, "Getting the backup"));
		ready[0].countDown();
		run(600);
		assertFalse("cancelled, yet it asks", shows(a, "Replaces what is here"));
	}

	private static boolean click(View v, String text) {
		if ((v instanceof TextView t) && t.isClickable() && t.getText().toString().equals(text)) return t.performClick();
		if (v instanceof ViewGroup g) for (int i = g.getChildCount() - 1; i >= 0; i--) if (click(g.getChildAt(i), text)) return true;
		return false;
	}
}
