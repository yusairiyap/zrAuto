package me.aap.fermata.ui.home.widget;

import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import me.aap.fermata.R;
import me.aap.fermata.addon.music.MusicPlayer;
import me.aap.fermata.discover.Discover;
import me.aap.fermata.discover.RadioPlayer;
import me.aap.fermata.discover.Song;
import me.aap.fermata.discover.VideoItem;
import me.aap.fermata.media.lib.MediaLib;
import me.aap.fermata.media.lib.MediaLib.PlayableItem;
import me.aap.fermata.media.service.FermataServiceUiBinder;
import me.aap.fermata.spotify.SpotifyImportModel.Video;
import me.aap.fermata.ui.activity.MainActivityDelegate;
import me.aap.fermata.ui.home.HomeHost;
import me.aap.fermata.ui.home.HomeImages;
import me.aap.fermata.ui.home.HomeOption;
import me.aap.fermata.ui.home.HomePlay;
import me.aap.fermata.ui.home.HomeSkeleton;
import me.aap.fermata.ui.home.HomeUi;
import me.aap.fermata.ui.home.HomeWidgetType;
import me.aap.fermata.ui.home.HomeWidgetView;
import me.aap.fermata.ui.home.RowArrows;
import me.aap.fermata.ui.view.ArtAccent;
import me.aap.fermata.ui.view.MediaItemMenuHandler;
import me.aap.fermata.util.NetworkState;
import me.aap.fermata.ytdl.YtDownloads;

/**
 * Songs as covers one swipes through sideways, in as many rows as the card has room for, or as a list: what New releases, Radio
 * Recently played and Most played have in common; one cell high it is a single row of them without the title. The subclasses say what is in it.
 */
abstract class SongsWidget extends HomeWidgetView {
	private static final int LOOK_COVERS = 0;

	/** One cover: of {@code song}, or of the {@code radio} station it is; {@code count}: how often it was played; {@code share}: that
	 * against the one played most, 0 to 1. */
	protected record Tile(@NonNull String key, CharSequence title, @Nullable CharSequence sub, @NonNull Song song, boolean radio,
												@Nullable String count, float share, Runnable click, @Nullable Runnable menu) {
		boolean sameAs(Tile t) {
			return key.equals(t.key) && title.toString().contentEquals(t.title) && String.valueOf(sub).equals(String.valueOf(t.sub)) &&
					Objects.equals(count, t.count) && (share == t.share);
		}
	}

	private static final int VIEW_ROW = 0;
	private static final int VIEW_COVER = 1;
	private static final int VIEW_STRIP = 2;
	/** The height of the title under a cover of the strip, dp. */
	private static final int STRIP_NAME = 19;
	/** What was tapped has this long to start playing before its cover stops saying that it will. */
	private static final long PENDING_MS = 12_000;

	private final TileAdapter adapter = new TileAdapter();
	private RecyclerView list;
	/** The list with the buttons that scroll it over its ends. */
	private RowArrows arrows;
	private GridLayoutManager glm;
	private TextView message;
	private LinearLayout head;
	private HomeSkeleton skeleton;
	private int coverPx;
	private boolean covers = true;
	/** One cell high: a row of covers with the title under them where there is the height for it ({@code stripPx} wide each, else 0). */
	private boolean strip;
	private int stripPx;
	/** The song tapped that is not heard yet. */
	@Nullable
	private String pending;
	private boolean waiting;
	private boolean dimmed;
	private final Runnable forgetPending = () -> setPending(null);
	private Set<String> playing = Set.of();
	private final Runnable changed = this::render;
	private final Runnable accentChanged = () -> adapter.notifyItemRangeChanged(0, adapter.getItemCount());
	private final FermataServiceUiBinder.Listener itemListener = new FermataServiceUiBinder.Listener() {
		@Override
		public void onPlayableChanged(PlayableItem oldItem, PlayableItem newItem) {
			// Once what listens to it too (the play history) has taken it in.
			post(changed);
		}
	};

	SongsWidget(HomeHost host, HomeWidgetType type) {
		super(host, type);
	}

	/** What to show now, in order. */
	protected abstract List<Tile> tiles();

	/** Said when there is nothing to show. */
	protected abstract CharSequence emptyText();

	/** Whether it is being looked for right now. */
	protected boolean isLoading() {
		return false;
	}

	/** Whether its songs have a bar under them, see {@link Tile#share}. */
	protected boolean hasBars() {
		return false;
	}

