package me.aap.fermata.ui.fragment;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

import android.graphics.drawable.GradientDrawable;
import android.text.Editable;
import android.text.Spannable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextWatcher;
import android.text.style.ForegroundColorSpan;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.appcompat.widget.SwitchCompat;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import me.aap.fermata.R;
import me.aap.fermata.ui.activity.MainActivityPrefs;
import me.aap.fermata.ui.view.SettingsJump;
import me.aap.fermata.ui.view.SettingsLook;
import me.aap.fermata.ui.view.SettingsSearch;
import me.aap.fermata.ui.view.SwitchStyle;

/**
 * Settings &gt; Search: a text box at the top of the page and the matches under it, live as the text is typed (how they are found
 * and ordered: {@link SettingsSearch}). An on/off setting is flipped right in the results; a tap opens the page the setting is on,
 * scrolled to it, and Back comes back here. Before anything is typed: a few ideas and the settings opened lately.
 */
public class SearchSettingsFragment extends ReorderListFragment {
	private static final int MAX = 25;
	private static final int RECENT = 6;
	@Nullable
	private LinearLayout results;
	@Nullable
	private EditText input;
	/** What the results are of; null before the first. */
	@Nullable
	private String last;
	@Nullable
	private List<SettingsSearch.Entry<SettingsFragment.Hit>> index;
	private final Runnable pendingSearch = () -> show(input == null ? "" : input.getText().toString());

	/** No Search chip on the search page itself. */
	@Override
	public me.aap.utils.ui.view.ToolBarView.Mediator getToolBarMediator() {
		return me.aap.utils.ui.view.ToolBarView.Mediator.BackTitle.instance;
	}

	@Override
	public int getFragmentId() {
		return R.id.search_settings_fragment;
	}

	@Override
	public CharSequence getTitle() {
		return getString(R.string.settings_search);
	}

	@Override
	protected List<Row> loadRows() {
		return Collections.emptyList();
	}

	@Override
	protected void saveOrder(List<String> keys) {
	}

	@Override
	protected void setChecked(String key, boolean checked) {
	}

	@Override
	protected void showRowMenu(Row row) {
	}

	@Override
	protected boolean hasReset() {
		return false;
	}

	@Override
	protected void onReset() {
	}

	@Override
	protected int resetTitle() {
		return R.string.settings_search;
	}

	@Override
	protected int resetQuestion() {
		return R.string.settings_search_sub;
	}

	@Override
	protected int hintRes() {
		return R.string.settings_search_sub;
	}

	@Override
	protected void goBack() {
		delegate().showFragment(R.id.settings_fragment);
	}

	@Override
	protected View createExtraHeader() {
		LinearLayout box = new LinearLayout(palette);
		box.setOrientation(LinearLayout.VERTICAL);

		LinearLayout field = new LinearLayout(palette);
		field.setOrientation(LinearLayout.HORIZONTAL);
		field.setGravity(Gravity.CENTER_VERTICAL);
		field.setPadding(dp(16), dp(4), dp(8), dp(4));
		GradientDrawable fill = rounded(tileFill, 16);
		field.setBackground(fill);
		ImageView icon = new ImageView(palette);
		icon.setImageResource(R.drawable.search);
		icon.setImageTintList(android.content.res.ColorStateList.valueOf(accent));
		field.addView(icon, new LinearLayout.LayoutParams(dp(22), dp(22)));
		// On Android Auto the car's own text field: a tap on it brings up the car keyboard popup (the phone's soft keyboard
		// does not show there).
		boolean car = delegate().isCarActivity();
		EditText et = car ? delegate().createEditText(palette) : new EditText(palette);
		et.setBackground(null);
		et.setSingleLine();
		et.setHint(R.string.settings_search_hint);
		et.setHintTextColor(textSecondary);
		et.setTextColor(textPrimary);
		et.setTextSize(16);
		et.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
		et.setPadding(dp(12), dp(12), dp(8), dp(12));
		field.addView(et, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f));
		if (car) {
			// The car keyboard's Search / Done key closes it; the results are already live.
			et.setOnEditorActionListener((v, id, e) -> {
				delegate().getAppActivity().stopInput();
				return true;
			});
		}
		TextView clear = text(R.string.settings_search_clear, 13, accent, true);
		clear.setPadding(dp(12), dp(10), dp(12), dp(10));
		clear.setVisibility(View.GONE);
		clear.setOnClickListener(v -> et.setText(""));
		field.addView(clear);
		LinearLayout.LayoutParams fp = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
		fp.topMargin = dp(6);
		box.addView(field, fp);
		input = et;

