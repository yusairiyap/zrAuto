package me.aap.fermata.backup;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.database.Cursor;
import android.net.Uri;
import android.os.CancellationSignal;
import android.os.SystemClock;
import android.provider.OpenableColumns;
import android.text.format.Formatter;
import android.view.View;

import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.EnumSet;
import java.util.Set;

import me.aap.fermata.R;
import me.aap.fermata.ui.activity.MainActivityDelegate;
import me.aap.fermata.ui.fragment.SettingsFragment;
import me.aap.fermata.ui.view.BackupPartsCard;
import me.aap.fermata.ui.view.ModalProgressPopup;
import me.aap.fermata.ui.view.TopToast;
import me.aap.fermata.util.DiagnosticLog;
import me.aap.fermata.util.LogCat;
import me.aap.fermata.util.Utils;
import me.aap.utils.app.App;
import me.aap.utils.ui.UiUtils;

/** Backing up and restoring by hand: what to take, then a card that shows how far it is. For the settings and the welcome wizard. */
public final class BackupFlow {
	private static final long RESTART_MS = 4000;
	private static boolean busy;

	private BackupFlow() {
	}

	/** @param done run after a backup was made */
	public static void backup(@NonNull MainActivityDelegate a, @Nullable Runnable done) {
		if (busy) return;
		busy = true;
		Context app = App.get();
		// Looking through gigabytes of downloads can take a moment.
		new Thread(() -> {
			BackupArchive.Contents c = null;
			boolean folder = false;
			try {
				c = BackupArchive.contents(app);
				folder = BackupManager.pickedFolder(app) != null;
			} catch (RuntimeException ex) {
				DiagnosticLog.e(LogCat.BACKUP, "failed to look what to back up", ex);
			}
			BackupArchive.Contents contents = c;
			// The car's screen has no folder picker: there it goes to the app's own folder.
			boolean pick = !folder && Utils.isSafSupported(a);
			App.get().getHandler().post(() -> {
				busy = false;
				if ((contents == null) || contents.parts.isEmpty()) {
					TopToast.show(R.drawable.save, R.string.auto_backup_failed);
					return;
				}
				BackupPartsCard.show(a, R.drawable.save, R.string.backup_card_title,
						pick ? R.string.backup_card_sub_folder : R.string.backup_card_sub, R.string.backup_card_button, contents,
						parts -> {
							if (pick) SettingsFragment.pickBackupFolder(a, () -> runBackup(a, parts, done));
							else runBackup(a, parts, done);
						});
			});
		}, "backup-look").start();
	}

	private static void runBackup(MainActivityDelegate a, EnumSet<BackupPart> parts, @Nullable Runnable done) {
		if (busy) return;
		Job job = new Job(a, R.drawable.save, R.string.backup_running);
		job.run(() -> {
			String name = BackupManager.runBackup(App.get(), parts, job);
			if (name == null) throw new IOException(App.get().getString(R.string.auto_backup_failed));
			BackupManager.schedule(App.get());
			return () -> {
				job.result(App.get().getString(R.string.auto_backup_done, name), true);
				if (done != null) done.run();
			};
		}, R.string.backup_cancelled, R.string.export_prefs_failed);
	}

