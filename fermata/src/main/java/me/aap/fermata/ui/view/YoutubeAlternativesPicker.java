package me.aap.fermata.ui.view;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;
import static me.aap.utils.async.Completed.completedVoid;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.LruCache;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.ViewTreeObserver;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.AttrRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.graphics.ColorUtils;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.recyclerview.widget.SimpleItemAnimator;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import me.aap.fermata.FermataApplication;
import me.aap.fermata.R;
import me.aap.fermata.action.Action;
import me.aap.fermata.action.CarNav;
import me.aap.fermata.addon.AddonManager;
import me.aap.fermata.addon.VideoTitleCache;
import me.aap.fermata.addon.music.MusicTrackItem;
import me.aap.fermata.media.lib.FileItem;
import me.aap.fermata.media.lib.MediaLib.BrowsableItem;
import me.aap.fermata.media.lib.MediaLib.Favorites;
import me.aap.fermata.media.lib.MediaLib.Item;
import me.aap.fermata.media.lib.MediaLib.PlayableItem;
import me.aap.fermata.media.lib.MediaLib.Playlist;
import me.aap.fermata.spotify.SpotifyArt;
import me.aap.fermata.spotify.SpotifyImportModel.Track;
import me.aap.fermata.spotify.SpotifyImportModel.Video;
import me.aap.fermata.spotify.SpotifyOriginals;
import me.aap.fermata.spotify.SpotifyPlaylistWriter;
import me.aap.fermata.spotify.YoutubeSearch;
import me.aap.fermata.ui.activity.MainActivityDelegate;
import me.aap.fermata.ui.fragment.MediaLibFragment;
import me.aap.fermata.ui.fragment.SpotifyImportFragment;
import me.aap.fermata.util.DiagnosticLog;
import me.aap.fermata.util.LogCat;
import me.aap.fermata.ytdl.YtOffline;
import me.aap.utils.async.FutureSupplier;
import me.aap.utils.log.Log;
import me.aap.utils.ui.UiUtils;

/**
 * "Find alternatives": finds other YouTube videos for a song or video, in a card in the look of the
 * playlist picker (same panel, pills and slide up), over the whole app.
 * <p>
 * A song that came from Spotify shows what it is called there ({@link SpotifyOriginals}) and is searched
 * for by that, since its video's title may be the very thing that is wrong; any other is searched for by
 * its video's title. The box holds what was searched for and takes the user's own words, with YouTube's
 * predictions as chips while typing; else the chips go back to the song's own titles. Every video can be
 * added to a playlist as well, with the playlist picker over this card.
 * <p>
 * The video the item has now is always the first row (marked Current), the search results follow.
 * Two ways in, which differ in what a row does:
 * <ul>
 *   <li>From the item's own menu: tap a row to replace the video in its Favorites or playlist (at
 *   the same position), its ▶ plays it first.</li>
 *   <li>From the Alternative video action (a floating button, the All in One card, a key), for what
 *   is playing: a tap only plays the row, its ✓ button sets it as the video of the item.</li>
 * </ul>
 * Where the item is in no Favorites or playlist (a downloaded video, a local file) there is nothing to
 * replace: a tap plays the row. Car mode (steering wheel keys) never replaces: previous / next move
 * through the rows, long next plays the highlighted one, long previous goes back to what plays.
 */
public final class YoutubeAlternativesPicker {
	private static final String YT_PREFIX = "youtube:";
	private static final int MAX_RESULTS = 15;
	private static final int MAX_SUGGESTIONS = 6;
	private static final long SUGGEST_DELAY_MS = 250;
	// What is known of the song on Spotify, see findOriginal().
	private static final int LOOKUP_NONE = 0;
	private static final int LOOKUP_RUNNING = 1;
	private static final int LOOKUP_NOT_FOUND = 2;
	private static final int LOOKUP_FAILED = 3;
	private static YoutubeAlternativesPicker open;

	private final MainActivityDelegate a;
	private final Context ctx;
	private final ViewGroup host;
	private final PlayableItem item;
	private final boolean fromMenu;
	private final boolean canReplace;
	private final boolean car;
	private final float density;
	private final int primary;
	private final int secondary;
	private final int chipFill;
	private final int ripple;
	private final int accent;
	private final int onAccent;
	private final Handler handler = new Handler(Looper.getMainLooper());
	/** Not one at a time: the next words searched for don't wait for the last ones' answer. */
	private final ExecutorService executor = Executors.newCachedThreadPool();
	private final LruCache<String, Bitmap> images = new LruCache<>(40);
	/** The current video first (when the item has one), then what the search found. */
	private final List<Video> rows = new ArrayList<>();
	@Nullable
	private Video current;
	private FrameLayout overlay;
	private FrameLayout card;
	private RecyclerView list;
	private Adapter adapter;
	private LinearLayout statusRow;
	private ProgressBar progress;
	private TextView status;
	/** The Spotify track the item came from; null if it isn't from there, or that isn't known. */
	@Nullable
	private Track original;
	private int lookup = LOOKUP_NONE;
	private View header;
	private TextView hint;
	private FrameLayout source;
	private FadedArt sourceArt;
	private LinearLayout sourceRow;
	private View sourceBadge;
	private TextView sourceTitle;
	private TextView sourceDetail;
	/** The track whose cover is on the card, or on its way there. */
	@Nullable
	private Track artOf;
	private LinearLayout field;
	private EditText input;
	private View clear;
	private LinearLayout chips;
	private HorizontalScrollView chipScroll;
	/** What the rows were searched for by. */
	private String query = "";
	/** The user typed or picked something to search for. */
	private boolean edited;
	/** The box is being filled by the picker, not typed in. */
	private boolean filling;
	private List<String> suggestions = Collections.emptyList();
	private int suggestGeneration;
	private final Runnable suggest = this::fetchSuggestions;
	private ViewTreeObserver.OnGlobalLayoutListener keyboardListener;
	/** The overlay's height when it was first laid out: a smaller one later is a resized window. */
	private int openHeight;
	private boolean keyboardUp;
	/** The controls are beside the videos rather than over them. */
	private boolean wide;
	private boolean dismissing;
	private boolean destroyed;
	private boolean searching;
	private boolean failed;
	private boolean replacing;
	private int generation;
	// The one line of controls the card shrinks to at the top while a video is previewed.
	private View fullContent;
	private LinearLayout miniContent;
	private TextView miniTitle;
	private View miniPrev;
	private View miniNext;
	private View miniSet;
	private FrameLayout.LayoutParams cardLp;
	private int fullH;
	private int fullW;
	private int miniW;
	private int centerTop;
	private int topTarget;
	private boolean mini;
	private int previewIndex = -1;
	private android.animation.ValueAnimator morph;

	private YoutubeAlternativesPicker(MainActivityDelegate a, Context ctx, ViewGroup host,
																		PlayableItem item, boolean fromMenu) {
		this.a = a;
		this.ctx = ctx;
		this.host = host;
		this.item = item;
		this.fromMenu = fromMenu;
		this.canReplace = isYoutubeInList(item);
		this.car = a.isCarActivity();
		this.density = ctx.getResources().getDisplayMetrics().density;
		this.primary = color(R.attr.musicTextPrimary);
		this.secondary = color(R.attr.musicTextSecondary);
		this.chipFill = color(R.attr.musicChipFill);
		this.ripple = color(R.attr.musicChipRipple);
		this.accent = EffectsUi.accent(ctx);
		this.onAccent = EffectsUi.onAccent(accent);
	}

	// ---------------------------------------------------------------------------------------------
	// Entry points

