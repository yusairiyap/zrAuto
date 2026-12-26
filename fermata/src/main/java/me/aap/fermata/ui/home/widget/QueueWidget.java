package me.aap.fermata.ui.home.widget;

import static me.aap.utils.async.Completed.completed;

import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import me.aap.fermata.R;
import me.aap.fermata.addon.music.MusicPlayer;
import me.aap.fermata.addon.music.MusicQueue;
import me.aap.fermata.addon.music.QueueSave;
import me.aap.fermata.addon.music.MusicTrackItem;
import me.aap.fermata.discover.RadioMenu;
import me.aap.fermata.discover.Song;
import me.aap.fermata.discover.VideoItem;
import me.aap.fermata.media.lib.MediaLib.PlayableItem;
import me.aap.fermata.media.service.FermataServiceUiBinder;
import me.aap.fermata.spotify.SpotifyImportModel.Video;
import me.aap.fermata.ui.activity.MainActivityDelegate;
import me.aap.fermata.ui.fragment.MediaLibFragment;
import me.aap.fermata.ui.home.HomeHost;
import me.aap.fermata.ui.home.HomeOption;
import me.aap.fermata.ui.home.HomePlay;
import me.aap.fermata.ui.home.HomeWidgetType;
import me.aap.fermata.ui.view.ShareSheet;
import me.aap.fermata.ui.view.YoutubeAlternativesPicker;
import me.aap.fermata.ytdl.YtChannelMenu;
import me.aap.fermata.ytdl.YtDownloadMenu;
import me.aap.fermata.ytdl.YtThumbnails;
import me.aap.utils.async.FutureSupplier;
import me.aap.utils.ui.menu.MenuGroup;
import me.aap.utils.ui.menu.OverlayMenu;

/**
 * The Music tab's queue, in the order it plays: the song playing now marked and scrolled into view
 * and a tap on any song playing it right here. It follows the queue as the songs change.
 */
public final class QueueWidget extends LibraryWidget {
	private final FermataServiceUiBinder.Listener itemListener = new FermataServiceUiBinder.Listener() {
		@Override
		public void onPlayableChanged(PlayableItem oldItem, PlayableItem newItem) {
			post(() -> me.aap.fermata.util.PlaybackCalm.afterStart(() -> refresh(true)));
		}
	};

	@Nullable
	private MusicQueue watched;
	private final MusicQueue.Listener queueListener = q -> post(() -> refresh(true));

	/** Below this width the Save chip is only its icon (the title and count take the room). */
	private static final int SAVE_TEXT_DP = 340;
	private TextView saveChip;
	private android.widget.ImageView saveIcon;
	private LinearLayout saveHead;

