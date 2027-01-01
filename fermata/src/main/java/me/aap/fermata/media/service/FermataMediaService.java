package me.aap.fermata.media.service;

import static android.Manifest.permission.POST_NOTIFICATIONS;
import static android.app.PendingIntent.FLAG_IMMUTABLE;
import static android.app.PendingIntent.FLAG_UPDATE_CURRENT;
import static android.content.pm.PackageManager.PERMISSION_GRANTED;
import static android.support.v4.media.session.PlaybackStateCompat.STATE_ERROR;
import static android.support.v4.media.session.PlaybackStateCompat.STATE_NONE;
import static android.support.v4.media.session.PlaybackStateCompat.STATE_PAUSED;
import static android.support.v4.media.session.PlaybackStateCompat.STATE_PLAYING;
import static android.support.v4.media.session.PlaybackStateCompat.STATE_STOPPED;
import static java.util.Objects.requireNonNull;

import android.annotation.SuppressLint;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.os.Binder;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.IBinder;
import android.support.v4.media.MediaBrowserCompat.MediaItem;
import android.support.v4.media.MediaDescriptionCompat;
import android.support.v4.media.MediaMetadataCompat;
import android.support.v4.media.session.MediaControllerCompat;
import android.support.v4.media.session.MediaSessionCompat;
import android.support.v4.media.session.PlaybackStateCompat;

import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.appcompat.content.res.AppCompatResources;
import androidx.core.app.ActivityCompat;
import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationCompat.Action;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;
import androidx.media.MediaBrowserServiceCompat;
import androidx.media.app.NotificationCompat.MediaStyle;
import androidx.media.session.MediaButtonReceiver;

import java.util.List;
import java.util.concurrent.TimeUnit;

import me.aap.fermata.BuildConfig;
import me.aap.fermata.FermataApplication;
import me.aap.fermata.R;
import me.aap.fermata.addon.AddonManager;
import me.aap.fermata.addon.FermataAddon;
import me.aap.fermata.addon.FermataMediaServiceAddon;
import me.aap.fermata.discover.Discover;
import me.aap.fermata.lastfm.Scrobbler;
import me.aap.fermata.media.lib.DefaultMediaLib;
import me.aap.fermata.media.lib.MediaLib;
import me.aap.fermata.media.lib.MediaLib.PlayableItem;
import me.aap.fermata.media.pref.PlaybackControlPrefs;
import me.aap.fermata.ui.activity.MainActivityPrefs;
import me.aap.fermata.util.Utils;
import me.aap.utils.app.App;
import me.aap.utils.log.Log;
import me.aap.utils.ui.UiUtils;


/**
 * @author Andrey Pavlenko
 */
public class FermataMediaService extends MediaBrowserServiceCompat {
	public static final String ACTION_MEDIA_SERVICE = "me.aap.fermata.action.MediaService";
	public static final String INTENT_ATTR_NOTIF_COLOR = "me.aap.fermata.notif.color";
	public static final String DEFAULT_NOTIF_COLOR = "#3D2562";
	private static final String CONTENT_STYLE_SUPPORTED =
			"android.media.browse.CONTENT_STYLE_SUPPORTED";
	private static final String CONTENT_STYLE_PLAYABLE_HINT =
			"android.media.browse.CONTENT_STYLE_PLAYABLE_HINT";
	private static final String CONTENT_STYLE_BROWSABLE_HINT =
			"android.media.browse.CONTENT_STYLE_BROWSABLE_HINT";
	private static final int CONTENT_STYLE_LIST_ITEM_HINT_VALUE = 1;
	private static final String INTENT_PREV = "me.aap.fermata.action.prev";
	private static final String INTENT_RW = "me.aap.fermata.action.rw";
	private static final String INTENT_STOP = "me.aap.fermata.action.stop";
	private static final String INTENT_PLAY = "me.aap.fermata.action.play";
	private static final String INTENT_PAUSE = "me.aap.fermata.action.pause";
	private static final String INTENT_FF = "me.aap.fermata.action.ff";
	private static final String INTENT_NEXT = "me.aap.fermata.action.next";
	private static final String INTENT_FAVORITE_ADD = "me.aap.fermata.action.favorite.add";
	private static final String INTENT_FAVORITE_REMOVE = "me.aap.fermata.action.favorite.remove";
	private static final String EXTRA_MEDIA_SEARCH_SUPPORTED =
			"android.media.browse.SEARCH_SUPPORTED";
	private static final int NOTIF_ID = 1;
	private static final String NOTIF_CHANNEL_ID = "zrAuto";
	private DefaultMediaLib lib;
	private MediaSessionCompat session;
	MediaSessionCallback callback;
	private Discover discover;
	private Scrobbler scrobbler;
	/** Android Auto's own media screen. */
	CarBrowser carBrowser;

