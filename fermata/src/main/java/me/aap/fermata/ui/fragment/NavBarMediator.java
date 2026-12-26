package me.aap.fermata.ui.fragment;

import static android.view.View.FOCUS_DOWN;
import static android.view.View.FOCUS_LEFT;
import static android.view.View.FOCUS_RIGHT;
import static android.view.View.FOCUS_UP;
import static me.aap.fermata.BuildConfig.VERSION_CODE;
import static me.aap.fermata.BuildConfig.VERSION_NAME;
import static me.aap.utils.collection.CollectionUtils.newLinkedHashSet;
import static me.aap.utils.ui.UiUtils.isVisible;
import static me.aap.utils.ui.UiUtils.showInfo;
import static me.aap.utils.ui.view.NavBarItem.create;
import static me.aap.utils.ui.view.NavBarView.POSITION_LEFT;
import static me.aap.utils.ui.view.NavBarView.POSITION_RIGHT;

import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.TypedArray;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;

import androidx.annotation.DrawableRes;
import androidx.annotation.IdRes;
import androidx.annotation.Nullable;
import androidx.core.text.HtmlCompat;
import androidx.core.widget.NestedScrollView;
import androidx.core.widget.TextViewCompat;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Set;

import me.aap.fermata.BuildConfig;
import me.aap.fermata.FermataApplication;
import me.aap.fermata.R;
import me.aap.fermata.addon.AddonInfo;
import me.aap.fermata.addon.AddonManager;
import me.aap.fermata.addon.FermataAddon;
import me.aap.fermata.addon.FermataFragmentAddon;
import me.aap.fermata.ui.activity.MainActivityDelegate;
import me.aap.fermata.ui.activity.MainActivityPrefs;
import me.aap.fermata.ui.home.HomeScreen;
import me.aap.fermata.ui.view.BodyLayout;
import me.aap.fermata.ui.view.ControlPanelView;
import me.aap.fermata.ui.view.MediaItemListView;
import me.aap.fermata.util.Utils;
import me.aap.utils.collection.CollectionUtils;
import me.aap.utils.function.Supplier;
import me.aap.utils.log.Log;
import me.aap.utils.pref.PreferenceStore;
import me.aap.utils.pref.PreferenceStore.Pref;
import me.aap.utils.ui.UiUtils;
import me.aap.utils.ui.activity.ActivityDelegate;
import me.aap.utils.ui.fragment.ActivityFragment;
import me.aap.utils.ui.fragment.GenericFragment;
import me.aap.utils.ui.menu.MenuGroup;
import me.aap.utils.ui.menu.OverlayMenu;
import me.aap.utils.ui.menu.OverlayMenuItem;
import me.aap.utils.ui.menu.OverlayMenuItemView;
import me.aap.utils.ui.view.NavBarItem;
import me.aap.utils.ui.view.NavBarView;
import me.aap.utils.ui.view.NavButtonView;
import me.aap.utils.ui.view.PrefNavBarMediator;
import me.aap.utils.ui.view.ScalableTextView;
import me.aap.utils.ui.view.ToolBarView;

/**
 * @author Andrey Pavlenko
 */