	/** Save queue as playlist: a chip at the header's right end, in the options it can be hidden. */
	@Override
	protected void addHeaderExtras(LinearLayout head) {
		saveChip = chip(R.drawable.playlist_add, ctx.getString(R.string.queue_save), this::saveQueue);
		saveChip.setMinHeight(px(28));
		saveChip.setPadding(px(10), 0, px(12), 0);
		saveIcon = iconButton(R.drawable.playlist_add, 28, ROLE_ACCENT, R.string.queue_save, this::saveQueue);
		// Both sit after the count, before the open arrow; applySaveChip shows one of them.
		saveHead = head;
		// The width is only known once the row is laid out (on app start it was not, so the icon showed
		// until a resize); when it changes, look again after the layout pass, not inside it.
		head.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
			if ((r - l) != (or - ol)) v.post(this::applySaveChip);
		});
		// Children are: icon, title, count, arrow. The save button goes before the count, so the count sits by the arrow.
		int beforeCount = Math.max(0, head.getChildCount() - 2);
		head.addView(saveChip, beforeCount);
		head.addView(saveIcon, beforeCount);
		applySaveChip();
	}

	private void saveQueue() {
		MainActivityDelegate a = act();
		MusicQueue q = MusicPlayer.getQueue(a);
		if (q != null) QueueSave.saveAsPlaylist(a, q);
	}

	private void applySaveChip() {
		if (saveChip == null || saveIcon == null) return;
		boolean on = optBool("saveChip", true);
		int w = ((saveHead != null) && (saveHead.getWidth() > 0)) ? saveHead.getWidth() : widthPx();
		boolean wide = w >= px(SAVE_TEXT_DP);
		saveChip.setVisibility(on && wide ? View.VISIBLE : View.GONE);
		saveIcon.setVisibility(on && !wide ? View.VISIBLE : View.GONE);
	}

	@Override
	protected List<HomeOption> getOptions() {
		List<HomeOption> l = new ArrayList<>(super.getOptions());
		l.add(HomeOption.sw("saveChip", ctx.getString(R.string.queue_save_chip_opt), true));
		return l;
	}

	@Override
	protected void onBind() {
		super.onBind();
		applySaveChip();
	}

	@Override
	protected void onResized(int w, int h) {
		super.onResized(w, h);
		applySaveChip();
	}

	@Override
	protected boolean supportsFullWidth() {
		return true;
	}

	QueueWidget(HomeHost host, HomeWidgetType type) {
		super(host, type);
	}

	@Override
	protected int tabId() {
		return R.id.music_addon;
	}

	@Override
	protected boolean supportsReorder() {
		return true;
	}

	@Override
	protected boolean supportsRemove() {
		return true;
	}

	/** A long press on a song opens its menu (the option "Menu on long press"); the drag handle moves it. */
	@Override
	protected boolean supportsMenu() {
		return true;
	}

	/** Takes the song out of the queue, as swiping it away does in the Music tab (positions in the play order). */
	@Override
	protected void onRemoved(int position, Row row) {
		MusicQueue q = MusicPlayer.getQueue(act());
		if (q != null) q.remove(position);
	}

	@Override
	protected void showMenu(Row r) {
		if (r.art() instanceof MusicTrackItem t) showMenu(act(), t);
	}

	/**
	 * The menu of a song in the queue, here and in the Music tab: what the song has in a playlist (favorites, add to a playlist,
	 * radio, YouTube's own entries...), and its place in the queue. What saves the song goes by the library's item, never by the
	 * queue's entry, which is gone when the queue is.
	 */
	public static void showMenu(MainActivityDelegate a, MusicTrackItem t) {
		a.getContextMenu().showFuture(b -> songOf(a, t).main().map(song -> {
			buildMenu(b, a, t, song);
			return (Void) null;
		}));
	}

	/** The song {@code t} plays, as the library has it; null if it is not there (any more). Never fails. */
	private static FutureSupplier<PlayableItem> songOf(MainActivityDelegate a, MusicTrackItem t) {
		Song s = Song.of(t);
		Video v = (s == null) ? null : s.video();
		if (v != null) return completed(VideoItem.libraryItem(a.getLib(), v));
		PlayableItem known = t.getFavoritableItem();
		if (known != null) return completed(known);
		return a.getLib().getItem(t.getSourceId()).map(i -> (i instanceof PlayableItem p) ? p : null).ifFail(err -> null);
	}

	private static void buildMenu(OverlayMenu.Builder b, MainActivityDelegate a, MusicTrackItem t, @Nullable PlayableItem song) {
		b.addItem(R.id.queue_row_play_next, R.drawable.queue_music, R.string.youtube_play_next).setHandler(i -> {
			MusicPlayer.playNext(a, t);
			return true;
		});
		b.addItem(R.id.queue_row_play_video, R.drawable.video, R.string.play_as_video).setHandler(i -> {
			HomePlay.asVideo(a, t);
			return true;
		});
		if (song != null) {
			boolean fav = song.isFavoriteItem();
			b.addItem(fav ? R.id.favorites_remove : R.id.favorites_add, fav ? R.drawable.favorite_filled : R.drawable.favorite,
					fav ? R.string.favorites_remove : R.string.favorites_add).setHandler(i -> {
				if (fav) a.getLib().getFavorites().removeItem(song);
				else a.getLib().getFavorites().addItem(song);
				MediaLibFragment f = a.getMediaLibFragment(R.id.favorites_fragment);
				if (f != null) f.reload();
				return true;
			});
			a.addPlaylistMenu(b, completed(Collections.singletonList(song)));
		}
		RadioMenu.addTo(b, a, t);
		YtDownloadMenu.addTo(b, a, Collections.singletonList(t));
		b.addItem(R.id.queue_row_share, R.drawable.share, R.string.share).setHandler(i -> {
			ShareSheet.share(a, t);
			return true;
		});
		MenuGroup.add(b, R.id.menu_youtube, R.drawable.youtube, R.string.youtube, null, g -> {
			YtChannelMenu.addTo(g, a, t);
			if ((song == null) || (t.getVideoId() == null)) return;
			if (YoutubeAlternativesPicker.canSearch(song)) {
				g.addItem(R.id.youtube_alternatives, R.drawable.search, R.string.youtube_alternatives).setHandler(i -> {
					// Posted: this menu is still closing.
					a.post(() -> YoutubeAlternativesPicker.show(a, song, true));
					return true;
				});
			}
			g.addItem(R.id.youtube_refresh_thumbnail, R.drawable.refresh, R.string.youtube_refresh_thumbnail).setHandler(i -> {
				YtThumbnails.refresh(a, Collections.singletonList(song));
				return true;
			});
		});
		b.addItem(R.id.queue_row_remove, R.drawable.home_row_remove, R.string.home_row_remove).setHandler(i -> {
			MusicQueue q = MusicPlayer.getQueue(a);
			int at = (q == null) ? -1 : q.indexInPlayOrder(t);
			if (at != -1) q.remove(at);
			return true;
		});
	}

	/** The same move as the Music tab's queue drag: positions in the play order, which is how the rows are listed. */
	@Override
	protected void onReordered(int from, int to) {
		MusicQueue q = MusicPlayer.getQueue(act());
		if (q != null) q.move(from, to);
	}

	@Override
	protected int emptyRes() {
		return R.string.home_queue_empty;
	}

	@Override
	protected void onActive() {
		super.onActive();
		act().getMediaServiceBinder().addBroadcastListener(itemListener);
		// Songs added, removed, moved or shuffled: the list follows the queue, not only the playing song.
		watch(MusicPlayer.getQueue(act()));
	}

	/**
	 * The queue may not exist yet when the card comes up (it is made the first time something is queued), so every read
	 * looks again and listens to the one it finds: otherwise a queue made later was only seen after the list went stale.
	 */
	private void watch(@Nullable MusicQueue q) {
		if (q == watched) return;
		if (watched != null) watched.removeListener(queueListener);
		watched = q;
		if ((q != null) && isActive()) q.addListener(queueListener);
	}

	@Override
	protected boolean followsLibrary() {
		return false;
	}

	@Override
	protected void onInactive() {
		act().getMediaServiceBinder().removeBroadcastListener(itemListener);
		if (watched != null) watched.removeListener(queueListener);
		watched = null;
		super.onInactive();
	}

	@Override
	protected void fetch(MainActivityDelegate a, FetchDone done) {
		List<Row> rows = new ArrayList<>();
		MusicQueue q = MusicPlayer.getQueue(a);
		watch(q);
		if ((q == null) || q.isEmpty()) {
			focusRow = -1;
			done.done(rows, 0);
			return;
		}
		List<MusicTrackItem> order = q.getPlayOrder();
		MusicTrackItem cur = MusicPlayer.getCurrentTrack(a.getMediaSessionCallback());
		if (cur == null) cur = q.getSavedCurrent();
		int n = Math.min(order.size(), 300);
		int playing = -1;
		for (int i = 0; i < n; i++) {
			MusicTrackItem t = order.get(i);
			boolean now = t.equals(cur);
			if (now) playing = i;
			// The channel, once known (it is looked up for songs queued without one); "YouTube" until then, as on the Music tab.
			String artist = t.getArtistName();
			if ((artist == null) && (t.getVideoId() != null)) artist = "YouTube";
			rows.add(new Row(t.getName(), artist, t, () -> MusicPlayer.playTrack(a, t, 0), null, null, now));
		}
		focusRow = playing;
		done.done(rows, order.size());
	}
}
