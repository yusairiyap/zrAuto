package me.aap.fermata.ui.home.widget;

import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.List;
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
import me.aap.fermata.ui.home.HomeUi;
import me.aap.fermata.ui.home.HomeWidgetType;
import me.aap.fermata.ui.home.HomeWidgetView;
import me.aap.fermata.ui.view.ArtAccent;
import me.aap.fermata.ui.view.MediaItemMenuHandler;
import me.aap.fermata.util.NetworkState;
import me.aap.fermata.ytdl.YtDownloads;

/**
 * Songs as covers one swipes through sideways, in as many rows as the card has room for, or as a list: what New releases, Radio
 * and Recently played have in common. The subclasses say what is in it.
 */
abstract class SongsWidget extends HomeWidgetView {
	private static final int LOOK_COVERS = 0;

	/**
	 * One cover: a song's picture ({@code song}), or {@code icon} on {@code color} where there is none. {@code radio}: marked as a
	 * station rather than a song.
	 */
	protected record Tile(@NonNull String key, CharSequence title, @Nullable CharSequence sub, @Nullable Song song,
												@DrawableRes int icon, int color, boolean radio, Runnable click, @Nullable Runnable menu) {
		boolean sameAs(Tile t) {
			return key.equals(t.key) && title.toString().contentEquals(t.title) && String.valueOf(sub).equals(String.valueOf(t.sub));
		}
	}

	private final TileAdapter adapter = new TileAdapter();
	private RecyclerView list;
	private GridLayoutManager glm;
	private TextView message;
	private View busy;
	private int coverPx;
	private boolean covers = true;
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
		LinearLayout head = header(null);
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
		column.addView(list, lp);

		message = text(ROLE_SECONDARY, 13, false);
		message.setGravity(Gravity.CENTER);
		message.setVisibility(GONE);
		column.addView(message, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
		content.addView(column, new FrameLayout.LayoutParams(-1, -1));

		busy = spinner(28);
		busy.setVisibility(GONE);
		FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(px(28), px(28), Gravity.CENTER);
		blp.topMargin = px(18);
		content.addView(busy, blp);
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
		act().getMediaServiceBinder().removeBroadcastListener(itemListener);
		ArtAccent.removeListener(accentChanged);
	}

	@Override
	protected void onStyleChanged() {
		if (list != null) list.setAdapter(adapter);
	}

	/** Fits the covers to the card: as many rows as there is room for, each as large as that leaves. */
	private void layOut() {
		if (list == null) return;
		boolean c = optInt("look", LOOK_COVERS) == LOOK_COVERS;
		int spans;
		int size;
		if (c) {
			int names = optBool("names", true) ? px(40) : px(8);
			int room = Math.max(px(56), heightPx() - px(28) - px(34) - px(6));
			spans = Math.max(1, room / (px(92) + names));
			size = Math.max(px(40), Math.min(px(150), room / spans - names));
		} else {
			spans = (getCellsW() >= 4) ? 2 : 1;
			size = px(40);
		}
		if ((c == covers) && (size == coverPx) && (spans == glm.getSpanCount())) return;
		boolean other = c != covers;
		covers = c;
		coverPx = size;
		glm.setSpanCount(spans);
		glm.setOrientation(c ? RecyclerView.HORIZONTAL : RecyclerView.VERTICAL);
		list.setHorizontalFadingEdgeEnabled(c);
		list.setVerticalFadingEdgeEnabled(!c);
		if (other) list.setAdapter(adapter);
		else adapter.notifyItemRangeChanged(0, adapter.getItemCount());
	}

	protected final void render() {
		if (list == null) return;
		List<Tile> l = tiles();
		boolean none = l.isEmpty();
		boolean wait = none && isLoading();
		show(list, !none);
		show(busy, wait);
		show(message, none && !wait);
		if (none && !wait) message.setText(emptyText());
		Set<String> now = LibraryWidget.playingIds(act());
		boolean same = l.size() == adapter.tiles.size();
		for (int i = 0; same && (i < l.size()); i++) same = l.get(i).sameAs(adapter.tiles.get(i));
		boolean samePlaying = now.equals(playing);
		playing = now;
		adapter.tiles = l;
		// Redrawn only when something it shows is another: the covers blinked otherwise.
		if (!same) adapter.notifyDataSetChanged();
		else if (!samePlaying) adapter.notifyItemRangeChanged(0, l.size());
	}

	private static void show(View v, boolean on) {
		int vis = on ? VISIBLE : GONE;
		if (v.getVisibility() != vis) v.setVisibility(vis);
	}

	// ---- Songs ----

	/** A tile that plays {@code songs} from {@code idx} on. */
	protected final Tile songTile(List<Song> songs, int idx, @Nullable CharSequence sub, String name) {
		Song s = songs.get(idx);
		return new Tile(s.id, s.shownTitle(), sub, s, R.drawable.music, 0, false, () -> play(songs, idx, name), () -> showMenu(s));
	}

	private void play(List<Song> songs, int idx, String name) {
		MainActivityDelegate a = act();
		Song s = songs.get(idx);
		if ((s.videoId() != null) && !NetworkState.isOnline() && !YtDownloads.get().isDownloaded(s.videoId())) {
			NetworkState.toastUnavailable();
			return;
		}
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
			return new Holder(viewType == 1);
		}