		results = new LinearLayout(palette);
		results.setOrientation(LinearLayout.VERTICAL);
		box.addView(results, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));

		et.addTextChangedListener(new TextWatcher() {
			@Override
			public void beforeTextChanged(CharSequence s, int a, int b, int c) {
			}

			@Override
			public void onTextChanged(CharSequence s, int a, int b, int c) {
			}

			@Override
			public void afterTextChanged(Editable s) {
				clear.setVisibility((s.length() == 0) ? View.GONE : View.VISIBLE);
				// Typing fast searches once after a short pause, not on every letter.
				if (input != null) {
					input.removeCallbacks(pendingSearch);
					input.postDelayed(pendingSearch, 90);
				}
			}
		});
		focusInput();
		// Read the settings once while the keyboard comes up, so the first letters typed find the list ready.
		et.postDelayed(() -> {
			if (input != et) return;
			index();
			show(et.getText().toString());
		}, 450);
		return box;
	}

	private List<SettingsSearch.Entry<SettingsFragment.Hit>> index() {
		if (index == null) index = SettingsFragment.buildSearchIndex(delegate());
		return index;
	}

	private void show(String text) {
		LinearLayout box = results;
		if (box == null) return;
		String t = text.trim();
		if (t.equals(last)) return;
		last = t;
		box.animate().cancel();
		box.removeAllViews();
		if (t.isEmpty()) {
			ideas(box);
		} else {
			List<SettingsFragment.Hit> hits = SettingsSearch.find(index(), t, MAX);
			if (hits.isEmpty()) {
				TextView none = text(R.string.settings_search_none, 14, textSecondary, false);
				none.setPadding(dp(16), dp(16), dp(16), dp(16));
				box.addView(none);
			}
			List<String> tokens = SettingsSearch.tokens(t);
			for (SettingsFragment.Hit h : hits) box.addView(row(h, tokens));
		}
		// Fades in again on every change instead of jumping.
		box.setAlpha(0.2f);
		box.animate().alpha(1f).setDuration(160).start();
	}

	/** With the box empty: words to try, and the settings opened lately. */
	private void ideas(LinearLayout box) {
		section(box, R.string.settings_search_try);
		HorizontalScrollView hs = new HorizontalScrollView(palette);
		hs.setHorizontalScrollBarEnabled(false);
		LinearLayout chips = new LinearLayout(palette);
		for (String idea : getResources().getStringArray(R.array.settings_search_ideas)) {
			TextView c = text(0, 14, textPrimary, true);
			c.setText(idea);
			c.setPadding(dp(16), dp(10), dp(16), dp(10));
			c.setBackground(pressable(rounded(tileFill, 20)));
			c.setClickable(true);
			c.setFocusable(true);
			c.setOnClickListener(v -> {
				if (input == null) return;
				input.setText(idea);
				input.setSelection(idea.length());
			});
			LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT);
			lp.setMarginEnd(dp(8));
			chips.addView(c, lp);
		}
		hs.addView(chips);
		box.addView(hs);

		List<SettingsFragment.Hit> recent = new ArrayList<>();
		for (String key : recentKeys()) {
			for (SettingsSearch.Entry<SettingsFragment.Hit> e : index()) {
				if (!key.equals(e.item.key(palette))) continue;
				recent.add(e.item);
				break;
			}
		}
		if (recent.isEmpty()) return;
		section(box, R.string.settings_search_recent);
		for (SettingsFragment.Hit h : recent) box.addView(row(h, Collections.emptyList()));
	}

	private List<String> recentKeys() {
		String s = delegate().getPrefs().getStringPref(MainActivityPrefs.SETTINGS_RECENT);
		return ((s == null) || s.isEmpty()) ? Collections.emptyList() : Arrays.asList(s.split("\n"));
	}

	private void open(SettingsFragment.Hit h) {
		List<String> keys = new ArrayList<>(recentKeys());
		String key = h.key(palette);
		keys.remove(key);
		keys.add(0, key);
		if (keys.size() > RECENT) keys = keys.subList(0, RECENT);
		delegate().getPrefs().applyStringPref(MainActivityPrefs.SETTINGS_RECENT, String.join("\n", keys));
		SettingsJump.openedFromSearch();
		h.open().run();
	}

	private View row(SettingsFragment.Hit h, List<String> tokens) {
		LinearLayout row = new LinearLayout(palette);
		row.setOrientation(LinearLayout.HORIZONTAL);
		row.setGravity(Gravity.CENTER_VERTICAL);
		row.setPadding(dp(14), dp(10), dp(12), dp(10));
		row.setBackground(pressable(rounded(tileFill, 16)));
		row.setClickable(true);
		row.setFocusable(true);
		ImageView iv = new ImageView(palette);
		SettingsLook.badge(iv, h.icon(), h.colour(), false);
		row.addView(iv, new LinearLayout.LayoutParams(dp(SettingsLook.BADGE), dp(SettingsLook.BADGE)));
		LinearLayout labels = new LinearLayout(palette);
		labels.setOrientation(LinearLayout.VERTICAL);
		labels.setPadding(dp(14), 0, dp(8), 0);
		TextView title = text(0, 15, textPrimary, true);
		title.setText(lit(h.title(), tokens));
		labels.addView(title);
		// The description only when it is what the words were found in, or always when descriptions are.
		CharSequence sub = (h.sub() == null) ? null : lit(h.sub(), tokens);
		if ((sub != null) && (SettingsLook.descriptions() || (isLit(sub) && !isLit(title.getText())))) {
			TextView st = text(0, 12.5f, textSecondary, false);
			st.setText(sub);
			labels.addView(st);
		}
		TextView path = text(0, 12, textSecondary, false);
		path.setText(h.path().toString().replace(" > ", "  ›  "));
		labels.addView(path);
		row.addView(labels, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f));
		if (h.toggle() != null) {
			var o = h.toggle();
			SwitchCompat sw = new SwitchCompat(palette);
			SwitchStyle.apply(sw, palette);
			sw.setChecked(o.store.getBooleanPref(o.pref));
			sw.setOnCheckedChangeListener((b, on) -> o.store.applyBooleanPref(o.pref, on));
			row.addView(sw);
		} else {
			ImageView chevron = new ImageView(palette);
			chevron.setImageResource(me.aap.utils.R.drawable.chevron_right);
			chevron.setImageTintList(android.content.res.ColorStateList.valueOf(textSecondary));
			row.addView(chevron, new LinearLayout.LayoutParams(dp(24), dp(24)));
		}
		row.setOnClickListener(v -> open(h));
		LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
		lp.topMargin = dp(8);
		row.setLayoutParams(lp);
		return row;
	}

	private static boolean isLit(CharSequence s) {
		return (s instanceof Spanned sp) && (sp.getSpans(0, sp.length(), ForegroundColorSpan.class).length != 0);
	}

	/** The text with the typed words lit in the accent, where a word starts with one. */
	private CharSequence lit(CharSequence s, List<String> tokens) {
		SpannableString sp = new SpannableString(s);
		String low = s.toString().toLowerCase();
		if (low.length() != sp.length()) return sp;
		for (String n : tokens) {
			for (int i = low.indexOf(n); i >= 0; i = low.indexOf(n, i + n.length())) {
				if ((i > 0) && Character.isLetterOrDigit(low.charAt(i - 1)) && (n.length() < 3)) continue;
				sp.setSpan(new ForegroundColorSpan(accent), i, i + n.length(), Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
			}
		}
		return sp;
	}

	/**
	 * The list never scrolls itself to bring the focused box (or the keyboard's room) into view: the box is the first row, so the
	 * page opens at the top and stays there, with no jump afterwards.
	 */
	@Override
	protected androidx.recyclerview.widget.RecyclerView.LayoutManager createLayoutManager(android.content.Context ctx) {
		return new androidx.recyclerview.widget.LinearLayoutManager(ctx) {
			@Override
			public boolean requestChildRectangleOnScreen(androidx.recyclerview.widget.RecyclerView parent, View child,
																									 android.graphics.Rect rect, boolean immediate, boolean focusedChildVisible) {
				return false;
			}
		};
	}

	@Override
	public void onViewCreated(View view, android.os.Bundle savedInstanceState) {
		super.onViewCreated(view, savedInstanceState);
		// Before the first frame is drawn, so there is nothing to see move.
		scrollToTop();
	}

	/**
	 * Puts the cursor in the box and brings the keyboard up, again a moment later and once more after that: the first ask
	 * can come before the window takes the focus or while the page is still sliding in.
	 */
	private void focusInput() {
		EditText et = input;
		if (et == null) return;
		if (delegate().isCarActivity()) {
			// The car keyboard starts from the field's own click, as on the other car text fields.
			et.postDelayed(() -> {
				if ((input == et) && !isHidden() && isResumed() && et.isAttachedToWindow() && !delegate().getAppActivity().isInputActive()) et.performClick();
			}, 300);
			return;
		}
		for (long d : new long[]{50, 250, 600}) {
			et.postDelayed(() -> {
				// Resumed with the app while another tab is shown.
				if ((input != et) || isHidden() || !isResumed()) return;
				et.requestFocus();
				var imm = (android.view.inputmethod.InputMethodManager) palette.getSystemService(android.content.Context.INPUT_METHOD_SERVICE);
				if (imm != null) imm.showSoftInput(et, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
				androidx.core.view.WindowInsetsControllerCompat c = androidx.core.view.ViewCompat.getWindowInsetsController(et);
				if (c != null) c.show(androidx.core.view.WindowInsetsCompat.Type.ime());
			}, d);
		}
	}

	@Override
	public void onResume() {
		super.onResume();
		focusInput();
	}

	@Override
	public void onHiddenChanged(boolean hidden) {
		super.onHiddenChanged(hidden);
		if (hidden) return;
		// Back from a setting: the same words, with the switches and the recent ones as they are now.
		last = null;
		index = null;
		if (input != null) input.post(pendingSearch);
		focusInput();
	}

	@Override
	public void setInput(Object input) {
		super.setInput(input);
		focusInput();
	}

	@Override
	public void onDestroyView() {
		SettingsFragment.clearSearchRoot();
		if (input != null) input.removeCallbacks(pendingSearch);
		index = null;
		results = null;
		input = null;
		last = null;
		super.onDestroyView();
	}
}