	/**
	 * Asks what to restore of the backup at {@code uri}, restores it and restarts the app if it has to.
	 *
	 * @param onRestored run instead of the message and the restart, once only the restart is left
	 */
	public static void restore(@NonNull MainActivityDelegate from, @NonNull Uri uri, @Nullable Runnable whenRestored) {
		if (busy) return;
		busy = true;
		Context app = App.get();
		// The screen it was asked from may have been made anew while the file was picked: what that one waits for is gone too.
		MainActivityDelegate a = MainActivityDelegate.live(from);
		Runnable onRestored = (a == from) ? whenRestored : null;
		Opening opening = new Opening(a);
		new Thread(() -> {
			BackupArchive.Contents c = null;
			String err = null;
			long start = SystemClock.elapsedRealtime();
			opening.size(size(app, uri));
			DiagnosticLog.log(LogCat.BACKUP, "opening a backup", "from=" + uri.getAuthority(), "size=" + opening.size);
			try (InputStream in = open(app, uri, opening.signal)) {
				c = BackupArchive.read(in);
				DiagnosticLog.log(LogCat.BACKUP, "backup opened", "took=" + (SystemClock.elapsedRealtime() - start) + "ms");
			} catch (Exception ex) {
				DiagnosticLog.w(LogCat.BACKUP, "failed to read a backup", ex);
				err = String.valueOf(ex.getMessage());
			}
			BackupArchive.Contents contents = c;
			String error = err;
			App.get().getHandler().post(() -> {
				// Cancelled: another one may be on its way by now.
				if (!opening.end()) return;
				busy = false;
				if (error != null) {
					TopToast.show(R.drawable.set_restore, R.string.restore_failed, error);
				} else if (contents.parts.isEmpty()) {
					TopToast.show(R.drawable.set_restore, R.string.restore_not_ours);
				} else {
					BackupPartsCard.show(a, R.drawable.set_restore, R.string.restore_card_title, R.string.restore_card_sub,
							R.string.restore_card_button, contents, parts -> runRestore(a, uri, contents, parts, onRestored));
				}
			});
		}, "backup-read").start();
	}

	private static void runRestore(MainActivityDelegate a, Uri uri, BackupArchive.Contents contents, Set<BackupPart> parts,
																 @Nullable Runnable onRestored) {
		if (busy) return;
		Job job = new Job(a, R.drawable.set_restore, R.string.restore_running);
		job.run(() -> {
			Context app = App.get();
			File dir = app.getExternalFilesDir(null);
			long free = ((dir != null) ? dir : app.getFilesDir()).getUsableSpace();
			long need = contents.bytes(parts);
			if (free < need) {
				throw new IOException(app.getString(R.string.restore_no_space, Formatter.formatShortFileSize(app, need),
						Formatter.formatShortFileSize(app, free)));
			}
			boolean restart;
			try (InputStream in = open(app, uri, job.signal)) {
				restart = BackupArchive.stage(app, in, contents, parts, job);
			}
			DiagnosticLog.log(LogCat.BACKUP, "restore read", "parts=" + BackupArchive.names(parts), "restart=" + restart);
			return () -> {
				if (!restart) {
					job.result(app.getString(R.string.restore_done_files), true);
				} else if (onRestored != null) {
					job.close();
					onRestored.run();
				} else {
					job.close();
					Context ctx = a.getContext();
					UiUtils.showInfo(ctx, ctx.getString(R.string.restore_restarting)).thenRun(() -> Utils.restartApp(ctx));
					// However the message is closed: it is put in place by the next start, over whatever was added until then.
					App.get().getHandler().postDelayed(() -> Utils.restartApp(ctx), RESTART_MS);
				}
			};
		}, R.string.restore_cancelled, R.string.restore_failed);
	}

	/** Google Drive downloads the whole file before it hands it over, so this may take minutes: {@code signal} ends it. */
	private static InputStream open(Context ctx, Uri uri, CancellationSignal signal) throws IOException {
		InputStream in;
		if ("content".equals(uri.getScheme())) {
			AssetFileDescriptor fd = ctx.getContentResolver().openAssetFileDescriptor(uri, "r", signal);
			in = (fd == null) ? null : fd.createInputStream();
		} else {
			in = ctx.getContentResolver().openInputStream(uri);
		}
		if (in == null) throw new IOException("Can't open " + uri);
		return in;
	}

	/** 0 if the storage does not say. */
	private static long size(Context ctx, Uri uri) {
		try (Cursor c = ctx.getContentResolver().query(uri, new String[]{OpenableColumns.SIZE}, null, null, null)) {
			return ((c != null) && c.moveToFirst() && !c.isNull(0)) ? c.getLong(0) : 0;
		} catch (RuntimeException ex) {
			return 0;
		}
	}

	/** The card shown while a backup is opened, unless that is done at once. */
	private static final class Opening {
		final CancellationSignal signal = new CancellationSignal();
		volatile long size;
		private final MainActivityDelegate a;
		private final Runnable show = this::show;
		@Nullable
		private ModalProgressPopup popup;
		private boolean over;

		Opening(MainActivityDelegate a) {
			this.a = a;
			App.get().getHandler().postDelayed(show, 250);
		}

