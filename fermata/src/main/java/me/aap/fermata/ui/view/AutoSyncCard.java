package me.aap.fermata.ui.view;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.text.format.DateUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.AttrRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import me.aap.fermata.R;
import me.aap.fermata.action.CarNav;
import me.aap.fermata.media.lib.MediaLib.Item;
import me.aap.fermata.media.lib.MediaLib.Playlist;
import me.aap.fermata.sync.AutoSync;
import me.aap.fermata.ui.activity.MainActivityDelegate;

/**
 * The Auto Sync card: the playlists as a grid of tiles (tap to pick), each showing when it last
 * came up to date from Spotify and from the phones in range. Below the grid, the sources and how
 * often to check, which apply to every playlist picked. Same look as the playlist picker.
 */
public final class AutoSyncCard {
	private static final int[] PERIOD_CHIPS = {
			AutoSync.PERIOD_AUTO, AutoSync.PERIOD_MINUTE, AutoSync.PERIOD_HOUR, AutoSync.PERIOD_DAY};
	private static final int[] PERIOD_LABELS = {
			R.string.auto_sync_auto, R.string.auto_sync_minute, R.string.auto_sync_hour, R.string.auto_sync_day};
	private static AutoSyncCard open;

	private final MainActivityDelegate a;
	private final Context ctx;
	private final ViewGroup host;
	private final float density;
	private final int primary;
	private final int secondary;
	private final int chipFill;
	private final int accent;
	private final int onAccent;
	private final List<String> names = new ArrayList<>();
	private final Set<String> picked = new LinkedHashSet<>();
	private boolean spotify = true;
	private boolean devices = true;
	private boolean autoOn = true;
	private LinearLayout autoRow;
	private TextView warn;
	private int period = AutoSync.PERIOD_AUTO;
	private FrameLayout overlay;
	private LinearLayout card;
	private LinearLayout tiles;
	private LinearLayout sources;
	private LinearLayout periods;
	private TextView save;
	private boolean dismissing;

	private AutoSyncCard(MainActivityDelegate a, ViewGroup host) {
		this.a = a;
		this.host = host;
		this.ctx = me.aap.fermata.ui.view.EffectsUi.palette(a.getContext());
		this.density = ctx.getResources().getDisplayMetrics().density;
		this.primary = color(R.attr.musicTextPrimary);
		this.secondary = color(R.attr.musicTextSecondary);
		this.chipFill = color(R.attr.musicChipFill);
		this.accent = EffectsUi.accent(ctx);
		this.onAccent = EffectsUi.onAccent(accent);
	}

	/** Shows the card over the whole app, for the playlists the library has now. */
	public static void show(@NonNull MainActivityDelegate a) {
		dismissOpen();
		ViewGroup host = a.findViewById(R.id.main_activity);
		if (host == null) return;
		a.getLib().getPlaylists().getUnsortedChildren().main().onSuccess(children -> {
			AutoSyncCard c = new AutoSyncCard(a, host);
			open = c;
			c.build(children);
		});
	}

	/** Closes the card if it is open (for the back button); returns whether it was. */
	public static boolean dismissOpen() {
		AutoSyncCard c = open;
		open = null;
		if ((c == null) || (c.overlay == null) || (c.overlay.getParent() == null)) return false;
		c.dismiss();
		return true;
	}

	private void build(@Nullable List<Item> children) {
		if (children != null) {
			for (Item i : children) {
				if (i instanceof Playlist pl) names.add(pl.getName());
			}
		}
		for (AutoSync.Entry e : existing()) picked.add(e.name);
		if (!picked.isEmpty()) {
			AutoSync.Entry first = AutoSync.find(picked.iterator().next());
			if (first != null) {
				spotify = first.spotify;
				devices = first.devices;
				period = first.period;
				autoOn = first.enabled;
			}
		}

		overlay = new FrameLayout(ctx);
		overlay.setClickable(true);
		overlay.setBackgroundColor(0x66000000);
		overlay.setOnClickListener(v -> dismiss());
		// Car mode: the steering wheel moves through the tiles, long previous closes the card.
		CarNav.markModalScope(overlay, this::dismiss);
		overlay.setAlpha(0f);

		card = new LinearLayout(ctx);
		card.setOrientation(LinearLayout.VERTICAL);
		card.setPadding(dp(16), dp(16), dp(16), dp(14));
		card.setClickable(true);

		card.addView(text(ctx.getString(R.string.auto_sync_title), 20, primary, true));
		LinearLayout.LayoutParams hintLp = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
		hintLp.bottomMargin = dp(12);
		card.addView(text(ctx.getString(R.string.auto_sync_hint), 13, secondary, false), hintLp);

		tiles = new LinearLayout(ctx);
		tiles.setOrientation(LinearLayout.VERTICAL);
		card.addView(tiles, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));

