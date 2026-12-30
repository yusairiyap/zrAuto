package me.aap.fermata.ui;

import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.ComponentName;
import android.content.Intent;
import android.os.Looper;

import org.junit.After;
import org.robolectric.Robolectric;
import org.robolectric.android.controller.ActivityController;

import java.lang.ref.WeakReference;
import java.util.concurrent.TimeUnit;

import me.aap.fermata.FermataApplication;
import me.aap.fermata.media.service.FermataMediaService;
import me.aap.fermata.ui.activity.MainActivity;
import me.aap.fermata.ui.activity.MainActivityDelegate;
import me.aap.fermata.ui.activity.MainActivityPrefs;
import me.aap.utils.async.FutureSupplier;

/** The app's real main screen, connected to its real service. */
public abstract class ScreenTest {
	private ActivityController<? extends MainActivity> ctrl;
	private MainActivity act;
	MainActivityDelegate a;

	void open() {
		open(MainActivity.class);
	}

	void open(Class<? extends MainActivity> type) {
		FermataMediaService s = Robolectric.setupService(FermataMediaService.class);
		shadowOf((Application) FermataApplication.get()).setComponentNameAndServiceForBindService(
				new ComponentName(s, FermataMediaService.class),
				s.onBind(new Intent(FermataMediaService.ACTION_MEDIA_SERVICE).putExtra(FermataMediaService.INTENT_ATTR_NOTIF_COLOR, 0)));
		ctrl = Robolectric.buildActivity(type).setup();
		act = ctrl.get();
		a = (MainActivityDelegate) get(act.getActivityDelegate());
		// Kept in memory from the test before.
		a.getPrefs().applyStringPref(MainActivityPrefs.PINNED_PLAYLISTS, "");
	}

	/** The screen is closed for good; only what is returned knows it. */
	WeakReference<MainActivity> destroy() {
		WeakReference<MainActivity> r = new WeakReference<>(act);
		act.finish();
		ctrl.pause().stop().destroy();
		ctrl = null;
		act = null;
		a = null;
		return r;
	}

	/** The activity keeps its service in a static. */
	@After
	public void tearDown() {
		if (act != null) act.finish();
	}

	static void run(long ms) {
		for (long i = 0; i < ms; i += 10) {
			try {
				shadowOf(Looper.getMainLooper()).idleFor(10, TimeUnit.MILLISECONDS);
			} catch (IllegalStateException ex) {
				// A cover to fetch: the app's connections are kept by the process, their timer ended with the first test's app.
				if (!"CacheMap is closed".equals(ex.getMessage())) throw ex;
			}
			try {
				Thread.sleep(1);
			} catch (InterruptedException ex) {
				throw new AssertionError(ex);
			}
		}
	}

	static <T> T get(FutureSupplier<T> f) {
		for (int i = 0; (i < 1000) && !f.isDone(); i++) run(10);
		return f.getOrThrow();
	}
}
