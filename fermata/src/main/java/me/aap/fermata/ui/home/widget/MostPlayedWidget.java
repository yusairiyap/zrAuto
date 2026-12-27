package me.aap.fermata.ui.home.widget;

import java.text.NumberFormat;
import java.util.List;

import me.aap.fermata.R;
import me.aap.fermata.discover.PlayHistory;
import me.aap.fermata.discover.Song;
import me.aap.fermata.ui.home.HomeHost;
import me.aap.fermata.ui.home.HomeWidgetType;

/** The songs played most, each with how often. */
final class MostPlayedWidget extends RecentWidget {
	MostPlayedWidget(HomeHost host, HomeWidgetType type) {
		super(host, type);
	}

	@Override
	protected List<Song> songs() {
		return PlayHistory.get().most();
	}

	@Override
	protected boolean hasBars() {
		return true;
	}

	@Override
	protected String countOf(Song s) {
		return NumberFormat.getIntegerInstance().format(s.plays);
	}

	@Override
	protected int clearTitle() {
		return R.string.most_clear;
	}

	@Override
	protected int emptyRes() {
		return PlayHistory.isCounting() ? R.string.home_most_empty : R.string.home_most_off;
	}
}