	/** What the cover of {@code t} says: nothing, that it is being got ready, or that it is what plays (see {@link TileGlow}). */
	protected int stateOf(Tile t) {
		return t.song.id.equals(pending) ? TileGlow.LOADING : playing.contains(t.song.id) ? TileGlow.ON : TileGlow.OFF;
	}

	/** The covers' states may be others now. */
	protected final void restate() {
		if (list == null) return;
		for (int i = 0; i < list.getChildCount(); i++) {
			if (list.getChildViewHolder(list.getChildAt(i)) instanceof Holder h) h.state(true);
		}
	}

	/** Has {@code r} told when {@link #tiles} may be others, or no more. */
	protected abstract void listen(Runnable r, boolean on);

	/** Puts more into the header row. */
	protected void addHeaderExtras(LinearLayout head) {
	}

	/** Reads what it shows again if that is due: the card has come on screen. */
	protected void freshen() {
	}

	protected final MainActivityDelegate act() {
		return host.activity();
	}

	// ---- Building ----

	@Override
	protected void onCreate(FrameLayout content) {
		LinearLayout column = new LinearLayout(ctx);
		column.setOrientation(LinearLayout.VERTICAL);
		head = header(null);
		addHeaderExtras(head);
		column.addView(head, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(34)));

		list = new RecyclerView(ctx);
		glm = new GridLayoutManager(ctx, 1, RecyclerView.HORIZONTAL, false);
		list.setLayoutManager(glm);
		list.setAdapter(adapter);
		list.setItemAnimator(null);
		list.setNestedScrollingEnabled(false);
		list.setHorizontalScrollBarEnabled(false);
		list.setVerticalScrollBarEnabled(false);
		list.setOverScrollMode(View.OVER_SCROLL_NEVER);
		list.setFadingEdgeLength(px(22));
		LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
		lp.topMargin = px(6);
		arrows = new RowArrows(ctx, list);
		column.addView(arrows, lp);
		tone();

		skeleton = new HomeSkeleton(ctx);
		skeleton.setColor(softFill());
		skeleton.setVisibility(GONE);
		LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
		slp.topMargin = px(10);
		column.addView(skeleton, slp);

		message = text(ROLE_SECONDARY, 13, false);
		message.setGravity(Gravity.CENTER);
		message.setVisibility(GONE);
		column.addView(message, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
		content.addView(column, new FrameLayout.LayoutParams(-1, -1));
	}

	@Override
	protected List<HomeOption> getOptions() {
		List<HomeOption> l = new ArrayList<>();
		l.add(HomeOption.choice("look", ctx.getString(R.string.home_opt_songs_look), LOOK_COVERS,
				ctx.getString(R.string.home_songs_covers), ctx.getString(R.string.home_songs_list)));
		l.add(HomeOption.sw("names", ctx.getString(R.string.home_opt_songs_names), true));
		l.add(HomeOption.sw("menu", ctx.getString(R.string.home_opt_row_menu), true));
		l.add(HomeOption.sw("queueOnPlay", ctx.getString(R.string.home_opt_queue_on_play), false));
		return l;
	}

	/** Covers are swiped sideways, a list up and down; only while there is more than fits. */
	@Override
	protected int gestures() {
		if (list == null) return 0;
		if (covers) return (list.canScrollHorizontally(1) || list.canScrollHorizontally(-1)) ? GESTURE_H : 0;
		return (list.canScrollVertically(1) || list.canScrollVertically(-1)) ? GESTURE_V : 0;
	}

	// ---- Life ----

	@Override
	protected void onBind() {
		layOut();
		render();
	}

	@Override
	protected void onResized(int w, int h) {
		layOut();
	}

	@Override
	protected void onSized(int w, int h) {
		layOut();
	}

	@Override
	protected void onActive() {
		listen(changed, true);
		act().getMediaServiceBinder().addBroadcastListener(itemListener);
		ArtAccent.addListener(accentChanged);
		render();
		// The app's start comes first.
		host.whenSettled(() -> {
			if (isActive()) freshen();
		});
	}

	@Override
	protected void onInactive() {
		listen(changed, false);
		pending = null;
		removeCallbacks(forgetPending);
		act().getMediaServiceBinder().removeBroadcastListener(itemListener);
		ArtAccent.removeListener(accentChanged);
	}

	@Override
	protected void onStyleChanged() {
		if (list != null) {
			list.setAdapter(adapter);
			tone();
		}
		if (skeleton != null) skeleton.setColor(softFill());
	}

