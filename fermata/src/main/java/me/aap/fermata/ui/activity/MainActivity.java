package me.aap.fermata.ui.activity;

import static android.media.AudioManager.ADJUST_LOWER;
import static android.media.AudioManager.ADJUST_RAISE;
import static android.media.AudioManager.FLAG_SHOW_UI;
import static android.media.AudioManager.STREAM_MUSIC;
import static android.os.Build.VERSION.SDK_INT;
import static android.view.InputDevice.SOURCE_CLASS_POINTER;
import static android.view.MotionEvent.ACTION_SCROLL;
import static java.nio.charset.StandardCharsets.UTF_8;
import static java.util.concurrent.TimeUnit.MINUTES;
import static me.aap.fermata.util.Utils.createDownloader;
import static me.aap.utils.async.Completed.completed;
import static me.aap.utils.async.Completed.completedNull;
import static me.aap.utils.async.Completed.completedVoid;
import static me.aap.utils.async.Completed.failed;
import static me.aap.utils.misc.MiscUtils.isPackageInstalled;
import static me.aap.utils.pref.PreferenceStore.Pref.sa;
import static me.aap.utils.ui.UiUtils.showAlert;

import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.app.PictureInPictureParams;
import android.util.Rational;
import android.graphics.Rect;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;

import androidx.activity.BackEventCompat;
import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.content.res.AppCompatResources;
import androidx.core.content.FileProvider;

import com.google.android.play.core.splitcompat.SplitCompat;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import me.aap.fermata.BuildConfig;
import me.aap.fermata.FermataApplication;
import me.aap.fermata.R;
import me.aap.fermata.action.Shortcuts;
import me.aap.fermata.addon.AddonInfo;
import me.aap.fermata.addon.AddonManager;
import me.aap.fermata.media.engine.MediaEngine;
import me.aap.fermata.media.lib.MediaLib.PlayableItem;
import me.aap.fermata.ui.view.FocusRing;
import me.aap.fermata.ui.view.PredictiveBack;
import me.aap.fermata.ui.view.RightClick;
import me.aap.fermata.media.pref.MediaPrefs;
import me.aap.fermata.media.service.FermataMediaServiceConnection;
import me.aap.fermata.ui.view.VideoView;
import me.aap.fermata.ui.fragment.MainActivityFragment;
import me.aap.fermata.util.DiagnosticLog;
import me.aap.fermata.util.LogCat;
import me.aap.utils.app.App;
import me.aap.utils.async.FutureSupplier;
import me.aap.utils.collection.NaturalOrderComparator;
import me.aap.utils.function.Supplier;
import me.aap.utils.log.Log;
import me.aap.utils.net.http.HttpConnection;
import me.aap.utils.net.http.HttpFileDownloader;
import me.aap.utils.pref.PreferenceStore;
import me.aap.utils.pref.PreferenceStore.Pref;
import me.aap.utils.text.TextUtils;
import me.aap.utils.ui.UiUtils;
import me.aap.utils.ui.activity.AppActivity;
import me.aap.utils.ui.activity.SplitCompatActivityBase;

