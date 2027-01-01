package me.aap.fermata.ui.view;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

import android.graphics.Bitmap;
import android.util.LruCache;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiFunction;
import java.util.function.Consumer;

import me.aap.fermata.FermataApplication;
import me.aap.fermata.R;
import me.aap.fermata.spotify.SpotifyArt;
import me.aap.fermata.spotify.SpotifyImportModel.Track;
import me.aap.fermata.ui.activity.MainActivityDelegate;

/**
 * Which songs of a Spotify sync to have: before a sync the user started adds them, or after an automatic one did. A list of
 * covers with ticks, in sections whose own tick takes all of them at once, and one button that says what it will do.
 */
public final class SyncPickCard extends ModalCard {
	private static final int ROW_DP = 64;
	private static final int SECTION_DP = 44;
	private static final int BUTTON_DP = 52;
	@Nullable
	private static SyncPickCard open;

	/** One song. */
	public static final class Song {
		public final Track track;
		/** What the caller knows it by. */
		public final Object what;
		/** Shown where the track's cover isn't known; may be null. */
		@Nullable
		final String thumbnail;
		public boolean on;

		public Song(Track track, Object what, @Nullable String thumbnail, boolean on) {
			this.track = track;
			this.what = what;
			this.thumbnail = thumbnail;
			this.on = on;
		}
	}

	public record Section(@DrawableRes int icon, CharSequence title, List<Song> songs) {
		boolean allOn() {
			for (Song s : songs) if (!s.on) return false;
			return true;
		}
	}

	private final List<Section> sections;
	/** {@link Section}s and {@link Song}s, as they are listed. */
	private final List<Object> rows = new ArrayList<>();
	private final BiFunction<Integer, Integer, CharSequence> label;
	private final Runnable onClosed;
	private final LruCache<String, Bitmap> images = new LruCache<>(60);
	private final Adapter adapter = new Adapter();
	private TextView done;

	private SyncPickCard(MainActivityDelegate a, ViewGroup host, List<Section> sections,
											 BiFunction<Integer, Integer, CharSequence> label, Runnable onClosed) {
		super(a, host);
		this.sections = sections;
		this.label = label;
		this.onClosed = onClosed;
		for (Section s : sections) {
			rows.add(s);
			rows.addAll(s.songs());
		}
	}

	/**
	 * @param label    the button's text, for this many ticked of that many
	 * @param onDone   the button was pressed: the songs' {@link Song#on} says which
	 * @param onClosed closed without it
	 * @return whether there is a screen to show it on; nothing is called if not
	 */
	public static boolean show(MainActivityDelegate a, CharSequence title, @Nullable CharSequence sub, List<Section> sections,
														 BiFunction<Integer, Integer, CharSequence> label, Consumer<List<Section>> onDone, Runnable onClosed) {
		ViewGroup host = a.findViewById(R.id.main_activity);
		if ((host == null) || (host.getWidth() == 0)) return false;
		dismissOpen();
		SyncPickCard p = new SyncPickCard(a, host, sections, label, onClosed);
		open = p;
		p.build(title, sub, onDone);
		return true;
	}

	/** Closes the card if it is open (for the back button); returns whether it was. */
	public static boolean dismissOpen() {
		SyncPickCard p = open;
		if ((p == null) || !p.isShown()) return false;
		p.close();
		return true;
	}

	@Override
	void onClosed() {
		if (open == this) open = null;
		onClosed.run();
	}

	private void build(CharSequence title, @Nullable CharSequence sub, Consumer<List<Section>> onDone) {
		LinearLayout root = new LinearLayout(ctx);
		root.setOrientation(LinearLayout.VERTICAL);
		root.setPadding(c.dp(16), c.dp(14), c.dp(16), c.dp(16));
		View head = header(R.drawable.playlist_import, title, sub);
		root.addView(head, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));

