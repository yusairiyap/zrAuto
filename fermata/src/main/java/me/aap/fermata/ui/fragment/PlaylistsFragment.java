package me.aap.fermata.ui.fragment;

import static me.aap.utils.async.Completed.completed;

import android.content.Context;
import android.os.Bundle;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.BiConsumer;

import me.aap.fermata.R;
import me.aap.fermata.media.lib.MediaLib;
import me.aap.fermata.media.lib.MediaLib.BrowsableItem;
import me.aap.fermata.media.lib.MediaLib.PlayableItem;
import me.aap.fermata.media.lib.MediaLib.Playlist;
import me.aap.fermata.media.lib.MediaLib.Playlists;
import me.aap.fermata.media.pref.BrowsableItemPrefs;
import me.aap.fermata.media.pref.PlaylistPrefs;
import me.aap.fermata.media.pref.PlaylistsPrefs;
import me.aap.fermata.media.service.FermataServiceUiBinder;
import me.aap.fermata.spotify.SpotifyImportModel.Track;
import me.aap.fermata.spotify.SpotifyPlaylistSync;
import me.aap.fermata.ui.activity.MainActivityDelegate;
import me.aap.fermata.ui.home.HomePins;
import me.aap.fermata.ui.view.MediaItemMenuHandler;
import me.aap.fermata.ytdl.YtDownloadMenu;
import me.aap.fermata.ytdl.YtThumbnails;
import me.aap.fermata.ui.view.MediaItemListView;
import me.aap.fermata.ui.view.MediaItemView;
import me.aap.fermata.ui.view.MediaItemViewHolder;
import me.aap.fermata.ui.view.MediaItemWrapper;
import me.aap.fermata.share.ShareOffer;
import me.aap.fermata.ui.view.ModalProgressPopup;
import me.aap.fermata.ui.view.ShareSheet;
import me.aap.fermata.ui.view.SyncPickCard;
import me.aap.fermata.ui.view.TopToast;
import me.aap.utils.async.FutureSupplier;
import me.aap.utils.log.Log;
import me.aap.utils.ui.UiUtils;
import me.aap.utils.pref.PreferenceStore;
import me.aap.utils.ui.menu.MenuGroup;
import me.aap.utils.ui.menu.OverlayMenu;
import me.aap.utils.ui.menu.OverlayMenuItem;

/**
 * @author Andrey Pavlenko
 */
public class PlaylistsFragment extends MediaLibFragment {

	@Override
	protected ListAdapter createAdapter(FermataServiceUiBinder b) {
		return new PlaylistsAdapter(getMainActivity(), b.getLib().getPlaylists());
	}

	@Override
	protected boolean playsAsMusicInMusicMode() {
		return true;
	}

	@Override
	public int getFragmentId() {
		return R.id.playlists_fragment;
	}

	@Override
	public CharSequence getFragmentTitle() {
		return getResources().getString(R.string.playlists);
	}

	@Override
	public void navBarItemReselected(int itemId) {
		getAdapter().setParent(getLib().getPlaylists());
	}

	@Override
	public void contributeToNavBarMenu(OverlayMenu.Builder builder) {
		super.contributeToNavBarMenu(builder);
		PlaylistsAdapter a = getAdapter();

		if (a.getListView().isSelectionActive() && a.hasSelected() &&
				(a.getParent() instanceof Playlist)) {
			addSelectionActions(builder);
		} else if (a.getParent() instanceof Playlist) {
			// An open playlist, nothing selected: all of it.
			List<PlayableItem> all = new ArrayList<>();
			for (MediaItemWrapper w : a.getList()) {
				if (w.getItem() instanceof PlayableItem pi) all.add(pi);
			}
			String name = ((Playlist) a.getParent()).getName();
			if (!all.isEmpty()) {
				MenuGroup.add(builder, R.id.menu_all_songs, R.drawable.queue_music, R.string.menu_all_songs, null,
						g -> addListActions(g, name, all));
			}
		}

		MenuGroup.add(builder, R.id.menu_sync, R.drawable.refresh, R.string.menu_sync, null, g -> {
			addImport(g);
			g.addItem(R.id.auto_sync, R.drawable.timer, R.string.auto_sync).setHandler(i -> {
				me.aap.fermata.ui.view.AutoSyncCard.show(getMainActivity());
				return true;
			});
		});
	}

