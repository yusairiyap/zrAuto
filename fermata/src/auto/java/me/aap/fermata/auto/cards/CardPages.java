package me.aap.fermata.auto.cards;

import static android.support.v4.media.session.PlaybackStateCompat.STATE_BUFFERING;
import static android.support.v4.media.session.PlaybackStateCompat.STATE_PLAYING;
import static androidx.media.utils.MediaConstants.DESCRIPTION_EXTRAS_KEY_CONTENT_STYLE_GROUP_TITLE;
import static androidx.media.utils.MediaConstants.DESCRIPTION_EXTRAS_KEY_CONTENT_STYLE_SINGLE_ITEM;
import static androidx.media.utils.MediaConstants.DESCRIPTION_EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM;

import android.content.Context;
import android.net.Uri;
import android.os.Bundle;
import android.support.v4.media.MediaBrowserCompat.MediaItem;
import android.support.v4.media.MediaDescriptionCompat;
import android.support.v4.media.MediaMetadataCompat;
import android.support.v4.media.session.PlaybackStateCompat;

import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.car.app.model.Action;
import androidx.car.app.model.Background;
import androidx.car.app.model.Banner;
import androidx.car.app.model.BannerSection;
import androidx.car.app.model.BannerStyle;
import androidx.car.app.model.CarColor;
import androidx.car.app.model.CarIcon;
import androidx.car.app.model.CarProgressBar;
import androidx.car.app.model.CarProgressBarStyle;
import androidx.car.app.model.Chip;
import androidx.car.app.model.ChipSection;
import androidx.car.app.model.ChipStyle;
import androidx.car.app.model.CondensedItem;
import androidx.car.app.model.CondensedSection;
import androidx.car.app.model.GridItem;
import androidx.car.app.model.GridSection;
import androidx.car.app.model.Header;
import androidx.car.app.model.Row;
import androidx.car.app.model.RowSection;
import androidx.car.app.model.Section;
import androidx.car.app.model.SectionHeader;
import androidx.car.app.model.SectionedItemTemplate;
import androidx.car.app.model.Shape;
import androidx.car.app.model.SpotlightSection;
import androidx.core.graphics.drawable.IconCompat;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import me.aap.fermata.R;

/**
 * The lists of the car's media screen ({@code CarBrowser}) drawn with the templates of the Car App Library. What a car can draw
 * depends on its level: from {@link #MIN_LEVEL} rows and covers, from {@link #CARDS_LEVEL} the small cards, chips, banners and
 * the rest. A part that is newer than the car must not be sent to it.
 */
final class CardPages {
	static final int MIN_LEVEL = 8;
	static final int CARDS_LEVEL = 9;
	/** All of a page goes to the car in one piece, which has a size limit. */
	static final int PAGE_MAX = 100;
	private static final CarColor ACCENT = CarColor.createCustom(0xFF6A3FC4, 0xFFB79BFF);

	enum Look {
		CARDS(R.string.car_cards_look_cards, R.drawable.view_list),
		COVERS(R.string.car_cards_look_covers, R.drawable.view_grid),
		LARGE(R.string.car_cards_look_large, R.drawable.home_image),
		ROUND(R.string.car_cards_look_round, R.drawable.music),
		LIST(R.string.car_cards_look_list, R.drawable.queue_music);

		final int title;
		final int icon;

		Look(@StringRes int title, @DrawableRes int icon) {
			this.title = title;
			this.icon = icon;
		}
	}

	interface Listener {
		void onItem(MediaItem i);

		void onLook(Look l);

		void onPlayPause();

		void onNext();

		void onPlayer();
	}

	private final Context ctx;
	private final int level;
	private final Listener listener;

	CardPages(Context ctx, int level, Listener listener) {
		this.ctx = ctx;
		this.level = level;
		this.listener = listener;
	}

	private boolean cards() {
		return level >= CARDS_LEVEL;
	}

	/** A tab's page: its rows, each with its heading, and over them the chips to change how they look. */
	SectionedItemTemplate page(List<MediaItem> items, Look look, boolean keepScroll) {
		SectionedItemTemplate.Builder b = builder(keepScroll);
		if (cards() && !items.isEmpty()) b.addSection(chips(look));
		addSections(b, items, look);
		return b.build();
	}

	/** What is in a folder or a playlist, under a header with its first cover. */
	SectionedItemTemplate folder(CharSequence title, List<MediaItem> items) {
		SectionedItemTemplate.Builder b = builder(true);
		Header.Builder h = new Header.Builder().setTitle(title).setStartHeaderAction(Action.BACK);
		if (cards()) {
			h.setSubtitle(ctx.getResources().getQuantityString(R.plurals.music_queue_size, items.size(), items.size()));
			MediaItem song = null;
			for (MediaItem i : items) {
				if (i.isPlayable() && (i.getDescription().getSubtitle() != null)) {
					song = i;
					break;
				}
			}
			if (song != null) h.setBackground(new Background.Builder().setImage(art(song.getDescription().getIconUri())).build());
		}
		b.setHeader(h.build());
		addSections(b, items, Look.LIST);
		return b.build();
	}

