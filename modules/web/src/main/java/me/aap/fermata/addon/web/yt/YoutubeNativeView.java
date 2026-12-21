package me.aap.fermata.addon.web.yt;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Handler;
import android.os.Looper;
import android.support.v4.media.session.PlaybackStateCompat;
import android.text.TextUtils;
import android.util.LruCache;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.ViewTreeObserver;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.recyclerview.widget.SimpleItemAnimator;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import me.aap.fermata.FermataApplication;
import me.aap.fermata.action.CarNav;
import me.aap.fermata.addon.web.R;
import me.aap.fermata.media.service.MediaSessionCallback;
import me.aap.fermata.ui.activity.MainActivityDelegate;
import me.aap.fermata.ui.view.YoutubeCommentsView;
import me.aap.fermata.ytbrowse.YtApi;
import me.aap.fermata.ytbrowse.YtBrowse;
import me.aap.fermata.ytbrowse.YtBrowse.Kind;
import me.aap.fermata.ytbrowse.YtBrowse.Source;
import me.aap.fermata.ytbrowse.YtItem;
import me.aap.fermata.ytbrowse.YtPage;
import me.aap.fermata.ytdl.YtDownloadMenu;
import me.aap.utils.function.BooleanConsumer;
import me.aap.utils.log.Log;

/**
 * The YouTube tab's own screens: feeds, trending, search results, channels, playlists and the page of a video, drawn by the
 * app over YouTube's page. The page stays loaded underneath and remains the player.
 * <p>
 * Screens are stacked, each keeping its list and place, so back is instant. The page of a video ({@link WatchScreen}) leaves a
 * hole where the picture goes: the web page's player is moved under it ({@link YoutubeWebView#setInlineFill}) rather than the
 * WebView being resized, which would restart the player.
 * <p>
 * Without the native YouTube setting this is only put up for a channel ("Go to channel"), and goes away with the last back.
 */