	private void addImport(OverlayMenu.Builder b) {
		b.addItem(R.id.spotify_import, R.drawable.playlist_import, R.string.spotify_import).setHandler(i -> {
			SpotifyImportFragment.open(getMainActivity());
			return true;
		});
	}

	private void addListActions(OverlayMenu.Builder b, String name, List<PlayableItem> items) {
		YtDownloadMenu.addTo(b, getMainActivity(), items);
		b.addItem(R.id.share_item, R.drawable.share, R.string.share).setHandler(i -> {
			ShareSheet.shareItems(getMainActivity(), ShareOffer.KIND_PLAYLIST, name, items);
			return true;
		});
		YtThumbnails.addTo(b, getMainActivity(), items);
	}

	/**
	 * Actions for the selected items of a playlist: favorites, add to / move to another playlist,
	 * remove. Shared by the nav bar menu and the long-press menu while selecting.
	 */
	private void addSelectionActions(OverlayMenu.Builder menu) {
		PlaylistsAdapter a = getAdapter();
		if (!(a.getParent() instanceof Playlist pl)) return;
		List<PlayableItem> sel = a.getSelectedItems();
		MenuGroup.add(menu, R.id.menu_selected, me.aap.utils.R.drawable.check_box,
				getString(R.string.selection_count, sel.size()), null, b -> addSelectionActions(b, a, pl, sel));
	}

	private void addSelectionActions(OverlayMenu.Builder b, PlaylistsAdapter a, Playlist pl,
																	 List<PlayableItem> sel) {
		// Own ids and handlers: the long-press menu also has the single-item versions of these.
		b.addItem(R.id.playlist_selected_favorites, R.drawable.favorite,
				R.string.playlist_selected_favorites).setHandler(i -> {
			getLib().getFavorites().addItems(a.getSelectedItems());
			discardSelection();
			MediaLibFragment f = getMainActivity().getMediaLibFragment(R.id.favorites_fragment);
			if (f != null) f.reload();
			return true;
		});
		getMainActivity().addPlaylistMenu(b, completed(sel));
		b.addItem(R.id.playlist_move, R.drawable.playlist_move, R.string.playlist_move_selected)
				.setHandler(i -> {
					getMainActivity().showMoveToPlaylistDialog(i.getMenu(), pl, a.getSelectedItems());
					return true;
				});
		b.addItem(R.id.playlist_selected_remove, R.drawable.playlist_remove,
				R.string.playlist_selected_remove).setHandler(i -> {
			getMainActivity().removeFromPlaylist(pl, a.getSelectedItems());
			return true;
		});
		addListActions(b, pl.getName(), sel);
	}

	@Override
	public void contributeToContextMenu(OverlayMenu.Builder builder, MediaItemMenuHandler handler) {
		super.contributeToContextMenu(builder, handler);
		PlaylistsAdapter a = getAdapter();

		if ((handler.getItem() instanceof PlayableItem pi) && (a.getParent() instanceof Playlist)) {
			if (a.getListView().isSelectionActive() && a.hasSelected()) {
				// While selecting, the long-press menu offers the bulk actions too.
				addSelectionActions(builder);
			} else {
				addSelect(builder, pi);
			}
		}

		// Long-pressing a playlist offers the import too, next to Rename/Remove.
		if (handler.getItem() instanceof Playlist pl) {
			MediaItemMenuHandler.addSyncMenu(builder, getMainActivity(), pl, this::addImport);
			// Last, as in the songs' menus.
			if ((a.getParent() instanceof Playlists) && !a.getListView().isSelectionActive()) addSelect(builder, pl);
		}
	}

	/**
	 * Adds the songs of the Spotify playlist of the same name that aren't here yet, at the top --
	 * see {@link SpotifyPlaylistSync}. Quick when there's nothing new; otherwise a modal card
	 * shows what's going on, with Cancel, once it takes more than a moment. Also from a Home card's row menu.
	 */
	public static void syncWithSpotify(MainActivityDelegate a, Playlist pl) {
		syncWithSpotify(a, pl, false);
	}

