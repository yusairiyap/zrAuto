package me.aap.fermata.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import me.aap.fermata.R;
import me.aap.fermata.ui.activity.MainActivityPrefs;
import me.aap.fermata.ui.fragment.SettingsAccess;
import me.aap.fermata.ui.fragment.SettingsFragment;
import me.aap.fermata.ui.fragment.SettingsFragment.Hit;
import me.aap.fermata.ui.view.SettingsJump;
import me.aap.fermata.ui.view.SettingsLook;
import me.aap.fermata.ui.view.SettingsSearch;

/** The settings search: what is typed finds what is meant, every setting can be found, and a result leads to its row. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "w411dp-h891dp")
public class SettingsSearchTest extends ScreenTest {
	private List<SettingsSearch.Entry<Hit>> index;

	private void ready() {
		open();
		// Left over from a test that failed half way.
		SettingsJump.pageHidden(R.id.settings_fragment);
		index = SettingsFragment.buildSearchIndex(a);
	}

	private List<Hit> find(String q) {
		return SettingsSearch.find(index, q, 25);
	}

	private String names(List<Hit> l) {
		StringBuilder b = new StringBuilder();
		for (Hit h : l) b.append('\n').append(h.title()).append(" (").append(h.path()).append(')');
		return b.toString();
	}

	/** {@code title} is among the first {@code within} results. */
	private void leads(String typed, int title, int within) {
		List<Hit> l = find(typed);
		for (int i = 0; i < Math.min(within, l.size()); i++) if (l.get(i).id() == title) return;
		throw new AssertionError('"' + typed + "\" does not lead to " + a.getContext().getString(title) + " but to" + names(l));
	}

	@Test
	public void wordsLeadToTheSetting() {
		ready();
		// Its own name, a part of it, its words in any order.
		leads("crossfade", R.string.crossfade, 1);
		leads("cross", R.string.crossfade, 1);
		leads("size text", R.string.text_icon_size, 1);
		leads("bar position navigation", R.string.nav_bar_pos, 1);
		// The page it is on, and its title.
		leads("ui style menus", R.string.glass_on_menus, 1);
		leads("lyrics bold", R.string.caption_bold, 2);
		// Everyday words.
		leads("dark", R.string.theme, 1);
		leads("dark mode", R.string.theme, 1);
		leads("steering wheel", R.string.key_bindings, 2);
		leads("font size", R.string.text_icon_size, 4);
		leads("incognito", R.string.private_mode, 2);
		leads("private", R.string.private_listening, 4);
		leads("private listening", R.string.private_listening, 1);
		leads("recommendations", R.string.private_listening, 3);
		leads("scrobble", R.string.lastfm, 3);
		leads("last.fm", R.string.lastfm, 2);
		leads("lrclib", R.string.lyrics, 4);
		leads("wallpaper", R.string.home_pref_bg_source, 4);
		leads("frosted", R.string.glass_settings, 1);
		leads("microphone", R.string.voice_control, 2);
		leads("how do i change the language", R.string.lang, 2);
		leads("export", R.string.backup_restore, 3);
		leads("colour", R.string.theme, 3);
		// Mistyped.
		leads("gaples", R.string.gapless_playback, 1);
		leads("backgruond", R.string.home_pref_bg_source, 6);
		leads("subtitels", R.string.subtitles, 3);
		assertTrue(names(find("zzzzqq")), find("zzzzqq").isEmpty());
		assertTrue(find("  ").isEmpty());
	}

	/** A row added to a page in code, and forgotten here, could not be found: this reads the pages' own source. */
	@Test
	public void everySettingIsKnown() throws Exception {
		ready();
		Map<String, Integer> pages = new LinkedHashMap<>();
		pages.put("HomeSettingsFragment", R.id.home_settings_fragment);
		pages.put("ThemeSettingsFragment", R.id.theme_settings_fragment);
		pages.put("GlassSettingsFragment", R.id.glass_settings_fragment);
		pages.put("LayoutSettingsFragment", R.id.layout_settings_fragment);
		pages.put("FabSettingsFragment", R.id.fab_settings_fragment);
		pages.put("InfoOverlayFragment", R.id.info_overlay_fragment);
		pages.put("CarMediaFragment", R.id.car_media_fragment);
		pages.put("CarButtonsFragment", R.id.car_buttons_fragment);
		pages.put("DiscoverFragment", R.id.discover_fragment);
		pages.put("NetworkSettingsFragment", R.id.network_settings_fragment);
		pages.put("PrivacySettingsFragment", R.id.privacy_settings_fragment);
		pages.put("PowerSettingsFragment", R.id.power_settings_fragment);
		pages.put("SleepSettingsFragment", R.id.sleep_settings_fragment);
		Pattern row = Pattern.compile("(?:add(?:Switch|Slider|ValueSlider|Choice|Action|Text)Row|size|upNextSwitch|weight|sw)\\(\\w+,\\s*" +
				"(?:MainActivityPrefs\\.\\w+,\\s*)?R\\.string\\.(\\w+)");
		Context ctx = a.getContext();
		List<String> missing = new ArrayList<>();
		File dir = new File("src/main/java/me/aap/fermata/ui/fragment");
		if (!dir.isDirectory()) dir = new File("fermata/" + dir);
		int seen = 0;
		for (var p : pages.entrySet()) {
			String src = new String(Files.readAllBytes(new File(dir, p.getKey() + ".java").toPath()), StandardCharsets.UTF_8);
			Matcher m = row.matcher(src);
			while (m.find()) {
				int id = ctx.getResources().getIdentifier(m.group(1), "string", ctx.getPackageName());
				seen++;
				if (!SettingsAccess.titles(p.getValue()).contains(id)) missing.add(p.getKey() + ": " + m.group(1) + " is not in SettingsNative");
				if (!SettingsLook.hasIcon(ctx, id)) missing.add(p.getKey() + ": " + m.group(1) + " has no icon in SettingsLook");
			}
		}
		assertTrue("rows read: " + seen, seen > 100);
		for (SettingsSearch.Entry<Hit> e : index) {
			if (e.item.colour() == 0) missing.add(e.item.title() + ": no colour");
			// An add-on brings its own.
			if (SettingsLook.name(ctx, e.item.id()).startsWith("addon_name_")) continue;
			if ((e.item.id() != 0) && !SettingsLook.hasIcon(ctx, e.item.id())) {
				missing.add(e.item.path() + " > " + SettingsLook.name(ctx, e.item.id()) + " has no icon in SettingsLook");
			}
		}
		assertTrue(String.join("\n", missing), missing.isEmpty());
	}

	/** A result opens its page with the row on screen and lit; Back is the search again. */
	@Test
	public void aResultLeadsToItsRow() {
		ready();
		opens(R.string.gapless_playback, R.id.settings_fragment);
		// Not there until Gapless is on: that switch is lit.
		opens(R.string.crossfade, R.id.settings_fragment);
		opens(R.string.nav_bar_pos, R.id.layout_settings_fragment);
		// On the car's side of the page. (Not the Home page: its moving preview never lets the simulated clock go on.)
		opens(R.string.use_dpad_cursor, R.id.layout_settings_fragment);
	}

	private void opens(int title, int page) {
		a.showFragment(R.id.search_settings_fragment);
		run(120);
		Hit h = null;
		for (SettingsSearch.Entry<Hit> e : index) if (e.item.id() == title) h = e.item;
		assertNotNull(h);
		View before = SettingsJump.lastLit();
		SettingsJump.openedFromSearch();
		h.open().run();
		// Long enough for the page to come up and scroll. (A page with moving pictures draws every one of these.)
		for (int i = 0; (i < 60) && (SettingsJump.lastLit() == before); i++) run(20);
		assertEquals(page, a.getActiveFragment().getFragmentId());
		View root = a.getActiveFragment().getView();
		assertNotNull(root);
		String name = a.getContext().getString(title);
		View row = SettingsJump.lastLit();
		assertNotNull(name, row);
		assertTrue(name + " is on this page", inside(row, root));
		android.graphics.Rect r = new android.graphics.Rect();
		assertTrue(name + " is on screen", row.getGlobalVisibleRect(r) && (r.height() > row.getHeight() / 2));
		assertTrue(name + " is the row", has(row, a.getContext().getString((title == R.string.crossfade) ? R.string.gapless_playback : title)));
		a.onBackPressed();
		run(60);
		assertEquals(R.id.search_settings_fragment, a.getActiveFragment().getFragmentId());
	}

	private static boolean inside(View v, View root) {
		for (android.view.ViewParent p = v.getParent(); p != null; p = p.getParent()) if (p == root) return true;
		return false;
	}

	private static boolean has(View v, String text) {
		if ((v instanceof android.widget.TextView t) && text.contentEquals(t.getText())) return true;
		if (v instanceof ViewGroup g) {
			for (int i = 0; i < g.getChildCount(); i++) if (has(g.getChildAt(i), text)) return true;
		}
		return false;
	}

	/** The main screen is the grid, its tiles are the twelve categories, and Back from one is the grid again. */
	@Test
	public void theMainScreenIsAGrid() {
		ready();
		a.getPrefs().applyBooleanPref(MainActivityPrefs.SETTINGS_DESCRIPTIONS, false);
		a.showFragment(R.id.settings_fragment);
		run(600);
		SettingsFragment f = (SettingsFragment) a.getActiveFragment();
		assertTrue(f.isRootPage());
		assertEquals(12, me.aap.fermata.ui.view.SettingsNav.entries().size());
		for (var e : me.aap.fermata.ui.view.SettingsNav.entries()) assertTrue(e.title.toString(), e.icon != 0);
		int set = 0;
		for (var e : me.aap.fermata.ui.view.SettingsNav.entries()) if (e.setId != 0) set = e.setId;
		f.showCategory(set);
		run(300);
		assertFalse(f.isRootPage());
		assertTrue(f.onBackPressed());
		assertTrue(f.isRootPage());
	}
}
