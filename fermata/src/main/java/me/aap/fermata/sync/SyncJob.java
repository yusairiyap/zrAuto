package me.aap.fermata.sync;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;

import me.aap.fermata.R;
import me.aap.fermata.share.ShareManager;
import me.aap.utils.log.Log;

/**
 * One playlist sync, shown as an ongoing notification with its progress and a Cancel button while
 * it runs, and a result notification when the app is not in front (in front, the card or toast says
 * it). Used by the manual Sync and by Auto Sync; {@link #cancelCurrent} is what Cancel does.
 */
public final class SyncJob {
	static final String ACTION_CANCEL = "me.aap.fermata.sync.CANCEL";
	private static final String CHANNEL_ID = "playlist_sync";
	private static final int NOTIF_ID = 0x5A10;
	private static final int DONE_NOTIF_ID = 0x5A11;
	/** Progress is shown at most this often: a notification updated per song is noise. */
	private static final long GAP_MS = 700L;
	private static final Handler main = new Handler(Looper.getMainLooper());
	private static SyncJob current;

	private final Context ctx;
	private final String title;
	private volatile boolean cancelled;
	private boolean finished;
	private Runnable onCancel;
	private String text = "";
	private int done;
	private int total;
	private long lastPost;

	private SyncJob(Context ctx, String title) {
		this.ctx = ctx;
		this.title = title;
	}

	/** Shows the notification at once. Any thread. */
	public static SyncJob start(Context ctx, String title) {
		SyncJob j = new SyncJob(ctx.getApplicationContext(), title);
		main.post(() -> {
			current = j;
			j.text = j.ctx.getString(R.string.sync_notif_reading);
			j.post();
		});
		return j;
	}

	/** Cancel from the notification: stops the running sync that was started last. */
	static void cancelCurrent() {
		main.post(() -> {
			SyncJob j = current;
			if (j != null) j.cancel();
		});
	}

	/** Runs {@code r} when Cancel is pressed (at once if it already was). Any thread. */
	public void onCancel(Runnable r) {
		main.post(() -> {
			if (cancelled) r.run();
			else onCancel = r;
		});
	}

	public boolean isCancelled() {
		return cancelled;
	}

	/** New progress text and counts (total 0 = not known yet). Any thread. */
	public void update(String text, int done, int total) {
		main.post(() -> {
			if (finished) return;
			this.text = text;
			this.done = done;
			this.total = total;
			long wait = GAP_MS - (SystemClock.uptimeMillis() - lastPost);
			if (wait <= 0) post();
			else main.postDelayed(this::post, wait);
		});
	}

	/** Ends the notification and says how it went. Any thread. */
	public void finish(@Nullable String msg) {
		main.post(() -> {
			if (finished) return;
			finished = true;
			if (current == this) current = null;
			NotificationManager nm = ctx.getSystemService(NotificationManager.class);
			if (nm == null) return;
			nm.cancel(NOTIF_ID);
			// In front, the card or the toast says it; in the background, a notification that stays until tapped away.
			if (ShareManager.get().isUiVisible() || (msg == null)) return;
			ensureChannel(nm);
			Notification n = new NotificationCompat.Builder(ctx, CHANNEL_ID)
					.setSmallIcon(R.drawable.refresh)
					.setContentTitle(title)
					.setContentText(msg)
					.setStyle(new NotificationCompat.BigTextStyle().bigText(msg))
					.setAutoCancel(true)
					.build();
			try {
				nm.notify(DONE_NOTIF_ID, n);
			} catch (Exception ex) {
				Log.e(ex, "Failed to post the sync result notification");
			}
		});
	}

	private void cancel() {
		if (cancelled || finished) return;
		cancelled = true;
		text = ctx.getString(R.string.sync_notif_cancelling);
		post();
		Runnable r = onCancel;
		onCancel = null;
		if (r != null) r.run();
	}

	private void post() {
		lastPost = SystemClock.uptimeMillis();
		if (finished) return;
		NotificationManager nm = ctx.getSystemService(NotificationManager.class);
		if (nm == null) return;
		ensureChannel(nm);
		NotificationCompat.Builder b = new NotificationCompat.Builder(ctx, CHANNEL_ID)
				.setSmallIcon(R.drawable.refresh)
				.setContentTitle(title)
				.setContentText(text)
				.setOngoing(true)
				.setOnlyAlertOnce(true)
				.setProgress(total, done, total <= 0);
		if (!cancelled) {
			Intent i = new Intent(ctx, SyncReceiver.class).setAction(ACTION_CANCEL);
			PendingIntent pi = PendingIntent.getBroadcast(ctx, 0, i,
					PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
			b.addAction(R.drawable.close_small, ctx.getString(R.string.sync_notif_cancel), pi);
		}
		try {
			nm.notify(NOTIF_ID, b.build());
		} catch (Exception ex) {
			Log.e(ex, "Failed to post the sync notification");
		}
	}

	private void ensureChannel(NotificationManager nm) {
		if (nm.getNotificationChannel(CHANNEL_ID) == null) {
			nm.createNotificationChannel(new NotificationChannel(CHANNEL_ID,
					ctx.getString(R.string.sync_channel), NotificationManager.IMPORTANCE_LOW));
		}
	}
}
