package me.aap.fermata.ui.view;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.net.Uri;
import android.text.format.DateUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.LinearInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.SwitchCompat;
import androidx.core.graphics.ColorUtils;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import me.aap.fermata.R;
import me.aap.fermata.media.lib.MediaLib.Item;
import me.aap.fermata.media.lib.MediaLib.Playlist;
import me.aap.fermata.sync.AutoSync;
import me.aap.fermata.ui.activity.MainActivityDelegate;

/**
 * The Auto Sync card, told by pictures: Spotify and the phones nearby either side of the playlists, with dots running from
 * those that are on (tap one to switch it), how often as three tiles, and the playlists as covers to pick, each with when it was
 * last brought up to date. The switch in the title turns all of it on or off. On a screen on its side the covers are beside the rest.
 */
public final class AutoSyncCard extends ModalCard {
	private static final int[] PERIODS = {AutoSync.PERIOD_AUTO, AutoSync.PERIOD_HOUR, AutoSync.PERIOD_DAY};
	private static final int[] PERIOD_LABELS = {R.string.auto_sync_start, R.string.auto_sync_hourly, R.string.auto_sync_daily};
	private static final int[] PERIOD_ICONS = {R.drawable.set_rocket_launch, R.drawable.clock, R.drawable.set_date_range};
	private static final int SPOTIFY = 0xFF1ED760;
	private static final int PHONES = 0xFF4FA8FF;
	private static final int WIDE_DP = 760;
	private static final int BUTTON_DP = 52;
	@Nullable
	private static AutoSyncCard open;

	private final List<Playlist> playlists = new ArrayList<>();
	private final Set<String> picked = new LinkedHashSet<>();
	private boolean spotify = true;
	private boolean devices = true;
	private boolean on = true;
	private int period = AutoSync.PERIOD_AUTO;

	private View options;
	private Source spotifySource;
	private Source phonesSource;
	private ImageView centre;
	private TextView count;
	private final View[] periodTiles = new View[PERIODS.length];
	private final List<Runnable> tileUpdates = new ArrayList<>();
	private TextView save;

	private AutoSyncCard(MainActivityDelegate a, ViewGroup host) {
		super(a, host);
	}

	/** Shows the card over the whole app, for the playlists the library has now. */
	public static void show(@NonNull MainActivityDelegate a) {
		dismissOpen();
		ViewGroup host = a.findViewById(R.id.main_activity);
		if (host == null) return;
		a.getLib().getPlaylists().getUnsortedChildren().main().onSuccess(children -> {
			dismissOpen();
			AutoSyncCard p = new AutoSyncCard(a, host);
			open = p;
			p.build(children);
		});
	}

	/** Closes the card if it is open (for the back button); returns whether it was. */
	public static boolean dismissOpen() {
		AutoSyncCard p = open;
		if ((p == null) || !p.isShown()) return false;
		p.close();
		return true;
	}

	@Override
	void onClosed() {
		if (open == this) open = null;
	}

	private void build(@Nullable List<Item> children) {
		if (children != null) {
			for (Item i : children) if (i instanceof Playlist pl) playlists.add(pl);
		}
		AutoSync.Entry first = null;
		for (Playlist pl : playlists) {
			AutoSync.Entry e = AutoSync.find(pl.getName());
			if (e == null) continue;
			picked.add(e.name);
			if (first == null) first = e;
		}
		if (first != null) {
			spotify = first.spotify;
			devices = first.devices;
			period = first.period;
			on = first.enabled;
		}

		int[] roomWide = room(WIDE_DP);
		// A car's screen, a phone on its side, a tablet on its side.
		boolean wide = (host.getWidth() > host.getHeight()) && (roomWide[0] >= c.dp(540));
		int width = (wide ? roomWide : room(OverlayCard.MAX_WIDTH_DP))[0] - c.dp(32);

		LinearLayout head = header(R.drawable.refresh, ctx.getString(R.string.auto_sync_title), null);
		SwitchCompat sw = new SwitchCompat(ctx);
		SwitchStyle.apply(sw, ctx);
		sw.setChecked(on);
		sw.setContentDescription(ctx.getString(R.string.auto_sync_title));
		sw.setOnCheckedChangeListener((v, checked) -> {
			on = checked;
			update();
		});
		LinearLayout.LayoutParams swp = new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT);
		swp.setMarginEnd(c.dp(4));
		head.addView(sw, head.getChildCount() - 1, swp);