@SuppressLint("ViewConstructor")
final class YoutubeNativeView extends FrameLayout implements MediaSessionCallback.Listener,
		ViewTreeObserver.OnPreDrawListener {
	private static final int MAX_SCREENS = 12;
	private static final long ANIM_MS = 200;
	private static final long CONTROLS_MS = 3500;
	private static final long POSTER_CHECK_MS = 400;
	private static final int POSTER_CHECKS = 40;
	/** Batches asked for in a row that brought nothing new, before giving the list up as finished. */
	private static final int MAX_EMPTY_BATCHES = 3;
	/** Every column is this many spans wide: what's three to a card (Shorts) still lines up. */
	private static final int SPANS = 3;

	private static final int T_CHIPS = 0;
	private static final int T_CHANNEL = 1;
	private static final int T_TITLE = 2;
	private static final int T_CARD = 3;
	private static final int T_COMPACT = 4;
	private static final int T_SHORT = 5;
	private static final int T_CHANNEL_ROW = 6;
	private static final int T_MESSAGE = 7;
	private static final int T_SKELETON = 8;
	private static final int T_LOADING = 9;
	private static final int T_WATCH = 10;

	private static final ExecutorService executor = Executors.newFixedThreadPool(3, r -> {
		Thread t = new Thread(r, "yt-native");
		t.setDaemon(true);
		return t;
	});
	/** By size: a screen's worth of large cards, and a good many small ones. */
	private static final LruCache<String, Bitmap> images = new LruCache<>(
			(int) Math.min(48L << 20, Runtime.getRuntime().maxMemory() / 8)) {
		@Override
		protected int sizeOf(String key, Bitmap value) {
			return value.getByteCount();
		}
	};
	/** Large thumbnails that aren't there (old videos): the small one is used straight away. Main thread only. */
	private static final Set<String> noLarge = new HashSet<>();

	private final Handler handler = new Handler(Looper.getMainLooper());
	private final YoutubeFragment fragment;
	private final MainActivityDelegate activity;
	private final List<Screen> stack = new ArrayList<>();
	private final int bg;
	private final int textPrimary;
	private final int textSecondary;
	private final int surface;
	private final float density;
	private final int[] loc1 = new int[2];
	private final int[] loc2 = new int[2];

	YoutubeNativeView(Context ctx, YoutubeFragment fragment, MainActivityDelegate activity) {
		super(ctx);
		this.fragment = fragment;
		this.activity = activity;
		density = getResources().getDisplayMetrics().density;
		bg = resolveColor(ctx, android.R.attr.colorBackground, Color.BLACK) | 0xFF000000;
		boolean light = isLight(bg);
		// Against this view's own background, as in YoutubeSearchPanel: some themes remap their text colours for the bars.
		textPrimary = light ? 0xDE000000 : 0xFFFFFFFF;
		textSecondary = light ? 0x99000000 : 0xB3FFFFFF;
		surface = light ? 0x14000000 : 0x24FFFFFF;
		// Nothing gets through to the page underneath.
		setClickable(true);
		setFocusable(false);
		CarNav.markScope(this, null);
	}

	// ---------------------------------------------------------------------------------------------
	// What the fragment asks for

	/** The first screen: the user's feed, or what's trending when nobody is signed in. */
	void home() {
		if ((stack.size() == 1) && (top() instanceof FeedScreen f) && f.root) {
			f.list.smoothScrollToPosition(0);
			return;
		}
		closeAll();
		push(new FeedScreen(rootSource(), true));
	}

	/** Signed in or out, or another profile: nothing on screen is that account's any more. */
	void accountChanged() {
		YtBrowse.clearCache();
		closeAll();
		push(new FeedScreen(rootSource(), true));
	}

	void openChannel(String id, @Nullable String name) {
		if ((top() instanceof FeedScreen f) && (f.source.kind() == Kind.CHANNEL) && f.source.arg().equals(id)) return;
		push(new FeedScreen(new Source(Kind.CHANNEL, id, "videos"), false, name, null));
	}

	/** The channel {@code videoId} is from, which YouTube is asked for first. */
	void openChannelOf(String videoId, @Nullable String name) {
		push(new FeedScreen(new Source(Kind.CHANNEL, "", "videos"), false, name, videoId));
	}

	void search(String query) {
		Source src = new Source(Kind.SEARCH, query, "");
		// A new search over the results of the last one takes their place.
		if ((top() instanceof FeedScreen f) && (f.source.kind() == Kind.SEARCH)) f.show(src);
		else push(new FeedScreen(src, false));
	}

	/** The page of {@code videoId}, which is playing or about to. */
	void openWatch(String videoId, @Nullable String title, boolean starting) {
		if (top() instanceof WatchScreen w) {
			w.setVideo(videoId, title, starting);
			return;
		}
		// Back to the page of a video always leads to the one playing, so there is never more than one of them.
		stack.removeIf(s -> {
			if (!(s instanceof WatchScreen)) return false;
			s.close();
			removeView(s);
			return true;
		});
		WatchScreen w = new WatchScreen();
		push(w);
		w.setVideo(videoId, title, starting);
	}

	/** Another video plays (the queue, YouTube's next one): the page of a video follows it. */
	void playableChanged() {
		String id = fragment.getCurrentVideoId();
		if ((id != null) && (top() instanceof WatchScreen w)) w.setVideo(id, null, false);
		if ((top() instanceof FeedScreen f) && f.root) f.update();
	}

	boolean isWatchShown() {
		return top() instanceof WatchScreen;
	}

	boolean isEmpty() {
		return stack.isEmpty();
	}

	boolean canGoBack() {
		return stack.size() > 1;
	}

	/** Back to the screen before; false on the first one. */
	boolean back() {
		if (stack.size() < 2) return false;
		Screen s = stack.remove(stack.size() - 1);
		s.close();
		removeView(s);
		Screen t = top();
		t.setVisibility(VISIBLE);
		t.animate().cancel();
		t.setTranslationX(0f);
		t.setAlpha(0.3f);
		t.animate().alpha(1f).setDuration(ANIM_MS).start();
		t.shown();
		changed();
		return true;
	}

	boolean canScrollUp() {
		Screen t = top();
		// The page of a video has the picture above its list: pulling there is not a refresh.
		return (t == null) || (t instanceof WatchScreen) || t.list.canScrollVertically(-1);
	}

	void refresh(BooleanConsumer refreshing) {
		if (top() instanceof FeedScreen f) f.load(true, () -> refreshing.accept(false));
		else refreshing.accept(false);
	}

	void closeAll() {
		for (Screen s : stack) s.close();
		stack.clear();
		removeAllViews();
	}

	// ---------------------------------------------------------------------------------------------

	private static Source rootSource() {
		return Source.of(YtApi.isLoggedIn() ? Kind.HOME : Kind.TRENDING_MUSIC);
	}

	@Nullable
	private Screen top() {
		return stack.isEmpty() ? null : stack.get(stack.size() - 1);
	}

	private void push(Screen s) {
		Screen old = top();
		stack.add(s);
		// The first one stays: it's where back ends.
		if (stack.size() > MAX_SCREENS) {
			Screen dropped = stack.remove(1);
			dropped.close();
			removeView(dropped);
		}
		addView(s, new LayoutParams(MATCH_PARENT, MATCH_PARENT));
		if (old != null) {
			if (s instanceof WatchScreen) {
				// Its hole would show the old one through.
				old.setVisibility(GONE);
			} else {
				s.setAlpha(0f);
				s.setTranslationX(dp(32));
				s.animate().alpha(1f).translationX(0f).setDuration(ANIM_MS).setInterpolator(new DecelerateInterpolator())
						.withEndAction(() -> {
							if (top() != old) old.setVisibility(GONE);
						}).start();
			}
		}
		s.shown();
		changed();
	}

	private void changed() {
		fragment.nativeScreenChanged();
	}

	@Override
	protected void onAttachedToWindow() {
		super.onAttachedToWindow();
		activity.getMediaSessionCallback().addBroadcastListener(this);
		getViewTreeObserver().addOnPreDrawListener(this);
	}

	@Override
	protected void onDetachedFromWindow() {
		super.onDetachedFromWindow();
		activity.getMediaSessionCallback().removeBroadcastListener(this);
		getViewTreeObserver().removeOnPreDrawListener(this);
		handler.removeCallbacksAndMessages(null);
	}

	@Override
	public void onPlaybackStateChanged(MediaSessionCallback cb, PlaybackStateCompat state) {
		handler.post(() -> {
			if (top() instanceof WatchScreen w) w.player.update();
		});
	}

	/** Keeps the page's player under the hole, wherever the bars, a resize or a rotation put it. */
	@Override
	public boolean onPreDraw() {
		if (!isShown() || !(top() instanceof WatchScreen w)) return true;
		YoutubeWebView web = fragment.getWebView();
		// Elsewhere while the app shows it fullscreen.
		if ((web == null) || (web.getParent() != getParent()) || (web.getWidth() == 0) || (web.getHeight() == 0)) return true;
		if (w.getHoleTop() != w.askedTop) {
			handler.post(w::requestLayout);
			return true;
		}
		View hole = w.player;
		if (hole.getWidth() == 0) return true;
		hole.getLocationInWindow(loc1);
		web.getLocationInWindow(loc2);
		float ww = web.getWidth();
		float wh = web.getHeight();
		web.setInlineFill(new float[]{(loc1[0] - loc2[0]) / ww, (loc1[1] - loc2[1]) / wh, hole.getWidth() / ww,
				hole.getHeight() / wh});
		return true;
	}

	// ---------------------------------------------------------------------------------------------
	// Screens

	/** One row of a list; {@code key} tells whether it's the same one after a change, {@code data} whether it looks the same. */
	private record Row(int type, String key, Object data) {
	}

	private record Chip(String label, boolean selected, Runnable action) {
	}

	private record Message(String text, @Nullable Chip first, @Nullable Chip second) {
	}

	private interface Loader<T> {
		T load() throws Exception;
	}

	private abstract class Screen extends FrameLayout {
		final RecyclerView list;
		final Adapter adapter = new Adapter();
		final GridLayoutManager grid;
		final List<YtItem> items = new ArrayList<>();
		private final Set<String> keys = new HashSet<>();
		@Nullable
		String next;
		boolean loading;
		boolean loadingMore;
		@Nullable
		String error;
		private int emptyBatches;
		/** Moves on whenever what's being loaded isn't wanted any more. */
		int generation;

		Screen() {
			super(YoutubeNativeView.this.getContext());
			Context ctx = getContext();
			list = new RecyclerView(ctx);
			grid = new GridLayoutManager(ctx, SPANS);
			grid.setSpanSizeLookup(new GridLayoutManager.SpanSizeLookup() {
				@Override
				public int getSpanSize(int position) {
					if (position >= adapter.rows.size()) return grid.getSpanCount();
					return switch (adapter.rows.get(position).type()) {
						case T_CARD, T_COMPACT, T_CHANNEL_ROW, T_SKELETON -> SPANS;
						case T_SHORT -> 1;
						default -> grid.getSpanCount();
					};
				}
			});
			list.setLayoutManager(grid);
			list.setAdapter(adapter);
			list.setItemViewCacheSize(4);
			if (list.getItemAnimator() instanceof SimpleItemAnimator a) a.setSupportsChangeAnimations(false);
			list.addOnScrollListener(new RecyclerView.OnScrollListener() {
				@Override
				public void onScrolled(@NonNull RecyclerView rv, int dx, int dy) {
					if (dy > 0) loadMoreIfNeeded();
				}
			});
			activity.insetScrollableContent(list);
			addView(list, new LayoutParams(MATCH_PARENT, MATCH_PARENT));
		}

		abstract boolean compact();

		abstract void buildRows(List<Row> rows);

		abstract YtPage requestMore(String token) throws Exception;

		void shown() {
		}

		void close() {
			generation++;
			animate().cancel();
		}

		@Override
		protected void onSizeChanged(int w, int h, int oldw, int oldh) {
			super.onSizeChanged(w, h, oldw, oldh);
			// Not during layout: it asks for another one.
			handler.post(this::updateColumns);
		}

		void updateColumns() {
			int w = list.getWidth();
			if (w == 0) return;
			int cols = Math.max(1, Math.round(w / density / (compact() ? 460 : 340)));
			if (grid.getSpanCount() != cols * SPANS) {
				grid.setSpanCount(cols * SPANS);
				adapter.notifyDataSetChanged();
			}
			loadMoreIfNeeded();
		}

		<T> void run(Loader<T> l, java.util.function.Consumer<T> ok, Runnable failed) {
			int gen = generation;
			executor.execute(() -> {
				T r = null;
				try {
					r = l.load();
				} catch (Exception ex) {
					Log.d(ex, "Native YouTube request failed");
				}
				T res = r;
				handler.post(() -> {
					if (gen != generation) return;
					if (res != null) ok.accept(res);
					else failed.run();
				});
			});
		}

		void setItems(YtPage p) {
			items.clear();
			keys.clear();
			emptyBatches = 0;
			loadingMore = false;
			addItems(p);
		}

		private boolean addItems(YtPage p) {
			boolean added = false;
			for (YtItem i : p.items) {
				if (!keys.add(i.key())) continue;
				items.add(i);
				added = true;
			}
			next = p.next;
			return added;
		}

		void loadMoreIfNeeded() {
			String token = next;
			if ((token == null) || loading || loadingMore) return;
			if (grid.findLastVisibleItemPosition() < adapter.rows.size() - 1 - 3 * grid.getSpanCount() / SPANS - 4) return;
			loadingMore = true;
			// Not from inside a scroll or a layout.
			handler.post(this::update);
			run(() -> requestMore(token), p -> {
				loadingMore = false;
				emptyBatches = addItems(p) ? 0 : emptyBatches + 1;
				if (emptyBatches >= MAX_EMPTY_BATCHES) next = null;
				update();
				// A batch too short to fill the screen.
				list.post(this::loadMoreIfNeeded);
			}, () -> {
				loadingMore = false;
				next = null;
				update();
			});
		}

		void addItemRows(List<Row> rows) {
			boolean compact = compact();
			for (YtItem i : items) {
				int type = switch (i.type) {
					case CHANNEL -> T_CHANNEL_ROW;
					case SHORT -> T_SHORT;
					default -> compact ? T_COMPACT : T_CARD;
				};
				rows.add(new Row(type, i.key(), i));
			}
			if (loadingMore) rows.add(new Row(T_LOADING, "loading", ""));
		}

		void addSkeletons(List<Row> rows) {
			for (int i = 0; i < 8; i++) rows.add(new Row(T_SKELETON, "s" + i, compact()));
		}

		void update() {
			List<Row> rows = new ArrayList<>(items.size() + 8);
			buildRows(rows);
			adapter.setRows(rows);
		}
	}

	/** A feed, the results of a search, a channel or a playlist. */
	private final class FeedScreen extends Screen {
		final boolean root;
		Source source;
		@Nullable
		String title;
		/** The channel isn't known yet, only a video of it. */
		@Nullable
		String channelOfVideo;
		@Nullable
		private YtPage.Channel channel;
		private List<YtPage.Sort> sorts = new ArrayList<>();
		@Nullable
		private String sort;

		FeedScreen(Source source, boolean root) {
			this(source, root, null, null);
		}

		FeedScreen(Source source, boolean root, @Nullable String title, @Nullable String channelOfVideo) {
			this.source = source;
			this.root = root;
			this.title = title;
			this.channelOfVideo = channelOfVideo;
			setBackgroundColor(bg);
			load(false, null);
		}

		@Override
		boolean compact() {
			return source.kind() == Kind.SEARCH || source.kind() == Kind.PLAYLIST || source.kind() == Kind.HISTORY;
		}

		@Override
		void shown() {
			if (root) update();
		}

		void show(Source s) {
			source = s;
			sorts = new ArrayList<>();
			sort = null;
			list.scrollToPosition(0);
			load(false, null);
			updateColumns();
		}

		private boolean needsAccount() {
			Kind k = source.kind();
			return ((k == Kind.SUBSCRIPTIONS) || (k == Kind.HISTORY)) && !YtApi.isLoggedIn();
		}

		void load(boolean fresh, @Nullable Runnable done) {
			generation++;
			error = null;
			loadingMore = false;
			if (needsAccount()) {
				loading = false;
				items.clear();
				next = null;
				update();
				if (done != null) done.run();
				return;
			}
			YtPage cached = (fresh || (channelOfVideo != null)) ? null : YtBrowse.cached(source);
			if (cached != null) {
				loaded(cached);
				if (done != null) done.run();
				return;
			}
			loading = true;
			if (!fresh) {
				items.clear();
				next = null;
			}
			update();
			// Scrolled away from, or replaced, the wheel still has to stop.
			if (done != null) handler.postDelayed(done, 10_000);
			run(() -> {
				String video = channelOfVideo;
				Source s = source;
				if (video != null) {
					String id = YtBrowse.channelOf(video);
					if (id == null) return null;
					s = new Source(Kind.CHANNEL, id, s.tab());
				}
				YtPage p = YtBrowse.load(s, fresh);
				Source found = s;
				handler.post(() -> {
					if ((channelOfVideo == null) || !channelOfVideo.equals(video)) return;
					channelOfVideo = null;
					source = found;
				});
				return p;
			}, p -> {
				if (done != null) {
					handler.removeCallbacks(done);
					done.run();
				}
				if (p.items.isEmpty() && (source.kind() == Kind.HOME)) {
					// An account with its history off gets no feed.
					show(Source.of(Kind.TRENDING_MUSIC));
					return;
				}
				loaded(p);
			}, () -> {
				if (done != null) {
					handler.removeCallbacks(done);
					done.run();
				}
				loading = false;
				error = getContext().getString(R.string.yt_native_failed);
				update();
			});
		}

		private void loaded(YtPage p) {
			loading = false;
			if (p.channel != null) channel = p.channel;
			if (p.title != null) title = p.title;
			sorts = p.sorts;
			sort = null;
			setItems(p);
			update();
			list.post(this::loadMoreIfNeeded);
		}

		private void sortBy(YtPage.Sort s) {
			generation++;
			sort = s.name;
			loading = true;
			items.clear();
			next = null;
			update();
			Source src = source;
			YtPage.Channel c = channel;
			run(() -> YtBrowse.more(src, c, s.token), p -> {
				loading = false;
				setItems(p);
				update();
				list.post(this::loadMoreIfNeeded);
			}, () -> {
				loading = false;
				error = getContext().getString(R.string.yt_native_failed);
				update();
			});
		}

		@Override
		YtPage requestMore(String token) throws Exception {
			return YtBrowse.more(source, channel, token);
		}

		@Override
		void buildRows(List<Row> rows) {
			Kind k = source.kind();
			if (root) {
				rows.add(new Row(T_CHIPS, "nav", navChips()));
				if (isTrending(k)) rows.add(new Row(T_CHIPS, "trending", trendingChips()));
			} else if (k == Kind.CHANNEL) {
				YtPage.Channel c = channel;
				if (c != null) {
					rows.add(new Row(T_CHANNEL, "channel", c));
					List<Chip> tabs = new ArrayList<>();
					for (String t : YtBrowse.channelTabs(c)) {
						tabs.add(new Chip(tabName(t), t.equals(source.tab()), () -> show(new Source(Kind.CHANNEL, source.arg(), t))));
					}
					if (tabs.size() > 1) rows.add(new Row(T_CHIPS, "tabs", tabs));
				} else if (title != null) {
					rows.add(new Row(T_TITLE, "title", title));
				}
			} else if (k == Kind.SEARCH) {
				rows.add(new Row(T_TITLE, "title",
						getContext().getString(me.aap.fermata.R.string.youtube_search_results, source.arg())));
				List<Chip> l = new ArrayList<>();
				for (String f : YtBrowse.searchFilters()) {
					l.add(new Chip(f.isEmpty() ? getContext().getString(R.string.yt_native_all) : tabName(f), f.equals(source.tab()),
							() -> show(new Source(Kind.SEARCH, source.arg(), f))));
				}
				rows.add(new Row(T_CHIPS, "filters", l));
			} else if (title != null) {
				rows.add(new Row(T_TITLE, "title", title));
			}
			if (sorts.size() > 1) {
				List<Chip> l = new ArrayList<>();
				for (YtPage.Sort s : sorts) {
					l.add(new Chip(s.name, (sort == null) ? s.selected : s.name.equals(sort), () -> sortBy(s)));
				}
				rows.add(new Row(T_CHIPS, "sorts", l));
			}

			Context ctx = getContext();
			Chip web = new Chip(ctx.getString(R.string.yt_native_open_web), false, () -> fragment.showWebVersion(webUrl()));
			if (needsAccount()) {
				rows.add(new Row(T_MESSAGE, "message", new Message(ctx.getString(R.string.yt_native_sign_in),
						new Chip(ctx.getString(me.aap.fermata.R.string.youtube_sign_in), true, fragment::signInInWindow), null)));
			} else if (loading && items.isEmpty()) {
				addSkeletons(rows);
			} else if (!items.isEmpty()) {
				addItemRows(rows);
			} else if (error != null) {
				rows.add(new Row(T_MESSAGE, "message", new Message(error,
						new Chip(ctx.getString(me.aap.fermata.R.string.yt_comments_retry), true, () -> load(true, null)), web)));
			} else {
				rows.add(new Row(T_MESSAGE, "message", new Message(ctx.getString(R.string.yt_native_empty), web, null)));
			}
		}

		private List<Chip> navChips() {
			List<Chip> l = new ArrayList<>();
			Kind k = source.kind();
			String playing = fragment.getPlayingVideoId();
			if (playing != null) {
				l.add(new Chip("▶ " + getContext().getString(R.string.yt_native_now_playing), false,
						() -> openWatch(playing, null, false)));
			}
			// Without an account YouTube has nothing to put there.
			if (YtApi.isLoggedIn()) l.add(nav(R.string.yt_native_home, k == Kind.HOME, Kind.HOME));
			l.add(nav(R.string.yt_native_trending, isTrending(k), Kind.TRENDING_MUSIC));
			l.add(nav(R.string.yt_native_subscriptions, k == Kind.SUBSCRIPTIONS, Kind.SUBSCRIPTIONS));
			l.add(nav(R.string.yt_native_history, k == Kind.HISTORY, Kind.HISTORY));
			return l;
		}

		private List<Chip> trendingChips() {
			List<Chip> l = new ArrayList<>();
			Kind k = source.kind();
			l.add(nav(R.string.yt_native_music, k == Kind.TRENDING_MUSIC, Kind.TRENDING_MUSIC));
			l.add(nav(R.string.yt_native_gaming, k == Kind.TRENDING_GAMING, Kind.TRENDING_GAMING));
			l.add(nav(R.string.yt_native_movies, k == Kind.TRENDING_MOVIES, Kind.TRENDING_MOVIES));
			l.add(nav(R.string.yt_native_live, k == Kind.TRENDING_LIVE, Kind.TRENDING_LIVE));
			l.add(nav(R.string.yt_native_podcasts, k == Kind.TRENDING_PODCASTS, Kind.TRENDING_PODCASTS));
			return l;
		}

		private Chip nav(@StringRes int label, boolean selected, Kind k) {
			return new Chip(getContext().getString(label), selected, () -> show(Source.of(k)));
		}

		private String webUrl() {
			String base = YoutubeFragment.DEFAULT_URL;
			return switch (source.kind()) {
				case SUBSCRIPTIONS -> base + "/feed/subscriptions";
				case HISTORY -> base + "/feed/history";
				case SEARCH -> base + "/results?search_query=" + android.net.Uri.encode(source.arg());
				case CHANNEL -> source.arg().isEmpty() ? base : base + "/channel/" + source.arg();
				case PLAYLIST -> base + "/playlist?list=" + source.arg();
				default -> base;
			};
		}
	}

	private static boolean isTrending(Kind k) {
		return switch (k) {
			case TRENDING_MUSIC, TRENDING_GAMING, TRENDING_MOVIES, TRENDING_LIVE, TRENDING_PODCASTS -> true;
			default -> false;
		};
	}

	private String tabName(String tab) {
		int id = switch (tab) {
			case "shorts" -> R.string.yt_native_shorts;
			case "streams" -> R.string.yt_native_live;
			case "releases" -> R.string.yt_native_releases;
			case "podcasts" -> R.string.yt_native_podcasts;
			case "playlists" -> R.string.yt_native_playlists;
			case "channels" -> R.string.yt_native_channels;
			default -> R.string.yt_native_videos;
		};
		return getContext().getString(id);
	}

	/** The page of the video that plays: the picture, what it is, and what to watch next. */
	private final class WatchScreen extends Screen {
		final PlayerView player = new PlayerView(getContext());
		private final Paint paint = new Paint();
		private boolean wide;
		private int usedTop;
		/** What {@link #getHoleTop} said at the last measure: {@link #usedTop} may be less, on a very low window. */
		int askedTop;
		private String videoId = "";
		private String videoTitle = "";
		@Nullable
		private YtPage.Watch watch;
		boolean expanded;

		WatchScreen() {
			paint.setColor(bg);
			setWillNotDraw(false);
			addView(player);
		}

		@Override
		boolean compact() {
			return true;
		}

		void setVideo(String id, @Nullable String title, boolean starting) {
			if (id.equals(videoId)) return;
			generation++;
			videoId = id;
			String known = fragment.getKnownTitle(id);
			videoTitle = (title != null) ? title : (known != null) ? known : "";
			watch = null;
			expanded = false;
			error = null;
			items.clear();
			next = null;
			loadingMore = false;
			player.setVideo(id, starting);
			list.scrollToPosition(0);
			load();
		}

		private void load() {
			String id = videoId;
			YtPage.Watch w = YtBrowse.cachedWatch(id);
			if (w != null) {
				loaded(w);
				return;
			}
			loading = true;
			error = null;
			update();
			run(() -> YtBrowse.watch(id), this::loaded, () -> {
				loading = false;
				error = getContext().getString(R.string.yt_native_failed);
				update();
			});
		}

		private void loaded(YtPage.Watch w) {
			loading = false;
			watch = w;
			if (!w.title.isEmpty()) videoTitle = w.title;
			setItems(w.related);
			update();
			list.post(this::loadMoreIfNeeded);
		}

		@Override
		YtPage requestMore(String token) throws Exception {
			return YtBrowse.moreRelated(token);
		}

		@Override
		void buildRows(List<Row> rows) {
			rows.add(new Row(T_WATCH, "watch", new WatchInfo(videoId, videoTitle, watch, expanded)));
			if (loading) {
				addSkeletons(rows);
			} else if (error != null) {
				rows.add(new Row(T_MESSAGE, "message", new Message(error, new Chip(
						getContext().getString(me.aap.fermata.R.string.yt_comments_retry), true, this::load), null)));
			} else if (!items.isEmpty()) {
				rows.add(new Row(T_TITLE, "related", getContext().getString(R.string.yt_native_related)));
				addItemRows(rows);
			}
		}

		void toggleDescription() {
			expanded = !expanded;
			update();
		}

		/** Where the web page begins, below the tool bar. */
		int getHoleTop() {
			YoutubeWebView web = fragment.getWebView();
			if ((web != null) && (web.getParent() == YoutubeNativeView.this.getParent()) &&
					(web.getLayoutParams() instanceof MarginLayoutParams lp)) {
				return lp.topMargin;
			}
			return askedTop;
		}

		@Override
		protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
			int w = MeasureSpec.getSize(widthMeasureSpec);
			int h = MeasureSpec.getSize(heightMeasureSpec);
			setMeasuredDimension(w, h);
			askedTop = getHoleTop();
			usedTop = Math.min(askedTop, h / 2);
			wide = (w > h) && (w >= dp(560));
			int pw = wide ? w * 3 / 5 : w;
			int ph = Math.min(pw * 9 / 16, wide ? h - usedTop : (h - usedTop) / 2);
			player.measure(exactly(pw), exactly(Math.max(ph, 0)));
			// Beside the picture the list runs on under the tool bar like any other.
			list.measure(exactly(wide ? w - pw : w), exactly(wide ? h : Math.max(h - usedTop - ph, 0)));
		}

		@Override
		protected void onLayout(boolean changed, int l, int t, int r, int b) {
			int pw = player.getMeasuredWidth();
			int ph = player.getMeasuredHeight();
			player.layout(0, usedTop, pw, usedTop + ph);
			int x = wide ? pw : 0;
			int y = wide ? 0 : usedTop + ph;
			list.layout(x, y, x + list.getMeasuredWidth(), y + list.getMeasuredHeight());
		}

		/** The background everywhere but where the picture shows through. */
		@Override
		protected void onDraw(@NonNull Canvas c) {
			int w = getWidth();
			int h = getHeight();
			c.drawRect(0, 0, w, player.getTop(), paint);
			c.drawRect(0, player.getBottom(), w, h, paint);
			c.drawRect(player.getRight(), player.getTop(), w, player.getBottom(), paint);
		}
	}

	private static int exactly(int size) {
		return MeasureSpec.makeMeasureSpec(size, MeasureSpec.EXACTLY);
	}

	private record WatchInfo(String id, String title, @Nullable YtPage.Watch watch, boolean expanded) {
	}

	// ---------------------------------------------------------------------------------------------
	// The picture

	/** Lies over the picture: its thumbnail until it plays, and the controls a tap brings up. */
	private final class PlayerView extends FrameLayout {
		private final ImageView poster;
		private final ProgressBar progress;
		private final FrameLayout controls;
		private final ImageView playPause;
		private final Runnable hideControls = () -> setControlsShown(false);
		private final Runnable checkPoster = this::checkPoster;
		private String videoId = "";
		private int checks;

		PlayerView(Context ctx) {
			super(ctx);
			setClickable(true);
			setOnClickListener(v -> setControlsShown(controls().getVisibility() != VISIBLE));
			setContentDescription(ctx.getString(R.string.yt_native_controls));
			poster = new ImageView(ctx);
			poster.setScaleType(ImageView.ScaleType.CENTER_CROP);
			poster.setBackgroundColor(Color.BLACK);
			addView(poster, new LayoutParams(MATCH_PARENT, MATCH_PARENT));
			progress = new ProgressBar(ctx);
			progress.setIndeterminateTintList(ColorStateList.valueOf(Color.WHITE));
			addView(progress, new LayoutParams(dp(44), dp(44), Gravity.CENTER));

			controls = new FrameLayout(ctx);
			controls.setBackgroundColor(0x73000000);
			LinearLayout row = new LinearLayout(ctx);
			row.setGravity(Gravity.CENTER);
			row.addView(button(me.aap.fermata.R.drawable.prev, me.aap.fermata.R.string.youtube_alt_prev,
					v -> cb().onSkipToPrevious()), margins(56, 56, 12));
			playPause = button(me.aap.fermata.R.drawable.pause, me.aap.fermata.R.string.youtube_alt_play, v -> {
				if (cb().isPlaying()) cb().onPause();
				else cb().onPlay();
			});
			row.addView(playPause, margins(64, 64, 12));
			row.addView(button(me.aap.fermata.R.drawable.next, me.aap.fermata.R.string.youtube_alt_next,
					v -> cb().onSkipToNext()), margins(56, 56, 12));
			controls.addView(row, new LayoutParams(MATCH_PARENT, MATCH_PARENT));
			controls.addView(button(R.drawable.fullscreen, R.string.full_screen, v -> {
				setControlsShown(false);
				fragment.enterVideoFullScreen();
			}), new LayoutParams(dp(52), dp(52), Gravity.BOTTOM | Gravity.END));
			controls.setVisibility(GONE);
			addView(controls, new LayoutParams(MATCH_PARENT, MATCH_PARENT));
		}

		private FrameLayout controls() {
			return controls;
		}

		private MediaSessionCallback cb() {
			return activity.getMediaSessionCallback();
		}

		private LinearLayout.LayoutParams margins(int w, int h, int m) {
			LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(w), dp(h));
			lp.setMargins(dp(m), 0, dp(m), 0);
			return lp;
		}

		private ImageView button(@DrawableRes int icon, @StringRes int text, OnClickListener l) {
			ImageView b = icon(icon, Color.WHITE, 12);
			b.setContentDescription(getContext().getString(text));
			b.setOnClickListener(v -> {
				l.onClick(v);
				keepControls();
			});
			return b;
		}

		void setVideo(String id, boolean starting) {
			videoId = id;
			handler.removeCallbacks(checkPoster);
			boolean cover = starting || !fragment.isPageVideoReady(id, false);
			poster.setVisibility(cover ? VISIBLE : GONE);
			progress.setVisibility(cover ? VISIBLE : GONE);
			if (cover) {
				loadImage(poster, YtItem.videoThumbnail(id, true), YtItem.videoThumbnail(id, false));
				checks = 0;
				handler.postDelayed(checkPoster, POSTER_CHECK_MS);
			}
			update();
		}

		/** Takes the thumbnail down once the video plays, or after a while whatever happens: the page may have something to say. */
		private void checkPoster() {
			if (!isAttachedToWindow() || (poster.getVisibility() != VISIBLE)) return;
			if (!fragment.isPageVideoReady(videoId, true) && (++checks < POSTER_CHECKS)) {
				handler.postDelayed(checkPoster, POSTER_CHECK_MS);
				return;
			}
			poster.setVisibility(GONE);
			progress.setVisibility(GONE);
		}

		void update() {
			playPause.setImageResource(cb().isPlaying() ? me.aap.fermata.R.drawable.pause : me.aap.fermata.R.drawable.play);
		}

		private void keepControls() {
			handler.removeCallbacks(hideControls);
			if (controls.getVisibility() == VISIBLE) handler.postDelayed(hideControls, CONTROLS_MS);
		}

		private void setControlsShown(boolean show) {
			update();
			controls.setVisibility(show ? VISIBLE : GONE);
			keepControls();
		}
	}

	// ---------------------------------------------------------------------------------------------
	// Taps

	private void open(YtItem i) {
		switch (i.type) {
			case CHANNEL -> openChannel(i.id, i.title);
			case PLAYLIST -> push(new FeedScreen(new Source(Kind.PLAYLIST, i.id, ""), false, i.title, null));
			default -> fragment.playFromNative(i.id, i.title);
		}
	}

	private void menu(YtItem i) {
		if (i.isVideo()) fragment.showVideoActions(i.id, i.title, i.channelId, i.channel);
	}

	private void bindItem(View v, YtItem i) {
		v.setOnClickListener(x -> open(i));
		v.setOnLongClickListener(x -> {
			if (!i.isVideo()) return false;
			menu(i);
			return true;
		});
	}

	// ---------------------------------------------------------------------------------------------
	// Rows

	private static final class Holder extends RecyclerView.ViewHolder {
		Holder(View v) {
			super(v);
		}
	}

	private interface Bindable {
		void bind(Object data);
	}

	private final class Adapter extends RecyclerView.Adapter<Holder> {
		List<Row> rows = new ArrayList<>();

		void setRows(List<Row> n) {
			List<Row> o = rows;
			DiffUtil.DiffResult d = DiffUtil.calculateDiff(new DiffUtil.Callback() {
				@Override
				public int getOldListSize() {
					return o.size();
				}

				@Override
				public int getNewListSize() {
					return n.size();
				}

				@Override
				public boolean areItemsTheSame(int a, int b) {
					return (o.get(a).type() == n.get(b).type()) && o.get(a).key().equals(n.get(b).key());
				}

				@Override
				public boolean areContentsTheSame(int a, int b) {
					return o.get(a).data().equals(n.get(b).data());
				}
			}, false);
			rows = n;
			d.dispatchUpdatesTo(this);
		}

		@Override
		public int getItemCount() {
			return rows.size();
		}

		@Override
		public int getItemViewType(int position) {
			return rows.get(position).type();
		}

		@NonNull
		@Override
		public Holder onCreateViewHolder(@NonNull ViewGroup parent, int type) {
			View v = switch (type) {
				case T_CHIPS -> new ChipsRow();
				case T_CHANNEL -> new ChannelHeader();
				case T_TITLE -> new TitleRow();
				case T_CARD -> new CardRow();
				case T_COMPACT -> new CompactRow();
				case T_SHORT -> new ShortRow();
				case T_CHANNEL_ROW -> new ChannelRow();
				case T_MESSAGE -> new MessageRow();
				case T_SKELETON -> new SkeletonRow();
				case T_WATCH -> new WatchRow();
				default -> new LoadingRow();
			};
			v.setLayoutParams(new RecyclerView.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
			return new Holder(v);
		}

		@Override
		public void onBindViewHolder(@NonNull Holder h, int position) {
			((Bindable) h.itemView).bind(rows.get(position).data());
		}
	}

	private final class ChipsRow extends HorizontalScrollView implements Bindable {
		private final LinearLayout row;

		ChipsRow() {
			super(YoutubeNativeView.this.getContext());
			setHorizontalScrollBarEnabled(false);
			setClipToPadding(false);
			setPadding(dp(12), dp(4), dp(12), dp(4));
			row = new LinearLayout(getContext());
			addView(row);
		}

		@Override
		public void bind(Object data) {
			List<?> chips = (List<?>) data;
			// The same views where there are any: rebuilt, a chip just pressed would lose its focus and its ripple.
			while (row.getChildCount() > chips.size()) row.removeViewAt(row.getChildCount() - 1);
			while (row.getChildCount() < chips.size()) {
				LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(WRAP_CONTENT, dp(36));
				lp.setMarginEnd(dp(8));
				row.addView(chipView(), lp);
			}
			for (int i = 0; i < chips.size(); i++) bindChip((TextView) row.getChildAt(i), (Chip) chips.get(i));
		}
	}

	private TextView chipView() {
		TextView t = text(14, textPrimary, false);
		t.setGravity(Gravity.CENTER);
		t.setMinHeight(dp(36));
		t.setPadding(dp(14), 0, dp(14), 0);
		t.setSingleLine(true);
		t.setFocusable(true);
		return t;
	}

	private void bindChip(TextView t, Chip c) {
		t.setText(c.label());
		t.setTextColor(c.selected() ? bg : textPrimary);
		t.setSelected(c.selected());
		t.setBackground(ripple(c.selected() ? (textPrimary | 0xFF000000) : surface, 18));
		t.setOnClickListener(v -> c.action().run());
	}

	private final class TitleRow extends FrameLayout implements Bindable {
		private final TextView title = text(18, textPrimary, true);

		TitleRow() {
			super(YoutubeNativeView.this.getContext());
			title.setMaxLines(2);
			title.setEllipsize(TextUtils.TruncateAt.END);
			setPadding(dp(16), dp(10), dp(16), dp(6));
			addView(title);
		}

		@Override
		public void bind(Object data) {
			title.setText((String) data);
		}
	}

	private final class ChannelHeader extends LinearLayout implements Bindable {
		private final ImageView banner = image(12);
		private final ImageView avatar = image(32);
		private final TextView name = text(20, textPrimary, true);
		private final TextView meta = text(13, textSecondary, false);
		private final TextView about = text(13, textSecondary, false);

		ChannelHeader() {
			super(YoutubeNativeView.this.getContext());
			setOrientation(VERTICAL);
			setPadding(dp(16), dp(4), dp(16), dp(8));
			addView(banner, new LayoutParams(MATCH_PARENT, dp(84)));
			LinearLayout row = new LinearLayout(getContext());
			row.setGravity(Gravity.CENTER_VERTICAL);
			row.setPadding(0, dp(12), 0, 0);
			row.addView(avatar, new LayoutParams(dp(64), dp(64)));
			LinearLayout col = new LinearLayout(getContext());
			col.setOrientation(VERTICAL);
			col.setPadding(dp(14), 0, 0, 0);
			col.addView(name);
			col.addView(meta);
			row.addView(col, new LayoutParams(0, WRAP_CONTENT, 1f));
			addView(row);
			about.setPadding(0, dp(10), 0, 0);
			about.setMaxLines(2);
			about.setEllipsize(TextUtils.TruncateAt.END);
			about.setFocusable(true);
			about.setOnClickListener(v -> about.setMaxLines((about.getMaxLines() == 2) ? 40 : 2));
			addView(about);
		}

		@Override
		public void bind(Object data) {
			YtPage.Channel c = (YtPage.Channel) data;
			banner.setVisibility((c.bannerUrl == null) ? GONE : VISIBLE);
			loadImage(banner, c.bannerUrl, null);
			loadImage(avatar, c.avatarUrl, null);
			name.setText(c.name);
			setTextOrGone(meta, c.meta);
			setTextOrGone(about, c.description);
		}
	}

	/** A picture that keeps its shape, with the length (or LIVE) on it. */
	private final class Thumb extends FrameLayout {
		private final float ratio;
		private final ImageView image;
		private final TextView badge;

		Thumb(float ratio, int radius) {
			super(YoutubeNativeView.this.getContext());
			this.ratio = ratio;
			image = image(radius);
			badge = text(12, Color.WHITE, true);
			badge.setPadding(dp(5), dp(1), dp(5), dp(1));
			addView(image, new LayoutParams(MATCH_PARENT, MATCH_PARENT));
			LayoutParams lp = new LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.BOTTOM | Gravity.END);
			lp.setMargins(0, 0, dp(6), dp(6));
			addView(badge, lp);
		}

		@Override
		protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
			super.onMeasure(widthMeasureSpec, exactly(Math.round(MeasureSpec.getSize(widthMeasureSpec) * ratio)));
		}

		void bind(YtItem i, boolean large) {
			setTextOrGone(badge, i.badge);
			badge.setBackground(shape(i.live ? 0xFFCC0000 : 0xCC000000, 4));
			loadImage(image, i.thumbnailUrl(large), large ? i.thumbnailUrl(false) : null);
		}
	}

	private String subtitle(YtItem i) {
		String c = (i.channel == null) ? "" : i.channel;
		if (c.isEmpty()) return i.meta;
		return i.meta.isEmpty() ? c : c + " • " + i.meta;
	}

	private ImageView moreButton() {
		ImageView m = icon(me.aap.fermata.R.drawable.more, textSecondary, 12);
		m.setContentDescription(getContext().getString(me.aap.fermata.R.string.music_more));
		return m;
	}

	private void bindMore(ImageView more, YtItem i) {
		more.setVisibility(i.isVideo() ? VISIBLE : GONE);
		more.setOnClickListener(v -> menu(i));
	}

	private final class CardRow extends LinearLayout implements Bindable {
		private final Thumb thumb = new Thumb(9f / 16f, 12);
		private final ImageView avatar = image(18);
		private final TextView title = text(15, textPrimary, true);
		private final TextView sub = text(13, textSecondary, false);
		private final ImageView more = moreButton();

		CardRow() {
			super(YoutubeNativeView.this.getContext());
			setOrientation(VERTICAL);
			setFocusable(true);
			setBackground(ripple(0, 14));
			setPadding(dp(12), dp(8), dp(12), dp(10));
			addView(thumb, new LayoutParams(MATCH_PARENT, WRAP_CONTENT));
			LinearLayout row = new LinearLayout(getContext());
			row.setPadding(0, dp(10), 0, 0);
			LayoutParams alp = new LayoutParams(dp(36), dp(36));
			alp.setMarginEnd(dp(12));
			row.addView(avatar, alp);
			LinearLayout col = new LinearLayout(getContext());
			col.setOrientation(VERTICAL);
			title.setMaxLines(2);
			title.setEllipsize(TextUtils.TruncateAt.END);
			sub.setMaxLines(2);
			sub.setEllipsize(TextUtils.TruncateAt.END);
			col.addView(title);
			col.addView(sub);
			row.addView(col, new LayoutParams(0, WRAP_CONTENT, 1f));
			row.addView(more, new LayoutParams(dp(44), dp(44)));
			addView(row);
		}

		@Override
		public void bind(Object data) {
			YtItem i = (YtItem) data;
			thumb.bind(i, true);
			title.setText(i.title);
			setTextOrGone(sub, subtitle(i));
			avatar.setVisibility((i.avatarUrl == null) ? GONE : VISIBLE);
			loadImage(avatar, i.avatarUrl, null);
			String c = i.channelId;
			if (c == null) {
				avatar.setOnClickListener(null);
				avatar.setClickable(false);
			} else {
				avatar.setOnClickListener(v -> openChannel(c, i.channel));
			}
			bindMore(more, i);
			bindItem(this, i);
		}
	}

	private final class CompactRow extends LinearLayout implements Bindable {
		private final Thumb thumb = new Thumb(9f / 16f, 10);
		private final TextView title = text(14, textPrimary, true);
		private final TextView sub = text(12, textSecondary, false);
		private final ImageView more = moreButton();

		CompactRow() {
			super(YoutubeNativeView.this.getContext());
			setFocusable(true);
			setBackground(ripple(0, 12));
			setPadding(dp(12), dp(6), dp(4), dp(6));
			addView(thumb, new LayoutParams(dp(148), WRAP_CONTENT));
			LinearLayout col = new LinearLayout(getContext());
			col.setOrientation(VERTICAL);
			col.setPadding(dp(12), 0, 0, 0);
			title.setMaxLines(3);
			title.setEllipsize(TextUtils.TruncateAt.END);
			sub.setMaxLines(2);
			sub.setEllipsize(TextUtils.TruncateAt.END);
			col.addView(title);
			col.addView(sub);
			addView(col, new LayoutParams(0, WRAP_CONTENT, 1f));
			addView(more, new LayoutParams(dp(44), dp(44)));
		}

		@Override
		public void bind(Object data) {
			YtItem i = (YtItem) data;
			thumb.bind(i, false);
			title.setText(i.title);
			setTextOrGone(sub, subtitle(i));
			bindMore(more, i);
			bindItem(this, i);
		}
	}

	private final class ShortRow extends LinearLayout implements Bindable {
		private final Thumb thumb = new Thumb(16f / 9f, 10);
		private final TextView title = text(13, textPrimary, true);
		private final TextView sub = text(12, textSecondary, false);

		ShortRow() {
			super(YoutubeNativeView.this.getContext());
			setOrientation(VERTICAL);
			setFocusable(true);
			setBackground(ripple(0, 10));
			setPadding(dp(5), dp(5), dp(5), dp(8));
			addView(thumb, new LayoutParams(MATCH_PARENT, WRAP_CONTENT));
			title.setPadding(0, dp(6), 0, 0);
			title.setMaxLines(2);
			title.setEllipsize(TextUtils.TruncateAt.END);
			sub.setSingleLine(true);
			sub.setEllipsize(TextUtils.TruncateAt.END);
			addView(title);
			addView(sub);
		}

		@Override
		public void bind(Object data) {
			YtItem i = (YtItem) data;
			thumb.bind(i, false);
			title.setText(i.title);
			setTextOrGone(sub, i.meta);
			bindItem(this, i);
		}
	}

	private final class ChannelRow extends LinearLayout implements Bindable {
		private final ImageView avatar = image(30);
		private final TextView name = text(16, textPrimary, true);
		private final TextView meta = text(13, textSecondary, false);

		ChannelRow() {
			super(YoutubeNativeView.this.getContext());
			setGravity(Gravity.CENTER_VERTICAL);
			setFocusable(true);
			setBackground(ripple(0, 12));
			setPadding(dp(16), dp(10), dp(16), dp(10));
			addView(avatar, new LayoutParams(dp(60), dp(60)));
			LinearLayout col = new LinearLayout(getContext());
			col.setOrientation(VERTICAL);
			col.setPadding(dp(16), 0, 0, 0);
			meta.setMaxLines(2);
			col.addView(name);
			col.addView(meta);
			addView(col, new LayoutParams(0, WRAP_CONTENT, 1f));
		}

		@Override
		public void bind(Object data) {
			YtItem i = (YtItem) data;
			loadImage(avatar, (i.avatarUrl != null) ? i.avatarUrl : i.thumbnailUrl(false), null);
			name.setText(i.title);
			setTextOrGone(meta, i.meta);
			bindItem(this, i);
		}
	}

	private final class MessageRow extends LinearLayout implements Bindable {
		private final TextView message = text(15, textSecondary, false);
		private final TextView first = chipView();
		private final TextView second = chipView();

		MessageRow() {
			super(YoutubeNativeView.this.getContext());
			setOrientation(VERTICAL);
			setGravity(Gravity.CENTER_HORIZONTAL);
			setPadding(dp(32), dp(48), dp(32), dp(32));
			message.setGravity(Gravity.CENTER);
			addView(message);
			for (TextView b : new TextView[]{first, second}) {
				LayoutParams lp = new LayoutParams(WRAP_CONTENT, dp(40));
				lp.topMargin = dp(12);
				addView(b, lp);
			}
		}

		@Override
		public void bind(Object data) {
			Message m = (Message) data;
			message.setText(m.text());
			bindButton(first, m.first());
			bindButton(second, m.second());
		}

		private void bindButton(TextView b, @Nullable Chip c) {
			b.setVisibility((c == null) ? GONE : VISIBLE);
			if (c != null) bindChip(b, c);
		}
	}

	private final class LoadingRow extends FrameLayout implements Bindable {
		LoadingRow() {
			super(YoutubeNativeView.this.getContext());
			ProgressBar p = new ProgressBar(getContext());
			p.setIndeterminateTintList(ColorStateList.valueOf(textSecondary));
			LayoutParams lp = new LayoutParams(dp(32), dp(32), Gravity.CENTER);
			lp.setMargins(0, dp(16), 0, dp(16));
			addView(p, lp);
		}

		@Override
		public void bind(Object data) {
		}
	}

	/** Where a video will be, while the list loads. Still: nothing moves for a load this short. */
	private final class SkeletonRow extends LinearLayout implements Bindable {
		private final Thumb thumb = new Thumb(9f / 16f, 12);
		private final View line = new View(getContext());

		SkeletonRow() {
			super(YoutubeNativeView.this.getContext());
			setPadding(dp(12), dp(8), dp(12), dp(8));
			line.setBackground(shape(surface, 6));
			thumb.badge.setVisibility(GONE);
			addView(thumb);
			addView(line);
		}

		@Override
		public void bind(Object data) {
			boolean compact = (Boolean) data;
			setOrientation(compact ? HORIZONTAL : VERTICAL);
			thumb.setLayoutParams(new LayoutParams(compact ? dp(148) : MATCH_PARENT, WRAP_CONTENT));
			LayoutParams lp = compact ? new LayoutParams(0, dp(16), 1f) : new LayoutParams(MATCH_PARENT, dp(16));
			lp.setMargins(compact ? dp(12) : 0, compact ? dp(4) : dp(12), dp(40), compact ? 0 : dp(24));
			line.setLayoutParams(lp);
		}
	}

	private final class WatchRow extends LinearLayout implements Bindable {
		private final TextView title = text(18, textPrimary, true);
		private final TextView meta = text(13, textSecondary, false);
		private final LinearLayout channelRow = new LinearLayout(getContext());
		private final ImageView avatar = image(20);
		private final TextView channel = text(15, textPrimary, true);
		private final TextView subscribers = text(12, textSecondary, false);
		private final ChipsRow actions = new ChipsRow();
		private final TextView description = text(13, textSecondary, false);

		WatchRow() {
			super(YoutubeNativeView.this.getContext());
			setOrientation(VERTICAL);
			setPadding(0, dp(12), 0, dp(4));
			title.setPadding(dp(16), 0, dp(16), 0);
			title.setMaxLines(3);
			title.setEllipsize(TextUtils.TruncateAt.END);
			meta.setPadding(dp(16), dp(4), dp(16), 0);
			addView(title);
			addView(meta);
			channelRow.setGravity(Gravity.CENTER_VERTICAL);
			channelRow.setFocusable(true);
			channelRow.setPadding(dp(16), dp(10), dp(16), dp(10));
			channelRow.setBackground(ripple(0, 12));
			channelRow.addView(avatar, new LayoutParams(dp(40), dp(40)));
			LinearLayout col = new LinearLayout(getContext());
			col.setOrientation(VERTICAL);
			col.setPadding(dp(12), 0, 0, 0);
			col.addView(channel);
			col.addView(subscribers);
			channelRow.addView(col, new LayoutParams(0, WRAP_CONTENT, 1f));
			addView(channelRow, new LayoutParams(MATCH_PARENT, WRAP_CONTENT));
			addView(actions, new LayoutParams(MATCH_PARENT, WRAP_CONTENT));
			description.setEllipsize(TextUtils.TruncateAt.END);
			description.setFocusable(true);
			description.setBackground(ripple(surface, 12));
			description.setPadding(dp(12), dp(10), dp(12), dp(10));
			LayoutParams lp = new LayoutParams(MATCH_PARENT, WRAP_CONTENT);
			lp.setMargins(dp(12), dp(8), dp(12), dp(4));
			addView(description, lp);
		}

		@Override
		public void bind(Object data) {
			WatchInfo i = (WatchInfo) data;
			YtPage.Watch w = i.watch();
			Context ctx = getContext();
			title.setText(i.title());
			String m = "";
			if (w != null) m = (w.views.isEmpty() || w.date.isEmpty()) ? w.views + w.date : w.views + " • " + w.date;
			setTextOrGone(meta, m);

			boolean hasChannel = (w != null) && (w.channel != null);
			channelRow.setVisibility(hasChannel ? VISIBLE : GONE);
			String channelId = (w == null) ? null : w.channelId;
			String channelName = (w == null) ? null : w.channel;
			if (hasChannel) {
				channel.setText(channelName);
				setTextOrGone(subscribers, w.subscribers);
				loadImage(avatar, w.avatarUrl, null);
				channelRow.setOnClickListener(v -> {
					if (channelId != null) openChannel(channelId, channelName);
				});
			}

			List<Chip> l = new ArrayList<>();
			l.add(new Chip(ctx.getString(me.aap.fermata.R.string.yt_comments), false,
					() -> YoutubeCommentsView.show(activity, i.id(), i.title())));
			l.add(new Chip(ctx.getString(me.aap.fermata.R.string.ytdl_download), false,
					() -> YtDownloadMenu.pickAndDownload(activity, i.id(), i.title())));
			l.add(new Chip(ctx.getString(me.aap.fermata.R.string.youtube_up_next), false, fragment::toggleSearchPanel));
			l.add(new Chip(ctx.getString(me.aap.fermata.R.string.music_more), false,
					() -> fragment.showVideoActions(i.id(), i.title(), channelId, channelName)));
			actions.bind(l);

			setTextOrGone(description, (w == null) ? "" : w.description);
			description.setMaxLines(i.expanded() ? Integer.MAX_VALUE : 3);
			description.setOnClickListener(v -> {
				if (top() instanceof WatchScreen s) s.toggleDescription();
			});
		}
	}

	// ---------------------------------------------------------------------------------------------
	// Pieces

	private int dp(int v) {
		return Math.round(v * density);
	}

	private TextView text(int sp, int color, boolean bold) {
		TextView t = new TextView(getContext());
		t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
		t.setTextColor(color);
		if (bold) t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
		return t;
	}

	private static void setTextOrGone(TextView t, @Nullable String s) {
		boolean none = (s == null) || s.isEmpty();
		t.setText(none ? "" : s);
		t.setVisibility(none ? GONE : VISIBLE);
	}

	private ImageView icon(@DrawableRes int icon, int color, int padding) {
		ImageView v = new ImageView(getContext());
		v.setImageResource(icon);
		v.setImageTintList(ColorStateList.valueOf(color));
		v.setPadding(dp(padding), dp(padding), dp(padding), dp(padding));
		v.setFocusable(true);
		v.setBackground(ripple(0, 32));
		return v;
	}

	private ImageView image(int radius) {
		ImageView v = new ImageView(getContext());
		v.setScaleType(ImageView.ScaleType.CENTER_CROP);
		v.setBackgroundColor(surface);
		float r = dp(radius);
		v.setOutlineProvider(new ViewOutlineProvider() {
			@Override
			public void getOutline(View view, Outline o) {
				o.setRoundRect(0, 0, view.getWidth(), view.getHeight(), r);
			}
		});
		v.setClipToOutline(true);
		return v;
	}

	private GradientDrawable shape(int color, int radius) {
		GradientDrawable d = new GradientDrawable();
		d.setColor(color);
		d.setCornerRadius(dp(radius));
		return d;
	}

	/** Shows presses, and where the car's rotary controller is. */
	private Drawable ripple(int color, int radius) {
		return new RippleDrawable(ColorStateList.valueOf((textPrimary & 0x00FFFFFF) | 0x40000000),
				(color == 0) ? new ColorDrawable(Color.TRANSPARENT) : shape(color, radius), shape(Color.WHITE, radius));
	}

	private static void loadImage(ImageView v, @Nullable String url, @Nullable String fallback) {
		if ((fallback != null) && noLarge.contains(url)) {
			url = fallback;
			fallback = null;
		}
		Object old = v.getTag();
		v.setTag(url);
		if (url == null) {
			v.setImageDrawable(null);
			return;
		}
		Bitmap cached = images.get(url);
		if (cached != null) {
			v.setImageBitmap(cached);
			return;
		}
		if (url.equals(old) && (v.getDrawable() != null)) return;
		v.setImageDrawable(null);
		String u = url;
		String fb = fallback;
		FermataApplication.get().getBitmapCache().getBitmap(v.getContext(), u, false, false).main()
				.onCompletion((bm, err) -> {
					if (bm != null) images.put(u, bm);
					else if (fb != null) noLarge.add(u);
					if (!u.equals(v.getTag())) return;
					if (bm != null) v.setImageBitmap(bm);
					else if (fb != null) loadImage(v, fb, null);
				});
	}

	private static boolean isLight(int color) {
		return (0.299 * Color.red(color) + 0.587 * Color.green(color) + 0.114 * Color.blue(color)) > 153;
	}

	private static int resolveColor(Context ctx, int attr, int dflt) {
		TypedValue tv = new TypedValue();
		if (!ctx.getTheme().resolveAttribute(attr, tv, true)) return dflt;
		if ((tv.type >= TypedValue.TYPE_FIRST_COLOR_INT) && (tv.type <= TypedValue.TYPE_LAST_COLOR_INT)) return tv.data;
		return (tv.resourceId != 0) ? ctx.getColor(tv.resourceId) : dflt;
	}
}
