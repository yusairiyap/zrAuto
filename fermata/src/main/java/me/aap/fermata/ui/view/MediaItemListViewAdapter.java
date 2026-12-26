package me.aap.fermata.ui.view;

import static me.aap.utils.async.Completed.completedVoid;
import static me.aap.utils.concurrent.ConcurrentUtils.ensureMainThread;
import static me.aap.utils.function.ResultConsumer.Cancel.isCancellation;

import android.view.LayoutInflater;
import android.view.View;
import android.view.View.OnClickListener;
import android.view.ViewGroup;

import androidx.annotation.CallSuper;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Pattern;

import me.aap.fermata.R;
import me.aap.fermata.media.lib.ItemBase;
import me.aap.fermata.media.lib.MediaLib.BrowsableItem;
import me.aap.fermata.media.lib.MediaLib.Item;
import me.aap.fermata.media.lib.MediaLib.PlayableItem;
import me.aap.fermata.ui.activity.MainActivityDelegate;
import me.aap.fermata.util.DiagnosticLog;
import me.aap.fermata.util.LogCat;
import me.aap.utils.app.App;
import me.aap.utils.async.Async;
import me.aap.utils.async.FutureSupplier;
import me.aap.utils.async.Promise;
import me.aap.utils.collection.CollectionUtils;
import me.aap.utils.log.Log;
import me.aap.utils.ui.UiUtils;
import me.aap.utils.ui.view.MovableRecyclerViewAdapter;

/**
 * @author Andrey Pavlenko
 */