	/** @param leftOut offer the songs left out before too when there is nothing else */
	private static void syncWithSpotify(MainActivityDelegate a, Playlist pl, boolean leftOut) {
		Context ctx = a.getContext();
		String name = pl.getName();
		ModalProgressPopup[] popup = {null};
		SpotifyPlaylistSync[] sync = {null};
		String[] last = {ctx.getString(R.string.spotify_sync_reading)};
		int[] prog = {0, 0};
		// The song being added, and which one of them it is.
		Track[] now = {null};
		int[] of = {0, 0};
		boolean[] finished = {false};
		boolean[] picked = {false};

		Runnable showPopup = () -> {
			if (finished[0] || (popup[0] != null)) return;
			popup[0] = ModalProgressPopup.show(a, R.drawable.playlist_import,
					ctx.getString(R.string.spotify_sync_title, name), () -> {
						if (sync[0] != null) sync[0].cancel();
					}, R.string.spotify_sync_until_now, () -> {
						if (sync[0] != null) sync[0].syncUntilNow();
					});
			if (popup[0] == null) return;
			if (now[0] != null) popup[0].setTrack(now[0], of[0], of[1]);
			popup[0].setProgress(last[0], prog[0], prog[1]);
		};

		// The same sync with a notification (progress, Cancel), so it shows when the app is in the background.
		me.aap.fermata.sync.SyncJob job = me.aap.fermata.sync.SyncJob.start(ctx,
				ctx.getString(me.aap.fermata.R.string.sync_notif_manual, name));
		sync[0] = SpotifyPlaylistSync.start(a.getLib(), pl, new SpotifyPlaylistSync.Callback() {
			@Override
			public void onProgress(String text, int done, int total) {
				last[0] = text;
				prog[0] = done;
				prog[1] = total;
				job.update(text, done, total);
				if (popup[0] != null) popup[0].setProgress(text, done, total);
			}

			@Override
			public void onTrack(Track track, int n, int total) {
				of[0] = n;
				of[1] = total;
				now[0] = track;
				if (popup[0] != null) popup[0].setTrack(track, n, total);
			}

			@Override
			public void onFound(List<SpotifyPlaylistSync.Found> found, SpotifyPlaylistSync.Choice c) {
				a.getHandler().removeCallbacks(showPopup);
				boolean any = leftOut;
				for (SpotifyPlaylistSync.Found f : found) any |= f.kind != SpotifyPlaylistSync.Found.LEFT_OUT;
				if (!any) {
					c.choose(Collections.emptyList(), Collections.emptyList());
					return;
				}
				if (popup[0] != null) popup[0].dismiss();
				popup[0] = null;
				job.update(ctx.getString(R.string.sync_pick), 0, 0);
				boolean shown = pickSongs(a, name, found, (add, leave) -> {
					picked[0] = true;
					c.choose(add, leave);
					if (!add.isEmpty()) showPopup.run();
				}, c::cancel);
				if (!shown) SpotifyPlaylistSync.Callback.super.onFound(found, c);
			}

			@Override
			public void onFinished(SpotifyPlaylistSync.Result r) {
				a.getHandler().removeCallbacks(showPopup);
				finished[0] = true;
				String msg = r.getMessage(ctx, name);
				boolean ok = (r.status == SpotifyPlaylistSync.Result.DONE) ||
						(r.status == SpotifyPlaylistSync.Result.UP_TO_DATE);
				job.finish(msg);
				if (!ok && (r.status != SpotifyPlaylistSync.Result.CANCELLED) && (popup[0] != null)) {
					popup[0].showResult(msg, false);
					return;
				}
				if (popup[0] != null) popup[0].dismiss();
				if (r.status == SpotifyPlaylistSync.Result.DONE) {
					TopToast.showWhenSeen(R.drawable.playlist_import, addedTitle(ctx, r, name), addedText(ctx, r));
				} else if (ok && (r.leftOut > 0) && !picked[0]) {
					TopToast.show(R.drawable.playlist_import, msg, ctx.getResources().getQuantityString(R.plurals.sync_left_out, r.leftOut,
							r.leftOut), R.string.sync_pick, () -> syncWithSpotify(a, pl, true));
				} else if (ok && picked[0] && (r.leftOut > 0) && (r.missing == 0) && (r.remaining == 0)) {
					TopToast.show(R.drawable.playlist_import, ctx.getResources().getQuantityString(R.plurals.sync_left_out, r.leftOut, r.leftOut));
				} else {
					TopToast.showWhenSeen(R.drawable.playlist_import, msg, null);
				}
				if (r.added > 0) {
					MediaLibFragment f = a.getMediaLibFragment(R.id.playlists_fragment);
					if (f != null) f.reload();
				}
			}
		});
		job.onCancel(() -> {
			me.aap.fermata.ui.view.SyncPickCard.dismissOpen();
			if (sync[0] != null) sync[0].cancel();
		});
		a.getHandler().postDelayed(showPopup, 500);
	}