public class MainActivity extends SplitCompatActivityBase
		implements ZrAutoActivity, AddonManager.Listener {
	private static FermataMediaServiceConnection service;
	// Where androidx keeps the FragmentManager's saved state in an activity's saved instance state.
	private static final String SAVED_STATE_REGISTRY_KEY =
			"androidx.lifecycle.BundlableSavedStateRegistry.key";
	private static final String FRAGMENTS_STATE_KEY = "android:support:fragments";
	private static MainActivity activeInstance;
	private int nightMode;
	/** All that are there: the last one to finish lets go of the service. */
	private static final java.util.Set<MainActivity> all = new java.util.HashSet<>();

	@Nullable
	public static MainActivity getActiveInstance() {
		return activeInstance;
	}

	@Override
	protected FutureSupplier<MainActivityDelegate> createDelegate(AppActivity a) {
		FermataMediaServiceConnection s = service;

		if ((s != null) && s.isConnected()) {
			return completed(new MainActivityDelegate(a, service.createBinder()));
		}

		return FermataMediaServiceConnection.connect(a).map(c -> {
			assert service == null;
			service = c;
			return new MainActivityDelegate(a, service.createBinder());
		}).onFailure(err -> showAlert(getContext(), String.valueOf(err)));
	}

	@Override
	protected void attachBaseContext(Context base) {
		super.attachBaseContext(MainActivityDelegate.attachBaseContext(base));
	}

	@Override
	public void finish() {
		all.remove(this);
		if (all.isEmpty()) {
			FermataMediaServiceConnection s = service;
			service = null;
			if (s != null) s.disconnect();
		}
		super.finish();
	}

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		boolean auto = isCarActivity() || FermataApplication.get().isMirroringMode();
		MainActivityDelegate.setTheme(this, auto);
		if ((SDK_INT >= Build.VERSION_CODES.S)
				&& (MainActivityDelegate.Prefs.instance.getThemePref(auto)
						== MainActivityPrefs.THEME_DYNAMIC)) {
			com.google.android.material.color.DynamicColors.applyToActivityIfAvailable(this);
		}
		nightMode = getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
		AddonManager.get().addBroadcastListener(this);
		getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
			private final PredictiveBack preview = new PredictiveBack();

			@Override
			public void handleOnBackStarted(@NonNull BackEventCompat e) {
				getActivityDelegate().onSuccess(preview::started);
			}

			@Override
			public void handleOnBackProgressed(@NonNull BackEventCompat e) {
				preview.progressed(e.getProgress(), PredictiveBack.isFromLeft(e));
			}

			@Override
			public void handleOnBackCancelled() {
				preview.cancelled();
			}

			@Override
			public void handleOnBackPressed() {
				getActivityDelegate().onSuccess(a -> preview.done(a, a::onBackPressed));
			}
		});
		// Every screen's fragment needs the activity delegate, which is only ready once the media
		// service is connected. After the process was killed in the background (it happens on a
		// long drive with Android Auto), that connection is asynchronous, yet the FragmentManager
		// would still restore the old fragments and create their views in onStart(), before the
		// delegate exists: the YouTube tab then crashed building its web view ("FutureSupplier is
		// not done"). The delegate reopens the saved tab itself (the navId/fragmentId it saves, see
		// MainActivityDelegate#onActivityCreate) and creates its fragment anew when missing, so the
		// FragmentManager's own copy is simply dropped in that case.
		FermataMediaServiceConnection s = service;
		if ((savedInstanceState != null) && ((s == null) || !s.isConnected())) {
			dropFragmentState(savedInstanceState);
		}
		all.add(this);
		if (all.size() > 1) {
			DiagnosticLog.log(LogCat.STATE, "one more screen of the app", "count=" + all.size(), "firstOfItsTask=" + isTaskRoot());
		}
		super.onCreate(savedInstanceState);
	}

	private static void dropFragmentState(Bundle state) {
		state.remove(FRAGMENTS_STATE_KEY);
		Bundle registry = state.getBundle(SAVED_STATE_REGISTRY_KEY);
		if (registry != null) registry.remove(FRAGMENTS_STATE_KEY);
	}

	@Override
	protected void onDestroy() {
		AddonManager.get().removeBroadcastListener(this);
		all.remove(this);
		if (pipButtons != null) pipButtons.onPictureInPictureChanged(false);
		super.onDestroy();
	}

	/**
	 * android:configChanges in the manifest lists "uiMode" so the system never recreates this
	 * Activity on its own when the user flips system dark/light mode -- without this override the
	 * THEME_SYSTEM/THEME_DYNAMIC background picked in {@link MainActivityDelegate#setTheme} would
	 * stay stuck on whatever it was at launch until the app is killed and restarted. Recreate
	 * ourselves only when the night-mode bit actually flipped and the active theme actually follows
	 * it, so THEME_LIGHT/THEME_DARK/etc. (which don't depend on system dark mode) aren't disturbed
	 * by unrelated config changes (keyboard, locale, ...) that this same configChanges entry covers.
	 */
	private int heightDp;

	@Override
	public void onConfigurationChanged(@NonNull Configuration newConfig) {
		super.onConfigurationChanged(newConfig);
		if (newConfig.screenHeightDp != heightDp) {
			heightDp = newConfig.screenHeightDp;
			getActivityDelegate().onSuccess(MainActivityDelegate::fitBars);
		}
		int mode = newConfig.uiMode & Configuration.UI_MODE_NIGHT_MASK;
		if (mode == nightMode) return;
		nightMode = mode;
		boolean auto = isCarActivity() || FermataApplication.get().isMirroringMode();
		int theme = MainActivityDelegate.Prefs.instance.getThemePref(auto);
		if ((theme == MainActivityPrefs.THEME_SYSTEM) || (theme == MainActivityPrefs.THEME_DYNAMIC)) {
			recreate();
		}
	}

	@Override
	protected void onResume() {
		super.onResume();
		activeInstance = this;
		DiagnosticLog.log(LogCat.STATE, "activity resumed");

		// Fragment switches within the app never pause/resume the Activity -- only actually leaving
		// it (home button, task switcher, another app taking focus) does -- so this is the signal for
		// "the user came back to the app" that Private Mode without "Always" needs: it's meant to be
		// gone the moment they've stepped away, not just when the process happens to get killed (a
		// background app is normally left running, so WebBrowserAddon's own constructor-time check
		// only catches an actual cold start / force-stop, not this far more common case).
		MainActivityPrefs mp = MainActivityPrefs.get();
		if (mp.isPrivateModeEnabled() && !mp.getBooleanPref(MainActivityPrefs.PRIVATE_MODE_ALWAYS)) {
			mp.setPrivateModeEnabled(false);
		}
	}

	@Override
	protected void onPause() {
		super.onPause();
		activeInstance = null;
		DiagnosticLog.log(LogCat.STATE, "activity paused (left the app or covered)");
	}

	@Override
	protected void onStop() {
		super.onStop();
		DiagnosticLog.log(LogCat.STATE, "activity stopped (in the background)");
	}

	/**
	 * A tap anywhere outside the text field being typed into -- a floating button, the toolbar, the
	 * nav bar, a search result -- closes the soft keyboard, as the field it belonged to is no longer
	 * where the user is. The tap itself still does whatever it does.
	 * <p>
	 * Only once the tap is over, though: closing the keyboard re-lays out the window (the floating
	 * buttons drop back down from above it, a panned window pans back), and doing that as the finger
	 * went down moved the very button being tapped out from under it, cancelling the tap -- it took a
	 * second one to actually do anything. The click itself is posted by the view on ACTION_UP, so the
	 * keyboard is closed in a post after that.
	 */
	@Override
	public boolean dispatchTouchEvent(MotionEvent ev) {
		int action = ev.getActionMasked();
		// Where the finger is, for a menu opened by a long press (MenuStyle): the tab, the nav bar, anything.
		me.aap.fermata.ui.view.MenuStyle.recordTouch(ev);
		me.aap.fermata.util.TouchState.onEvent(ev);
		boolean right = RightClick.is(ev);
		if (action == MotionEvent.ACTION_DOWN) {
			// Whatever the gesture before left.
			menuTapSwallowed = false;
			rightClick = false;
			mouseOnPage = isMouse(ev) &&
					RightClick.isPage(getWindow().getDecorView(), ev.getX(), ev.getY());
			if (focusRing != null) focusRing.hide();
		}
		// Places are compared in the window's own coordinates, which a view's getGlobalVisibleRect is in too: the raw ones are the
		// screen's, and in a floating window (freeform, DeX) those are off by where the window is.
		if ((action == MotionEvent.ACTION_DOWN) && !right) {
			View focus = getCurrentFocus();
			outsideTap = null;
			if (focus instanceof EditText) {
				Rect r = new Rect();
				if (!focus.getGlobalVisibleRect(r) || !r.contains((int) ev.getX(), (int) ev.getY())) {
					outsideTap = focus;
					MainActivityDelegate a = getActivityDelegate().peek();
					if ((a != null) && (a.getActiveFragment() instanceof MainActivityFragment f)) {
						f.onTouchDownOutsideTextField(ev.getX(), ev.getY());
					}
				}
			}
		}

		// A menu is open and the finger lands outside it: it closes, wherever that is. The views of the tabs and bars did this
		// for themselves (ActivityDelegate#interceptTouchEvent), but a modal card (effects, lyrics, playlists) over them never did.
		if (action == MotionEvent.ACTION_DOWN) {
			MainActivityDelegate a = getActivityDelegate().peek();
			if ((a != null) && (a.getActiveMenu() instanceof View mv) && mv.isShown()) {
				Rect r = new Rect();
				if (!mv.getGlobalVisibleRect(r) || !r.contains((int) ev.getX(), (int) ev.getY())) {
					a.hideActiveMenu();
					// The right button goes on to open the menu of what is there instead.
					if (!right) {
						menuTapSwallowed = true;
						return true;
					}
				}
			}
		}
		if (right && RightClick.perform(getWindow().getDecorView(), ev.getX(), ev.getY())) {
			rightClick = true;
			return true;
		}
		if (menuTapSwallowed || rightClick) {
			if ((action == MotionEvent.ACTION_UP) || (action == MotionEvent.ACTION_CANCEL)) menuTapSwallowed = rightClick = false;
			return true;
		}

		boolean handled = super.dispatchTouchEvent(ev);

		if ((action == MotionEvent.ACTION_UP) || (action == MotionEvent.ACTION_CANCEL)) {
			View focus = outsideTap;
			outsideTap = null;
			if (focus != null) {
				focus.post(() -> {
					InputMethodManager imm = getSystemService(InputMethodManager.class);
					if (imm != null) imm.hideSoftInputFromWindow(focus.getWindowToken(), 0);
					MainActivityDelegate a = getActivityDelegate().peek();
					if ((a != null) && (a.getActiveFragment() instanceof MainActivityFragment f)) {
						f.onTapOutsideTextField();
					}
				});
			}
		}

		return handled;
	}

	/** The touch that closed a menu is not given to anything else. */
	private boolean menuTapSwallowed;

	/** A right click was dealt with, and the button is still down. */
	private boolean rightClick;

	/** (A touchpad is a mouse by its source only.) */
	private static boolean isMouse(MotionEvent ev) {
		return ev.isFromSource(InputDevice.SOURCE_MOUSE) || (ev.getToolType(0) == MotionEvent.TOOL_TYPE_MOUSE);
	}

	/** The mouse button went down on a web page, and not on something over it. */
	private boolean mouseOnPage;

	/**
	 * A mouse's button is reported a second time, apart from the touch, and that is what a web page clicks by. It goes to whatever
	 * under the pointer wants it, through a menu, a card or a button drawn over the page: only for a click on the page itself.
	 */
	@Override
	public boolean dispatchGenericMotionEvent(MotionEvent ev) {
		int action = ev.getActionMasked();
		if (((action == MotionEvent.ACTION_BUTTON_PRESS) || (action == MotionEvent.ACTION_BUTTON_RELEASE)) &&
				(rightClick || menuTapSwallowed || !mouseOnPage)) {
			return true;
		}
		if ((action == MotionEvent.ACTION_HOVER_MOVE) && isMouse(ev)) {
			MainActivityDelegate a = getActivityDelegate().peek();
			if ((a != null) && a.isVideoMode()) a.getControlPanel().onMouseMove(ev.getRawX(), ev.getRawY());
		}
		return super.dispatchGenericMotionEvent(ev);
	}

	/** A keyboard's shortcuts come before the view with the focus: a web page keeps every key it gets. */
	@Override
	public boolean dispatchKeyEvent(KeyEvent ev) {
		MainActivityDelegate a = getActivityDelegate().peek();
		if ((a != null) && Shortcuts.handle(a, ev)) return true;
		if ((a != null) && (ev.getAction() == KeyEvent.ACTION_DOWN) && !a.isCarActivity()) {
			switch (ev.getKeyCode()) {
				case KeyEvent.KEYCODE_TAB, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT,
						 KeyEvent.KEYCODE_DPAD_RIGHT -> {
					if (focusRing == null) focusRing = new FocusRing(this);
					focusRing.show();
				}
			}
		}
		return super.dispatchKeyEvent(ev);
	}

	/** Around what a keyboard is on; null until one is used. */
	@Nullable
	private FocusRing focusRing;

	/** The focused text field a touch went down outside of -- see {@link #dispatchTouchEvent}. */
	@Nullable
	private View outsideTap;

	// Lets the active fragment keep a playing video on screen in picture-in-picture as the user
	// leaves the app -- see MainActivityFragment#onUserLeaveHint() (e.g. the YouTube tab's).
	@Override
	protected void onUserLeaveHint() {
		super.onUserLeaveHint();
		MainActivityDelegate a = getActivityDelegate().peek();
		if (a == null) return;
		if (a.getActiveFragment() instanceof MainActivityFragment f) f.onUserLeaveHint();
		if (!isInPictureInPictureMode()) enterLocalVideoPip(a);
	}

	/**
	 * A local (or downloaded) video playing fullscreen goes on in a small window as the user leaves
	 * the app, as YouTube's does (see above).
	 */
	private void enterLocalVideoPip(MainActivityDelegate a) {
		if ((SDK_INT < Build.VERSION_CODES.O) || !a.isVideoMode()) return;
		var cb = a.getMediaSessionCallback();
		MediaEngine eng = cb.getEngine();
		if ((eng == null) || (eng.getId() == MediaPrefs.MEDIA_ENG_YT) || !cb.isPlaying()) return;
		PlayableItem src = eng.getSource();
		if ((src == null) || !src.isVideo()) return;

		try {
			float w = eng.getVideoWidth();
			float h = eng.getVideoHeight();
			// The window's ratio must stay within what Android accepts.
			float r = ((w > 0) && (h > 0)) ? Math.max(0.42f, Math.min(2.39f, w / h)) : (16f / 9f);
			PictureInPictureParams.Builder pb = new PictureInPictureParams.Builder()
					.setAspectRatio(new Rational(Math.round(r * 1000), 1000));
			// The hint is where the picture is now (the surface, fitted to the video), not the whole
			// view: on a portrait phone that view is tall, and animating from it to the landscape
			// window made the video look like it was shown in portrait.
			VideoView vv = a.getActiveVideoView();
			Rect rect = new Rect();
			var surface = (vv != null) ? vv.getVideoSurface() : null;
			if ((surface != null) && surface.getGlobalVisibleRect(rect) && !rect.isEmpty()) {
				pb.setSourceRectHint(rect);
			}
			PipButtons.add(this, a, pb);
			enterPictureInPictureMode(pb.build());
		} catch (Throwable ex) {
			Log.w(ex, "Failed to enter picture-in-picture");
		}
	}

	@Override
	public void onPictureInPictureModeChanged(boolean pip, @NonNull Configuration cfg) {
		super.onPictureInPictureModeChanged(pip, cfg);
		MainActivityDelegate a = getActivityDelegate().peek();
		if (a == null) return;
		a.onPictureInPictureChanged(pip);
		if (pipButtons == null) pipButtons = new PipButtons(this, a);
		pipButtons.onPictureInPictureChanged(pip);
	}

	@Nullable
	private PipButtons pipButtons;

	@Override
	public boolean isCarActivity() {
		return false;
	}

	@SuppressWarnings("unchecked")
	@NonNull
	@Override
	public FutureSupplier<MainActivityDelegate> getActivityDelegate() {
		return (FutureSupplier<MainActivityDelegate>) super.getActivityDelegate();
	}

	@Override
	public void onAddonChanged(AddonManager mgr, AddonInfo info, boolean installed) {
		SplitCompat.installActivity(this);
	}

	@Override
	public boolean onGenericMotionEvent(MotionEvent event) {
		if (((event.getSource() & SOURCE_CLASS_POINTER) != 0) && (event.getAction() == ACTION_SCROLL)) {
			// The wheel is the volume over a video and on the Music tab only: elsewhere it got here from the end of a list.
			MainActivityDelegate a = getActivityDelegate().peek();
			if ((a != null) && !a.isVideoMode() && (a.getActiveFragmentId() != R.id.music_addon)) return super.onGenericMotionEvent(event);
			AudioManager amgr = (AudioManager) getContext().getSystemService(AUDIO_SERVICE);
			if (amgr == null) return false;
			float v = event.getAxisValue(MotionEvent.AXIS_VSCROLL);
			if (v == 0) return false;
			amgr.adjustStreamVolume(STREAM_MUSIC, (v > 0) ? ADJUST_RAISE : ADJUST_LOWER, FLAG_SHOW_UI);
			return true;
		}

		return super.onGenericMotionEvent(event);
	}

	public FutureSupplier<?> uninstallControl() {
		if (!BuildConfig.AUTO) return completedVoid();

		var pkgName = "me.aap.fermata.auto.control.dear.google.why";
		if (!isPackageInstalled(this, pkgName)) return completedVoid();

		return startActivityForResult(() -> {
			var i = new Intent(Intent.ACTION_UNINSTALL_PACKAGE, Uri.parse("package:" + pkgName));
			i.putExtra(Intent.EXTRA_RETURN_RESULT, true);
			return i;
		});
	}

	public void checkUpdates() {
		if (!BuildConfig.AUTO) return;

		PreferenceStore ps = FermataApplication.get().getPreferenceStore();
		Pref<Supplier<String[]>> deletePref = sa("DELETE_ON_STARTUP", new String[0]);
		String[] delete = ps.getStringArrayPref(deletePref);

		if (delete.length != 0) {
			App.get().getScheduler().schedule(() -> {
				for (String f : delete) {
					//noinspection ResultOfMethodCallIgnored
					new File(f).delete();
				}

				synchronized (this) {
					List<String> l = new ArrayList<>(Arrays.asList(ps.getStringArrayPref(deletePref)));
					l.removeAll(Arrays.asList(delete));
					if (l.isEmpty()) ps.removePref(deletePref);
					else ps.applyStringArrayPref(deletePref, l.toArray(new String[0]));
				}
			}, 1, MINUTES);
		}

		String reqUrl = "https://api.github.com/repos/yusairiyap/zrAuto/releases/latest";
		HttpConnection.connect(o -> o.url(reqUrl), (resp, err) -> {
			if (err != null) {
				Log.e(err, "Failed to check updates");
				return failed(err);
			}

			resp.getPayload((p, perr) -> {
				if (perr != null) {
					Log.e(perr, "Failed to read response");
					return completedNull();
				}

				try {
					JSONObject json = new JSONObject(TextUtils.toString(p, UTF_8));
					String tag = json.getString("tag_name");
					String[] res = new String[2];
					res[0] = tag;
					int idx = tag.indexOf('(');
					if (idx != -1) tag = tag.substring(0, idx);

					if (NaturalOrderComparator.compareNatural(BuildConfig.VERSION_NAME, tag.trim()) < 0) {
						Log.i("New version is available: ", res[0]);
						JSONArray assets = json.getJSONArray("assets");
						String ext = Build.SUPPORTED_ABIS[0].startsWith("armeabi") ? "-arm.apk" : "-arm64.apk";

						for (int i = 0, n = assets.length(); i < n; i++) {
							JSONObject asset = assets.getJSONObject(i);
							String name = asset.getString("name");
							if (name.endsWith(ext)) res[1] = asset.getString("browser_download_url");
						}

						return (res[1] != null) ? completed(res) : completedNull();
					} else {
						Log.i("The latest release version - ", res[0], ". Application is up to date");
						return completedNull();
					}
				} catch (Exception ex) {
					Log.e(ex, "Failed to parse response");
					return failed(ex);
				}
			}).main().onSuccess(res -> {
				if (res == null) return;
				UiUtils.showQuestion(getContext(), getString(R.string.update),
								getString(R.string.update_question, res[0]),
								AppCompatResources.getDrawable(getContext(), R.drawable.launcher))
						.onSuccess(r -> update(res[1], ps, deletePref));
			});

			return completedVoid();
		});
	}

	private FutureSupplier<Void> update(String uri, PreferenceStore ps,
																			Pref<Supplier<String[]>> deletePref) {
		if (!BuildConfig.AUTO) return completedVoid();
		try {
			File tmp;
			File dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);

			if ((tmp = createTempFile(dir)) == null) {
				App app = App.get();
				File cache = app.getExternalCacheDir();
				if (cache == null) cache = app.getCacheDir();
				dir = new File(cache, "updates");
				//noinspection ResultOfMethodCallIgnored
				dir.mkdirs();
				if ((tmp = createTempFile(dir)) == null) {
					App.get()
							.run(() -> showAlert(this, "Update failed - unable to create a temporary " + "file"
							));
					return completedVoid();
				}
			}

			File f = tmp;

			synchronized (this) {
				List<String> l = new ArrayList<>(Arrays.asList(ps.getStringArrayPref(deletePref)));
				l.add(f.getAbsolutePath());
				ps.applyStringArrayPref(deletePref, l.toArray(new String[0]));
			}

			HttpFileDownloader d = createDownloader(getContext(), uri);
			return d.download(uri, f).then(s -> {
				Uri u = (SDK_INT >= Build.VERSION_CODES.N) ?
						FileProvider.getUriForFile(getApplicationContext(), getPackageName() + ".FileProvider",
								f) : Uri.fromFile(f);

				try {
					installApk(u, true);
				} catch (Exception ex) {
					Log.e(ex, "Update failed");
					App.get().run(() -> showAlert(this, "Update failed: " + ex.getLocalizedMessage()));
					return failed(ex);
				}

				return completedVoid();
			}).onFailure(err -> {
				Log.e(err, "Failed to download apk: ", uri);
				App.get().run(() -> showAlert(this, "Failed to download apk: " + uri));
			});
		} catch (Exception ex) {
			Log.e(ex, "Update failed");
			App.get().run(() -> showAlert(this, "Update failed: " + ex.getLocalizedMessage()));
			return failed(ex);
		}
	}

	private static File createTempFile(File dir) {
		try {
			if (dir == null) return null;
			return File.createTempFile("zrAuto-", ".apk", dir);
		} catch (Exception ex) {
			Log.e(ex, "Failed to create a temporary file in the directory ", dir);
			return null;
		}
	}
}
