package me.aap.fermata.discover;

import static me.aap.utils.async.Completed.completed;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import me.aap.fermata.R;
import me.aap.fermata.addon.music.MusicTrackItem;
import me.aap.fermata.media.lib.MediaLib;
import me.aap.fermata.media.lib.MediaLib.Item;
import me.aap.fermata.media.lib.MediaLib.PlayableItem;
import me.aap.fermata.media.lib.MediaLib.Playlist;
import me.aap.fermata.media.service.MediaSessionCallback;
import me.aap.fermata.ui.view.TopToast;
import me.aap.fermata.util.DiagnosticLog;
import me.aap.fermata.util.LogCat;
import me.aap.utils.async.FutureSupplier;

/**
 * "Add to playlist" where nothing can be asked: a button of Android Auto's own screen. The song goes to the playlist picked in the
 * settings, else to the one last added to, else to a new one.
 */
public final class CarPlaylist {

	private CarPlaylist() {
	}

	/** The playlist the button adds to, null if there is none yet. */
	@NonNull
	public static FutureSupplier<Playlist> target(MediaLib lib) {
		return lib.getPlaylists().getUnsortedChildren().map(l -> {
			List<Playlist> pls = new ArrayList<>();
			for (Item i : l) if (i instanceof Playlist p) pls.add(p);
			return pick(pls, DiscoverPrefs.store().getStringPref(DiscoverPrefs.CAR_PLAYLIST));
		});
	}

	@Nullable
	private static Playlist pick(List<Playlist> l, @Nullable String id) {
		Playlist last = null;
		for (Playlist p : l) {
			if (p.getId().equals(id)) return p;
			if ((last == null) || (p.getLastAddedTime() > last.getLastAddedTime())) last = p;
		}
		return last;
	}

	/** Adds what plays to {@code to}, or to the {@link #target} when null, and says so on the car's screen and in the app. */
	public static void addPlaying(MediaSessionCallback cb, @Nullable Playlist to) {
		Context ctx = cb.getMediaLib().getContext();
		PlayableItem playing = Discover.playing(cb);
		PlayableItem i = (playing instanceof MusicTrackItem t) ? t.getFavoritableItem() : playing;
		if (i == null) {
			say(cb, ctx.getString(R.string.playlist_nothing_playing), false);
			return;
		}
		MediaLib lib = cb.getMediaLib();
		FutureSupplier<Playlist> pl = (to != null) ? completed(to) : target(lib).then(p ->
				(p != null) ? completed(p) : lib.getPlaylists().addItem(ctx.getString(R.string.car_playlist_new)));
		pl.then(p -> p.getUnsortedChildren().then(have -> {
			for (Item h : have) {
				if ((h instanceof PlayableItem x) && x.getOrigId().equals(i.getOrigId())) return completed(ctx.getString(R.string.car_playlist_has, p.getName()));
			}
			return p.addItems(Collections.singletonList(i)).map(v -> ctx.getString(R.string.added_to_playlist, p.getName()));
		})).main().onCompletion((msg, err) -> {
			if (err != null) DiagnosticLog.e(LogCat.HOST, "add to playlist failed", "item=" + i, err);
			else DiagnosticLog.log(LogCat.HOST, "added to playlist from the car", "item=" + i);
			say(cb, (err != null) ? ctx.getString(R.string.car_playlist_failed) : msg, err == null);
		});
	}

	private static void say(MediaSessionCallback cb, String msg, boolean done) {
		cb.carMessage(msg, done);
		TopToast.show(R.drawable.playlist_add, msg);
	}
}
