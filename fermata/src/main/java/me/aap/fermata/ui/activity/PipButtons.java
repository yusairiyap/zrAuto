package me.aap.fermata.ui.activity;

import android.app.Activity;
import android.app.PendingIntent;
import android.app.PictureInPictureParams;
import android.app.RemoteAction;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Icon;
import android.support.v4.media.session.PlaybackStateCompat;
import android.view.View;

import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.annotation.StringRes;
import androidx.core.content.ContextCompat;

import java.util.ArrayList;
import java.util.List;

import me.aap.fermata.R;
import me.aap.fermata.addon.music.MusicPlayer;
import me.aap.fermata.media.service.MediaSessionCallback;
import me.aap.fermata.util.DiagnosticLog;
import me.aap.fermata.util.DiagnosticLog.LogCat;
import me.aap.utils.log.Log;

/**
 * The buttons of the picture-in-picture window, with YouTube's "play in background": the window goes, the video plays on as music.
 * <p>
 * Android shows its own (previous, play, next, from the media session) only while the app gives none, places them itself, and
 * shows no more than {@link Activity#getMaxNumPictureInPictureActions()}, usually 3: then there is no previous, as in YouTube's.
 */
public final class PipButtons implements MediaSessionCallback.Listener {
	private static final String ACTION = "me.aap.fermata.PIP_BUTTON";
	private static final String BUTTON = "button";
	static final int PREV = 1;
	static final int PLAY = 2;
	static final int PAUSE = 3;
	static final int NEXT = 4;
	static final int BACKGROUND = 5;
	private static final long SWITCH_CHECK_MS = 50;
	private static final int SWITCH_CHECKS = 20;

	private final Activity act;
	private final MainActivityDelegate a;
	private final BroadcastReceiver receiver = new BroadcastReceiver() {
		@Override
		public void onReceive(Context ctx, Intent i) {
			pressed(i.getIntExtra(BUTTON, 0));
		}
	};
	private boolean shown;
	private boolean playing;
	private boolean leaving;

	PipButtons(Activity act, MainActivityDelegate a) {
		this.act = act;
		this.a = a;
	}

	/** Adds the buttons to the window about to open. */
	public static void add(Activity act, MainActivityDelegate a, PictureInPictureParams.Builder b) {
		// Nothing to play it as music with: Android's own buttons.
		if (MusicPlayer.getQueue(a) != null) b.setActions(buttons(act, a.getMediaSessionCallback().isPlaying()));
	}

	static List<RemoteAction> buttons(Activity act, boolean playing) {
		int max = act.getMaxNumPictureInPictureActions();
		RemoteAction play = playing ? button(act, PAUSE, R.drawable.pause, R.string.pause) : button(act, PLAY, R.drawable.play, R.string.play);
		List<RemoteAction> l = new ArrayList<>(4);
		RemoteAction background = button(act, BACKGROUND, R.drawable.set_headphones, R.string.play_in_background);
		if (max >= 4) l.add(button(act, PREV, R.drawable.prev, R.string.prev));
		else if (max > 1) l.add(background);
		l.add(play);
		if (max >= 3) l.add(button(act, NEXT, R.drawable.next, R.string.next));
		if (max >= 4) l.add(background);
		return l;
	}

	private static RemoteAction button(Context ctx, int id, @DrawableRes int icon, @StringRes int title) {
		String t = ctx.getString(title);
		Intent i = new Intent(ACTION).setPackage(ctx.getPackageName()).putExtra(BUTTON, id);
		return new RemoteAction(Icon.createWithResource(ctx, icon), t, t,
				PendingIntent.getBroadcast(ctx, id, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
	}

	void onPictureInPictureChanged(boolean pip) {
		if (pip == shown) return;
		shown = pip;
		MediaSessionCallback cb = a.getMediaSessionCallback();
		if (pip) {
			if (MusicPlayer.getQueue(a) == null) {
				shown = false;
				return;
			}
			ContextCompat.registerReceiver(act, receiver, new IntentFilter(ACTION), ContextCompat.RECEIVER_NOT_EXPORTED);
			cb.addBroadcastListener(this);
			playing = !cb.isPlaying();
			update(cb);
		} else {
			act.unregisterReceiver(receiver);
			cb.removeBroadcastListener(this);
			leaving = false;
			cover(false);
		}
	}

	@Override
	public void onPlaybackStateChanged(MediaSessionCallback cb, PlaybackStateCompat state) {
		update(cb);
	}

	/** Play or pause, as it is now. */
	private void update(MediaSessionCallback cb) {
		if (!shown || (playing == cb.isPlaying())) return;
		playing = !playing;
		try {
			act.setPictureInPictureParams(new PictureInPictureParams.Builder().setActions(buttons(act, playing)).build());
		} catch (RuntimeException ex) {
			Log.d(ex, "Failed to update the picture-in-picture buttons");
		}
	}

	private void pressed(int button) {
		if (!shown || leaving) return;
		MediaSessionCallback cb = a.getMediaSessionCallback();
		switch (button) {
			case PREV -> cb.onSkipToPrevious();
			case PLAY -> cb.onPlay();
			case PAUSE -> cb.onPause();
			case NEXT -> cb.onSkipToNext();
			case BACKGROUND -> playInBackground(cb);
			default -> {
			}
		}
	}

	private void playInBackground(MediaSessionCallback cb) {
		DiagnosticLog.log(LogCat.MUSIC, "picture-in-picture: play in background");
		leaving = true;
		if (!cb.isPlaying()) cb.onPlay();
		// The Music tab opens under it, which is not to be seen in the small window.
		cover(true);
		// Before the window goes: once the app is out of sight it can't change tabs any more.
		MusicPlayer.playCurrentAsMusic(a);
		leave(cb, 0);
	}

	/** Its list is asked for first, so it plays as music a moment later. */
	private void leave(MediaSessionCallback cb, int checks) {
		if (!shown) return;
		if (!MusicPlayer.isPlayingAsMusic(cb) && (checks < SWITCH_CHECKS)) {
			a.getHandler().postDelayed(() -> leave(cb, checks + 1), SWITCH_CHECK_MS);
			return;
		}
		// From the small window this closes it, with the app left as it is in the background.
		if (act.moveTaskToBack(true)) return;
		DiagnosticLog.log(LogCat.MUSIC, "picture-in-picture: the window did not close");
		leaving = false;
		cover(false);
	}

	private void cover(boolean on) {
		View root = act.findViewById(R.id.main_activity);
		if (root != null) root.setForeground(on ? new ColorDrawable(Color.BLACK) : null);
	}
}