	private BroadcastReceiver intentReceiver;
	private int notifColor;
	private PendingIntent notifContentIntent;
	/** The last NOTIF line written to the Diagnostic log: state and title. */
	private String lastNotifLog;
	private MediaStyle notifStyle;
	private Action actionPrev;
	private Action actionRw;
	private Action actionPlay;
	private Action actionPause;
	private Action actionFf;
	private Action actionNext;
	private Action actionFavAdd;
	private Action actionFavRm;
	private Bitmap defaultAudioIcon;
	private Bitmap defaultVideoIcon;

	public MediaLib getLib() {
		return lib;
	}

	@Override
	public void onCreate() {
		super.onCreate();
		Context ctx = this;
		lib = new DefaultMediaLib(FermataApplication.get());
		session = new MediaSessionCompat(this, "FermataMediaService");
		setSessionToken(session.getSessionToken());
		callback = new MediaSessionCallback(this, session, lib,
				PlaybackControlPrefs.create(FermataApplication.get().getDefaultSharedPreferences()),
				FermataApplication.get().getHandler());
		callback.onPrepare();
		session.setCallback(callback);
		discover = new Discover(callback);
		scrobbler = new Scrobbler(callback);
		carBrowser = new CarBrowser(this, lib, callback);

		Intent mediaButtonIntent =
				new Intent(Intent.ACTION_MEDIA_BUTTON, null, ctx, MediaButtonReceiver.class);
		session.setMediaButtonReceiver(
				PendingIntent.getBroadcast(ctx, 0, mediaButtonIntent, FLAG_IMMUTABLE));
		notifColor = Color.parseColor(DEFAULT_NOTIF_COLOR);
		App.get().getScheduler().schedule(lib::cleanUpPrefs, 1, TimeUnit.HOURS);
		Log.d("FermataMediaService created");
		for (FermataAddon a : AddonManager.get().getAddons()) {
			if (a instanceof FermataMediaServiceAddon)
				((FermataMediaServiceAddon) a).onServiceCreate(callback);
		}
	}

	@Override
	public void onDestroy() {
		for (FermataAddon a : AddonManager.get().getAddons()) {
			if (a instanceof FermataMediaServiceAddon)
				((FermataMediaServiceAddon) a).onServiceDestroy(callback);
		}
		stopHandler.removeCallbacksAndMessages(null);
		foreground = false;
		holdPlayWakeLock(false);
		super.onDestroy();
		NotificationManagerCompat.from(this).cancel(NOTIF_ID);
		if (intentReceiver != null) unregisterReceiver(intentReceiver);
		intentReceiver = null;
		carBrowser.close();
		discover.close();
		scrobbler.close();
		callback.close();
		session.release();
		Log.d("FermataMediaService destroyed");
	}

	@Override
	public int onStartCommand(Intent intent, int flags, int startId) {
		MediaButtonReceiver.handleIntent(session, intent);
		return super.onStartCommand(intent, flags, startId);
	}

	@Override
	public void onTaskRemoved(Intent rootIntent) {
		super.onTaskRemoved(rootIntent);
		// Swiped away from Recents: what plays ends with the app.
		callback.onStop();
		// The user swiping the app away from Recents is the closest thing to "exiting the app" on
		// Android, but a foreground playback notification (see updateNotification()) can keep this
		// service -- and the whole process, private-profile cookies included -- alive well past
		// that. Without this, "Always use Private Mode" would only ever look like it starts a fresh
		// session on an actual cold start (the process having been killed for some other reason),
		// not on what the user experiences as closing and reopening the app.
		MainActivityPrefs mp = MainActivityPrefs.get();
		if (mp.isPrivateModeEnabled() && mp.getBooleanPref(MainActivityPrefs.PRIVATE_MODE_ALWAYS)) {
			Log.i("Private Mode: app task removed while still enabled via Always, clearing session");
			mp.requestPrivateDataClear();
		}
	}