		void size(long size) {
			this.size = size;
			App.get().getHandler().post(this::text);
		}

		private void show() {
			popup = ModalProgressPopup.show(a, R.drawable.set_restore, a.getContext().getString(R.string.restore_card_title), this::cancel);
			View body = a.getBody();
			if (body != null) body.setKeepScreenOn(true);
			text();
		}

		private void text() {
			if (popup == null) return;
			Context ctx = App.get();
			popup.setProgress((size > 0) ? ctx.getString(R.string.restore_fetching, Formatter.formatShortFileSize(ctx, size)) :
					ctx.getString(R.string.restore_fetching_unknown), 0, 0);
		}

		private void cancel() {
			if (!end()) return;
			busy = false;
			DiagnosticLog.log(LogCat.BACKUP, "cancelled while opening");
			new Thread(signal::cancel, "backup-cancel").start();
		}

		/** Main thread. False if it was over already. */
		boolean end() {
			if (over) return false;
			over = true;
			App.get().getHandler().removeCallbacks(show);
			if (popup != null) {
				popup.dismiss();
				View body = a.getBody();
				if (body != null) body.setKeepScreenOn(false);
			}
			return true;
		}
	}

	private interface Work {
		/** Off the main thread; what it returns then runs on it. */
		Runnable run() throws Exception;
	}

	/** One at a time, with its card; the screen stays on, as Android may stop an app that is not in front. */
	private static final class Job implements BackupArchive.Progress {
		@Nullable
		private final ModalProgressPopup popup;
		@Nullable
		private final View body;
		private volatile boolean cancelled;
		/** Ends the opening of a file that a cloud storage still downloads. */
		final CancellationSignal signal = new CancellationSignal();
		private long told;

		Job(MainActivityDelegate a, @DrawableRes int icon, @StringRes int title) {
			popup = ModalProgressPopup.show(a, icon, a.getContext().getString(title), () -> {
				cancelled = true;
				new Thread(signal::cancel, "backup-cancel").start();
			});
			body = a.getBody();
			if (popup != null) popup.setProgress(App.get().getString(R.string.backup_keep_open_short), 0, 0);
		}

		void run(Work w, @StringRes int cancelledMsg, @StringRes int failedMsg) {
			busy = true;
			if (body != null) body.setKeepScreenOn(true);
			new Thread(() -> {
				Runnable end;
				try {
					end = w.run();
				} catch (BackupArchive.Cancelled ex) {
					DiagnosticLog.log(LogCat.BACKUP, "cancelled");
					end = () -> result(App.get().getString(cancelledMsg), false);
				} catch (android.os.OperationCanceledException ex) {
					DiagnosticLog.log(LogCat.BACKUP, "cancelled");
					end = () -> result(App.get().getString(cancelledMsg), false);
				} catch (Throwable ex) {
					DiagnosticLog.e(LogCat.BACKUP, "backup or restore failed", ex);
					String msg = (ex.getMessage() != null) ? ex.getMessage() : ex.toString();
					end = () -> result(App.get().getString(failedMsg, msg), false);
				}
				Runnable last = end;
				App.get().getHandler().post(() -> {
					busy = false;
					if (body != null) body.setKeepScreenOn(false);
					last.run();
				});
			}, "backup").start();
		}

		void result(String msg, boolean ok) {
			if (popup != null) popup.showResult(msg, ok);
			else TopToast.show(R.drawable.save, msg);
		}

		void close() {
			if (popup != null) popup.dismiss();
		}

		@Override
		public void at(long done, long total) {
			long now = SystemClock.elapsedRealtime();
			if ((popup == null) || (total <= 0) || (now - told < 200)) return;
			told = now;
			Context ctx = App.get();
			String msg = ctx.getString(R.string.backup_keep_open, Formatter.formatShortFileSize(ctx, done),
					Formatter.formatShortFileSize(ctx, total));
			int permille = (int) Math.min(1000, done * 1000 / total);
			App.get().getHandler().post(() -> popup.setProgress(msg, permille, 1000));
		}

		@Override
		public boolean isCancelled() {
			return cancelled;
		}
	}
}