		RecyclerView list = new RecyclerView(ctx);
		list.setLayoutManager(new LinearLayoutManager(ctx));
		list.setVerticalScrollBarEnabled(false);
		list.setOverScrollMode(View.OVER_SCROLL_NEVER);
		list.setItemAnimator(null);
		list.setAdapter(adapter);
		LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f);
		lp.setMargins(0, c.dp(8), 0, c.dp(12));
		root.addView(list, lp);

		done = mainButton();
		done.setOnClickListener(v -> {
			if (!isShown()) return;
			if (open == this) open = null;
			dismiss();
			onDone.accept(sections);
		});
		root.addView(done, new LinearLayout.LayoutParams(MATCH_PARENT, c.dp(BUTTON_DP)));

		int h = heightOf(head, room(OverlayCard.MAX_WIDTH_DP)[0] - c.dp(32)) + c.dp(14 + 16 + 8 + 12 + BUTTON_DP);
		for (Object r : rows) h += c.dp((r instanceof Section) ? SECTION_DP : ROW_DP);
		update();
		open(root, OverlayCard.MAX_WIDTH_DP, h);
	}

	private void update() {
		int on = 0;
		int all = 0;
		for (Section s : sections) {
			for (Song g : s.songs()) {
				all++;
				if (g.on) on++;
			}
		}
		done.setText(label.apply(on, all));
	}

	private void onTap(Object row) {
		if (row instanceof Song s) {
			s.on = !s.on;
		} else if (row instanceof Section s) {
			boolean on = !s.allOn();
			for (Song g : s.songs()) g.on = on;
		}
		update();
		adapter.notifyItemRangeChanged(0, rows.size(), row);
	}

	private final class Adapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
		@Override
		public int getItemCount() {
			return rows.size();
		}

		@Override
		public int getItemViewType(int position) {
			return (rows.get(position) instanceof Section) ? 0 : 1;
		}

		@NonNull
		@Override
		public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int type) {
			return (type == 0) ? new SectionHolder() : new SongHolder();
		}

		@Override
		public void onBindViewHolder(@NonNull RecyclerView.ViewHolder h, int position) {
			if (h instanceof SectionHolder s) s.bind((Section) rows.get(position));
			else ((SongHolder) h).bind((Song) rows.get(position));
		}
	}

	private LinearLayout row(int heightDp) {
		LinearLayout r = new LinearLayout(ctx);
		r.setOrientation(LinearLayout.HORIZONTAL);
		r.setGravity(Gravity.CENTER_VERTICAL);
		r.setClickable(true);
		r.setFocusable(true);
		r.setBackground(c.pressable(c.rounded(0, 16)));
		r.setLayoutParams(new RecyclerView.LayoutParams(MATCH_PARENT, c.dp(heightDp)));
		r.setPadding(c.dp(8), 0, c.dp(8), 0);
		return r;
	}

	private final class SectionHolder extends RecyclerView.ViewHolder {
		private final ImageView icon;
		private final TextView title;
		private final Tick tick = new Tick(24);

		SectionHolder() {
			super(row(SECTION_DP));
			LinearLayout r = (LinearLayout) itemView;
			icon = icon(R.drawable.playlist, c.accent);
			r.addView(icon, new LinearLayout.LayoutParams(c.dp(20), c.dp(20)));
			title = line("", 14, c.accent, true);
			title.setPadding(c.dp(10), 0, c.dp(8), 0);
			r.addView(title, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f));
			r.addView(tick, new LinearLayout.LayoutParams(c.dp(24), c.dp(24)));
		}

		void bind(Section s) {
			boolean on = s.allOn();
			icon.setImageResource(s.icon());
			title.setText(ctx.getString(R.string.sync_pick_section, s.title(), s.songs().size()));
			tick.set(on);
			itemView.setSelected(on);
			itemView.setOnClickListener(v -> onTap(s));
		}
	}

	private final class SongHolder extends RecyclerView.ViewHolder {
		private final ImageView cover = picture(10);
		private final TextView title;
		private final TextView artists;
		private final Tick tick = new Tick(24);

		SongHolder() {
			super(row(ROW_DP));
			LinearLayout r = (LinearLayout) itemView;
			r.addView(cover, new LinearLayout.LayoutParams(c.dp(48), c.dp(48)));
			LinearLayout texts = new LinearLayout(ctx);
			texts.setOrientation(LinearLayout.VERTICAL);
			texts.setPadding(c.dp(12), 0, c.dp(10), 0);
			title = line("", 15, c.textPrimary, true);
			artists = line("", 13, c.textSecondary, false);
			texts.addView(title);
			texts.addView(artists);
			r.addView(texts, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f));
			r.addView(tick, new LinearLayout.LayoutParams(c.dp(24), c.dp(24)));
		}

		void bind(Song s) {
			title.setText(s.track.title);
			artists.setText(s.track.artists);
			tick.set(s.on);
			float dim = s.on ? 1f : 0.5f;
			cover.setAlpha(dim);
			title.setAlpha(dim);
			artists.setAlpha(dim);
			itemView.setSelected(s.on);
			itemView.setOnClickListener(v -> onTap(s));
			if (cover.getTag() != s) load(s);
		}

		private void load(Song s) {
			cover.setTag(s);
			String key = SpotifyArt.has(s.track) ? (s.track.imageUrl + s.track.uri) : s.thumbnail;
			Bitmap known = (key == null) ? null : images.get(key);
			if (known != null) {
				setPicture(cover, known);
				return;
			}
			placeholder(cover, R.drawable.music);
			if (key == null) return;
			(SpotifyArt.has(s.track) ? SpotifyArt.load(ctx, s.track) :
					FermataApplication.get().getBitmapCache().getBitmap(ctx, s.thumbnail, false, false)).main().onSuccess(bm -> {
				if (bm == null) return;
				images.put(key, bm);
				if (cover.getTag() == s) setPicture(cover, bm);
			});
		}
	}
}