	@Override
	public IBinder onBind(Intent intent) {
		if (BuildConfig.D || !intent.hasExtra(INTENT_ATTR_NOTIF_COLOR)) {
			var poi = FermataApplication.get().getAddonManager().getAddon("poi");
			if (poi != null) poi.start();
		}
		if (ACTION_MEDIA_SERVICE.equals(intent.getAction())) {
			notifColor = intent.getIntExtra(INTENT_ATTR_NOTIF_COLOR, notifColor);
			return new ServiceBinder();
		}
		return super.onBind(intent);
	}

	@Override
	public boolean onUnbind(Intent intent) {
		if (BuildConfig.D || !intent.hasExtra(INTENT_ATTR_NOTIF_COLOR)) {
			var poi = FermataApplication.get().getAddonManager().getAddon("poi");
			if (poi != null) poi.stop();
		}
		return super.onUnbind(intent);
	}

	@Override
	public BrowserRoot onGetRoot(@NonNull String clientPackageName, int clientUid,
															 Bundle rootHints) {
		Bundle extras = new Bundle();
		extras.putBoolean(EXTRA_MEDIA_SEARCH_SUPPORTED, true);
		extras.putBoolean(CONTENT_STYLE_SUPPORTED, true);
		extras.putInt(CONTENT_STYLE_BROWSABLE_HINT, CONTENT_STYLE_LIST_ITEM_HINT_VALUE);
		extras.putInt(CONTENT_STYLE_PLAYABLE_HINT, CONTENT_STYLE_LIST_ITEM_HINT_VALUE);
		BrowserRoot car = carBrowser.root(clientPackageName, rootHints, extras);
		return (car != null) ? car : new BrowserRoot(getLib().getRootId(), extras);
	}

	@Override
	public void onConfigurationChanged(Configuration newConfig) {
		super.onConfigurationChanged(newConfig);
	}

	@Override
	public void onLoadChildren(@NonNull String parentMediaId,
														 @NonNull Result<List<MediaItem>> result) {
		if (CarBrowser.isCarId(parentMediaId)) carBrowser.load(parentMediaId, result);
		else getLib().getChildren(parentMediaId, result);
	}

	@Override
	public void onLoadItem(String itemId, @NonNull Result<MediaItem> result) {
		getLib().getItem(itemId, result);
	}

	@Override
	public void onCustomAction(@NonNull String action, Bundle extras, @NonNull Result<Bundle> result) {
		carBrowser.action(action, extras, result);
	}

	@Override
	public void onSearch(@NonNull String query, Bundle extras,
											 @NonNull Result<List<MediaItem>> result) {
		if (carBrowser.isInUse()) carBrowser.search(query, result);
		else getLib().search(query, result);
	}

	@Override
	public void onLowMemory() {
		if (lib != null) lib.clearCache();
	}

	// Whether startForegroundService() was called for this run of playback, see updateNotification().
	private boolean started;

	// Stops the service once playback has stayed stopped for a while (a track change that passes
	// through "stopped" mustn't drop it from the foreground and start it again from the background).
	private final Runnable stopStarted = () -> {
		if (!started) return;
		started = false;
		stopSelf();
	};
	private final Handler stopHandler = new Handler(Looper.getMainLooper());

	// Held while playing, for every engine: with the screen off the CPU would otherwise go to sleep
	// and playback stall or pause after a while in the background.
	@androidx.annotation.Nullable
	private android.os.PowerManager.WakeLock playWakeLock;

