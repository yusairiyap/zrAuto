package me.aap.fermata.media.lib;

import static me.aap.utils.async.Async.forEach;
import static me.aap.utils.async.Completed.completedEmptyList;
import static me.aap.utils.concurrent.ConcurrentUtils.isMainThread;

import androidx.annotation.CallSuper;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import me.aap.fermata.media.lib.MediaLib.BrowsableItem;
import me.aap.fermata.media.lib.MediaLib.Item;
import me.aap.fermata.media.lib.MediaLib.PlayableItem;
import me.aap.utils.app.App;
import me.aap.utils.async.FutureSupplier;
import me.aap.utils.collection.CollectionUtils;
import me.aap.utils.function.Supplier;
import me.aap.utils.log.Log;
import me.aap.utils.pref.PreferenceStore;
import me.aap.utils.text.SharedTextBuilder;
import me.aap.utils.vfs.VirtualResource;


/**
 * @author Andrey Pavlenko
 */
public abstract class ItemContainer<C extends Item> extends BrowsableItemBase {

	protected ItemContainer(String id, @Nullable BrowsableItem parent, @Nullable VirtualResource file) {
		super(id, parent, file);
	}

	protected abstract String getScheme();

	protected abstract void saveChildren(List<C> children);

	@NonNull
	@Override
	public DefaultMediaLib getLib() {
		return (DefaultMediaLib) super.getLib();
	}

	FutureSupplier<Item> getItem(String id) {
		assert id.startsWith(getScheme());

		return list().map(list -> {
			for (C i : list) if (id.equals(i.getId())) return i;
			return null;
		});
	}

	/**
	 * The items of the stored ids. Never made on the main thread, whoever asks: a list of a few hundred songs takes long enough
	 * to be seen as a freeze (Home and the car's screen ask for several lists at once as the app starts).
	 */
	FutureSupplier<List<Item>> listChildren(PreferenceStore prefs, Pref<Supplier<String[]>> idsPref) {
		if (!isMainThread()) return makeChildren(prefs, idsPref);
		return App.get().execute(() -> makeChildren(prefs, idsPref)).then(f -> f);
	}

	private FutureSupplier<List<Item>> makeChildren(PreferenceStore prefs, Pref<Supplier<String[]>> idsPref) {
		String[] ids = prefs.getStringArrayPref(idsPref);
		if ((ids == null) || (ids.length == 0)) return completedEmptyList();
		MediaLib lib = getLib();
		List<Item> children = new ArrayList<>(ids.length);
		AtomicBoolean update = new AtomicBoolean();
		AtomicInteger counter = new AtomicInteger();
		return forEach(id -> lib.getItem(id)
				.ifFail(err -> {
					Log.e(err, "Failed to get item: ", id);
					// (Counted below, as null.)
					return null;
				}).map(c -> {
					if (c == null) {
						Log.w("Item not found: ", ids[counter.get()]);
					} else {
						children.add(toChildItem(c));
						String newId = c.getId();
						String oldId = ids[counter.get()];
						if (!newId.equals(oldId)) {
							Log.i("Item id has been changed. Updating ", oldId, " -> ", newId);
							ids[counter.get()] = newId;
							update.set(true);
						}
					}

					counter.incrementAndGet();
					return null;
				}), ids).main().map(v -> {
			if (update.get()) prefs.applyStringArrayPref(idsPref, ids);
			return children;
		});
	}

	public FutureSupplier<Void> addItem(C item) {
		return list().map(children -> {
			beforeItemAdded(item);
			C i = toChildItem(item);
			if (children.contains(i)) return null;

			List<C> newChildren = new ArrayList<>(children.size() + 1);
			newChildren.addAll(children);
			if (addToTop()) newChildren.add(0, i);
			else newChildren.add(i);
			itemAdded(i);
			setNewChildren(newChildren);
			saveChildren(newChildren);
			return null;
		});
	}

	public FutureSupplier<Void> addItems(List<C> items) {
		return addItems(items, false);
	}

	/**
	 * @param allowDuplicates add items this container already has once more (the same item twice
	 *                        in one list of {@code items} is still added once)
	 */
	public FutureSupplier<Void> addItems(List<C> items, boolean allowDuplicates) {
		return list().map(list -> {
			List<C> newChildren = new ArrayList<>(list.size() + items.size());
			List<C> added = new ArrayList<>(items.size());

			for (C i : items) {
				beforeItemAdded(i);
				i = toChildItem(i);
				if ((!allowDuplicates && list.contains(i)) || added.contains(i)) continue;
				added.add(i);
				itemAdded(i);
			}

			if (added.isEmpty()) return null;

			// Added as one block, keeping the selection's own order within it.
			if (addToTop()) {
				newChildren.addAll(added);
				newChildren.addAll(list);
			} else {
				newChildren.addAll(list);
				newChildren.addAll(added);
			}

			setNewChildren(newChildren);
			saveChildren(newChildren);
			return null;
		});
	}