	private static String addedTitle(Context ctx, SpotifyPlaylistSync.Result r, String name) {
		return ctx.getResources().getQuantityString(R.plurals.sync_added_to, r.added, r.added, name);
	}

	/** Which songs were added, and how many weren't. */
	private static String addedText(Context ctx, SpotifyPlaylistSync.Result r) {
		List<String> names = new ArrayList<>(3);
		for (SpotifyPlaylistSync.Added s : r.list) {
			if (names.size() == 3) break;
			names.add(s.track().title);
		}
		String s = String.join(", ", names);
		int more = r.list.size() - names.size();
		if (more > 0) s = ctx.getString(R.string.sync_added_more, s, more);
		if (r.missing > 0) s = ctx.getString(R.string.spotify_sync_missing, r.missing) + "\n" + s;
		if (r.remaining > 0) s = ctx.getString(R.string.spotify_sync_remaining, r.remaining) + "\n" + s;
		return s;
	}

	/**
	 * The songs Spotify has and the playlist doesn't, to pick from; all that are surely missing are ticked. {@code done} gets those
	 * to add and those to leave out from now on. A removed one that may be there after all isn't left out for not being ticked.
	 */
	private static boolean pickSongs(MainActivityDelegate a, String name, List<SpotifyPlaylistSync.Found> found,
																	 BiConsumer<List<SpotifyPlaylistSync.Found>, List<SpotifyPlaylistSync.Found>> done, Runnable closed) {
		Context ctx = a.getContext();
		int[] icons = {R.drawable.playlist_import, R.drawable.history, R.drawable.search, R.drawable.playlist_remove};
		int[] titles = {R.string.sync_pick_new, R.string.sync_pick_removed, R.string.sync_pick_unsure, R.string.sync_pick_left_out};
		List<SyncPickCard.Section> sections = new ArrayList<>(icons.length);
		for (int i = 0; i < icons.length; i++) {
			List<SyncPickCard.Song> songs = new ArrayList<>();
			for (SpotifyPlaylistSync.Found f : found) {
				int at = switch (f.kind) {
					case SpotifyPlaylistSync.Found.NEW -> 0;
					case SpotifyPlaylistSync.Found.REMOVED -> f.sure ? 1 : 2;
					default -> 3;
				};
				if (at == i) songs.add(new SyncPickCard.Song(f.track, f, null, i < 2));
			}
			if (!songs.isEmpty()) sections.add(new SyncPickCard.Section(icons[i], ctx.getString(titles[i]), songs));
		}
		return SyncPickCard.show(a, ctx.getString(R.string.sync_pick_add_title), name, sections,
				(on, of) -> on.equals(of) ? ctx.getString(R.string.sync_pick_add_all, on) :
						(on == 0) ? ctx.getString(R.string.sync_pick_add_none) : ctx.getString(R.string.sync_pick_add, on), l -> {
					List<SpotifyPlaylistSync.Found> add = new ArrayList<>();
					List<SpotifyPlaylistSync.Found> leave = new ArrayList<>();
					for (SyncPickCard.Section sec : l) {
						for (SyncPickCard.Song s : sec.songs()) {
							SpotifyPlaylistSync.Found f = (SpotifyPlaylistSync.Found) s.what;
							if (s.on) add.add(f);
							else if (f.sure) leave.add(f);
						}
					}
					done.accept(add, leave);
				}, closed);
	}

