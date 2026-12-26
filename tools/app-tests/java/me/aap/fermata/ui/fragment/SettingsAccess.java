package me.aap.fermata.ui.fragment;

import java.util.Set;

/** What the settings tests need to see from outside the package. */
public final class SettingsAccess {
	private SettingsAccess() {
	}

	/** The titles the search knows of a page built in code. */
	public static Set<Integer> titles(int page) {
		return SettingsNative.titles(page);
	}
}