		card.addView(label(R.string.auto_sync_state));
		autoRow = new LinearLayout(ctx);
		autoRow.setOrientation(LinearLayout.HORIZONTAL);
		card.addView(autoRow, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
		card.addView(caption(R.string.auto_sync_auto_caption));

		card.addView(label(R.string.auto_sync_sources));
		card.addView(caption(R.string.auto_sync_sources_caption));
		sources = new LinearLayout(ctx);
		sources.setOrientation(LinearLayout.HORIZONTAL);
		card.addView(sources, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));

		card.addView(label(R.string.auto_sync_period));
		card.addView(caption(R.string.auto_sync_period_caption));
		periods = new LinearLayout(ctx);
		periods.setOrientation(LinearLayout.HORIZONTAL);
		card.addView(periods, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));

		warn = caption(R.string.auto_sync_need_source);
		warn.setTextColor(0xFFFF8A80);
		card.addView(warn);

		LinearLayout footer = new LinearLayout(ctx);
		footer.setOrientation(LinearLayout.HORIZONTAL);
		footer.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
		LinearLayout.LayoutParams footLp = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
		footLp.topMargin = dp(14);
		TextView cancel = text(ctx.getString(R.string.auto_sync_cancel), 14, secondary, true);
		cancel.setPadding(dp(14), dp(10), dp(14), dp(10));
		cancel.setOnClickListener(v -> dismiss());
		footer.addView(cancel);
		save = chip(ctx.getString(R.string.auto_sync_save), true);
		save.setOnClickListener(v -> saveAndClose());
		footer.addView(save);
		card.addView(footer, footLp);

		// The card scrolls as a whole, and sits where the other pickers do (clear of the side bar).
		ScrollView outer = new ScrollView(ctx);
		outer.setClickable(true);
		outer.setBackground(MenuStyle.panel(outer, color(R.attr.musicPanelFill), dp(24)));
		outer.setElevation(dp(12));
		outer.addView(card);
		overlay.addView(outer, OverlayCard.params(a, host, dp(640)));
		host.addView(overlay, new ViewGroup.LayoutParams(MATCH_PARENT, MATCH_PARENT));

		refresh();
		overlay.animate().alpha(1f).setDuration(200).start();
	}

	private List<AutoSync.Entry> existing() {
		List<AutoSync.Entry> list = new ArrayList<>();
		for (String n : names) {
			AutoSync.Entry e = AutoSync.find(n);
			if (e != null) list.add(e);
		}
		return list;
	}

	/** Rebuilds the grid and the options from the current choices. */
	private void refresh() {
		tiles.removeAllViews();
		if (names.isEmpty()) {
			tiles.addView(text(ctx.getString(R.string.auto_sync_none), 14, secondary, false));
		}
		for (int i = 0; i < names.size(); i += 2) {
			LinearLayout row = new LinearLayout(ctx);
			row.setOrientation(LinearLayout.HORIZONTAL);
			row.addView(tile(names.get(i)), tileLp());
			if (i + 1 < names.size()) {
				row.addView(tile(names.get(i + 1)), tileLp());
			} else {
				row.addView(new View(ctx), tileLp());
			}
			tiles.addView(row, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
		}

		// One toggle that says what it does now; the sources and frequency below stay as they are.
		autoRow.removeAllViews();
		TextView toggle = chip(ctx.getString(autoOn ? R.string.auto_sync_checks_on : R.string.auto_sync_checks_off), autoOn);
		toggle.setLayoutParams(new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
		toggle.setOnClickListener(v -> {
			autoOn = !autoOn;
			refresh();
		});
		autoRow.addView(toggle);

		sources.removeAllViews();
		sources.addView(choice(R.string.auto_sync_source_spotify, spotify, () -> {
			spotify = !spotify;
			refresh();
		}));
		sources.addView(choice(R.string.auto_sync_source_devices, devices, () -> {
			devices = !devices;
			refresh();
		}));

		periods.removeAllViews();
		for (int i = 0; i < PERIOD_CHIPS.length; i++) {
			int p = PERIOD_CHIPS[i];
			periods.addView(choice(PERIOD_LABELS[i], period == p, () -> {
				period = p;
				refresh();
			}));
		}

		boolean ok = spotify || devices;
		save.setAlpha(ok ? 1f : 0.4f);
		warn.setVisibility(ok ? View.GONE : View.VISIBLE);
		save.setEnabled(ok);
	}

	private LinearLayout.LayoutParams tileLp() {
		LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f);
		lp.setMargins(dp(4), dp(4), dp(4), dp(4));
		return lp;
	}

	private View tile(String name) {
		boolean on = picked.contains(name);
		LinearLayout t = new LinearLayout(ctx);
		t.setOrientation(LinearLayout.VERTICAL);
		t.setPadding(dp(12), dp(12), dp(12), dp(12));
		GradientDrawable bg = new GradientDrawable();
		bg.setCornerRadius(dp(16));
		bg.setColor(on ? (accent & 0x00FFFFFF) | 0x33000000 : chipFill);
		if (on) bg.setStroke(dp(2), accent);
		t.setBackground(bg);

		TextView title = text(on ? "✓  " + name : name, 15, primary, true);
		title.setMaxLines(2);
		title.setEllipsize(TextUtils.TruncateAt.END);
		t.addView(title);

		AutoSync.Entry e = AutoSync.find(name);
		if (e != null && !e.enabled) {
			t.addView(info(ctx.getString(R.string.auto_sync_paused)));
		}
		if (e != null && e.spotify) {
			t.addView(info(ctx.getString(R.string.auto_sync_last_spotify, when(e.spotifyAt))));
		}
		if (e != null && e.devices) {
			String lastDevice = (e.deviceFrom == null || e.deviceFrom.isEmpty())
					? ctx.getString(R.string.auto_sync_last_devices, when(e.deviceAt))
					: ctx.getString(R.string.auto_sync_last_devices_from, e.deviceFrom, when(e.deviceAt));
			t.addView(info(lastDevice));
		}

		t.setOnClickListener(v -> {
			if (!picked.remove(name)) picked.add(name);
			refresh();
		});
		return t;
	}

	private String when(long ms) {
		if (ms <= 0) return ctx.getString(R.string.auto_sync_never);
		return DateUtils.formatDateTime(ctx, ms,
				DateUtils.FORMAT_SHOW_DATE | DateUtils.FORMAT_ABBREV_MONTH | DateUtils.FORMAT_SHOW_TIME);
	}

	private void saveAndClose() {
		if (!(spotify || devices)) return;
		List<String> chosen = new ArrayList<>(picked);
		AutoSync.setSelection(chosen, spotify, devices, period, autoOn);
		me.aap.fermata.ui.view.TopToast.show(R.drawable.refresh, R.string.auto_sync_saved, chosen.size());
		dismiss();
		// Anything due now (the new playlists have never been synced) is brought up to date at once.
		AutoSync.onAppVisible();
	}

	private TextView caption(int res) {
		TextView tv = text(ctx.getString(res), 12, secondary, false);
		LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
		lp.topMargin = dp(2);
		lp.bottomMargin = dp(4);
		tv.setLayoutParams(lp);
		return tv;
	}

	private TextView label(int res) {
		TextView tv = text(ctx.getString(res), 12, secondary, true);
		LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
		lp.topMargin = dp(12);
		lp.bottomMargin = dp(6);
		tv.setLayoutParams(lp);
		return tv;
	}

	private TextView choice(int res, boolean selected, Runnable onClick) {
		TextView tv = chip(ctx.getString(res), selected);
		LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f);
		lp.setMargins(dp(3), 0, dp(3), 0);
		tv.setLayoutParams(lp);
		tv.setOnClickListener(v -> onClick.run());
		return tv;
	}

	private TextView chip(CharSequence s, boolean selected) {
		TextView tv = text(s, 13, selected ? onAccent : primary, selected);
		tv.setGravity(Gravity.CENTER);
		tv.setPadding(dp(12), dp(8), dp(12), dp(8));
		GradientDrawable bg = new GradientDrawable();
		bg.setCornerRadius(dp(20));
		bg.setColor(selected ? accent : chipFill);
		tv.setBackground(bg);
		return tv;
	}

	private TextView info(CharSequence s) {
		TextView tv = text(s, 11, secondary, false);
		tv.setSingleLine(true);
		tv.setEllipsize(TextUtils.TruncateAt.END);
		tv.setPadding(dp(8), dp(3), dp(8), dp(3));
		GradientDrawable bg = new GradientDrawable();
		bg.setCornerRadius(dp(10));
		bg.setColor(chipFill);
		tv.setBackground(bg);
		LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT);
		lp.topMargin = dp(6);
		tv.setLayoutParams(lp);
		return tv;
	}

	private TextView text(CharSequence s, float sp, int color, boolean bold) {
		TextView tv = new TextView(ctx);
		tv.setText(s);
		tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
		tv.setTextColor(color);
		if (bold) tv.setTypeface(null, Typeface.BOLD);
		return tv;
	}

	private void dismiss() {
		if (dismissing || (overlay == null)) return;
		dismissing = true;
		if (open == this) open = null;
		overlay.animate().alpha(0f).setDuration(180).withEndAction(() -> {
			if (overlay.getParent() != null) host.removeView(overlay);
		}).start();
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