	/** One of each part there is, to see how the car draws it. */
	SectionedItemTemplate samples(List<MediaItem> items, @Nullable MediaMetadataCompat meta, @Nullable PlaybackStateCompat state) {
		SectionedItemTemplate.Builder b = builder(true);
		boolean playing = isPlaying(state);
		List<MediaItem> songs = new ArrayList<>();
		for (MediaItem i : items) if (i.isPlayable()) songs.add(i);

		MediaDescriptionCompat now = (meta == null) ? null : meta.getDescription();
		if ((now != null) && (now.getTitle() != null)) {
			Banner.Builder n = new Banner.Builder().setTitle(text(now.getTitle())).setOnClickListener(listener::onPlayer)
					.setStyle(new BannerStyle.Builder().setShape(Shape.CORNER_LARGE)
							.setBackground(new Background.Builder().setColor(ACCENT).build()).build())
					.setLeadingImage(art(now.getIconUri()), Banner.IMAGE_TYPE_MEDIUM)
					.addTrailingAction(action(playing ? R.drawable.pause : R.drawable.play, listener::onPlayPause))
					.addTrailingAction(action(R.drawable.next, listener::onNext));
			if (now.getSubtitle() != null) n.setSubtitle(now.getSubtitle());
			b.addSection(new BannerSection.Builder().setTitle(str(R.string.car_cards_banner)).addItem(n.build()).build());
		}
		if (songs.size() >= 3) {
			SpotlightSection.Builder s = new SpotlightSection.Builder(art(songs.get(0).getDescription().getIconUri()));
			s.setSectionHeader(new SectionHeader.Builder(str(R.string.car_cards_spotlight)).setStartIcon(icon(R.drawable.new_releases)).build());
			for (MediaItem i : first(songs, 6)) s.addItem(card(i, null));
			b.addSection(s.build());
		}
		if (!songs.isEmpty()) {
			float at = progress(meta, state);
			CondensedSection.Builder c = new CondensedSection.Builder().setTitle(str(R.string.car_cards_progress));
			int n = 0;
			for (MediaItem i : first(songs, 4)) c.addItem(card(i, bar((n++ == 0) ? at : n * 0.2f)));
			b.addSection(c.build());
			b.addSection(grid(str(R.string.car_cards_covers_xl), first(songs, 4), GridSection.ITEM_SIZE_EXTRA_LARGE, false));
			b.addSection(grid(str(R.string.car_cards_covers_small), first(songs, 8), GridSection.ITEM_SIZE_SMALL, false));
			b.addSection(grid(str(R.string.car_cards_round), first(songs, 6), GridSection.ITEM_SIZE_MEDIUM, true));
		}
		b.addAction(new Action.Builder().setIcon(icon(playing ? R.drawable.pause : R.drawable.play)).setBackgroundColor(ACCENT)
				.setOnClickListener(listener::onPlayPause).build());
		return b.build();
	}

	private static SectionedItemTemplate.Builder builder(boolean keepScroll) {
		return new SectionedItemTemplate.Builder().setScrollStatePersistenceStrategy(keepScroll ?
				SectionedItemTemplate.SCROLL_STATE_PRESERVE_INDEX : SectionedItemTemplate.SCROLL_STATE_RESET_TO_TOP);
	}

	private void addSections(SectionedItemTemplate.Builder b, List<MediaItem> items, Look look) {
		Map<String, List<MediaItem>> groups = new LinkedHashMap<>();
		for (MediaItem i : first(items, PAGE_MAX)) {
			Bundle e = i.getDescription().getExtras();
			String g = (e == null) ? null : e.getString(DESCRIPTION_EXTRAS_KEY_CONTENT_STYLE_GROUP_TITLE);
			groups.computeIfAbsent((g == null) ? "" : g, k -> new ArrayList<>()).add(i);
		}
		if (groups.isEmpty()) {
			b.addSection(new RowSection.Builder().setNoItemsMessage(str(R.string.car_cards_empty)).build());
			return;
		}
		groups.forEach((g, l) -> b.addSection(section(g.isEmpty() ? null : g, l, look)));
	}

	private Section<?> section(@Nullable String title, List<MediaItem> l, Look look) {
		if (!cards()) {
			// No chips to choose with: as the row looks on the media screen.
			Bundle e = l.get(0).getDescription().getExtras();
			boolean covers = (look != Look.LIST) && (e != null) &&
					(e.getInt(DESCRIPTION_EXTRAS_KEY_CONTENT_STYLE_SINGLE_ITEM) == DESCRIPTION_EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM);
			return covers ? grid(title, l, GridSection.ITEM_SIZE_MEDIUM, false) : rows(title, l);
		}
		return switch (look) {
			case CARDS -> {
				CondensedSection.Builder c = new CondensedSection.Builder();
				if (title != null) c.setTitle(title);
				for (MediaItem i : l) c.addItem(card(i, null));
				yield c.build();
			}
			case COVERS -> grid(title, l, GridSection.ITEM_SIZE_MEDIUM, false);
			case LARGE -> grid(title, l, GridSection.ITEM_SIZE_LARGE, false);
			case ROUND -> grid(title, l, GridSection.ITEM_SIZE_MEDIUM, true);
			case LIST -> rows(title, l);
		};
	}