	/** A YouTube video in Favorites or a playlist: the items whose video can be replaced. */
	public static boolean isYoutubeInList(Item i) {
		if (!(i instanceof PlayableItem pi)) return false;
		String id = pi.getOrigId();
		if ((id == null) || !id.startsWith(YT_PREFIX)) return false;
		BrowsableItem p = pi.getParent();
		return (p instanceof Playlist) || (p instanceof Favorites);
	}

	/** Items alternatives can be searched for: YouTube videos (downloaded ones too) and local files. */
	public static boolean canSearch(Item i) {
		if (!(i instanceof PlayableItem pi)) return false;
		String id = pi.getOrigId();
		return ((id != null) && id.startsWith(YT_PREFIX)) || (pi instanceof FileItem);
	}

	/**
	 * Shows the picker over the whole app.
	 *
	 * @param fromMenu opened from the item's own menu (a tap replaces its video), else for what plays
	 */
	public static void show(@NonNull MainActivityDelegate a, @NonNull PlayableItem item,
													boolean fromMenu) {
		dismissOpen();
		ViewGroup host = a.findViewById(R.id.main_activity);
		if (host == null) {
			Log.e("No view to show the alternative videos over");
			return;
		}
		Context pc = EffectsUi.palette(a.getContext());
		YoutubeAlternativesPicker p = new YoutubeAlternativesPicker(a, pc, host, item, fromMenu);
		open = p;
		p.build();
		p.findOriginal();
		p.showSource();
		String q = p.firstQuery();
		p.fill(q);
		p.search(q);
	}

	/** The Alternative video action: for what plays now (or played last). */
	public static void showForCurrent(@NonNull MainActivityDelegate a) {
		PlayableItem pi = Action.getFavoritableItem(a);
		if ((pi == null) || !canSearch(pi)) {
			TopToast.show(R.drawable.search, R.string.youtube_alt_nothing);
			return;
		}
		// Posted: this also runs from a menu that is still closing, over the same overlay.
		new Handler(Looper.getMainLooper()).post(() -> show(a, pi, false));
	}

	/** Closes the picker if it's open (for the back button); returns whether it was. */
	public static boolean dismissOpen() {
		YoutubeAlternativesPicker p = open;
		if ((p == null) || (p.overlay == null) || (p.overlay.getParent() == null)) {
			open = null;
			return false;
		}
		p.dismiss();
		return true;
	}

	// ---------------------------------------------------------------------------------------------
	// The card

	private void build() {
		overlay = new FrameLayout(ctx);
		overlay.setClickable(true);
		overlay.setFocusable(false);
		overlay.setElevation(dp(30));
		overlay.setBackgroundColor(0x55000000);
		overlay.setOnClickListener(v -> onOutsideTap());
		// Car mode: the steering wheel moves through the rows; long previous goes back to what plays.
		CarNav.markModalScope(overlay, () -> {
			dismiss();
			a.getControlPanel().openNowPlaying();
		});
		overlay.setAlpha(0f);

		// As tall as there is room for: the card keeps its size while the results come in. It is
		// placed from the top by margin (not centered by gravity), so it can slide up to the top.
		FrameLayout.LayoutParams base = OverlayCard.params(a, host, Integer.MAX_VALUE);
		int room = host.getHeight() - base.topMargin - base.bottomMargin;
		int roomW = host.getWidth() - dp(32) - 2 * base.leftMargin;
		fullH = base.height;
		// A car screen, a phone on its side: too low for the controls over the videos, wide enough for both.
		wide = (fullH < dp(480)) && (roomW >= dp(540));
		miniW = base.width;
		fullW = wide ? Math.min(dp(840), roomW) : base.width;

		LinearLayout controls = new LinearLayout(ctx);
		controls.setOrientation(LinearLayout.VERTICAL);
		header = buildHeader();
		controls.addView(header, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
		// The song on Spotify; what it is here is in the box and on the first row.
		controls.addView(buildSource(), margins(4, 4, 4, 4));
		controls.addView(buildField(), margins(4, 6, 4, 0));
		chips = new LinearLayout(ctx);
		chips.setOrientation(LinearLayout.HORIZONTAL);
		chips.setPadding(dp(4), 0, dp(4), 0);
		chipScroll = new HorizontalScrollView(ctx);
		chipScroll.setHorizontalScrollBarEnabled(false);
		chipScroll.addView(chips, new HorizontalScrollView.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
		controls.addView(chipScroll, margins(0, 8, 0, 0));
		hint = text(ctx.getString(hintRes()), 12, secondary, false);
		hint.setPadding(dp(8), dp(8), dp(8), 0);
		controls.addView(hint, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));

		LinearLayout results = new LinearLayout(ctx);
		results.setOrientation(LinearLayout.VERTICAL);
		statusRow = new LinearLayout(ctx);
		statusRow.setOrientation(LinearLayout.HORIZONTAL);
		statusRow.setGravity(Gravity.CENTER_VERTICAL);
		statusRow.setPadding(dp(8), dp(6), dp(8), dp(6));
		progress = new ProgressBar(ctx);
		progress.setIndeterminate(true);
		statusRow.addView(progress, new LinearLayout.LayoutParams(dp(18), dp(18)));
		status = text("", 13, secondary, false);
		status.setPadding(dp(8), 0, 0, 0);
		statusRow.addView(status, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f));
		results.addView(statusRow, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));