		@Override
		public int getItemViewType(int position) {
			return covers ? 1 : 0;
		}

		@Override
		public void onBindViewHolder(@NonNull Holder h, int position) {
			h.bind(tiles.get(position), position);
		}

		@Override
		public int getItemCount() {
			return tiles.size();
		}
	}

	private final class Holder extends RecyclerView.ViewHolder {
		private final boolean cover;
		private final LinearLayout box;
		private final FrameLayout frame;
		private final ImageView art;
		private final ImageView icon;
		private final ImageView badge;
		private final LinearLayout texts;
		private final TextView title;
		private final TextView sub;
		private String shown;

		Holder(boolean cover) {
			super(new FrameLayout(ctx));
			this.cover = cover;
			FrameLayout root = (FrameLayout) itemView;
			root.setLayoutParams(new RecyclerView.LayoutParams(cover ? ViewGroup.LayoutParams.WRAP_CONTENT : ViewGroup.LayoutParams.MATCH_PARENT,
					cover ? ViewGroup.LayoutParams.MATCH_PARENT : ViewGroup.LayoutParams.WRAP_CONTENT));
			box = new LinearLayout(ctx);
			box.setOrientation(cover ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
			box.setGravity(cover ? Gravity.TOP : Gravity.CENTER_VERTICAL);
			box.setPadding(px(4), px(4), px(4), px(4));
			box.setBackground(HomeUi.pressable(ripple(), 0, px(14)));
			box.setClickable(true);
			box.setFocusable(true);
			root.addView(box, new FrameLayout.LayoutParams(cover ? ViewGroup.LayoutParams.WRAP_CONTENT : ViewGroup.LayoutParams.MATCH_PARENT,
					ViewGroup.LayoutParams.WRAP_CONTENT));

			frame = new FrameLayout(ctx);
			HomeImages.round(frame, px(10));
			art = new ImageView(ctx);
			art.setScaleType(ImageView.ScaleType.CENTER_CROP);
			frame.addView(art, new FrameLayout.LayoutParams(-1, -1));
			icon = new ImageView(ctx);
			icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
			frame.addView(icon, new FrameLayout.LayoutParams(px(20), px(20), Gravity.CENTER));
			badge = new ImageView(ctx);
			badge.setImageResource(R.drawable.radio);
			badge.setImageTintList(android.content.res.ColorStateList.valueOf(0xFFFFFFFF));
			badge.setBackground(HomeUi.oval(0xB0000000));
			frame.addView(badge, new FrameLayout.LayoutParams(px(20), px(20), Gravity.BOTTOM | Gravity.END));
			box.addView(frame, new LinearLayout.LayoutParams(px(40), px(40)));

			texts = new LinearLayout(ctx);
			texts.setOrientation(LinearLayout.VERTICAL);
			title = line(ROLE_PRIMARY, cover ? 12.5f : 14, true);
			sub = line(ROLE_SECONDARY, cover ? 11 : 12, false);
			LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(cover ? px(40) : 0, ViewGroup.LayoutParams.WRAP_CONTENT, cover ? 0 : 1f);
			if (cover) tlp.topMargin = px(3);
			else tlp.setMarginStart(px(10));
			box.addView(texts, tlp);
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

		void bind(Tile t, int position) {
			int size = cover ? coverPx - px(8) : coverPx;
			size(frame, size, size);
			if (cover) size(texts, size, ViewGroup.LayoutParams.WRAP_CONTENT);
			boolean narrow = size < px(60);
			int is = Math.round(size * 0.42f);
			size(icon, is, is);
			int bs = narrow ? px(16) : px(24);
			size(badge, bs, bs);
			int bp = Math.round(bs * 0.18f);
			badge.setPadding(bp, bp, bp, bp);

			boolean names = !cover || optBool("names", true);
			show(texts, names);
			title.setText(t.title);
			show(sub, t.sub != null);
			sub.setText(t.sub);
			boolean now = !t.radio && (t.song != null) && playing.contains(t.song.id);
			title.setTextColor(now ? ArtAccent.accentOr(color(ROLE_ACCENT)) : color(ROLE_PRIMARY));
			box.setContentDescription((t.sub == null) ? t.title : t.title + ", " + t.sub);

			show(badge, t.radio && (t.song != null) && (t.song.videoId() != null));
			String pic = (t.song == null) ? "icon:" + t.icon + ':' + t.color : t.song.id;
			if (!pic.equals(shown)) {
				shown = pic;
				Video v = (t.song == null) ? null : t.song.video();
				boolean plain = t.song == null;
				show(icon, plain);
				if (plain) {
					HomeImages.loadUri(act(), art, null);
					icon.setImageResource(t.icon);
					icon.setImageTintList(android.content.res.ColorStateList.valueOf(0xFFFFFFFF));
					GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
							new int[]{HomeUi.mix(t.color, 0xFFFFFFFF, 0.12f), HomeUi.mix(t.color, 0xFF000000, 0.35f)});
					frame.setBackground(g);
				} else {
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
			}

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

		private void size(View v, int w, int h) {
			ViewGroup.LayoutParams lp = v.getLayoutParams();
			if ((lp.width == w) && (lp.height == h)) return;
			lp.width = w;
			lp.height = h;
			v.setLayoutParams(lp);
		}
	}
}