		LinearLayout opts = new LinearLayout(ctx);
		opts.setOrientation(LinearLayout.VERTICAL);
		opts.addView(buildFlow(), new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
		LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
		plp.topMargin = c.dp(14);
		opts.addView(buildPeriods(), plp);
		options = opts;

		int gridW = wide ? (width - c.dp(20)) * 5 / 9 : width;
		View grid = buildGrid(gridW);

		save = mainButton();
		save.setOnClickListener(v -> save());

		LinearLayout root = new LinearLayout(ctx);
		root.setOrientation(LinearLayout.VERTICAL);
		root.setPadding(c.dp(16), c.dp(14), c.dp(16), c.dp(16));
		root.addView(head, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
		int h = heightOf(head, width) + c.dp(14 + 16 + 10 + 12 + BUTTON_DP);
		if (wide) {
			// The button is under the options, so the covers have the full height.
			LinearLayout left = new LinearLayout(ctx);
			left.setOrientation(LinearLayout.VERTICAL);
			left.addView(scroll(opts), new LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f));
			LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(MATCH_PARENT, c.dp(BUTTON_DP));
			bp.topMargin = c.dp(12);
			left.addView(save, bp);
			LinearLayout cols = new LinearLayout(ctx);
			cols.setOrientation(LinearLayout.HORIZONTAL);
			cols.addView(left, new LinearLayout.LayoutParams(0, MATCH_PARENT, 1f));
			LinearLayout.LayoutParams gp = new LinearLayout.LayoutParams(gridW, MATCH_PARENT);
			gp.setMarginStart(c.dp(20));
			cols.addView(scroll(grid), gp);
			LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f);
			cp.topMargin = c.dp(10);
			root.addView(cols, cp);
			h += Math.max(heightOf(opts, width - gridW - c.dp(20)), heightOf(grid, gridW) - c.dp(12 + BUTTON_DP));
		} else {
			LinearLayout col = new LinearLayout(ctx);
			col.setOrientation(LinearLayout.VERTICAL);
			col.addView(opts, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
			LinearLayout.LayoutParams gp = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
			gp.topMargin = c.dp(16);
			col.addView(grid, gp);
			LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f);
			sp.topMargin = c.dp(10);
			root.addView(scroll(col), sp);
			LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(MATCH_PARENT, c.dp(BUTTON_DP));
			bp.topMargin = c.dp(12);
			root.addView(save, bp);
			h += heightOf(col, width);
		}
		update();
		// Just as tall as what is on it, or as there is room for: it scrolls then.
		open(root, wide ? WIDE_DP : OverlayCard.MAX_WIDTH_DP, h);
	}

	private ScrollView scroll(View v) {
		ScrollView s = new ScrollView(ctx);
		s.setVerticalScrollBarEnabled(false);
		s.setOverScrollMode(View.OVER_SCROLL_NEVER);
		s.addView(v, new ViewGroup.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
		return s;
	}

	// ---- Where from: Spotify > the playlists < the phones

	private View buildFlow() {
		LinearLayout row = new LinearLayout(ctx);
		row.setOrientation(LinearLayout.HORIZONTAL);
		row.setGravity(Gravity.TOP);
		row.setPadding(c.dp(4), c.dp(14), c.dp(4), c.dp(12));
		row.setBackground(c.tile(22, false));
		spotifySource = new Source(R.drawable.music, R.string.auto_sync_source_spotify, SPOTIFY, false, () -> {
			spotify = !spotify;
			update();
		});
		phonesSource = new Source(R.drawable.phone, R.string.auto_sync_source_devices, PHONES, true, () -> {
			devices = !devices;
			update();
		});

		FrameLayout middle = new FrameLayout(ctx);
		centre = picture(18);
		placeholder(centre, R.drawable.playlist);
		middle.addView(centre, new FrameLayout.LayoutParams(c.dp(72), c.dp(72), Gravity.TOP | Gravity.CENTER_HORIZONTAL));
		count = line("", 12, c.textPrimary, true);
		count.setGravity(Gravity.CENTER);
		FrameLayout.LayoutParams tp = new FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
		tp.topMargin = c.dp(78);
		middle.addView(count, tp);

		row.addView(spotifySource, new LinearLayout.LayoutParams(c.dp(84), WRAP_CONTENT));
		row.addView(spotifySource.dots, dotsLp());
		row.addView(middle, new LinearLayout.LayoutParams(c.dp(84), WRAP_CONTENT));
		row.addView(phonesSource.dots, dotsLp());
		row.addView(phonesSource, new LinearLayout.LayoutParams(c.dp(84), WRAP_CONTENT));
		return row;
	}

	private LinearLayout.LayoutParams dotsLp() {
		return new LinearLayout.LayoutParams(0, c.dp(72), 1f);
	}

	/** One of the two places songs come from: a disc in its own colour, grey while it is off, and the dots from it. */
	private final class Source extends LinearLayout {
		final Dots dots;
		private final int color;
		private final FrameLayout disc;
		private final ImageView icon;
		private final TextView name;
		private final Tick tick = new Tick(24);

		Source(int iconRes, int label, int color, boolean toLeft, Runnable onTap) {
			super(AutoSyncCard.this.ctx);
			this.color = color;
			dots = new Dots(ctx, toLeft, c.density);
			setOrientation(VERTICAL);
			setGravity(Gravity.CENTER_HORIZONTAL);
			FrameLayout f = new FrameLayout(ctx);
			disc = new FrameLayout(ctx);
			icon = icon(iconRes, 0xFF000000);
			disc.addView(icon, new FrameLayout.LayoutParams(c.dp(30), c.dp(30), Gravity.CENTER));
			f.addView(disc, new FrameLayout.LayoutParams(c.dp(64), c.dp(64), Gravity.CENTER));
			f.addView(tick, new FrameLayout.LayoutParams(c.dp(24), c.dp(24), Gravity.BOTTOM | Gravity.END));
			addView(f, new LayoutParams(c.dp(72), c.dp(72)));
			name = line(ctx.getString(label), 12, c.textPrimary, true);
			name.setGravity(Gravity.CENTER);
			LayoutParams lp = new LayoutParams(MATCH_PARENT, WRAP_CONTENT);
			lp.topMargin = c.dp(6);
			addView(name, lp);
			button(this, 0, 18, label, onTap);
			Expressive.press(f, 0.92f);
		}

		void set(boolean picked, boolean running) {
			disc.setBackground(c.rounded(picked ? color : c.tileFill, 32));
			icon.setImageTintList(android.content.res.ColorStateList.valueOf(picked ? 0xFF10131A : c.textSecondary));
			name.setTextColor(picked ? c.textPrimary : c.textSecondary);
			tick.set(picked);
			setSelected(picked);
			dots.set(picked ? color : ColorUtils.setAlphaComponent(c.textSecondary, 0x50), picked && running);
		}
	}

	/** A row of dots; while it runs, brighter ones travel along it toward the playlists. */
	private static final class Dots extends View {
		private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
		private final boolean toLeft;
		private final float density;
		private int color;
		private boolean running;
		private float phase;
		@Nullable
		private ValueAnimator anim;

		Dots(Context ctx, boolean toLeft, float density) {
			super(ctx);
			this.toLeft = toLeft;
			this.density = density;
		}

		void set(int color, boolean running) {
			this.color = color;
			this.running = running;
			sync(isShown());
			invalidate();
		}

		private void sync(boolean visible) {
			boolean run = running && visible && isAttachedToWindow() && !Expressive.isStill(this);
			if (run == (anim != null)) return;
			if (!run) {
				anim.cancel();
				anim = null;
				return;
			}
			ValueAnimator a = ValueAnimator.ofFloat(0f, 1f);
			a.setDuration(1100);
			a.setRepeatCount(ValueAnimator.INFINITE);
			a.setInterpolator(new LinearInterpolator());
			a.addUpdateListener(v -> {
				phase = (float) v.getAnimatedValue();
				invalidate();
			});
			anim = a;
			a.start();
		}

		@Override
		public void onVisibilityAggregated(boolean visible) {
			super.onVisibilityAggregated(visible);
			sync(visible);
		}

		@Override
		protected void onAttachedToWindow() {
			super.onAttachedToWindow();
			sync(isShown());
		}

		@Override
		protected void onDetachedFromWindow() {
			if (anim != null) anim.cancel();
			anim = null;
			super.onDetachedFromWindow();
		}

		@Override
		protected void onDraw(@NonNull Canvas c) {
			float w = getWidth();
			int n = Math.max(2, Math.round(w / (11 * density)));
			float step = w / n;
			for (int i = 0; i < n; i++) {
				float at = (i + 0.5f) / n;
				// How near this dot is to the light that travels; all alike while nothing runs.
				float d = Math.abs(at - phase);
				float lit = running ? Math.max(0f, 1f - Math.min(d, 1f - d) * 3f) : 0f;
				float x = toLeft ? w - at * w : at * w;
				paint.setColor(color);
				paint.setAlpha(Math.round((color >>> 24) * (running ? 0.35f + 0.65f * lit : 1f)));
				c.drawCircle(x, getHeight() / 2f, Math.min(step * 0.36f, (2f + 1.4f * lit) * density), paint);
			}
		}
	}

	// ---- How often

	private View buildPeriods() {
		LinearLayout row = new LinearLayout(ctx);
		row.setOrientation(LinearLayout.HORIZONTAL);
		for (int i = 0; i < PERIODS.length; i++) {
			int p = PERIODS[i];
			LinearLayout t = new LinearLayout(ctx);
			t.setOrientation(LinearLayout.VERTICAL);
			t.setGravity(Gravity.CENTER);
			t.addView(icon(PERIOD_ICONS[i], c.textPrimary), new LinearLayout.LayoutParams(c.dp(24), c.dp(24)));
			TextView name = line(ctx.getString(PERIOD_LABELS[i]), 12, c.textPrimary, true);
			name.setGravity(Gravity.CENTER);
			LinearLayout.LayoutParams np = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
			np.topMargin = c.dp(4);
			t.addView(name, np);
			t.setClickable(true);
			t.setFocusable(true);
			t.setOnClickListener(v -> {
				period = p;
				update();
			});
			Expressive.press(t);
			LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, c.dp(68), 1f);
			if (i > 0) lp.setMarginStart(c.dp(8));
			row.addView(t, lp);
			periodTiles[i] = t;
		}
		return row;
	}

	// ---- The playlists

	private View buildGrid(int width) {
		LinearLayout g = new LinearLayout(ctx);
		g.setOrientation(LinearLayout.VERTICAL);
		if (playlists.isEmpty()) {
			TextView none = line(ctx.getString(R.string.auto_sync_none), 14, c.textSecondary, false);
			none.setSingleLine(false);
			none.setGravity(Gravity.CENTER);
			none.setPadding(c.dp(12), c.dp(24), c.dp(12), c.dp(24));
			g.addView(none, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
			return g;
		}
		int cols = Math.max(2, Math.min(5, Math.round(width / (float) c.dp(118))));
		int gap = c.dp(10);
		int size = (width - gap * (cols - 1)) / cols;
		LinearLayout row = null;
		for (int i = 0; i < playlists.size(); i++) {
			if ((i % cols) == 0) {
				row = new LinearLayout(ctx);
				row.setOrientation(LinearLayout.HORIZONTAL);
				LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
				if (i > 0) rp.topMargin = c.dp(12);
				g.addView(row, rp);
			}
			LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(size, WRAP_CONTENT);
			if ((i % cols) != 0) lp.setMarginStart(gap);
			row.addView(tile(playlists.get(i), size), lp);
		}
		return g;
	}

	private View tile(Playlist pl, int size) {
		String name = pl.getName();
		LinearLayout t = new LinearLayout(ctx);
		t.setOrientation(LinearLayout.VERTICAL);
		t.setClickable(true);
		t.setFocusable(true);
		t.setContentDescription(name);

		FrameLayout f = new FrameLayout(ctx);
		ImageView cover = picture(16);
		placeholder(cover, R.drawable.playlist);
		f.addView(cover, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
		View ring = new View(ctx);
		f.addView(ring, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
		Tick tick = new Tick(24);
		FrameLayout.LayoutParams tp = new FrameLayout.LayoutParams(c.dp(24), c.dp(24), Gravity.TOP | Gravity.END);
		tp.setMargins(0, c.dp(7), c.dp(7), 0);
		f.addView(tick, tp);
		t.addView(f, new LinearLayout.LayoutParams(size, size));

		TextView title = line(name, 13, c.textPrimary, true);
		LinearLayout.LayoutParams np = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
		np.setMargins(c.dp(2), c.dp(6), 0, 0);
		t.addView(title, np);
		TextView when = line(lastSync(AutoSync.find(name)), 11, c.textSecondary, false);
		LinearLayout.LayoutParams wp = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
		wp.setMarginStart(c.dp(2));
		t.addView(when, wp);

		t.setOnClickListener(v -> {
			if (!picked.remove(name)) picked.add(name);
			update();
		});
		Expressive.press(t);
		tileUpdates.add(() -> {
			boolean sel = picked.contains(name);
			tick.set(sel);
			android.graphics.drawable.GradientDrawable d = c.rounded(0, 16);
			if (sel) d.setStroke(c.dp(2.5f), c.accent);
			ring.setBackground(d);
			cover.setAlpha(sel ? 1f : 0.55f);
			title.setTextColor(sel ? c.textPrimary : c.textSecondary);
			t.setSelected(sel);
		});
		loadCover(pl, cover);
		return t;
	}

	private void loadCover(Playlist pl, ImageView cover) {
		pl.getMediaDescription().main().onSuccess(md -> {
			Uri uri = md.getIconUri();
			if ((uri == null) || "android.resource".equals(uri.getScheme())) return;
			pl.getLib().getBitmap(uri.toString(), true, true).main().onSuccess(bm -> {
				// Another one may be in the middle by now.
				if ((bm != null) && ((cover != centre) || pl.getName().equals(centreName))) setPicture(cover, bm);
			});
		});
	}

	/** "5 min ago", by whichever source came last; "Not synced yet" before the first time. */
	private CharSequence lastSync(@Nullable AutoSync.Entry e) {
		long at = (e == null) ? 0 : Math.max(e.spotifyAt, e.deviceAt);
		if (at <= 0) return ctx.getString(R.string.auto_sync_never);
		long now = System.currentTimeMillis();
		if ((now - at) < DateUtils.MINUTE_IN_MILLIS) return ctx.getString(R.string.auto_sync_just_now);
		return DateUtils.getRelativeTimeSpanString(at, now, DateUtils.MINUTE_IN_MILLIS, DateUtils.FORMAT_ABBREV_RELATIVE);
	}

	// ----

	/** Everything as the choices are now. */
	private void update() {
		spotifySource.set(spotify, on);
		phonesSource.set(devices, on);
		int n = picked.size();
		count.setText(ctx.getResources().getQuantityString(R.plurals.auto_sync_playlists, n, n));
		showCentre();
		for (int i = 0; i < PERIODS.length; i++) {
			boolean sel = period == PERIODS[i];
			LinearLayout t = (LinearLayout) periodTiles[i];
			t.setBackground(c.pressable(c.rounded(sel ? c.accent : c.tileFill, 18)));
			int fg = sel ? c.onAccent : c.textPrimary;
			((ImageView) t.getChildAt(0)).setImageTintList(android.content.res.ColorStateList.valueOf(fg));
			((TextView) t.getChildAt(1)).setTextColor(fg);
			t.setSelected(sel);
		}
		for (Runnable r : tileUpdates) r.run();
		options.setAlpha(on ? 1f : 0.45f);
		boolean ok = spotify || devices;
		save.setText(ok ? R.string.auto_sync_save : R.string.auto_sync_need_source);
		save.setAlpha(ok ? 1f : 0.45f);
		save.setEnabled(ok);
	}

	@Nullable
	private String centreName;

	/** In the middle: the first playlist picked. */
	private void showCentre() {
		String name = picked.isEmpty() ? null : picked.iterator().next();
		if (java.util.Objects.equals(name, centreName)) return;
		centreName = name;
		placeholder(centre, R.drawable.playlist);
		if (name == null) return;
		for (Playlist pl : playlists) if (pl.getName().equals(name)) loadCover(pl, centre);
	}

	private void save() {
		if (!isShown() || !(spotify || devices)) return;
		AutoSync.setSelection(new ArrayList<>(picked), spotify, devices, period, on);
		int n = picked.size();
		TopToast.show(R.drawable.refresh, (on && (n > 0)) ? ctx.getResources().getQuantityString(R.plurals.auto_sync_saved, n, n) :
				ctx.getString(R.string.auto_sync_saved_off));
		close();
		// Anything due now (the new playlists have never been synced) is brought up to date at once.
		AutoSync.onAppVisible();
	}
}