public class MediaItemListViewAdapter extends MovableRecyclerViewAdapter<MediaItemViewHolder>
		implements OnClickListener, Item.ChangeListener {
	private static final long ENTER_FADE_DURATION = 200L;
	private final MainActivityDelegate activity;
	private BrowsableItem parent;
	private String filterText = "";
	private Pattern filter;
	private MediaItemListView listView;
	private List<MediaItemWrapper> list = Collections.emptyList();
	@Nullable
	private ItemTouchHelper touchHelper;
	/** See {@link #startDragOnLongPress}: the item whose context menu waits for its drag to end. */
	@Nullable
	private MediaItemViewHolder menuAfterDrag;
	private boolean movedDuringDrag;
	/** The item being dragged right now, whoever started it (us, or ItemTouchHelper's own long press). */
	@Nullable
	private RecyclerView.ViewHolder dragged;
	/** For the Diagnostic log: where the drag began, how many places it was moved to and how many it was refused. */
	private int dragFrom;
	private int dragMoves;
	private int dragRefused;

	public MediaItemListViewAdapter(MainActivityDelegate activity) {
		this.activity = activity;
	}

	@NonNull
	public MediaItemListView getListView() {
		return listView;
	}

	public void setListView(@NonNull MediaItemListView listView) {
		this.listView = listView;
	}

	public BrowsableItem getParent() {
		return parent;
	}

	public BrowsableItem getRoot() {
		BrowsableItem p = getParent();
		return (p == null) ? null : p.getRoot();
	}

	public FutureSupplier<?> setParent(BrowsableItem parent) {
		return setParent(parent, true);
	}

	@CallSuper
	public FutureSupplier<?> setParent(BrowsableItem parent, boolean userAction) {
		ensureMainThread(true);
		// Only animate a genuine user-driven navigation to a *different* browsable item (drilling
		// into a folder/playlist) -- not the initial load, a same-parent reload, or a background
		// refresh triggered by mediaItemChanged().
		boolean animate = userAction && (listView != null) && (this.parent != null) &&
				(this.parent != parent);
		// Leaving a folder/playlist (Back, or into another one) ends any multi-selection made in
		// it: the selection belongs to that list's items, which are no longer shown.
		if ((this.parent != null) && (this.parent != parent) && (listView != null)) {
			listView.discardSelection();
		}
		if (this.parent != null) this.parent.removeChangeListener(this);
		this.parent = parent;
		list = Collections.emptyList();
		// Setting alpha to 0 synchronously, before the empty list is even drawn, hides the brief
		// flash of an empty list -- the new content then fades in once it's actually loaded, giving
		// a smooth transition instead of an abrupt jump-cut when entering a folder/playlist.
		if (animate) {
			listView.animate().cancel();
			listView.setAlpha(0f);
		}
		notifyChanged();
		if (parent == null) return completedVoid();
		parent.addChangeListener(this);

		// Building a big list's children (each item resolved, its metadata read, then sorted) can take
		// a while and, once cached, would otherwise run start to finish on this (the UI) thread while
		// a tab opens -- a stutter. Started on a worker instead; the main thread then only picks up
		// the already running (or finished) load, with all its progress steps, and shows the result.
		Promise<Object> f = new Promise<>();
		App.get().execute(() -> {
			parent.getChildren();
		}).main().onCompletion((r, err) -> {
			if (this.parent != parent) {
				f.cancel();
				return;
			}

			FutureSupplier<List<Item>> load = parent.getChildren().main();
			load.addConsumer((result, fail, progress, total) -> {
				if (this.parent != parent) return;

				if (fail != null) {
					if (isCancellation(fail)) return;
					Log.e(fail, "Failed to load children");
					UiUtils.showAlert(activity.getContext(), fail.getLocalizedMessage());
				} else {
					setChildren(result);
				}

				if (animate) listView.animate().alpha(1f).setDuration(ENTER_FADE_DURATION).start();
			});
			load.onCompletion((result, fail) -> {
				if (fail != null) f.completeExceptionally(fail);
				else f.complete(result);
			});
		});

		if (userAction) activity.setContentLoading(f);
		return f;
	}

	@CallSuper
	protected void setChildren(List<? extends Item> children) {
		ensureMainThread(true);
		var filter = this.filter;

		if (filter == null) {
			list = CollectionUtils.map(children, MediaItemWrapper::new);
		} else {
			var l = list = new ArrayList<>();
			var app = App.get();
			Async.forEach(c ->
					(l != list) ? null : c.getMediaDescription().onSuccess(md -> {
						if (l != list) return;
						var s = md.getTitle();
						var matches = (s != null) && filter.matcher(s).find();

						if (!matches) {
							s = md.getSubtitle();
							matches = (s != null) && filter.matcher(s).find();
						}
						if (matches) {
							app.run(() -> {
								l.add(new MediaItemWrapper(c));
								notifyItemInserted(l.size() - 1);
							});
						}
					}), children);
		}
		notifyChanged();
	}

	public void setFilter(String filter) {
		if (!filter.equals(filterText)) {
			filterText = filter;
			this.filter = filter.isEmpty() ? null :
					Pattern.compile(Pattern.quote(filter), Pattern.CASE_INSENSITIVE);
			var parent = getParent();
			if (parent == null) return;
			this.parent.getChildren().main().onSuccess(children -> {
				if (getParent() == parent) setChildren(children);
			});
		}
	}

	public FutureSupplier<?> reload() {
		getListView().discardSelection();
		return setParent(getParent());
	}

	public void refresh() {
		getListView().refresh();
	}

	public List<MediaItemWrapper> getList() {
		return list;
	}

	@Override
	public void mediaItemChanged(Item i) {
		ensureMainThread(true);
		if (i == parent) setParent(parent, false);
	}

	@CallSuper
	@Override
	protected void onItemDismiss(int position) {
		list.remove(position);
		getParent().updateTitles().main().thenRun(this::refresh);
	}

	/** The helper attached to this adapter's list -- see {@link #startDragOnLongPress}. */
	public void setItemTouchHelper(@Nullable ItemTouchHelper touchHelper) {
		this.touchHelper = touchHelper;
	}

	/**
	 * A touch long-press on an item, on the Android Auto car screen: start dragging it right away
	 * instead of opening its context menu, and open the menu only if the item is let go of without
	 * having been moved. On the car screen, the menu popping up over the list at the same moment a
	 * drag starts (which is what a long press does on the phone) left items impossible to reorder
	 * there -- this way a long press is either a drag or a menu, never both at once.
	 *
	 * @return false to have the caller show the menu straight away instead (not on the car screen,
	 * dragging disabled for this list, or the drag couldn't start).
	 */
	public boolean startDragOnLongPress(MediaItemViewHolder h) {
		return startDragOnLongPress(h, false);
	}

	/**
	 * See {@link #startDragOnLongPress(MediaItemViewHolder)}; {@code anyScreen}: on the phone too
	 * (selection mode of a list that only drags there -- see {@link #isDragOnlyInSelection()}).
	 */
	public boolean startDragOnLongPress(MediaItemViewHolder h, boolean anyScreen) {
		ItemTouchHelper th = touchHelper;
		if ((th == null) || (!anyScreen && !activity.isCarActivity()) || !isLongPressDragEnabled()) {
			return false;
		}
		menuAfterDrag = h;
		movedDuringDrag = false;
		// ItemTouchHelper hears the same long press, usually just before the item does: the drag is on then, and
		// startDrag() does nothing. Taking that for "could not start" opened the menu over the drag.
		if (dragged != h) th.startDrag(h);
		if (dragged == h) return true;
		menuAfterDrag = null;
		return false;
	}

	@Override
	protected void onDragStarted(@NonNull RecyclerView.ViewHolder vh) {
		dragged = vh;
		dragFrom = vh.getBindingAdapterPosition();
		dragMoves = dragRefused = 0;
	}

	@Override
	protected void onDragEnded(@NonNull RecyclerView.ViewHolder vh) {
		MediaItemViewHolder h = menuAfterDrag;
		menuAfterDrag = null;
		if (dragged != null) {
			DiagnosticLog.log(LogCat.UI, "list drag ended", "from=" + dragFrom, "to=" + vh.getBindingAdapterPosition(), "moves=" + dragMoves,
					"refused=" + dragRefused, "items=" + list.size(), "card=" + vh.itemView.getWidth() + "x" + vh.itemView.getHeight(),
					"list=" + listView.getWidth(), "layoutPending=" + listView.isLayoutRequested());
		}
		dragged = null;
		if ((h == null) || (h != vh) || movedDuringDrag) return;
		h.getItemView().showItemMenu();
	}

	/** The dragged item was over a place it can't go to: letting it go is not a long press any more. */
	protected void moveRefused() {
		dragRefused++;
		movedDuringDrag = true;
	}

	@CallSuper
	@Override
	protected boolean onItemMove(int fromPosition, int toPosition) {
		movedDuringDrag = true;
		dragMoves++;
		activity.getContextMenu().hide();
		move(list, fromPosition, toPosition);
		return true;
	}

	protected void swap(List<?> list, int fromPosition, int toPosition) {
		updatePos((MediaItemWrapper) list.get(fromPosition), fromPosition, toPosition);
		updatePos((MediaItemWrapper) list.get(toPosition), toPosition, fromPosition);
		super.swap(list, fromPosition, toPosition);
	}

	private void updatePos(MediaItemWrapper w, int from, int to) {
		Item i = w.getItem();
		if (i instanceof ItemBase ib) {
			if (ib.getSeqNum() == from + 1) ib.setSeqNum(to + 1);
		}
		i.updateTitles().main().onSuccess(t -> activity.post(() -> {
			MediaItemView v = w.getView();
			if (v != null) v.refresh();
		}));
	}

	@NonNull
	@Override
	public MediaItemViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
		MediaItemView v = (MediaItemView) LayoutInflater.from(parent.getContext())
				.inflate(R.layout.media_item_view, parent, false);
		v.setClickable(true);
		v.setOnClickListener(this);
		return new MediaItemViewHolder(v, getListView());
	}

	@Override
	public void onBindViewHolder(@NonNull MediaItemViewHolder holder, int position) {
		List<MediaItemWrapper> list = getList();
		if (position < list.size()) holder.bind(list.get(position));
	}

	public void onDestroy() {
		for (MediaItemWrapper w : getList()) {
			MediaItemViewHolder h = w.getViewHolder();
			if (h != null) h.recycled();
		}
		setParent(null, false);
	}

	@Override
	public void onViewRecycled(@NonNull MediaItemViewHolder holder) {
		holder.recycled();
	}

	@Override
	public void onViewAttachedToWindow(@NonNull MediaItemViewHolder holder) {
		holder.attached();
	}

	@Override
	public void onViewDetachedFromWindow(@NonNull MediaItemViewHolder holder) {
		holder.detached();
	}

	@Override
	public int getItemCount() {
		return getList().size();
	}

	@Override
	public boolean isLongPressDragEnabled() {
		return filter == null;
	}

	/**
	 * Whether items only move in selection mode: then a long press in the normal view always opens
	 * the item's menu straight away, and in selection mode it always starts a drag.
	 */
	public boolean isDragOnlyInSelection() {
		return false;
	}

	protected boolean isSelectionActive() {
		MediaItemListView l = listView;
		return (l != null) && l.isSelectionActive();
	}

	public boolean isItemViewSwipeEnabled() {
		return false;
	}

	@Override
	public void onClick(View v) {
		MediaItemView mi = (MediaItemView) v;

		if (getListView().isSelectionActive()) {
			MediaItemWrapper w = mi.getItemWrapper();
			if ((w != null) && w.isSelectionSupported()) {
				w.setSelected(!w.isSelected(), true);
				getListView().notifySelectionChanged();
			}
			return;
		}

		Item i = mi.getItem();

		if (i instanceof BrowsableItem) {
			setParent((BrowsableItem) i);
		}
	}

	public boolean hasSelectable() {
		for (MediaItemWrapper w : getList()) {
			if (w.isSelectionSupported()) return true;
		}
		return false;
	}

	public boolean hasSelected() {
		for (MediaItemWrapper w : getList()) {
			if (w.isSelected()) return true;
		}
		return false;
	}

	public List<PlayableItem> getSelectedItems() {
		List<MediaItemWrapper> list = getList();
		List<PlayableItem> selection = new ArrayList<>(list.size());
		for (MediaItemWrapper w : list) {
			if (w.isSelected() && (w.getItem() instanceof PlayableItem))
				selection.add((PlayableItem) w.getItem());
		}
		return selection;
	}

	private void notifyChanged() {
		if ((listView != null) && listView.isComputingLayout())
			App.get().getHandler().post(this::notifyDataSetChanged);
		else notifyDataSetChanged();
	}
}