public class NavBarMediator extends PrefNavBarMediator
		implements AddonManager.Listener, OverlayMenu.SelectionHandler {
	private static final String UPSTREAM_FERMATA_VERSION = "1.0.0 (268)";
	private static final Pref<Supplier<String[]>> PREF_B =
			Pref.sa("NAV_BAR_ITEMS_B", (String[]) null);
	private static final Pref<Supplier<String[]>> PREF_L =
			Pref.sa("NAV_BAR_ITEMS_L", (String[]) null);
	private static final Pref<Supplier<String[]>> PREF_R =
			Pref.sa("NAV_BAR_ITEMS_R", (String[]) null);
	/** Names of the tabs hidden from the nav bar (Settings > Interface > Navigation tabs). */
	private static final Pref<Supplier<String[]>> PREF_HIDDEN =
			Pref.sa("NAV_BAR_HIDDEN", (String[]) null);

	@Override
	protected Collection<NavBarItem> getItems(NavBarView nb) {
		int max = nb.suggestItemCount() - 1;
		Collection<String> names = getLayout(nb);
		List<NavBarItem> items = new ArrayList<>(names.size());
		AddonManager amgr = getAddonManager();
		Context ctx = nb.getContext();

		Set<String> hidden = getHiddenTabs(getPreferenceStore(nb));

		for (String name : names) {
			if (hidden.contains(name)) continue;
			switch (name) {
				case "home":
					items.add(create(ctx, R.id.home_fragment, R.drawable.home_page, R.string.home,
							items.size() < max));
					continue;
				case "folders":
					items.add(
							create(ctx, R.id.folders_fragment, me.aap.utils.R.drawable.folder, R.string.folders,
									items.size() < max));
					continue;
				case "favorites":
					items.add(
							create(ctx, R.id.favorites_fragment, R.drawable.favorite_filled, R.string.favorites,
									items.size() < max));
					continue;
				case "playlists":
					items.add(create(ctx, R.id.playlists_fragment, R.drawable.playlist, R.string.playlists,
							items.size() < max));
					continue;
				case "menu":
					items.add(create(ctx, R.id.menu, me.aap.utils.R.drawable.menu, R.string.menu,
							items.size() < max));
					continue;
			}

			FermataAddon a = amgr.getAddon(name);
			if (a instanceof FermataFragmentAddon) {
				AddonInfo ai = a.getInfo();
				items.add(create(ctx, a.getAddonId(), ai.icon, ai.addonName, items.size() < max));
				continue;
			}
			Log.e("Unknown NavBarItem name: ", name);
		}

		return items;
	}

	@Override
	protected boolean canSwap(NavBarView nb) {
		return true;
	}

	@Override
	protected boolean swap(NavBarView nb, @IdRes int id1, @IdRes int id2) {
		List<String> names = new ArrayList<>(getLayout(nb));
		String name1 = idToName(id1);
		String name2 = idToName(id2);
		int idx1 = names.indexOf(name1);
		int idx2 = names.indexOf(name2);

		if ((idx1 != -1) && (idx2 != -1)) {
			Collections.swap(names, idx1, idx2);
			getPreferenceStore(nb).applyStringArrayPref(getPref(nb), names.toArray(new String[0]));
			return true;
		} else {
			Log.e("Unable to swap ", name1, " and ", name2);
			return false;
		}
	}

	/** The bar's menus open at the finger like the context menu (MenuStyle), not centred beside the bar. */
	@Override
	protected me.aap.utils.ui.menu.OverlayMenuView createOverlayMenu(NavBarView nb, boolean center) {
		me.aap.utils.ui.menu.OverlayMenuView menu = super.createOverlayMenu(nb, center);
		menu.setTag(R.id.menu_at_finger, Boolean.TRUE);
		return menu;
	}

	@Override
	protected void contributeItemMenu(NavBarView nb, NavButtonView btn, OverlayMenu.Builder b,
																		 ColorStateList tint) {
		int id = btn.getId();
		if (id == R.id.menu) return;

		String name = idToName(id);
		MainActivityDelegate a = MainActivityDelegate.get(nb.getContext());
		if (id == R.id.home_fragment) {
			// Home's own item: the widgets' edit mode, without hunting for the little button (which can be off).
			OverlayMenuItemView edit =
					(OverlayMenuItemView) b.addItem(R.id.nav_edit_home, R.drawable.edit, R.string.home_edit_layout);
			edit.setHandler(i -> {
				HomeScreen.startEditing(a);
				return true;
			});
			edit.setTextColor(tint);
			TextViewCompat.setCompoundDrawableTintList(edit, tint);
		}
		boolean isStart = name.equals(a.getPrefs().getShowAddonOnStartPref());
		int icon = isStart ? R.drawable.bookmark_filled : R.drawable.bookmark;
		int title = isStart ? R.string.remove_open_on_start : R.string.set_open_on_start;
		OverlayMenuItemView item =
				(OverlayMenuItemView) b.addItem(R.id.nav_open_on_start, icon, title);
		item.setHandler(i -> {
			a.getPrefs().setShowAddonOnStartPref(isStart ? null : name);
			return true;
		});
		item.setTextColor(tint);
		TextViewCompat.setCompoundDrawableTintList(item, tint);
	}

	@Override
	public void enable(NavBarView nb, ActivityFragment f) {
		super.enable(nb, f);
		FermataApplication.get().getAddonManager().addBroadcastListener(this);
	}

	@Override
	public void disable(NavBarView nb) {
		super.disable(nb);
		FermataApplication.get().getAddonManager().removeBroadcastListener(this);
	}

	@Override
	public void onAddonChanged(AddonManager mgr, AddonInfo info, boolean installed) {
		NavBarView nb = navBar;
		if (nb != null) reload(nb);
	}

	@Override
	public void onPreferenceChanged(PreferenceStore store, List<Pref<?>> prefs) {
		NavBarView nb = navBar;
		if ((nb != null) && prefs.contains(PREF_HIDDEN) && !prefs.contains(getPref(nb))) reload(nb);
		else super.onPreferenceChanged(store, prefs);
	}

	@Override
	protected PreferenceStore getPreferenceStore(NavBarView nb) {
		return MainActivityDelegate.get(nb.getContext()).getPrefs();
	}

	@Override
	protected Pref<Supplier<String[]>> getPref(NavBarView nb) {
		switch (nb.getPosition()) {
			default:
				return PREF_B;
			case POSITION_LEFT:
				return PREF_L;
			case POSITION_RIGHT:
				return PREF_R;
		}
	}

	@Override
	public void itemSelected(View item, int id, ActivityDelegate a) {
		if (id == R.id.menu) {
			showMenu(MainActivityDelegate.get(item.getContext()));
		} else {
			super.itemSelected(item, id, a);
		}
	}

	@Override
	protected boolean extItemSelected(OverlayMenuItem item) {
		if (item.getItemId() == R.id.menu) {
			NavButtonView.Ext ext = getExtButton();

			if ((ext != null) && !ext.isSelected()) {
				NavBarItem i = item.getData();
				setExtButton(null, i);
			}

			showMenu(MainActivityDelegate.get(item.getContext()));
			return true;
		} else {
			return super.extItemSelected(item);
		}
	}

	@Override
	public void itemReselected(View item, int id, ActivityDelegate a) {
		BodyLayout b = ((MainActivityDelegate) a).getBody();
		if (b.isVideoMode()) b.setMode(BodyLayout.Mode.FRAME);
		else super.itemReselected(item, id, a);
	}

	@Nullable
	@Override
	public View focusSearch(NavBarView nb, View focused, int direction) {
		if (direction == FOCUS_UP) {
			if (!nb.isBottom()) return null;
			Context ctx = nb.getContext();
			ControlPanelView p = MainActivityDelegate.get(ctx).getControlPanel();
			return isVisible(p) ? p.focusSearch() : MediaItemListView.focusSearchLast(ctx, focused);
		} else if (direction == FOCUS_DOWN) {
			if (!nb.isBottom()) return null;
			Context ctx = nb.getContext();
			ToolBarView tb = MainActivityDelegate.get(ctx).getToolBar();
			if (isVisible(tb)) return tb.focusSearch();
		} else if (direction == FOCUS_RIGHT) {
			if (nb.isLeft()) return MediaItemListView.focusSearchActive(nb.getContext(), focused);
		} else if (direction == FOCUS_LEFT) {
			if (nb.isRight()) return MediaItemListView.focusSearchActive(nb.getContext(), focused);
		}

		return null;
	}

	@Override
	public void showMenu(NavBarView nb) {
		showMenu(MainActivityDelegate.get(nb.getContext()));
	}

	public void showMenu(MainActivityDelegate a) {
		OverlayMenu menu = a.findViewById(R.id.nav_menu_view);
		menu.show(b -> {
			b.setSelectionHandler(this);

			if (a.hasCurrent())
				b.addItem(R.id.nav_got_to_current, R.drawable.go_to_current, R.string.got_to_current);

			ActivityFragment f = a.getActiveFragment();
			if (f instanceof MainActivityFragment) ((MainActivityFragment) f).contributeToNavBarMenu(b);

			// The diagnostic log, when Settings > Diagnostics asks for it here (off by default): one tap away, that is what it is for.
			if (a.getPrefs().getBooleanPref(MainActivityPrefs.DEBUG_LOG_MENU))
				b.addItem(R.id.nav_diagnostic_log, R.drawable.diagnostic_log, R.string.diagnostic_log);
			MenuGroup.add(b, R.id.menu_more, R.drawable.more, R.string.music_more, this, g -> {
				// Sending zrAuto itself to a phone nearby (as Settings > Other does); not on the car screen.
				if (!a.isCarActivityNotMirror()) g.addItem(R.id.nav_share_app, R.drawable.share, R.string.share_app);
				g.addItem(R.id.nav_about, R.drawable.about, R.string.about);
			});
			b.addItem(R.id.settings_fragment, R.drawable.settings, R.string.settings);
			b.addItem(R.id.nav_exit, R.drawable.exit, a.isCarActivityNotMirror() ? R.string.restart : R.string.exit);
		});
	}

	@Override
	public boolean menuItemSelected(OverlayMenuItem item) {
		int itemId = item.getItemId();
		if (itemId == R.id.nav_got_to_current) {
			MainActivityDelegate.get(item.getContext()).goToCurrent();
			return true;
		} else if (itemId == R.id.nav_share_app) {
			MainActivityDelegate a = MainActivityDelegate.get(item.getContext());
			me.aap.fermata.share.ShareOffer offer = me.aap.fermata.share.ShareSource.createApp(a.getContext());
			if (offer.entries.isEmpty()) me.aap.fermata.ui.view.TopToast.show(R.drawable.share, R.string.share_app_split);
			else me.aap.fermata.ui.view.ShareSheet.show(a, offer);
			return true;
		} else if (itemId == R.id.nav_diagnostic_log) {
			MainActivityDelegate.get(item.getContext()).showFragment(R.id.diagnostic_log_fragment);
			return true;
		} else if (itemId == R.id.nav_about) {
			MainActivityDelegate a = MainActivityDelegate.get(item.getContext());
			if (!(a.showFragment(me.aap.utils.R.id.generic_fragment) instanceof GenericFragment f))
				return false;
			f.setTitle(item.getContext().getString(R.string.about));
			f.setContentProvider(g -> {
				Context ctx = g.getContext();
				LinearLayout container = new LinearLayout(ctx);
				container.setOrientation(LinearLayout.VERTICAL);
				container.setGravity(Gravity.CENTER_HORIZONTAL);

				ImageView icon = new ImageView(ctx);
				icon.setImageResource(R.drawable.launcher);
				int iconSize = UiUtils.toIntPx(ctx, 96);
				LinearLayout.LayoutParams iconParams = new LinearLayout.LayoutParams(iconSize, iconSize);
				int iconPad = UiUtils.toIntPx(ctx, 16);
				iconParams.setMargins(0, iconPad, 0, iconPad);
				icon.setLayoutParams(iconParams);
				container.addView(icon);

				ScalableTextView v = new ScalableTextView(ctx);
				String url = "https://github.com/yusairiyap/zrAuto";
				String html = ctx.getString(R.string.about_html, VERSION_NAME, VERSION_CODE, url)
						+ ctx.getString(R.string.about_fork_html, UPSTREAM_FERMATA_VERSION);
				int pad = UiUtils.toIntPx(ctx, 10);
				v.setPadding(pad, pad, pad, pad);
				// Left unset, this falls back to a plain TextView's default color, white in every theme
				// including Light -- the same "invisible on this screen's own light background" bug the
				// diagnostic log screen had (see diagnostic_log.xml's comment on its TextView). Resolved
				// the same way MainActivityDelegate's own dialog text does a few call sites up.
				TypedArray ta = ctx.getTheme()
						.obtainStyledAttributes(new int[]{android.R.attr.textColorSecondary});
				v.setTextColor(ColorStateList.valueOf(ta.getColor(0, 0)));
				ta.recycle();
				v.setText(HtmlCompat.fromHtml(html, HtmlCompat.FROM_HTML_MODE_LEGACY));
				v.setOnClickListener(t -> openUrl(t.getContext(), url));
				container.addView(v);

				NestedScrollView scroll = new NestedScrollView(ctx);
				scroll.setLayoutParams(new LinearLayout.LayoutParams(
						LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.MATCH_PARENT));
				scroll.addView(container);
				g.addView(scroll);
				// GenericFragment's own root (g) never insets itself against tool_bar/control_panel/
				// nav_bar -- unlike MediaItemListView/the Settings list, which each request this inset
				// from their own constructor, this content is built by the caller instead, so it has to
				// be requested here, on the actual scrollable view, the same way those do.
				a.insetScrollableContent(scroll);
			});
			return true;
		} else if (itemId == R.id.settings_fragment) {
			MainActivityDelegate.get(item.getContext()).showFragment(R.id.settings_fragment);
			return true;
		} else if (itemId == R.id.nav_exit) {
			// Leaving the app ends what plays.
			MainActivityDelegate.get(item.getContext()).exitApp();
			return true;
		}
		return false;
	}

	private static void openUrl(Context ctx, String url) {
		if (!Utils.openUrl(ctx, url)) showInfo(ctx, R.string.use_phone_for_donation);
	}

	private Collection<String> getLayout(NavBarView nb) {
		return getLayout(getPreferenceStore(nb), getPref(nb));
	}

	private static Collection<String> getLayout(PreferenceStore ps, Pref<Supplier<String[]>> p) {
		AddonManager amgr = FermataApplication.get().getAddonManager();
		Set<String> names = newLinkedHashSet(BuildConfig.ADDONS.length + 5);
		String[] pref = ps.getStringArrayPref(p);
		if (pref == null) pref = new String[0]; // Nothing saved yet: a fresh install
		// Home leads, unless the saved order (from before it existed, or placed by the user) says otherwise.
		if (!java.util.Arrays.asList(pref).contains("home")) names.add("home");
		CollectionUtils.addAll(names, pref);
		names.add("folders");
		names.add("favorites");
		names.add("playlists");
		for (AddonInfo ai : BuildConfig.ADDONS) {
			FermataAddon a = amgr.getAddon(ai.className);
			if (a instanceof FermataFragmentAddon) names.add(ai.className);
		}
		names.add("menu");
		return names;
	}

	/**
	 * The nav bar's tabs in their current order, hidden ones included, without the fixed trailing
	 * Menu item -- for Settings > Interface > Navigation tabs. The bottom bar's order is the
	 * reference; {@link #setTabOrder} applies one order to every bar position.
	 */
	public static List<String> getTabs(PreferenceStore ps) {
		List<String> names = new ArrayList<>(getLayout(ps, PREF_B));
		names.remove("menu");
		AddonManager amgr = getAddonManager();
		for (var it = names.iterator(); it.hasNext(); ) {
			String n = it.next();
			if ((nameToFragmentId(n) == 0) && !(amgr.getAddon(n) instanceof FermataFragmentAddon))
				it.remove(); // A disabled/uninstalled addon's leftover entry
		}
		return names;
	}

	public static void setTabOrder(PreferenceStore ps, List<String> tabs) {
		List<String> names = new ArrayList<>(tabs);
		names.remove("menu");
		names.add("menu");
		String[] order = names.toArray(new String[0]);
		try (PreferenceStore.Edit e = ps.editPreferenceStore()) {
			e.setStringArrayPref(PREF_B, order);
			e.setStringArrayPref(PREF_L, order);
			e.setStringArrayPref(PREF_R, order);
		}
	}

	/** Whether {@code prefs} has one that says which tabs there are, or in what order. */
	public static boolean isTabsPref(List<PreferenceStore.Pref<?>> prefs) {
		return prefs.contains(PREF_HIDDEN) || prefs.contains(PREF_B);
	}

	public static Set<String> getHiddenTabs(PreferenceStore ps) {
		Set<String> hidden = newLinkedHashSet(4);
		CollectionUtils.addAll(hidden, ps.getStringArrayPref(PREF_HIDDEN));
		hidden.remove("menu"); // Never hidden -- it's the way back to Settings
		return hidden;
	}

	public static void setTabHidden(PreferenceStore ps, String name, boolean hide) {
		Set<String> hidden = getHiddenTabs(ps);
		if (hide ? !hidden.add(name) : !hidden.remove(name)) return;
		ps.applyStringArrayPref(PREF_HIDDEN, hidden.toArray(new String[0]));
	}

	/** Back to the default tab order, with every tab shown. */
	public static void resetTabs(PreferenceStore ps) {
		try (PreferenceStore.Edit e = ps.editPreferenceStore()) {
			e.removePref(PREF_B);
			e.removePref(PREF_L);
			e.removePref(PREF_R);
			e.removePref(PREF_HIDDEN);
		}
	}

	public static CharSequence getTabTitle(Context ctx, String name) {
		switch (name) {
			case "home":
				return ctx.getString(R.string.home);
			case "folders":
				return ctx.getString(R.string.folders);
			case "favorites":
				return ctx.getString(R.string.favorites);
			case "playlists":
				return ctx.getString(R.string.playlists);
		}
		FermataAddon a = getAddonManager().getAddon(name);
		return (a != null) ? ctx.getString(a.getInfo().addonName) : name;
	}

	@DrawableRes
	public static int getTabIcon(String name) {
		switch (name) {
			case "home":
				return R.drawable.home_page;
			case "folders":
				return me.aap.utils.R.drawable.folder;
			case "favorites":
				return R.drawable.favorite_filled;
			case "playlists":
				return R.drawable.playlist;
		}
		FermataAddon a = getAddonManager().getAddon(name);
		return (a != null) ? a.getInfo().icon : R.drawable.view_grid;
	}

	/**
	 * Maps a built-in nav-bar item's stable name (as stored by
	 * {@link MainActivityPrefs#getShowAddonOnStartPref()}) to its fragment id, or {@code 0} if
	 * {@code name} isn't one of the built-in items (e.g. it's an addon class name instead).
	 */
	@IdRes
	public static int nameToFragmentId(String name) {
		switch (name) {
			case "home":
				return R.id.home_fragment;
			case "folders":
				return R.id.folders_fragment;
			case "favorites":
				return R.id.favorites_fragment;
			case "playlists":
				return R.id.playlists_fragment;
			default:
				return 0;
		}
	}

	private static String idToName(@IdRes int id) {
		if (id == R.id.home_fragment) return "home";
		else if (id == R.id.folders_fragment) return "folders";
		else if (id == R.id.favorites_fragment) return "favorites";
		else if (id == R.id.playlists_fragment) return "playlists";
		else if (id == R.id.menu) return "menu";

		AddonManager amgr = getAddonManager();
		for (AddonInfo ai : BuildConfig.ADDONS) {
			FermataAddon a = amgr.getAddon(ai.className);
			if ((a instanceof FermataFragmentAddon) && (a.getAddonId() == id)) return ai.className;
		}

		Log.e("Unknown NavBarItem id: ", id);
		return String.valueOf(id);
	}

	private static AddonManager getAddonManager() {
		return FermataApplication.get().getAddonManager();
	}
}