	private ChipSection chips(Look current) {
		ChipSection.Builder s = new ChipSection.Builder().setStyle(new ChipStyle.Builder().setOutlineColor(CarColor.SECONDARY).build());
		ChipStyle on = new ChipStyle.Builder().setBackgroundColor(ACCENT).build();
		for (Look l : Look.values()) {
			Chip.Builder c = new Chip.Builder().setTitle(str(l.title)).setStartIcon(icon(l.icon)).setSelected(l == current)
					.setOnClickListener(() -> listener.onLook(l));
			if (l == current) c.setStyle(on);
			s.addItem(c.build());
		}
		return s.build();
	}

	/** The small card: the cover on the left, the name beside it. */
	private CondensedItem card(MediaItem i, @Nullable CarProgressBar bar) {
		MediaDescriptionCompat d = i.getDescription();
		CondensedItem.Builder b = new CondensedItem.Builder().setTitle(text(d.getTitle()))
				.setLeadingImage(art(d.getIconUri()), CondensedItem.IMAGE_TYPE_LARGE).setOnClickListener(() -> listener.onItem(i));
		// A card takes the one or the other.
		if (bar != null) b.setProgressBar(bar);
		else if (d.getSubtitle() != null) b.setText(d.getSubtitle());
		return b.build();
	}

	private GridSection grid(@Nullable String title, List<MediaItem> l, int size, boolean round) {
		GridSection.Builder b = new GridSection.Builder().setItemSize(size)
				.setItemImageShape(round ? GridSection.ITEM_IMAGE_SHAPE_CIRCLE : GridSection.ITEM_IMAGE_SHAPE_UNSET);
		if (title != null) b.setTitle(title);
		for (MediaItem i : l) {
			MediaDescriptionCompat d = i.getDescription();
			GridItem.Builder g = new GridItem.Builder().setTitle(text(d.getTitle())).setImage(art(d.getIconUri()), GridItem.IMAGE_TYPE_LARGE)
					.setOnClickListener(() -> listener.onItem(i));
			if (d.getSubtitle() != null) g.setText(d.getSubtitle());
			b.addItem(g.build());
		}
		return b.build();
	}

	private RowSection rows(@Nullable String title, List<MediaItem> l) {
		RowSection.Builder b = new RowSection.Builder();
		if (title != null) b.setTitle(title);
		for (MediaItem i : l) {
			MediaDescriptionCompat d = i.getDescription();
			Row.Builder r = new Row.Builder().setTitle(text(d.getTitle())).setImage(art(d.getIconUri()), Row.IMAGE_TYPE_LARGE)
					.setBrowsable(i.isBrowsable()).setOnClickListener(() -> listener.onItem(i));
			if (d.getSubtitle() != null) r.addText(d.getSubtitle());
			b.addItem(r.build());
		}
		return b.build();
	}

	private static CarProgressBar bar(float at) {
		return new CarProgressBar.Builder(at).setStyle(new CarProgressBarStyle.Builder().setColor(ACCENT).build()).build();
	}

	Action action(@DrawableRes int icon, @NonNull Runnable r) {
		return new Action.Builder().setIcon(icon(icon)).setOnClickListener(r::run).build();
	}

	CarIcon icon(@DrawableRes int res) {
		return CarIcon.createTintedIcon(IconCompat.createWithResource(ctx, res));
	}

	/** A cover. The car reads it itself, and only from an address of a content provider. */
	private CarIcon art(@Nullable Uri uri) {
		if ((uri == null) || !Objects.equals(uri.getScheme(), "content")) return icon(R.drawable.music);
		return CarIcon.createOriginalIcon(IconCompat.createWithContentUri(uri));
	}

	private String str(@StringRes int res) {
		return ctx.getString(res);
	}

	/** An empty title is refused. */
	private static CharSequence text(@Nullable CharSequence s) {
		return ((s == null) || s.toString().trim().isEmpty()) ? "-" : s;
	}

	static boolean isPlaying(@Nullable PlaybackStateCompat s) {
		return (s != null) && ((s.getState() == STATE_PLAYING) || (s.getState() == STATE_BUFFERING));
	}

	private static float progress(@Nullable MediaMetadataCompat m, @Nullable PlaybackStateCompat s) {
		long dur = (m == null) ? 0 : m.getLong(MediaMetadataCompat.METADATA_KEY_DURATION);
		return ((s == null) || (dur <= 0)) ? 0 : Math.max(0, Math.min(1, (float) s.getPosition() / dur));
	}

	private static <T> List<T> first(List<T> l, int max) {
		return (l.size() <= max) ? l : l.subList(0, max);
	}
}