	private void tone() {
		arrows.setTone(!lightText(), color(ROLE_PRIMARY));
	}

	/** Fits the covers to the card: as many rows as there is room for, each as large as that leaves. */
	private void layOut() {
		if (list == null) return;
		boolean flat = getCellsH() == 1;
		boolean c = flat || (optInt("look", LOOK_COVERS) == LOOK_COVERS);
		int wide = Math.max(px(40), widthPx() - px(28));
		int named = 0;
		int spans = 1;
		int size;
		boolean names = optBool("names", true);
		if (flat) {
			int room = heightPx() - px(28);
			names &= (room - px(STRIP_NAME)) >= px(40);
			size = Math.max(px(40), Math.min(px(150), Math.min(wide, names ? room - px(STRIP_NAME) : room)));
			// A name has a little more than a small cover's width, so that "Road trip" is not cut.
			if (names) named = Math.min(wide, Math.max(size, px(62)));
		} else if (c) {
			int under = names ? px(hasBars() ? 50 : 40) : px(8);
			int room = Math.max(px(56), heightPx() - px(28) - px(34) - px(6));
			spans = Math.max(1, room / (px(92) + under));
			size = Math.max(px(40), Math.min(Math.min(px(150), wide + px(8)), room / spans - under));
		} else {
			spans = (getCellsW() >= 4) ? 2 : 1;
			size = px(40);
		}
		show(head, !flat);
		// One cell wide has room for the sign, not for a word.
		head.getChildAt(1).setAlpha((wide < px(110)) ? 0f : 1f);
		LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) arrows.getLayoutParams();
		int top = flat ? 0 : px(6);
		if (lp.topMargin != top) {
			lp.topMargin = top;
			arrows.setLayoutParams(lp);
			LinearLayout.LayoutParams slp = (LinearLayout.LayoutParams) skeleton.getLayoutParams();
			slp.topMargin = flat ? 0 : px(10);
			skeleton.setLayoutParams(slp);
		}
		if (c) skeleton.setCovers(flat ? size : size - px(8), px(8), names);
		else skeleton.setRows(48, 40, 40, spans);
		// A single row has the names under its covers: the buttons go at the middle of the covers.
		arrows.setOn(c);
		arrows.setLift((c && (spans == 1) && names) ? px(flat ? STRIP_NAME : hasBars() ? 50 : 40) / 2 : 0);
		if ((c == covers) && (flat == strip) && (named == stripPx) && (size == coverPx) && (spans == glm.getSpanCount())) return;
		boolean other = (c != covers) || (flat != strip);
		covers = c;
		strip = flat;
		stripPx = named;
		coverPx = size;
		glm.setSpanCount(spans);
		glm.setOrientation(c ? RecyclerView.HORIZONTAL : RecyclerView.VERTICAL);
		list.setHorizontalFadingEdgeEnabled(c && (wide > px(100)));
		list.setVerticalFadingEdgeEnabled(!c);
		if (other) list.setAdapter(adapter);
		else adapter.notifyItemRangeChanged(0, adapter.getItemCount());
	}

	protected final void render() {
		if (list == null) return;
		List<Tile> l = tiles();
		boolean none = l.isEmpty();
		boolean wait = isLoading();
		show(arrows, !none);
		show(skeleton, none && wait);
		show(message, none && !wait);
		if (none && !wait) message.setText(emptyText());
		boolean came = waiting && !wait;
		if (wait != waiting) {
			waiting = wait;
			onWaiting(wait);
		}
		// Asked for again with the old ones still there: they step back until the others come. Not when the card looks by
		// itself: that can take minutes, and the covers just looked greyed out.
		boolean dim = wait && !none && isAsked();
		if (dim != dimmed) {
			dimmed = dim;
			list.animate().cancel();
			if (none || !isAttachedToWindow()) list.setAlpha(dim ? 0.45f : 1f);
			else list.animate().alpha(dim ? 0.45f : 1f).setDuration(dim ? 200 : 320).start();
		}
		Set<String> now = LibraryWidget.playingIds(act());
		boolean same = l.size() == adapter.tiles.size();
		for (int i = 0; same && (i < l.size()); i++) same = l.get(i).sameAs(adapter.tiles.get(i));
		playing = now;
		if ((pending != null) && now.contains(pending)) {
			pending = null;
			removeCallbacks(forgetPending);
		}
		adapter.tiles = l;
		// Redrawn only when something it shows is another: the covers blinked otherwise.
		if (!same) {
			adapter.notifyDataSetChanged();
			if (came && !none) riseIn();
		} else {
			restate();
		}
		checkBlank();
	}

	/** Whether the user asked for what is being looked for (the refresh button), rather than the card by itself. */
	protected boolean isAsked() {
		return false;
	}

	/** It starts or stops being looked for again. */
	protected void onWaiting(boolean on) {
	}

	/** The covers just found come up one after the other. */
	private void riseIn() {
		if (!host.animate()) return;
		list.scrollToPosition(0);
		list.post(() -> {
			for (int i = 0; i < list.getChildCount(); i++) {
				View v = list.getChildAt(i);
				v.setAlpha(0f);
				v.setTranslationY(px(14));
				v.animate().alpha(1f).translationY(0f).setStartDelay(Math.min(8, i) * 40L).setDuration(300)
						.setInterpolator(new android.view.animation.DecelerateInterpolator(1.6f)).start();
			}
		});
	}

	private void setPending(@Nullable String id) {
		removeCallbacks(forgetPending);
		pending = id;
		if (id != null) postDelayed(forgetPending, PENDING_MS);
		restate();
	}

	protected final void scrollToStart() {
		if (list != null) list.smoothScrollToPosition(0);
	}

	private static void show(View v, boolean on) {
		int vis = on ? VISIBLE : GONE;
		if (v.getVisibility() != vis) v.setVisibility(vis);
	}

	// ---- Songs ----

	/** A tile that plays {@code songs} from {@code idx} on. */
	protected final Tile songTile(List<Song> songs, int idx, @Nullable CharSequence sub, String name) {
		return songTile(songs, idx, sub, name, null, -1);
	}

	protected final Tile songTile(List<Song> songs, int idx, @Nullable CharSequence sub, String name, @Nullable String count, float share) {
		Song s = songs.get(idx);
		return new Tile(s.id, s.shownTitle(), sub, s, false, count, share, () -> play(songs, idx, name), () -> showMenu(s));
	}

	private void play(List<Song> songs, int idx, String name) {
		MainActivityDelegate a = act();
		Song s = songs.get(idx);
		if ((s.videoId() != null) && !NetworkState.isOnline() && !YtDownloads.get().isDownloaded(s.videoId())) {
			NetworkState.toastUnavailable();
			return;
		}
		if (!playing.contains(s.id)) setPending(s.id);
		if (MusicPlayer.isEnabled()) Discover.playSongs(a.getMediaSessionCallback(), songs, idx, name);
		else itemOf(s, i -> HomePlay.tapped(a, i));
		queueOnPlay();
	}

	/** Something of the card plays: the Queue it is stacked with comes to the top, if the option says so. */
	private void queueOnPlay() {
		if (MusicPlayer.isEnabled() && optBool("queueOnPlay", false)) bringStackTo("queue");
	}

	/** The same menu the song has in the library's tabs. */
	private void showMenu(Song s) {
		itemOf(s, i -> new MediaItemMenuHandler(act().getContextMenu(), i, true).onPlay(this::queueOnPlay).show());
	}

	private void itemOf(Song s, java.util.function.Consumer<PlayableItem> then) {
		MediaLib lib = act().getLib();
		Video v = s.video();
		if (v != null) {
			PlayableItem i = VideoItem.libraryItem(lib, v);
			if (i != null) then.accept(i);
			return;
		}
		lib.getItem(s.id).main().onSuccess(i -> {
			if (i instanceof PlayableItem p) then.accept(p);
		});
	}

	protected final void startRadio(Song station) {
		if (RadioPlayer.get().start(act().getMediaSessionCallback(), station)) queueOnPlay();
	}

	// ---- Drawing ----

	private final class TileAdapter extends RecyclerView.Adapter<Holder> {
		List<Tile> tiles = new ArrayList<>();

		@NonNull
		@Override
		public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
			return new Holder(viewType);
		}

		@Override
		public int getItemViewType(int position) {
			return strip ? VIEW_STRIP : covers ? VIEW_COVER : VIEW_ROW;
		}

		@Override
		public void onBindViewHolder(@NonNull Holder h, int position) {
			h.bind(tiles.get(position));
		}

		@Override
		public int getItemCount() {
			return tiles.size();
		}
	}

	private final class Holder extends RecyclerView.ViewHolder {
		/** The names are under the cover (in a strip only the title); else they are beside it. */
		private final boolean cover;
		private final boolean inStrip;
		private final LinearLayout box;
		private final FrameLayout frame;
		private final ImageView art;
		private final TileGlow glow;
		private final TextView count;
		private final LinearLayout texts;
		private final TextView title;
		private final TextView sub;
		private final LinearLayout played;
		private final ShareBar bar;
		private String shown;
		@Nullable
		private Tile tile;
		private int state;

		Holder(int type) {
			super(new FrameLayout(ctx));
			cover = type != VIEW_ROW;
			inStrip = type == VIEW_STRIP;
			FrameLayout root = (FrameLayout) itemView;
			root.setLayoutParams(new RecyclerView.LayoutParams(cover ? ViewGroup.LayoutParams.WRAP_CONTENT : ViewGroup.LayoutParams.MATCH_PARENT,
					cover ? ViewGroup.LayoutParams.MATCH_PARENT : ViewGroup.LayoutParams.WRAP_CONTENT));
			box = new LinearLayout(ctx);
			box.setOrientation(cover ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
			box.setGravity(inStrip ? Gravity.CENTER_HORIZONTAL : cover ? Gravity.TOP : Gravity.CENTER_VERTICAL);
			if (inStrip) box.setPadding(0, 0, px(8), 0);
			else box.setPadding(px(4), px(4), px(4), px(4));
			box.setBackground(HomeUi.pressable(ripple(), 0, px(14)));
			box.setClickable(true);
			box.setFocusable(true);
			root.addView(box, new FrameLayout.LayoutParams(cover ? ViewGroup.LayoutParams.WRAP_CONTENT : ViewGroup.LayoutParams.MATCH_PARENT,
					ViewGroup.LayoutParams.WRAP_CONTENT, inStrip ? Gravity.CENTER_VERTICAL : Gravity.TOP));

			int round = px(cover ? 14 : 10);
			frame = new FrameLayout(ctx);
			HomeImages.round(frame, round);
			art = new ImageView(ctx);
			art.setScaleType(ImageView.ScaleType.CENTER_CROP);
			frame.addView(art, new FrameLayout.LayoutParams(-1, -1));
			count = new TextView(ctx);
			count.setTextColor(0xFFFFFFFF);
			count.setTextSize(11);
			count.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
			count.setIncludeFontPadding(false);
			count.setGravity(Gravity.CENTER_VERTICAL);
			count.setCompoundDrawablePadding(px(3));
			count.setPadding(px(6), px(3), px(8), px(3));
			count.setBackground(HomeUi.round(0xB8101018, px(10)));
			android.graphics.drawable.Drawable pl = androidx.appcompat.content.res.AppCompatResources.getDrawable(ctx, R.drawable.play);
			if (pl != null) {
				pl = pl.mutate();
				pl.setTint(0xFFFFFFFF);
				pl.setBounds(0, 0, px(11), px(11));
				count.setCompoundDrawablesRelative(pl, null, null, null);
			}
			if (cover) {
				FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
						Gravity.BOTTOM | Gravity.START);
				clp.setMargins(px(5), 0, 0, px(5));
				clp.setMarginStart(px(5));
				frame.addView(count, clp);
			}
			glow = new TileGlow(ctx, round, dp);
			frame.addView(glow, new FrameLayout.LayoutParams(-1, -1));
			box.addView(frame, new LinearLayout.LayoutParams(px(40), px(40)));

			texts = new LinearLayout(ctx);
			texts.setOrientation(LinearLayout.VERTICAL);
			title = line(ROLE_PRIMARY, inStrip ? 12 : cover ? 12.5f : 14, true);
			if (inStrip) title.setGravity(Gravity.CENTER_HORIZONTAL);
			sub = line(ROLE_SECONDARY, cover ? 11 : 12, false);
			LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(cover ? px(40) : 0, ViewGroup.LayoutParams.WRAP_CONTENT, cover ? 0 : 1f);
			if (cover) tlp.topMargin = px(3);
			else tlp.setMarginStart(px(10));
			box.addView(texts, tlp);
			// How often it was played, against the one played most: a bar under the artist, in a list with the number at its end.
			played = new LinearLayout(ctx);
			played.setOrientation(LinearLayout.HORIZONTAL);
			played.setGravity(Gravity.CENTER_VERTICAL);
			bar = new ShareBar(ctx);
			played.addView(bar, new LinearLayout.LayoutParams(0, px(5), 1f));
			if (!cover) {
				count.setBackground(null);
				count.setPadding(px(8), 0, 0, 0);
				played.addView(count);
			}
			LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
			plp.topMargin = px(5);
			texts.addView(played, plp);
		}

		private TextView line(int role, float sp, boolean bold) {
			TextView t = text(role, sp, bold);
			t.setSingleLine(true);
			t.setIncludeFontPadding(false);
			t.setEllipsize(android.text.TextUtils.TruncateAt.END);
			LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
			if (role != ROLE_PRIMARY) lp.topMargin = px(2);
			texts.addView(t, lp);
			return t;
		}

		void bind(Tile t) {
			boolean sameTile = (tile != null) && tile.song.id.equals(t.song.id);
			tile = t;
			int size = (cover && !inStrip) ? coverPx - px(8) : coverPx;
			size(frame, size, size);
			boolean names = inStrip ? (stripPx > 0) : (!cover || optBool("names", true));
			show(texts, names);
			if (cover) size(texts, (inStrip && names) ? stripPx : size, ViewGroup.LayoutParams.WRAP_CONTENT);
			title.setText(t.title);
			show(sub, (t.sub != null) && !inStrip);
			boolean bars = hasBars() && (t.count != null) && !inStrip;
			show(played, bars);
			if (bars) bar.set(t.share, softFill(), ArtAccent.accentOr(color(ROLE_ACCENT)), !sameTile && host.animate());
			sub.setText(t.sub);
			show(count, (t.count != null) && (!inStrip || (size >= px(58))));
			count.setText(t.count);
			if (!cover) {
				count.setTextColor(color(ROLE_PRIMARY));
				count.setCompoundDrawableTintList(android.content.res.ColorStateList.valueOf(color(ROLE_SECONDARY)));
			}
			String d = (t.sub == null) ? t.title.toString() : t.title + ", " + t.sub;
			box.setContentDescription((t.count == null) ? d : d + ", " + ctx.getString(R.string.play_count, t.count));

			if (t.radio) {
				shown = null;
				frame.setBackgroundColor(softFill());
				HomeImages.loadStation(art, t.song);
			} else if (!t.song.id.equals(shown)) {
				shown = t.song.id;
				String pic = shown;
				Video v = t.song.video();
				frame.setBackgroundColor(softFill());
				// A downloaded one has its picture on the phone.
				PlayableItem own = ((v != null) && YtDownloads.get().isDownloaded(v.videoId)) ? VideoItem.libraryItem(act().getLib(), v) : null;
				if (own != null) {
					HomeImages.loadItem(act(), art, own);
				} else if (v != null) {
					HomeImages.loadUri(act(), art, v.thumbnailUrl());
				} else {
					HomeImages.loadUri(act(), art, null);
					act().getLib().getItem(t.song.id).main().onSuccess(i -> {
						if ((i != null) && pic.equals(shown)) HomeImages.loadItem(act(), art, i);
					});
				}
			}
			state(sameTile);

			box.setOnClickListener(x -> t.click.run());
			boolean menu = (t.menu != null) && optBool("menu", true);
			// Marked, so the card does not take the long press for picking itself up.
			box.setTag(R.id.home_no_grab, menu ? Boolean.TRUE : null);
			box.setOnLongClickListener(menu ? x -> {
				t.menu.run();
				return true;
			} : null);
			box.setLongClickable(menu);
		}

		void state(boolean animate) {
			if (tile == null) return;
			int s = stateOf(tile);
			int accent = ArtAccent.accentOr(color(ROLE_ACCENT));
			title.setTextColor((s == TileGlow.ON) ? accent : color(ROLE_PRIMARY));
			boolean move = animate && host.animate();
			// Heard at last: the cover answers with a small bounce.
			if (move && (s == TileGlow.ON) && (state == TileGlow.LOADING)) {
				frame.animate().cancel();
				frame.setScaleX(0.9f);
				frame.setScaleY(0.9f);
				frame.animate().scaleX(1f).scaleY(1f).setDuration(420).setInterpolator(new android.view.animation.OvershootInterpolator(2.4f)).start();
			}
			state = s;
			glow.setState(s, accent, move);
		}

		private void size(View v, int w, int h) {
			ViewGroup.LayoutParams lp = v.getLayoutParams();
			if ((lp.width == w) && (lp.height == h)) return;
			lp.width = w;
			lp.height = h;
			v.setLayoutParams(lp);
		}
	}
}