	public boolean navBarMenuItemSelected(OverlayMenuItem item) {
		int itemId = item.getItemId();
		if (itemId == R.id.spotify_import) {
			SpotifyImportFragment.open(getMainActivity());
			return true;
		} else if (itemId == R.id.playlist_remove_item) {
			getMainActivity().removeFromPlaylist((Playlist) getAdapter().getParent(), getAdapter().getSelectedItems());
			return true;
		}
		return super.navBarMenuItemSelected(item);
	}

	private void addSelect(OverlayMenu.Builder b, MediaLib.Item item) {
		b.addItem(R.id.playlist_select_item, me.aap.utils.R.drawable.check_box, R.string.select).setHandler(i -> {
			startSelection(item);
			return true;
		});
	}

	/** Enters multi-select with {@code first} (a song, or a playlist in the list of them) already selected. */
	private void startSelection(MediaLib.Item first) {
		PlaylistsAdapter a = getAdapter();
		a.getListView().select(true);
		for (MediaItemWrapper w : a.getList()) {
			if (w.getItem() == first) {
				w.setSelected(true, true);
				break;
			}
		}
		a.getListView().notifySelectionChanged();
	}

	// ---- Selection panel ----

	@Nullable
	private SelectionPanel selectionPanel;

	@Override
	public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
		super.onViewCreated(view, savedInstanceState);
		selectionPanel = new SelectionPanel(this, R.string.playlist_move, new SelectionPanel.Actions() {
			@Override
			public void moveSelected(boolean toTop) {
				PlaylistsFragment.this.moveSelected(toTop);
			}

			@Override
			public void playlistAction(View anchor) {
				PlaylistsAdapter a = getAdapter();
				if (a.getParent() instanceof Playlist pl) {
					MainActivityDelegate m = getMainActivity();
					m.showMoveToPlaylistDialog(m.getContextMenu(), pl, a.getSelectedItems());
				}
			}

			@Override
			public void removeSelected() {
				PlaylistsAdapter a = getAdapter();
				if (a.getParent() instanceof Playlist pl) {
					getMainActivity().removeFromPlaylist(pl, a.getSelectedItems());
				} else if (a.getParent() instanceof Playlists pls) {
					removeSelectedPlaylists(pls);
				}
			}

			@Override
			public boolean hasPlaylistAction() {
				return getAdapter().getParent() instanceof Playlist;
			}
		});
		getListView().setSelectionListener(v -> updateSelectionPanel());
	}

	/** Opening this tab goes to what's playing in it, highlighted. */
	@Override
	protected boolean revealsPlaying() {
		return true;
	}

	@Override
	public void onHiddenChanged(boolean hidden) {
		super.onHiddenChanged(hidden);
		if (hidden) hideSelectionPanel(false);
		else updateSelectionPanel();
	}

	@Override
	public void onDestroyView() {
		hideSelectionPanel(false);
		selectionPanel = null;
		super.onDestroyView();
	}

	private void updateSelectionPanel() {
		PlaylistsAdapter a = getAdapter();
		if ((a == null) || (selectionPanel == null)) return;
		BrowsableItem p = a.getParent();
		selectionPanel.update(a.getListView().isSelectionActive() &&
				((p instanceof Playlist) || (p instanceof Playlists)));
	}

	/** The list of playlists: removes the selected ones, once the user confirms. */
	private void removeSelectedPlaylists(Playlists pls) {
		List<Playlist> sel = new ArrayList<>();
		for (MediaItemWrapper w : getAdapter().getList()) {
			if (w.isSelected() && (w.getItem() instanceof Playlist pl)) sel.add(pl);
		}
		if (sel.isEmpty()) return;
		UiUtils.showQuestion(requireContext(), getString(R.string.playlist_remove),
				getResources().getQuantityString(R.plurals.playlists_remove_confirm, sel.size(),
						sel.size()), null).onSuccess(v -> {
			pls.removeItems(sel);
			discardSelection();
		});
	}

	private void hideSelectionPanel(boolean animate) {
		if (selectionPanel != null) selectionPanel.hide(animate);
	}

	/** Moves the selected items, in their current order, to the top or the end of the list. */
	private void moveSelected(boolean toTop) {
		getAdapter().moveSelected(toTop);
	}

	@Override
	protected boolean isSupportedItem(MediaLib.Item i) {
		return getPlaylists().isPlaylistsItemId(i.getId());
	}

	private Playlists getPlaylists() {
		return getLib().getPlaylists();
	}

	@Override
	public void onPreferenceChanged(PreferenceStore store, List<PreferenceStore.Pref<?>> prefs) {
		PlaylistsAdapter a = getAdapter();
		if (a.isCallbackCall() || (a.getParent() == null)) return;

		if (prefs.contains(PlaylistsPrefs.PLAYLIST_IDS) && (a.getParent() == getLib().getPlaylists())) {
			// A bulk reorder reloads once itself when done; otherwise keep any selection alive.
			if (!a.reordering) a.reloadKeepSelection();
		} else if (prefs.contains(PlaylistPrefs.PLAYLIST_ITEMS)) {
			// A bulk reorder reloads once itself when done; otherwise keep any selection alive.
			if (!a.reordering) a.reloadKeepSelection();
		} else {
			super.onPreferenceChanged(store, prefs);
		}
	}

	private class PlaylistsAdapter extends ListAdapter {

		PlaylistsAdapter(MainActivityDelegate activity, BrowsableItem parent) {
			super(activity, parent);
		}

		@Override
		protected void onItemDismiss(int position) {
			BrowsableItem p = getParent();
			if (p instanceof Playlist) ((Playlist) p).removeItem(position);
			else ((Playlists) p).removeItem(position);
			super.onItemDismiss(position);
		}

		@Override
		protected boolean onItemMove(int fromPosition, int toPosition) {
			BrowsableItem p = getParent();
			if ((p instanceof Playlists) && (isPinned(getList().get(fromPosition)) != isPinned(getList().get(toPosition)))) {
				// The pinned ones stay together on top: said once, when it is let go of.
				crossedPins = true;
				moveRefused();
				return false;
			}
			crossedPins = false;
			if (p instanceof Playlist) ((Playlist) p).moveItem(fromPosition, toPosition);
			else ((Playlists) p).moveItem(fromPosition, toPosition);
			return super.onItemMove(fromPosition, toPosition);
		}

		/** The last move of this drag was refused: over the line between the pinned playlists and the others. */
		private boolean crossedPins;

		private boolean isPinned(MediaItemWrapper w) {
			return HomePins.isPinned(getMainActivity().getPrefs(), w.getItem().getId());
		}

		@Override
		protected void onDragStarted(@NonNull RecyclerView.ViewHolder vh) {
			crossedPins = false;
			super.onDragStarted(vh);
		}

		@Override
		protected void onDragEnded(@NonNull RecyclerView.ViewHolder vh) {
			super.onDragEnded(vh);
			if (crossedPins) TopToast.show(R.drawable.pin, R.string.playlist_pinned_first);
			crossedPins = false;
		}

		/** The list of playlists: the pinned ones stay on top, whatever was moved. */
		@Override
		void applyOrder(List<MediaItemWrapper> order) {
			if (getParent() instanceof Playlists) {
				order.sort((w1, w2) -> Boolean.compare(isPinned(w2), isPinned(w1)));
			}
			super.applyOrder(order);
		}

		/**
		 * Dragging edits the playlist's (or the list of playlists') own order, so only while it's shown
		 * unsorted -- and only in selection mode (the toolbar's Select), so that a long press in the
		 * normal view is always the item's menu, never a drag fighting it (on the car screen
		 * especially).
		 */
		@Override
		public boolean isLongPressDragEnabled() {
			return super.isLongPressDragEnabled() && isCustomOrder() &&
					(isSelectionActive() || tapOpensMenu());
		}

		@Override
		public boolean isDragOnlyInSelection() {
			return true;
		}

		@Override
		protected boolean isReorderable() {
			BrowsableItem p = getParent();
			return (p instanceof Playlist) || (p instanceof Playlists);
		}

		@Nullable
		@Override
		protected FutureSupplier<Void> moveInModel(int from, int to) {
			BrowsableItem p = getParent();
			if (p instanceof Playlist pl) return pl.moveItem(from, to);
			if (p instanceof Playlists pls) return pls.moveItem(from, to);
			return null;
		}
	}
}