		// The rows scroll.
		list = new RecyclerView(ctx);
		list.setLayoutManager(new LinearLayoutManager(ctx));
		list.setVerticalScrollBarEnabled(false);
		list.setOverScrollMode(View.OVER_SCROLL_NEVER);
		adapter = new Adapter();
		list.setAdapter(adapter);
		if (list.getItemAnimator() instanceof SimpleItemAnimator sia) {
			sia.setSupportsChangeAnimations(false);
		}
		// Going through the videos: the keyboard only takes their room.
		list.addOnScrollListener(new RecyclerView.OnScrollListener() {
			@Override
			public void onScrollStateChanged(@NonNull RecyclerView rv, int state) {
				if ((state == RecyclerView.SCROLL_STATE_DRAGGING) && isKeyboardUp()) hideKeyboard();
			}
		});
		results.addView(list, new LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f));

		LinearLayout root = new LinearLayout(ctx);
		root.setPadding(dp(16), dp(12), dp(16), dp(12));
		if (wide) {
			root.setOrientation(LinearLayout.HORIZONTAL);
			ScrollView sv = new ScrollView(ctx);
			sv.setVerticalScrollBarEnabled(false);
			sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
			sv.addView(controls, new ViewGroup.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
			root.addView(sv, new LinearLayout.LayoutParams(0, MATCH_PARENT, 4f));
			LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(0, MATCH_PARENT, 5f);
			rp.setMarginStart(dp(12));
			root.addView(results, rp);
		} else {
			root.setOrientation(LinearLayout.VERTICAL);
			root.addView(controls, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
			LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f);
			rp.topMargin = dp(6);
			root.addView(results, rp);
		}

		card = new FrameLayout(ctx);
		card.setClickable(true);
		GradientDrawable bg = new GradientDrawable();
		bg.setColor(color(R.attr.musicPanelFill));
		bg.setCornerRadius(dp(28));
		// Glass with the UI style's glass on menus and dialogs (MenuStyle#panel).
		card.setBackground(MenuStyle.panel(card, color(R.attr.musicPanelFill), bg.getCornerRadius()));
		card.setElevation(dp(12));
		fullContent = root;
		card.addView(root, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
		miniContent = buildMini();
		miniContent.setVisibility(View.GONE);
		card.addView(miniContent, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));

		centerTop = base.topMargin + Math.max(0, (room - fullH) / 2);
		topTarget = base.topMargin + dp(8);
		cardLp = new FrameLayout.LayoutParams(fullW, fullH, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
		cardLp.leftMargin = base.leftMargin;
		cardLp.rightMargin = base.rightMargin;
		cardLp.topMargin = centerTop;
		overlay.addView(card, cardLp);
		host.addView(overlay, new ViewGroup.LayoutParams(MATCH_PARENT, MATCH_PARENT));

		card.setTranslationY(dp(120));
		card.setAlpha(0f);
		card.animate().translationY(0f).alpha(1f).setDuration(260)
				.setInterpolator(new DecelerateInterpolator(1.6f)).start();
		overlay.animate().alpha(1f).setDuration(220).start();
		if (!car) {
			keyboardListener = this::onLayoutChanged;
			overlay.getViewTreeObserver().addOnGlobalLayoutListener(keyboardListener);
		}
		refresh();
	}

	private View buildHeader() {
		LinearLayout h = new LinearLayout(ctx);
		h.setOrientation(LinearLayout.HORIZONTAL);
		h.setGravity(Gravity.CENTER_VERTICAL);
		h.setPadding(dp(8), 0, 0, 0);
		ImageView hi = new ImageView(ctx);
		hi.setImageResource(R.drawable.search);
		hi.setImageTintList(ColorStateList.valueOf(accent));
		h.addView(hi, new LinearLayout.LayoutParams(dp(26), dp(26)));
		TextView title = text(ctx.getString(R.string.youtube_alternatives), 18, primary, true);
		title.setPadding(dp(10), 0, 0, 0);
		title.setSingleLine(true);
		title.setEllipsize(TextUtils.TruncateAt.END);
		h.addView(title, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f));
		View close = iconButton(R.drawable.close_small, 0, secondary, 22, R.string.close);
		close.setOnClickListener(v -> dismiss());
		h.addView(close, new LinearLayout.LayoutParams(dp(44), dp(44)));
		return h;
	}

	/** What the song is on Spotify: its title, length, artists and album, with the album's cover melting into the card. */
	private View buildSource() {
		source = new FrameLayout(ctx);
		source.setBackground(shape(ColorUtils.setAlphaComponent(accent, 0x1F), 20, 0, 0));
		source.setClipToOutline(true);
		sourceArt = new FadedArt(ctx);
		sourceArt.setVisibility(View.GONE);
		// As high as the words make the card, see FadedArt#onMeasure.
		source.addView(sourceArt, new FrameLayout.LayoutParams(dp(ART_DP), MATCH_PARENT, Gravity.START));
		sourceRow = new LinearLayout(ctx);
		sourceRow.setOrientation(LinearLayout.HORIZONTAL);
		sourceRow.setGravity(Gravity.CENTER_VERTICAL);
		sourceRow.setMinimumHeight(dp(76));
		source.addView(sourceRow, new FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
		FrameLayout badge = new FrameLayout(ctx);
		badge.setBackground(shape(accent, 18, 0, 0));
		ImageView note = new ImageView(ctx);
		note.setImageResource(R.drawable.music);
		note.setImageTintList(ColorStateList.valueOf(onAccent));
		badge.addView(note, new FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER));
		LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(dp(36), dp(36));
		blp.setMarginEnd(dp(12));
		sourceRow.addView(badge, blp);
		sourceBadge = badge;

		LinearLayout texts = new LinearLayout(ctx);
		texts.setOrientation(LinearLayout.VERTICAL);
		texts.addView(tag(R.string.youtube_alt_original));
		sourceTitle = text("", 15, primary, true);
		sourceTitle.setMaxLines(2);
		sourceTitle.setEllipsize(TextUtils.TruncateAt.END);
		texts.addView(sourceTitle);
		sourceDetail = text("", 12, secondary, false);
		sourceDetail.setSingleLine(true);
		sourceDetail.setEllipsize(TextUtils.TruncateAt.END);
		texts.addView(sourceDetail);
		sourceRow.addView(texts, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f));
		placeSource(false);
		return source;
	}

	/** The words beside the cover, or beside the note where there is none. */
	private void placeSource(boolean withArt) {
		sourceBadge.setVisibility(withArt ? View.GONE : View.VISIBLE);
		sourceArt.setVisibility(withArt ? View.VISIBLE : View.GONE);
		sourceRow.setPaddingRelative(dp(withArt ? ART_DP - 18 : 12), dp(10), dp(14), dp(10));
	}

	/** Shows {@code t}'s album cover on the card, once it is here; its room is there from the start. */
	private void showArt(@Nullable Track t) {
		if (t == artOf) return;
		artOf = t;
		boolean has = SpotifyArt.has(t);
		sourceArt.setImageDrawable(null);
		placeSource(has);
		if (!has) return;
		SpotifyArt.load(ctx, t).main().onCompletion((bm, err) -> {
			if (destroyed || (artOf != t)) return;
			if (bm == null) placeSource(false);
			else setArt(bm);
		});
	}

	private void setArt(Bitmap bm) {
		sourceArt.setImageBitmap(bm);
		sourceArt.setAlpha(0f);
		sourceArt.animate().alpha(1f).setDuration(420).start();
		// The card takes the cover's own colour, so the one runs into the other.
		int from = ColorUtils.setAlphaComponent(accent, 0x1F);
		boolean light = ColorUtils.calculateLuminance(primary | 0xFF000000) < 0.5;
		int to = ColorUtils.setAlphaComponent(averageColor(bm), light ? 0x48 : 0x78);
		android.animation.ValueAnimator va = android.animation.ValueAnimator.ofFloat(0f, 1f);
		va.setDuration(420);
		va.addUpdateListener(x -> source.setBackground(shape(ColorUtils.blendARGB(from, to, (float) x.getAnimatedValue()), 20, 0, 0)));
		va.start();
	}

	private static int averageColor(Bitmap bm) {
		try {
			Bitmap src = (bm.getConfig() == Bitmap.Config.HARDWARE) ? bm.copy(Bitmap.Config.ARGB_8888, false) : bm;
			int r = 0;
			int g = 0;
			int b = 0;
			int n = 12;
			for (int i = 0; i < n * n; i++) {
				int c = src.getPixel(((i % n) * 2 + 1) * src.getWidth() / (2 * n), ((i / n) * 2 + 1) * src.getHeight() / (2 * n));
				r += (c >> 16) & 0xFF;
				g += (c >> 8) & 0xFF;
				b += c & 0xFF;
			}
			n *= n;
			return 0xFF000000 | ((r / n) << 16) | ((g / n) << 8) | (b / n);
		} catch (RuntimeException ex) {
			return 0xFF808080;
		}
	}

	private static final int ART_DP = 128;

	/** A cover that fades out toward the words. */
	private static final class FadedArt extends ImageView {
		private final Paint mask = new Paint();

		FadedArt(Context ctx) {
			super(ctx);
			setScaleType(ScaleType.CENTER_CROP);
			mask.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
		}

		/** As high as it is told: it must not make the card higher than its words do. */
		@Override
		protected void onMeasure(int wSpec, int hSpec) {
			setMeasuredDimension(MeasureSpec.getSize(wSpec), (MeasureSpec.getMode(hSpec) == MeasureSpec.EXACTLY) ? MeasureSpec.getSize(hSpec) : 0);
		}

		@Override
		protected void onSizeChanged(int w, int h, int ow, int oh) {
			super.onSizeChanged(w, h, ow, oh);
			boolean rtl = getLayoutDirection() == LAYOUT_DIRECTION_RTL;
			mask.setShader(new LinearGradient(rtl ? w : 0, 0, rtl ? 0 : w, 0, new int[]{0xFF000000, 0xFF000000, 0x66000000, 0},
					new float[]{0f, 0.42f, 0.74f, 1f}, Shader.TileMode.CLAMP));
		}

		@Override
		protected void onDraw(Canvas c) {
			if (getDrawable() == null) return;
			int layer = c.saveLayer(0, 0, getWidth(), getHeight(), null);
			super.onDraw(c);
			c.drawRect(0, 0, getWidth(), getHeight(), mask);
			c.restoreToCount(layer);
		}
	}

	/** The box: what is searched for, a button that empties it and one that searches. */
	private View buildField() {
		field = new LinearLayout(ctx);
		field.setOrientation(LinearLayout.HORIZONTAL);
		field.setGravity(Gravity.CENTER_VERTICAL);
		field.setBackground(shape(chipFill, 23, 0, 0));
		// On Android Auto this is the car's own text field: a tap on it brings the car's keyboard up.
		input = a.createEditText(ctx);
		input.setHint(R.string.youtube_alt_search_hint);
		input.setHintTextColor(secondary);
		input.setTextColor(primary);
		input.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
		input.setSingleLine(true);
		input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
		// On a phone on its side the keyboard would else cover the videos with a box of its own.
		input.setImeOptions(EditorInfo.IME_ACTION_SEARCH | EditorInfo.IME_FLAG_NO_FULLSCREEN |
				EditorInfo.IME_FLAG_NO_EXTRACT_UI);
		input.setBackground(null);
		input.setPadding(dp(16), 0, dp(4), 0);
		input.setOnEditorActionListener((v, action, e) -> {
			boolean enter = (e != null) && (e.getKeyCode() == KeyEvent.KEYCODE_ENTER) &&
					(e.getAction() == KeyEvent.ACTION_DOWN);
			if ((action != EditorInfo.IME_ACTION_SEARCH) && (action != EditorInfo.IME_ACTION_DONE) && !enter) return false;
			submit();
			return true;
		});
		input.setOnFocusChangeListener((v, focused) ->
				field.setBackground(shape(chipFill, 23, accent, focused ? 2 : 0)));
		input.addTextChangedListener(new TextWatcher() {
			@Override
			public void beforeTextChanged(CharSequence s, int st, int c, int af) {
			}

			@Override
			public void onTextChanged(CharSequence s, int st, int b, int c) {
			}

			@Override
			public void afterTextChanged(Editable e) {
				onTyped();
			}
		});
		field.addView(input, new LinearLayout.LayoutParams(0, dp(46), 1f));

		clear = iconButton(R.drawable.close_small, 0, secondary, 20, R.string.youtube_alt_clear);
		clear.setOnClickListener(v -> {
			input.setText("");
			showKeyboard();
		});
		clear.setVisibility(View.GONE);
		CarNav.skip(clear);
		field.addView(clear, new LinearLayout.LayoutParams(dp(40), dp(40)));
		View go = iconButton(R.drawable.search, accent, onAccent, 20, R.string.youtube_alt_search);
		go.setOnClickListener(v -> submit());
		LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(dp(40), dp(40));
		glp.setMarginEnd(dp(3));
		field.addView(go, glp);
		return field;
	}

	private LinearLayout.LayoutParams margins(int left, int top, int right, int bottom) {
		LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
		lp.setMargins(dp(left), dp(top), dp(right), dp(bottom));
		return lp;
	}

	private int hintRes() {
		if (car) return R.string.youtube_alt_hint_car;
		if (!canReplace) return R.string.youtube_alt_hint_play;
		return fromMenu ? R.string.youtube_alt_hint_replace : R.string.youtube_alt_hint_set;
	}

	// ---------------------------------------------------------------------------------------------
	// Searching

	private String currentVideoId() {
		String id = item.getOrigId();
		return ((id != null) && id.startsWith(YT_PREFIX)) ? id.substring(YT_PREFIX.length()) : "";
	}

	/** What the item's own name gives to search by; empty if nothing. */
	private String videoQuery() {
		String name = item.getName();
		// Before its page was ever loaded, a video's "name" is just its id: nothing to search by.
		if (name.equals(currentVideoId())) return "";
		// A local file is named after its file: the extension isn't part of the title.
		if (item instanceof FileItem) name = name.replaceFirst("\\.[A-Za-z0-9]{2,4}$", "");
		return name.trim();
	}

	/** The song as Spotify has it, where that is known: the video's own title may be another song's. */
	private String firstQuery() {
		return (original != null) ? original.searchQuery() : videoQuery();
	}

	/** Shows what is known of the song on Spotify; for one that was synced before that was kept, looks there once more. */
	private void findOriginal() {
		String id = currentVideoId();
		original = SpotifyOriginals.get(id);
		if (id.isEmpty() || SpotifyArt.has(original)) return;
		if (!(item.getParent() instanceof Playlist pl) || !SpotifyOriginals.canLookUp(pl)) return;

		if (original != null) {
			// Kept before the covers were: only that is missing.
			SpotifyOriginals.lookUp(pl, id).main().onSuccess(t -> {
				if (destroyed || !SpotifyArt.has(t)) return;
				original = t;
				showSource();
			});
			return;
		}

		lookup = LOOKUP_RUNNING;
		SpotifyOriginals.lookUp(pl, id).main().onCompletion((t, err) -> {
			if (destroyed) return;
			original = t;
			lookup = (t != null) ? LOOKUP_NONE : (err != null) ? LOOKUP_FAILED : LOOKUP_NOT_FOUND;
			showSource();
			renderChips();
			// Nothing found yet and nothing typed: by the song's real name instead. Rows that are there already
			// stay, they may be under a finger; its chip searches again.
			if ((t != null) && searching && !edited) {
				fill(t.searchQuery());
				search(t.searchQuery());
			}
		});
	}

	private void showSource() {
		Track t = original;
		boolean show = (t != null) || (lookup != LOOKUP_NONE);
		source.setVisibility(show ? View.VISIBLE : View.GONE);
		if (!show) return;

		showArt(t);
		if (t == null) {
			sourceTitle.setText((lookup == LOOKUP_RUNNING) ? R.string.youtube_alt_original_looking :
					(lookup == LOOKUP_FAILED) ? R.string.youtube_alt_original_failed : R.string.youtube_alt_original_none);
			// Its room is kept: the videos below must not move when the answer comes.
			sourceDetail.setText(" ");
			return;
		}

		List<String> d = new ArrayList<>(3);
		// "3:36", as YouTube writes the videos' lengths, to compare them with: first, as on their rows.
		if (t.durationMs > 0) {
			d.add(me.aap.utils.text.TextUtils.timeToString(Math.round(t.durationMs / 1000f)).replaceFirst("^0(?=\\d:)", ""));
		}
		if (!t.artists.isEmpty()) d.add(t.artists);
		if (t.album != null) d.add(t.album);
		sourceTitle.setText(t.title);
		sourceDetail.setText(d.isEmpty() ? " " : String.join(" • ", d));
	}

	// ---- The box and its chips

	private String typed() {
		return input.getText().toString().trim();
	}

	private void fill(String s) {
		filling = true;
		input.setText(s);
		filling = false;
	}

	private void onTyped() {
		clear.setVisibility((input.length() > 0) ? View.VISIBLE : View.GONE);
		if (filling || destroyed) return;
		edited = true;
		stopSuggesting();
		String t = typed();
		if (t.isEmpty() || t.equalsIgnoreCase(query)) {
			suggestions = Collections.emptyList();
			renderChips();
		} else {
			// The last predictions stay until the next ones are in, or the chips would blink on every key.
			handler.postDelayed(suggest, SUGGEST_DELAY_MS);
		}
	}

	private void stopSuggesting() {
		suggestGeneration++;
		handler.removeCallbacks(suggest);
	}

	private void fetchSuggestions() {
		if (destroyed) return;
		String t = typed();
		int gen = suggestGeneration;
		executor.execute(() -> {
			List<String> found;
			try {
				found = YoutubeSearch.suggest(t, MAX_SUGGESTIONS);
			} catch (Exception ex) {
				Log.d(ex, "YouTube search predictions failed: ", t);
				return;
			}
			handler.post(() -> {
				if (destroyed || (gen != suggestGeneration)) return;
				suggestions = found;
				renderChips();
			});
		});
	}

	/** While typing: YouTube's predictions. Else what the song itself gives to search by, the one in use lit. */
	private void renderChips() {
		chips.removeAllViews();
		if (!suggestions.isEmpty()) {
			for (String s : suggestions) addChip(R.drawable.search, s, s, false);
		} else {
			String byVideo = videoQuery();
			String bySpotify = (original != null) ? original.searchQuery() : "";
			if (!bySpotify.isEmpty()) {
				addChip(R.drawable.music, ctx.getString(R.string.youtube_alt_by_spotify), bySpotify,
						bySpotify.equalsIgnoreCase(query));
			}
			if (!byVideo.isEmpty() && !byVideo.equalsIgnoreCase(bySpotify)) {
				boolean file = currentVideoId().isEmpty();
				addChip(file ? R.drawable.audiotrack : R.drawable.youtube,
						ctx.getString(file ? R.string.youtube_alt_by_file : R.string.youtube_alt_by_video), byVideo,
						byVideo.equalsIgnoreCase(query));
			}
		}
		chipScroll.setVisibility((chips.getChildCount() == 0) ? View.GONE : View.VISIBLE);
		chipScroll.scrollTo(0, 0);
	}

	private void addChip(int icon, String label, String words, boolean lit) {
		TextView c = text(label, 13, lit ? accent : primary, true);
		c.setSingleLine(true);
		c.setMaxWidth(dp(260));
		c.setEllipsize(TextUtils.TruncateAt.END);
		c.setGravity(Gravity.CENTER_VERTICAL);
		c.setPadding(dp(12), 0, dp(14), 0);
		Drawable d = androidx.core.content.ContextCompat.getDrawable(ctx, icon);
		if (d != null) {
			d = d.mutate();
			d.setTint(lit ? accent : secondary);
			d.setBounds(0, 0, dp(16), dp(16));
			c.setCompoundDrawablesRelative(d, null, null, null);
			c.setCompoundDrawablePadding(dp(7));
		}
		c.setBackground(pressable(lit ? ColorUtils.setAlphaComponent(accent, 0x30) : chipFill, 18));
		c.setClickable(true);
		c.setFocusable(true);
		c.setSelected(lit);
		c.setOnClickListener(v -> {
			edited = true;
			hideKeyboard();
			fill(words);
			search(words);
		});
		LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(WRAP_CONTENT, dp(36));
		if (chips.getChildCount() > 0) lp.setMarginStart(dp(8));
		chips.addView(c, lp);
	}

	/** The search button, the keyboard's search key. */
	private void submit() {
		String t = typed();
		if (t.isEmpty()) {
			showKeyboard();
			return;
		}
		edited = true;
		hideKeyboard();
		search(t);
	}

	private void showKeyboard() {
		input.requestFocus();
		if (car) {
			// The car's keyboard starts from the box's click.
			if (!a.getAppActivity().isInputActive()) input.performClick();
			return;
		}
		InputMethodManager imm = (InputMethodManager) ctx.getSystemService(Context.INPUT_METHOD_SERVICE);
		if (imm != null) imm.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT);
	}

	private void hideKeyboard() {
		if (car) {
			if (a.getAppActivity().isInputActive()) a.getAppActivity().stopInput();
		} else {
			InputMethodManager imm = (InputMethodManager) ctx.getSystemService(Context.INPUT_METHOD_SERVICE);
			if (imm != null) imm.hideSoftInputFromWindow(input.getWindowToken(), 0);
		}
		input.clearFocus();
	}

	private boolean isKeyboardUp() {
		return car ? a.getAppActivity().isInputActive() : keyboardUp;
	}

	/** Beside the card: puts the keyboard away first, then closes. */
	private void onOutsideTap() {
		if (isKeyboardUp()) hideKeyboard();
		else dismiss();
	}

	/**
	 * Keeps the card above the soft keyboard, which covers the bottom of the window without resizing it:
	 * the card goes to the top and gives up as much height as the keyboard takes.
	 */
	private void onLayoutChanged() {
		if (destroyed || mini || (morph != null && morph.isRunning())) return;
		int ovH = overlay.getHeight();
		if (ovH <= 0) return;
		if (openHeight == 0) openHeight = ovH;
		// From the visible frame and from the insets: windows differ in which of the two tells.
		Rect r = new Rect();
		overlay.getWindowVisibleDisplayFrame(r);
		int[] loc = new int[2];
		overlay.getLocationOnScreen(loc);
		int kb = Math.max(0, (loc[1] + ovH) - r.bottom);
		WindowInsetsCompat wi = ViewCompat.getRootWindowInsets(overlay);
		boolean ime = (wi != null) && wi.isVisible(WindowInsetsCompat.Type.ime());
		if (ime) kb = Math.max(kb, wi.getInsets(WindowInsetsCompat.Type.ime()).bottom);
		// Anything small is just the system navigation bar.
		if (!ime && (kb < ovH * 0.15f)) kb = 0;
		keyboardUp = ime || (kb > 0);
		// A window already shrunk for the keyboard has made room for it: only the rest is ours.
		int lift = Math.max(0, kb - Math.max(0, openHeight - ovH));
		int top = keyboardUp ? topTarget : centerTop;
		int h = keyboardUp ? Math.min(fullH, Math.max(dp(160), ovH - topTarget - lift - dp(8))) : fullH;
		if ((cardLp.height != h) || (cardLp.topMargin != top)) {
			cardLp.height = h;
			cardLp.topMargin = top;
			card.setLayoutParams(cardLp);
		}

		// Little room is left: for the box, its chips and the videos. Not from in here, see CLAUDE.md.
		boolean low = !wide && (h < dp(400));
		int hintV = low ? View.GONE : View.VISIBLE;
		int headerV = (low && keyboardUp) ? View.GONE : View.VISIBLE;
		if ((hint.getVisibility() != hintV) || (header.getVisibility() != headerV)) {
			handler.post(() -> {
				hint.setVisibility(hintV);
				header.setVisibility(headerV);
			});
		}
	}

	// ---- The search

	private void search(String words) {
		if (replacing || destroyed) return;
		stopSuggesting();
		suggestions = Collections.emptyList();
		query = words.trim();
		String query = this.query;
		// By its Spotify title: the answers are put in order by what is known of the song (its length, no live or cover versions).
		Track track = ((original != null) && query.equalsIgnoreCase(original.searchQuery())) ? original : null;
		String currentId = currentVideoId();
		int gen = ++generation;
		searching = !query.isEmpty();
		failed = false;
		previewIndex = -1;
		rows.clear();
		// The video it has now is there at once, before anything is found.
		if (!currentId.isEmpty()) {
			current = new Video(currentId, item.getName(), null, null, -1);
			rows.add(current);
		} else {
			current = null;
		}
		renderChips();
		refresh();
		if (query.isEmpty()) return;

		executor.execute(() -> {
			List<Video> found = null;
			try {
				found = (track != null) ? YoutubeSearch.searchTrack(track, MAX_RESULTS + 1) :
						YoutubeSearch.search(query, MAX_RESULTS + 1);
			} catch (Exception ex) {
				Log.e(ex, "YouTube search failed: ", query);
			}
			List<Video> result = found;
			DiagnosticLog.log(LogCat.YT, "alternatives searched", "bySpotify=" + (track != null),
					"found=" + ((result == null) ? -1 : result.size()));
			handler.post(() -> {
				if (destroyed || (gen != generation)) return;
				searching = false;
				failed = (result == null);
				rows.clear();
				if (result != null) onFound(result, currentId);
				else if (current != null) rows.add(current);
				refresh();
				list.scrollToPosition(0);
				// Car mode: the first row is highlighted from the start.
				list.post(() -> {
					if (!destroyed && !rows.isEmpty()) CarNav.highlightRow(a, list, 0);
				});
			});
		});
	}

	/** The current video first (as the search knows it: with its channel and length), then the rest. */
	private void onFound(List<Video> found, String currentId) {
		int limit = MAX_RESULTS;
		if (!currentId.isEmpty()) {
			Video cur = null;
			for (Video v : found) {
				if (v.videoId.equals(currentId)) {
					cur = v;
					break;
				}
			}
			// What the item is called is the title to show: the search's may differ in wording.
			current = (cur != null) ? new Video(currentId, item.getName(), cur.channel, cur.durationText,
					cur.durationMs) : current;
			if (current != null) {
				rows.add(current);
				limit++;
			}
		}
		for (Video v : found) {
			if (!v.videoId.equals(currentId) && (rows.size() < limit)) rows.add(v);
		}
	}

	private boolean isCurrent(Video v) {
		return (current != null) && v.videoId.equals(current.videoId);
	}

	/** The rows and the line above them, as the state is. */
	private void refresh() {
		boolean busy = searching || replacing;
		boolean onlyCurrent = rows.size() <= ((current != null) ? 1 : 0);
		String s = null;
		if (replacing) s = ctx.getString(R.string.youtube_alternative_replacing);
		else if (searching) s = ctx.getString(R.string.spotify_import_searching);
		else if (query.isEmpty()) s = ctx.getString(R.string.youtube_alternatives_no_title);
		else if (failed) s = ctx.getString(R.string.spotify_import_search_failed);
		else if (onlyCurrent) s = ctx.getString(R.string.youtube_alt_no_results);
		statusRow.setVisibility((s == null) ? View.GONE : View.VISIBLE);
		progress.setVisibility(busy ? View.VISIBLE : View.GONE);
		status.setText(s);
		status.setPadding(busy ? dp(8) : 0, 0, 0, 0);
		adapter.notifyDataSetChanged();
	}

	// ---------------------------------------------------------------------------------------------
	// What the rows do

	private void play(Video v) {
		// A downloaded video that is the current one plays from YouTube, not from its file: its page
		// has the quality, the comments and the rest, which a tap here is after.
		if (isCurrent(v) && YtOffline.useLocal(v.videoId)) YtOffline.forceStream(v.videoId);
		// While YouTube is playing, the video is swapped in its player (like the next item does), so
		// fullscreen stays and the change is smooth; else its tab opens.
		if (me.aap.fermata.addon.music.MusicPlayer.playYoutubeInPlace(a, v.videoId, v.title)) return;
		SpotifyImportFragment.previewVideo(a, v);
	}

	/** A tap on a row. */
	private void onRowTap(Video v) {
		if (replacing) return;
		if (isKeyboardUp()) hideKeyboard();
		if (!fromMenu) {
			// For what plays: the row plays and the panel is done.
			play(v);
			dismiss();
		} else if (!canReplace || car || isCurrent(v)) {
			startPreview(rows.indexOf(v));
		} else {
			replaceWith(v);
		}
	}

	// ---------------------------------------------------------------------------------------------
	// Preview: the card shrinks to one line of controls at the top, to step through the list

	private void startPreview(int i) {
		if ((i < 0) || (i >= rows.size())) return;
		if (isKeyboardUp()) hideKeyboard();
		previewIndex = i;
		play(rows.get(i));
		updateMini();
		if (!mini) morphTo(true);
	}

	private void updateMini() {
		if ((previewIndex < 0) || (previewIndex >= rows.size())) return;
		Video v = rows.get(previewIndex);
		miniTitle.setText((previewIndex + 1) + "/" + rows.size() + "  " +
				MusicTrackItem.titleWithoutArtist(v.title, v.channel));
		miniPrev.setAlpha((previewIndex > 0) ? 1f : 0.35f);
		miniNext.setAlpha((previewIndex < rows.size() - 1) ? 1f : 0.35f);
		miniSet.setVisibility((canReplace && !isCurrent(v)) ? View.VISIBLE : View.GONE);
	}

	/** Animates the card between the full list (centered) and the one-line controls (at the top). */
	private void morphTo(boolean toMini) {
		if (mini == toMini) return;
		mini = toMini;
		if (morph != null) morph.cancel();
		View hide = toMini ? fullContent : miniContent;
		View show = toMini ? miniContent : fullContent;
		show.setVisibility(View.VISIBLE);
		show.setAlpha(0f);
		hide.animate().alpha(0f).setDuration(120).start();
		show.animate().alpha(1f).setStartDelay(120).setDuration(180).start();

		// Out of the way of the page it plays on: nothing dims, and touches go through to it.
		if (toMini) {
			overlay.setOnClickListener(null);
			overlay.setClickable(false);
		} else {
			overlay.setOnClickListener(v -> onOutsideTap());
		}

		int fromW = cardLp.width;
		int toW = toMini ? miniW : fullW;
		int fromH = cardLp.height;
		int toH = toMini ? dp(MINI_DP) : fullH;
		int fromT = cardLp.topMargin;
		int toT = toMini ? topTarget : centerTop;
		android.animation.ValueAnimator va = android.animation.ValueAnimator.ofFloat(0f, 1f);
		va.setDuration(320);
		va.setInterpolator(new DecelerateInterpolator(1.5f));
		va.addUpdateListener(x -> {
			float f = (float) x.getAnimatedValue();
			cardLp.width = Math.round(fromW + (toW - fromW) * f);
			cardLp.height = Math.round(fromH + (toH - fromH) * f);
			cardLp.topMargin = Math.round(fromT + (toT - fromT) * f);
			card.setLayoutParams(cardLp);
			float dim = toMini ? 1f - f : f;
			overlay.setBackgroundColor(Math.round(0x55 * dim) << 24);
		});
		va.addListener(new android.animation.AnimatorListenerAdapter() {
			private boolean cancelled;

			@Override
			public void onAnimationCancel(android.animation.Animator animation) {
				cancelled = true;
			}

			@Override
			public void onAnimationEnd(android.animation.Animator animation) {
				if (cancelled) return;
				hide.setVisibility(View.GONE);
				hide.setAlpha(1f);
				if (!toMini) {
					// Back to the list where the preview is.
					list.scrollToPosition(Math.max(0, previewIndex));
				}
			}
		});
		morph = va;
		va.start();
	}

	private static final int MINI_DP = 64;

	private LinearLayout buildMini() {
		LinearLayout m = new LinearLayout(ctx);
		m.setOrientation(LinearLayout.HORIZONTAL);
		m.setGravity(Gravity.CENTER_VERTICAL);
		m.setPadding(dp(10), dp(6), dp(10), dp(6));

		miniPrev = roundButton(R.drawable.prev, chipFill, primary, R.string.youtube_alt_prev);
		miniPrev.setOnClickListener(v -> startPreview(previewIndex - 1));
		miniNext = roundButton(R.drawable.next, chipFill, primary, R.string.youtube_alt_next);
		miniNext.setOnClickListener(v -> startPreview(previewIndex + 1));
		m.addView(miniPrev, new LinearLayout.LayoutParams(dp(42), dp(42)));
		LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(dp(42), dp(42));
		nlp.setMarginStart(dp(6));
		m.addView(miniNext, nlp);

		miniTitle = text("", 13, primary, true);
		miniTitle.setSingleLine(true);
		miniTitle.setEllipsize(TextUtils.TruncateAt.END);
		miniTitle.setPadding(dp(10), 0, dp(6), 0);
		m.addView(miniTitle, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f));

		miniSet = roundButton(me.aap.utils.R.drawable.check, accent, onAccent, R.string.youtube_alt_set);
		miniSet.setOnClickListener(v -> {
			if ((previewIndex >= 0) && (previewIndex < rows.size()) && !replacing) {
				replaceWith(rows.get(previewIndex));
			}
		});
		m.addView(miniSet, new LinearLayout.LayoutParams(dp(42), dp(42)));

		// A search glass like the other round buttons of this line (the words did not fit a narrow car screen).
		View more = roundButton(R.drawable.search, chipFill, primary, R.string.youtube_alt_search_more);
		more.setOnClickListener(v -> morphTo(false));
		LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(dp(42), dp(42));
		mlp.setMarginStart(dp(6));
		m.addView(more, mlp);

		View close = roundButton(me.aap.utils.R.drawable.close, chipFill, primary, R.string.close);
		close.setOnClickListener(v -> dismiss());
		LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(dp(42), dp(42));
		clp.setMarginStart(dp(6));
		m.addView(close, clp);
		return m;
	}

	private View roundButton(int icon, int fill, int tint, int description) {
		return iconButton(icon, fill, tint, 21, description);
	}

	private View iconButton(int icon, int fill, int tint, float radiusDp, int description) {
		FrameLayout b = new FrameLayout(ctx);
		b.setBackground(pressable(fill, radiusDp));
		b.setClickable(true);
		b.setFocusable(true);
		b.setContentDescription(ctx.getString(description));
		ImageView iv = new ImageView(ctx);
		iv.setImageResource(icon);
		iv.setImageTintList(ColorStateList.valueOf(tint));
		b.addView(iv, new FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER));
		return b;
	}

	/**
	 * Replaces {@link #item} with {@code v} at the same position of its Favorites/playlist. If
	 * {@code v} is already in that list, the old entry is just removed. A song from Spotify stays that
	 * song: its original goes with it to the new video.
	 */
	private void replaceWith(Video v) {
		PlayableItem old = item;
		if (replacing) return;
		BrowsableItem parent = old.getParent();
		Context c = a.getContext();
		replacing = true;
		refresh();

		AddonManager.get().getOrInstallAddon(VideoTitleCache.YOUTUBE_ADDON_CLASS).main()
				.onCompletion((addon, err) -> {
					if (addon instanceof VideoTitleCache vc) {
						vc.cacheVideoTitles(Collections.singletonMap(v.videoId, v.title));
						// The replacement keeps its channel/duration in the playlist too.
						vc.cacheVideoInfo(Collections.singletonMap(v.videoId,
								SpotifyPlaylistWriter.videoInfo(v, original)));
					}
					a.getLib().getItem(YT_PREFIX + v.videoId).main().onCompletion((ni, e) -> {
						if (!(ni instanceof PlayableItem np) || (parent == null)) {
							replaceFailed(c, (e != null) ? e : err);
							return;
						}
						parent.getUnsortedChildren().main().onCompletion((children, e2) -> {
							if (children == null) {
								replaceFailed(c, e2);
								return;
							}
							int idx = children.indexOf(old);
							boolean found = false;
							for (Item ch : children) {
								if ((ch instanceof PlayableItem p) && (YT_PREFIX + v.videoId).equals(p.getOrigId())) {
									found = true;
									break;
								}
							}
							boolean present = found;
							replaceIn(parent, old, np, idx, present).main().onCompletion((r, e3) -> {
								if (e3 != null) {
									replaceFailed(c, e3);
									return;
								}
								// One that was in the list before is a song of its own.
								if ((original != null) && !present) SpotifyOriginals.set(v.videoId, original);
								reloadLists(a);
								dismissNow();
								TopToast.show(R.drawable.search, R.string.youtube_alternative_replaced, v.title);
							});
						});
					});
				});
	}

	/**
	 * The playlist picker over this one, for a video of the list: another version of the song goes into any playlist, and this
	 * stays as it is. It is a song of its own there, not the Spotify track the item is.
	 */
	private void addToPlaylist(Video v) {
		if (replacing) return;
		if (isKeyboardUp()) hideKeyboard();
		AddonManager.get().getOrInstallAddon(VideoTitleCache.YOUTUBE_ADDON_CLASS).main().onCompletion((addon, err) -> {
			if ((addon instanceof VideoTitleCache vc) && !isCurrent(v)) {
				vc.cacheVideoTitles(Collections.singletonMap(v.videoId, v.title));
				vc.cacheVideoInfo(Collections.singletonMap(v.videoId, SpotifyPlaylistWriter.videoInfo(v, null)));
			}
			a.getLib().getItem(YT_PREFIX + v.videoId).main().onCompletion((i, e) -> {
				if (destroyed) return;
				if (i instanceof PlayableItem pi) a.showAddToPlaylistDialog(Collections.singletonList(pi));
				else Log.e((e != null) ? e : err, "No item for the YouTube video ", v.videoId);
			});
		});
	}

	/** New items go to the top of both Favorites and playlists, so it's moved back into place. */
	private static FutureSupplier<Void> replaceIn(BrowsableItem parent, PlayableItem old,
																								PlayableItem np, int idx, boolean present) {
		List<PlayableItem> oldList = Collections.singletonList(old);

		if (parent instanceof Playlist pl) {
			if (present) return pl.removeItems(oldList);
			return pl.addItems(Collections.singletonList(np))
					.then(x -> pl.removeItems(oldList))
					.then(x -> (idx > 0) ? pl.moveItem(0, idx) : completedVoid());
		} else if (parent instanceof Favorites fav) {
			if (present) return fav.removeItem(old);
			return fav.addItem(np)
					.then(x -> fav.removeItem(old))
					.then(x -> (idx > 0) ? fav.moveItem(0, idx) : completedVoid());
		}

		return completedVoid();
	}

	private void replaceFailed(Context c, @Nullable Throwable err) {
		replacing = false;
		if (!destroyed) refresh();
		if (err != null) Log.e(err, "Failed to replace the YouTube video");
		UiUtils.showAlert(c, R.string.youtube_alternative_failed);
	}

	private static void reloadLists(MainActivityDelegate a) {
		MediaLibFragment f = a.getMediaLibFragment(R.id.playlists_fragment);
		if (f != null) f.getAdapter().reload();
		f = a.getMediaLibFragment(R.id.favorites_fragment);
		if (f != null) f.reload();
	}

	// ---------------------------------------------------------------------------------------------
	// Rows

	private final class Adapter extends RecyclerView.Adapter<RowHolder> {

		@Override
		public int getItemCount() {
			return rows.size();
		}

		@NonNull
		@Override
		public RowHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
			return new RowHolder();
		}

		@Override
		public void onBindViewHolder(@NonNull RowHolder h, int position) {
			h.bind(rows.get(position));
		}
	}

	private final class RowHolder extends RecyclerView.ViewHolder {
		final LinearLayout row;
		final ImageView thumb;
		final TextView title;
		final TextView detail;
		final TextView tag;
		final FrameLayout add;
		final FrameLayout action;
		final ImageView actionIcon;

		RowHolder() {
			super(new LinearLayout(ctx));
			row = (LinearLayout) itemView;
			row.setOrientation(LinearLayout.HORIZONTAL);
			row.setGravity(Gravity.CENTER_VERTICAL);
			row.setPadding(dp(8), dp(8), dp(8), dp(8));
			row.setClickable(true);
			row.setFocusable(true);
			RecyclerView.LayoutParams lp = new RecyclerView.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
			lp.setMargins(dp(4), dp(4), dp(4), dp(4));
			row.setLayoutParams(lp);

			thumb = new ImageView(ctx);
			thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
			thumb.setClipToOutline(true);
			thumb.setOutlineProvider(new ViewOutlineProvider() {
				@Override
				public void getOutline(View v, Outline o) {
					o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), dp(12));
				}
			});
			// Where there is little room, more of it for the titles.
			int room = wide ? fullW * 5 / 9 : fullW;
			boolean small = room < dp(340);
			int tw = small ? 56 : (room < dp(410)) ? 80 : 96;
			int bw = small ? 34 : 38;
			row.addView(thumb, new LinearLayout.LayoutParams(dp(tw), dp(tw * 9 / 16f)));

			LinearLayout texts = new LinearLayout(ctx);
			texts.setOrientation(LinearLayout.VERTICAL);
			texts.setPadding(dp(small ? 8 : 10), 0, dp(small ? 4 : 6), 0);
			tag = tag(R.string.youtube_alt_current);
			title = text("", 14, primary, true);
			title.setMaxLines(2);
			title.setEllipsize(TextUtils.TruncateAt.END);
			detail = text("", 12, secondary, false);
			detail.setSingleLine(true);
			detail.setEllipsize(TextUtils.TruncateAt.END);
			texts.addView(tag);
			texts.addView(title);
			texts.addView(detail);
			row.addView(texts, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f));

			add = (FrameLayout) iconButton(R.drawable.playlist_add, chipFill, primary, 20, R.string.playlist_add);
			// The steering wheel goes from video to video.
			CarNav.skip(add);
			row.addView(add, new LinearLayout.LayoutParams(dp(bw), dp(40)));
			action = new FrameLayout(ctx);
			actionIcon = new ImageView(ctx);
			action.addView(actionIcon, new FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER));
			action.setClickable(true);
			action.setFocusable(true);
			LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(dp(bw), dp(40));
			alp.setMarginStart(dp(4));
			row.addView(action, alp);
		}

		void bind(Video v) {
			boolean cur = isCurrent(v);
			row.setBackground(pressable(cur ? ColorUtils.setAlphaComponent(accent, 0x30) : chipFill, 20));
			title.setText(MusicTrackItem.titleWithoutArtist(v.title, v.channel));
			// The channel shows right under it: not in front of the title too. The length first: it is
			// what tells the versions of a song apart, and a long channel name must not push it out.
			String d = (v.channel != null) ? v.channel : "";
			if (v.durationText != null) d = d.isEmpty() ? v.durationText : (v.durationText + " • " + d);
			detail.setText(d);
			detail.setVisibility(d.isEmpty() ? View.GONE : View.VISIBLE);
			tag.setVisibility(cur ? View.VISIBLE : View.GONE);
			loadImage(thumb, v.thumbnailUrl());

			row.setOnClickListener(x -> onRowTap(v));
			add.setOnClickListener(x -> addToPlaylist(v));
			// The button: ▶ (the first tap replaces) when opened from the item's menu, ✓ (the first
			// tap only plays) when opened for what plays. The steering wheel has neither; nothing to
			// replace where the item is in no list.
			boolean preview = canReplace && fromMenu;
			boolean set = canReplace && !fromMenu;
			boolean show = !car && (preview || (set && !cur));
			action.setVisibility(show ? View.VISIBLE : View.GONE);
			if (!show) {
				action.setOnClickListener(null);
				row.setOnLongClickListener(null);
				return;
			}
			if (preview) {
				action.setBackground(pressable(chipFill, 20));
				actionIcon.setImageResource(R.drawable.play);
				actionIcon.setImageTintList(ColorStateList.valueOf(primary));
				action.setContentDescription(ctx.getString(R.string.youtube_alt_play));
				action.setOnClickListener(x -> startPreview(rows.indexOf(v)));
				row.setOnLongClickListener(x -> {
					startPreview(rows.indexOf(v));
					return true;
				});
			} else {
				action.setBackground(pressable(accent, 20));
				actionIcon.setImageResource(me.aap.utils.R.drawable.check);
				actionIcon.setImageTintList(ColorStateList.valueOf(onAccent));
				action.setContentDescription(ctx.getString(R.string.youtube_alt_set));
				action.setOnClickListener(x -> {
					if (!replacing) replaceWith(v);
				});
				row.setOnLongClickListener(null);
			}
		}
	}

	private void loadImage(ImageView v, String url) {
		Object tag = v.getTag();
		v.setTag(url);
		Bitmap cached = images.get(url);
		if (cached != null) {
			v.setImageTintList(null);
			v.setImageBitmap(cached);
			return;
		}
		if (url.equals(tag)) return;
		v.setBackgroundColor(chipFill);
		v.setImageDrawable(null);
		FermataApplication.get().getBitmapCache().getBitmap(ctx, url, false, false).main()
				.onSuccess(bm -> {
					if ((bm == null) || destroyed) return;
					images.put(url, bm);
					if (url.equals(v.getTag())) {
						v.setImageTintList(null);
						v.setImageBitmap(bm);
					}
				});
	}

	// ---------------------------------------------------------------------------------------------
	// Closing

	private void dismiss() {
		if (dismissing) return;
		dismissing = true;
		if (isKeyboardUp()) hideKeyboard();
		cleanUp();
		if (morph != null) morph.cancel();
		overlay.animate().alpha(0f).setDuration(180).start();
		// From the top, it goes back up.
		card.animate().translationY(mini ? -dp(80) : dp(120)).alpha(0f).setDuration(200)
				.setInterpolator(new AccelerateInterpolator(1.4f)).withEndAction(this::remove).start();
	}

	/** Closes at once, for whatever comes next. */
	private void dismissNow() {
		dismissing = true;
		cleanUp();
		overlay.animate().cancel();
		card.animate().cancel();
		remove();
	}

	private void cleanUp() {
		destroyed = true;
		executor.shutdownNow();
		handler.removeCallbacksAndMessages(null);
		if ((keyboardListener != null) && overlay.getViewTreeObserver().isAlive()) {
			overlay.getViewTreeObserver().removeOnGlobalLayoutListener(keyboardListener);
		}
	}

	private void remove() {
		host.removeView(overlay);
		images.evictAll();
		if (open == this) open = null;
	}

	// ---------------------------------------------------------------------------------------------
	// Look

	private TextView text(String s, float sp, int color, boolean bold) {
		TextView t = new TextView(ctx);
		t.setText(s);
		t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
		t.setTextColor(color);
		if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
		return t;
	}

	/** A small line of capitals in the accent, over a title. */
	private TextView tag(int label) {
		TextView t = text(ctx.getString(label), 10.5f, accent, true);
		t.setAllCaps(true);
		t.setLetterSpacing(0.06f);
		return t;
	}

	/** A rounded fill with a ripple, and an accent outline when focused (D-pad / TV). */
	private Drawable pressable(int fill, float radiusDp) {
		StateListDrawable states = new StateListDrawable();
		states.addState(new int[]{android.R.attr.state_focused}, shape(fill, radiusDp, accent, 2));
		states.addState(new int[]{}, shape(fill, radiusDp, 0, 0));
		return new RippleDrawable(ColorStateList.valueOf(ripple), states,
				shape(0xFF000000, radiusDp, 0, 0));
	}

	private GradientDrawable shape(int fill, float radiusDp, int stroke, int strokeDp) {
		GradientDrawable d = new GradientDrawable();
		d.setColor(fill);
		d.setCornerRadius(dp(radiusDp));
		if (strokeDp > 0) d.setStroke(dp(strokeDp), stroke);
		return d;
	}

	private int color(@AttrRes int attr) {
		TypedValue tv = new TypedValue();
		ctx.getTheme().resolveAttribute(attr, tv, true);
		return tv.data;
	}

	private int dp(float v) {
		return Math.round(v * density);
	}
}