	public FutureSupplier<Void> removeItem(int idx) {
		return list().map(list -> {
			List<C> newChildren = new ArrayList<>(list);
			C removed = newChildren.remove(idx);
			setNewChildren(newChildren);
			saveChildren(newChildren);
			itemRemoved(removed);
			return null;
		});
	}

	public FutureSupplier<Void> removeItem(C item) {
		return list().map(list -> {
			List<C> newChildren = new ArrayList<>(list);
			C i = toChildItem(item);
			if (!newChildren.remove(i)) return null;

			setNewChildren(newChildren);
			saveChildren(newChildren);
			itemRemoved(i);
			return null;
		});
	}

	public FutureSupplier<Void> removeItems(List<C> items) {
		return list().map(list -> {
			List<C> newChildren = new ArrayList<>(list);
			List<C> removed = new ArrayList<>(items.size());

			for (C i : items) {
				if (newChildren.remove(i = toChildItem(i))) removed.add(i);
			}

			if (removed.isEmpty()) return null;
			setNewChildren(newChildren);
			saveChildren(newChildren);
			CollectionUtils.forEach(removed, this::itemRemoved);
			return null;
		});
	}

	/** {@code i} as passed to {@link #addItem}/{@link #addItems}, before it becomes a child. */
	protected void beforeItemAdded(C i) {
	}

	protected void itemAdded(C i) {
	}

	/**
	 * Whether {@link #addItem}/{@link #addItems} insert new entries at the top of the list (most
	 * recently added first) rather than appending them at the end.
	 */
	protected boolean addToTop() {
		return false;
	}

	@CallSuper
	protected void itemRemoved(C i) {
		getLib().removeFromCache(i);
	}

	public FutureSupplier<Void> moveItem(int fromPosition, int toPosition) {
		return list().map(list -> {
			List<C> newChildren = new ArrayList<>(list);
			CollectionUtils.move(newChildren, fromPosition, toPosition);
			setNewChildren(newChildren);
			saveChildren(newChildren);
			return null;
		});
	}

	@Override
	public boolean sortChildrenEnabled() {
		return false;
	}

	public boolean isChildItemId(String id) {
		return id.startsWith(getScheme());
	}

	public String toChildItemId(String id) {
		if (isChildItemId(id)) return id;
		SharedTextBuilder tb = SharedTextBuilder.get();
		return tb.append(getScheme()).append(':').append(id).releaseString();
	}

	private static final java.util.Set<Runnable> CONTENT_LISTENERS = new java.util.concurrent.CopyOnWriteArraySet<>();

	/**
	 * Told whenever the children of any container (Favorites, a playlist, the list of playlists) were replaced by an add or a
	 * remove, from whichever thread did it: what the Home cards listen to, so they follow every change at once.
	 */
	private static final java.util.concurrent.atomic.AtomicInteger CHANGES = new java.util.concurrent.atomic.AtomicInteger();

	/** How many times any container's children were replaced so far: a list that was read at some count is current while it still is. */
	public static int changeCount() {
		return CHANGES.get();
	}

	public static void addContentListener(Runnable l) {
		CONTENT_LISTENERS.add(l);
	}

	public static void removeContentListener(Runnable l) {
		CONTENT_LISTENERS.remove(l);
	}

	@SuppressWarnings({"rawtypes", "unchecked"})
	void setNewChildren(List<C> c) {
		super.setChildren((List) c);
		CHANGES.incrementAndGet();
		for (Runnable l : CONTENT_LISTENERS) {
			try {
				l.run();
			} catch (RuntimeException ex) {
				Log.e(ex, "Content listener failed");
			}
		}
	}

	@SuppressWarnings("unchecked")
	private C toChildItem(Item i) {
		String id = i.getId();
		if (isChildItemId(id)) return (C) i;
		if (!(i instanceof PlayableItem)) throw new IllegalArgumentException("Unsupported child: " + i);

		PlayableItem pi = (PlayableItem) i;
		return (C) pi.export(toChildItemId(pi.getOrigId()), this);
	}

	@SuppressWarnings({"rawtypes", "unchecked"})
	protected FutureSupplier<List<C>> list() {
		return (FutureSupplier) getUnsortedChildren().main();
	}
}
