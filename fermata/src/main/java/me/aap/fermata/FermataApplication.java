package me.aap.fermata;

import static me.aap.fermata.ui.activity.MainActivityPrefs.LOCALE;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.SharedPreferences;
import android.os.IBinder;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.File;
import java.util.Locale;

import me.aap.fermata.addon.AddonManager;
import me.aap.fermata.media.engine.BitmapCache;
import me.aap.fermata.ui.activity.MainActivityPrefs;
import me.aap.fermata.util.DiagnosticLog;
import me.aap.fermata.vfs.FermataVfsManager;
import me.aap.utils.app.App;
import me.aap.utils.app.NetSplitCompatApp;
import me.aap.utils.log.Log;
import me.aap.utils.pref.PreferenceStore;
import me.aap.utils.pref.SharedPreferenceStore;
import me.aap.utils.ui.activity.ActivityDelegate;

/**
 * @author Andrey Pavlenko
 */
public class FermataApplication extends NetSplitCompatApp {
	private FermataVfsManager vfsManager;
	private BitmapCache bitmapCache;
	private volatile SharedPreferenceStore preferenceStore;
	private volatile AddonManager addonManager;
	private int mirroringMode;
	private ServiceConnection eventService;

	public static FermataApplication get() {
		return App.get();
	}

	@Override
	public void onCreate() {
		// Ahead of super.onCreate() and everything else below: whatever crashes, even during this
		// app's own earliest startup, should still be caught by this rather than slip past it.
		DiagnosticLog.installCrashHandler();
		super.onCreate();
		vfsManager = new FermataVfsManager();
		bitmapCache = new BitmapCache();
		// Wired up here rather than from an Activity: the events worth tracing (media service
		// lifecycle, an Android Auto display takeover) happen outside, or before, any one Activity.
		DiagnosticLog.init();
		readAhead();
		me.aap.fermata.backup.BackupManager.init(this);
		me.aap.fermata.util.NetworkState.init(this);
		// An update received over Wi-Fi and installed since: its file is no longer needed.
		me.aap.fermata.share.ReceivedAppCleanup.run(this);
	}

	/** The stored settings and lists the first screen asks for: read from now on, on a worker, so it does not wait for the disk. */
	private void readAhead() {
		execute(() -> {
			for (String name : new String[]{"medialib", "favorites", "music_queue", "web", "image-cache", "play_history", "radio_stations", "new_releases", "long_plays"}) {
				getSharedPreferences(name, MODE_PRIVATE);
			}
		});
	}

	@Override
	protected void attachBaseContext(Context ctx) {
		// Before anything stored is read: it would be written back over what was restored.
		me.aap.fermata.backup.BackupArchive.applyPending(ctx);
		var sp = ctx.getSharedPreferences("fermata", MODE_PRIVATE);
		// A start with nothing stored (a fresh install, or the app's data cleared on an older install) is remembered until the
		// welcome wizard has been through, so a restart half way still shows it.
		if (sp.getAll().isEmpty()) sp.edit().putBoolean(me.aap.fermata.ui.welcome.WelcomeWizard.FRESH_KEY, true).apply();
		var ps = SharedPreferenceStore.create(sp);
		if (ps.hasPref(LOCALE)) {
			var loc = MainActivityPrefs.Lang.get(ps.getIntPref(LOCALE)).locale;
			var cfg = ctx.getResources().getConfiguration();
			cfg.setLocale(loc);
			Locale.setDefault(loc);
			ctx = ctx.createConfigurationContext(cfg);
		} else {
			preferenceStore = ps;
		}
		super.attachBaseContext(ctx);
	}

	public boolean isConnectedToAuto() {
		return BuildConfig.AUTO && ActivityDelegate.getContextToDelegate() != null;
	}

	public FermataVfsManager getVfsManager() {
		return vfsManager;
	}

	public BitmapCache getBitmapCache() {
		return bitmapCache;
	}

	public PreferenceStore getPreferenceStore() {
		SharedPreferenceStore ps = preferenceStore;

		if (ps == null) {
			synchronized (this) {
				if ((ps = preferenceStore) == null) {
					preferenceStore =
							ps = SharedPreferenceStore.create(getSharedPreferences("fermata", MODE_PRIVATE));
				}
			}
		}

		return ps;
	}

	public SharedPreferences getDefaultSharedPreferences() {
		return ((SharedPreferenceStore) getPreferenceStore()).getSharedPreferences();
	}

	public AddonManager getAddonManager() {
		AddonManager mgr = addonManager;

		if (mgr == null) {
			synchronized (this) {
				if ((mgr = addonManager) == null) {
					addonManager = mgr = new AddonManager(getPreferenceStore());
				}
			}
		}

		return mgr;
	}

	@Override
	protected int getMaxNumberOfThreads() {
		return 5;
	}

	@NonNull
	@Override
	public File getLogFile() {
		File dir = getExternalFilesDir(null);
		if (dir == null) dir = getFilesDir();
		return new File(dir, "zrAuto.log");
	}

	@Nullable
	@Override
	public String getCrashReportEmail() {
		return "andrey.a.pavlenko@gmail.com";
	}

	public boolean isMirroringMode() {
		return BuildConfig.AUTO && getMirroringMode() != 0;
	}

	public boolean isMirroringLandscape() {
		return BuildConfig.AUTO && getMirroringMode() == 1;
	}

	public int getMirroringMode() {
		return mirroringMode;
	}

	public void setMirroringMode(int mirroringMode) {
		if (!BuildConfig.AUTO) return;
		this.mirroringMode = mirroringMode;

		if (mirroringMode == 0) {
			if (eventService != null) {
				unbindService(eventService);
				eventService = null;
			}
		} else if (eventService == null) {
			eventService = new ServiceConnection() {
				@Override
				public void onServiceConnected(ComponentName name, IBinder service) {
					Log.d("Connected to XposedEventDispatcherService");
				}

				@Override
				public void onServiceDisconnected(ComponentName name) {
					Log.d("Disconnected from XposedEventDispatcherService");
				}
			};
			try {
				Log.i("Starting XposedEventDispatcherService");
				var i = new Intent();
				i.setComponent(
						new ComponentName(this, "me.aap.fermata.auto" + ".XposedEventDispatcherService"));
				bindService(i, eventService, Context.BIND_AUTO_CREATE);
			} catch (Exception err) {
				eventService = null;
				Log.e(err, "Failed to bind EventDispatcherService");
			}
		}
	}
}