	private void holdPlayWakeLock(boolean hold) {
		try {
			android.os.PowerManager.WakeLock wl = playWakeLock;
			if (hold) {
				if (wl == null) {
					android.os.PowerManager pm = getSystemService(android.os.PowerManager.class);
					if (pm == null) return;
					wl = playWakeLock = pm.newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "zrauto:play");
					wl.setReferenceCounted(false);
				}
				// Renewed on every state change while playing; lapses by itself if the app is killed.
				wl.acquire(4 * 60 * 60 * 1000L);
			} else if ((wl != null) && wl.isHeld()) {
				wl.release();
			}
		} catch (Exception ex) {
			Log.w(ex, "Failed to ", hold ? "hold" : "release", " the playback wake lock");
		}
	}

	@SuppressLint("SwitchIntDef")
	void updateNotification(int st, PlayableItem currentItem) {
		// Also on the way to the next item (skipping, connecting, buffering): with the screen off the
		// CPU could otherwise sleep right while the next song is being loaded.
		holdPlayWakeLock((st == STATE_PLAYING) ||
				(st == PlaybackStateCompat.STATE_BUFFERING) || (st == PlaybackStateCompat.STATE_CONNECTING) ||
				(st == PlaybackStateCompat.STATE_SKIPPING_TO_NEXT) ||
				(st == PlaybackStateCompat.STATE_SKIPPING_TO_PREVIOUS) ||
				(st == PlaybackStateCompat.STATE_SKIPPING_TO_QUEUE_ITEM));
		switch (st) {
			case STATE_NONE, STATE_STOPPED, STATE_ERROR -> {
				// Not at once while in the foreground: a track change that passes through "stopped" with the app off screen would
				// not get back there, and Android 17 plays nothing of an app that is not (see goForeground()).
				stopHandler.removeCallbacks(leave);
				stopHandler.removeCallbacks(awaitedLongEnough);
				if (foreground) stopHandler.postDelayed(leave, LEAVE_MS);
				else leave.run();
				// Started while playing (below): no longer needed once it has stayed stopped.
				stopHandler.removeCallbacks(stopStarted);
				if (started) stopHandler.postDelayed(stopStarted, 5000);
			}
			case STATE_PAUSED -> {
				stopHandler.removeCallbacks(stopStarted);
				stopHandler.removeCallbacks(leave);
				stopHandler.removeCallbacks(awaitedLongEnough);
				// The permission exists from Android 13; before it nothing is asked for.
				if ((android.os.Build.VERSION.SDK_INT >= 33) &&
						(ActivityCompat.checkSelfPermission(this, POST_NOTIFICATIONS) != PERMISSION_GRANTED)) {
					return;
				}
				NotificationManagerCompat.from(this).notify(NOTIF_ID, createNotification(st, currentItem));
				// Another app has the sound for a moment and playback goes on by itself after it: from off screen it could not
				// get back to the foreground then.
				if (foreground && callback.isAwaitingFocus()) {
					stopHandler.postDelayed(awaitedLongEnough, AWAIT_FOCUS_MS);
				} else {
					foreground = false;
					stopForeground(false);
				}
			}
			case STATE_PLAYING -> {
				goForeground(currentItem);
			}
			default -> {
			}
		}
	}

	private static final long LEAVE_MS = 1500;
	/** So long the service stays in the foreground for another app to give the sound back (a call, mostly). */
	private static final long AWAIT_FOCUS_MS = 30 * 60_000L;
	private static final long FOREGROUND_RETRY_MS = 10_000;
	private static volatile boolean foreground;
	private boolean foregroundRefused;

	/** Whether the playback service is in the foreground: only then is an app that is off screen heard (Android 17). */
	public static boolean isForeground() {
		return foreground;
	}

	private final Runnable leave = () -> {
		foreground = false;
		stopForeground(true);
		// Posted while paused (stopForeground(false) leaves it detached from the service), the
		// notification is not removed by the above: it stayed after Exit or a stop.
		NotificationManagerCompat.from(this).cancel(NOTIF_ID);
	};
	private final Runnable awaitedLongEnough = () -> {
		if (!foreground || callback.isPlaying()) return;
		foreground = false;
		stopForeground(false);
	};
	private final Runnable foregroundRetry = () -> {
		if (!foreground && callback.isPlaying()) goForeground(callback.getCurrentItem());
	};

	/**
	 * About to ask for the audio focus: refused on Android 17 to an app that is neither on screen nor in the foreground, so the
	 * service has to be there before, not once it plays.
	 */
	void beforePlay(PlayableItem i) {
		if (android.os.Build.VERSION.SDK_INT < 37) return;
		if (foreground) stopHandler.removeCallbacks(leave);
		else goForeground(i);
	}

	/** The focus was not given: back to what the state asks for. */
	void notPlaying() {
		if (foreground) updateNotification(callback.getPlaybackState().getState(), callback.getCurrentItem());
	}

	/**
	 * Puts the service in the foreground, with the notification of what plays. Android 17 silences an app that plays off screen
	 * without that, with no error to any player: a refusal is logged and tried again, as it is allowed once the app is on screen.
	 */
	private void goForeground(PlayableItem currentItem) {
		stopHandler.removeCallbacks(stopStarted);
		stopHandler.removeCallbacks(leave);
		stopHandler.removeCallbacks(awaitedLongEnough);
		stopHandler.removeCallbacks(foregroundRetry);
		try {
			Notification n = createNotification(STATE_PLAYING, currentItem);
			// The service is only bound to the UI, which can go away (and take a bound-only
			// service with it) while the screen is off; a started foreground one keeps playing.
			// Started only once it is certain to get to the foreground: startForegroundService()
			// demands startForeground() within seconds, or the app is killed.
			boolean wasStarted = started;
			try {
				// (From off screen this is what Android refuses.)
				if (!wasStarted) {
					ContextCompat.startForegroundService(this, new Intent(this, FermataMediaService.class));
					started = true;
				}
				if (android.os.Build.VERSION.SDK_INT >= 29) {
					startForeground(NOTIF_ID, n,
							android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
				} else {
					startForeground(NOTIF_ID, n);
				}
				if (foregroundRefused) {
					me.aap.fermata.util.DiagnosticLog.log(me.aap.fermata.util.LogCat.STATE, "in the foreground again");
				}
				foreground = true;
				foregroundRefused = false;
			} catch (Throwable ex) {
				// Not allowed right now: playback itself carries on; the service is not left
				// started without a foreground notification.
				Log.w(ex, "Failed to start the media foreground service");
				foreground = false;
				if (!foregroundRefused) {
					foregroundRefused = true;
					me.aap.fermata.util.DiagnosticLog.w(me.aap.fermata.util.LogCat.STATE, "not in the foreground: may be silenced",
							"sdk=" + android.os.Build.VERSION.SDK_INT, ex);
				}
				stopHandler.postDelayed(foregroundRetry, FOREGROUND_RETRY_MS);
				if (!wasStarted) {
					started = false;
					stopSelf();
				}
			}
		} catch (Throwable ex) {
			Log.w(ex, "Failed to show the playback notification");
		}
	}

	private Notification createNotification(int st, PlayableItem i) {
		notificationInit();

		Context ctx = this;
		MediaControllerCompat controller = session.getController();
		MediaMetadataCompat mediaMetadata = callback.getPublishedMetadata();
		if (mediaMetadata == null) mediaMetadata = controller.getMetadata();
		NotificationCompat.Builder builder =
				new NotificationCompat.Builder(ctx, NOTIF_CHANNEL_ID).setContentIntent(notifContentIntent)
						.setDeleteIntent(pi(INTENT_STOP)).setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
						.setStyle(notifStyle).setSmallIcon(R.drawable.notification).setColor(notifColor)
						.setPriority(NotificationCompat.PRIORITY_HIGH).setShowWhen(false)
						.setOnlyAlertOnce(true);

		if (mediaMetadata != null) {
			MediaDescriptionCompat description = mediaMetadata.getDescription();
			Bitmap largeIcon = description.getIconBitmap();
			builder.setContentTitle(description.getTitle()).setContentText(description.getSubtitle())
					.setSubText(description.getDescription());
			// Once per state and title, not for every rebuild (three or four per song: subtitle, art).
			String notifKey = st + "|" + description.getTitle();
			if (!notifKey.equals(lastNotifLog)) {
				lastNotifLog = notifKey;
				me.aap.fermata.util.DiagnosticLog.log(me.aap.fermata.util.LogCat.NOTIF, "built", "state=" + st, "title=" + description.getTitle(), "subtitle=" + description.getSubtitle(), "icon=" + ((description.getIconBitmap() == null) ? null :
								description.getIconBitmap().getWidth() + "x" + description.getIconBitmap().getHeight()));
			}

			if (callback.isDefaultImage(largeIcon)) {
				if ((i != null) && i.isVideo()) {
					if (defaultVideoIcon == null) defaultVideoIcon = createLargeIcon(R.drawable.video);
					largeIcon = defaultVideoIcon;
				} else {
					if (defaultAudioIcon == null) defaultAudioIcon = createLargeIcon(R.drawable.audiotrack);
					largeIcon = defaultAudioIcon;
				}
			}

			builder.setLargeIcon(largeIcon);
		}

		builder.addAction(actionPrev).addAction(actionRw)
				.addAction((st == STATE_PLAYING) ? actionPause : actionPlay).addAction(actionFf)
				.addAction(actionNext)
				.addAction(((i != null) && callback.isPlayingFavorite()) ? actionFavRm : actionFavAdd);

		return builder.build();
	}

	private Bitmap createLargeIcon(@DrawableRes int icon) {
		Resources res = getResources();
		int w = res.getDimensionPixelSize(android.R.dimen.notification_large_icon_width);
		int h = res.getDimensionPixelSize(android.R.dimen.notification_large_icon_height);
		int s = Math.max(w, h);
		int min = UiUtils.toIntPx(this, 16);
		int max = UiUtils.toIntPx(this, 128);
		if (s < min) s = min;
		else if (s > max) s = max;
		return UiUtils.drawBitmap(requireNonNull(AppCompatResources.getDrawable(this, icon)),
				notifColor, Utils.getLauncherColor(), s, s);
	}

	public void notificationInit() {
		if (notifContentIntent != null) return;

		try {
			Intent i = new Intent(this, Class.forName("me.aap.fermata.ui.activity.MainActivity"));
			notifContentIntent =
					PendingIntent.getActivity(this, 0, i, FLAG_IMMUTABLE | FLAG_UPDATE_CURRENT);
		} catch (ClassNotFoundException ex) {
			Log.e(ex);
			notifContentIntent = session.getController().getSessionActivity();
		}

		actionPrev = new Action(R.drawable.prev, getString(R.string.prev), pi(INTENT_PREV));
		actionRw = new Action(R.drawable.rw, getString(R.string.rewind), pi(INTENT_RW));
		actionPause = new Action(R.drawable.pause, getString(R.string.pause), pi(INTENT_PAUSE));
		actionPlay = new Action(R.drawable.play, getString(R.string.play), pi(INTENT_PLAY));
		actionFf = new Action(R.drawable.ff, getString(R.string.fast_forward), pi(INTENT_FF));
		actionNext = new Action(R.drawable.next, getString(R.string.next), pi(INTENT_NEXT));
		actionFavAdd =
				new Action(R.drawable.favorite, getString(R.string.favorites_add),
						pi(INTENT_FAVORITE_ADD));
		actionFavRm = new Action(R.drawable.favorite_filled, getString(R.string.favorites_remove),
				pi(INTENT_FAVORITE_REMOVE));

		notifStyle = new MediaStyle().setShowActionsInCompactView(0, 2, 4).setShowCancelButton(true)
				.setCancelButtonIntent(MediaButtonReceiver.buildMediaButtonPendingIntent(this,
						PlaybackStateCompat.ACTION_STOP)).setMediaSession(session.getSessionToken());

		NotificationChannel nc =
				new NotificationChannel(NOTIF_CHANNEL_ID, getString(R.string.media_service_name),
						NotificationManager.IMPORTANCE_LOW);
		NotificationManager nmgr =
				(NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
		if (nmgr != null) nmgr.createNotificationChannel(nc);

		intentReceiver = new BroadcastReceiver() {
			@Override
			public void onReceive(Context context, Intent intent) {
				String action = intent.getAction();
				if (action == null) return;

				switch (action) {
					case INTENT_PREV -> callback.onSkipToPrevious();
					case INTENT_RW -> callback.onRewind();
					case INTENT_STOP -> callback.onStop();
					case INTENT_PLAY -> callback.onPlay();
					case INTENT_PAUSE -> callback.onPause();
					case INTENT_FF -> callback.onFastForward();
					case INTENT_NEXT -> callback.onSkipToNext();
					case INTENT_FAVORITE_ADD -> callback.favoriteAddRemove(true);
					case INTENT_FAVORITE_REMOVE -> callback.favoriteAddRemove(false);
				}
			}
		};

		IntentFilter filter = new IntentFilter();
		filter.addAction(INTENT_PREV);
		filter.addAction(INTENT_RW);
		filter.addAction(INTENT_STOP);
		filter.addAction(INTENT_PLAY);
		filter.addAction(INTENT_PAUSE);
		filter.addAction(INTENT_FF);
		filter.addAction(INTENT_NEXT);
		filter.addAction(INTENT_FAVORITE_ADD);
		filter.addAction(INTENT_FAVORITE_REMOVE);

		try {
			ContextCompat.registerReceiver(this, intentReceiver, filter,
					ContextCompat.RECEIVER_NOT_EXPORTED);
		} catch (Exception ex) {
			Log.e(ex, "Failed to register notification receiver");
		}
	}

	private PendingIntent pi(String action) {
		Intent intent = new Intent(action);
		return PendingIntent.getBroadcast(this, 1, intent, FLAG_IMMUTABLE);
	}

	public final class ServiceBinder extends Binder {
		public MediaSessionCallback getMediaSessionCallback() {
			return callback;
		}
	}
}
