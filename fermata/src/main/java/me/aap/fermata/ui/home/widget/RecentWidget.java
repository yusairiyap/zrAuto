package me.aap.fermata.ui.home.widget;

import java.util.ArrayList;
import java.util.List;

import me.aap.fermata.R;
import me.aap.fermata.discover.PlayHistory;
import me.aap.fermata.discover.Song;
import me.aap.fermata.ui.home.HomeHost;
import me.aap.fermata.ui.home.HomeOption;
import me.aap.fermata.ui.home.HomeWidgetType;

/** The songs played last (or most): a tap plays one, with the others behind it. */
final class RecentWidget extends SongsWidget {
	private static final int MOST = 1;

	RecentWidget(HomeHost host, HomeWidgetType type) {
		super(host, type);
	}

	@Override
	protected List<HomeOption> getOptions() {
		List<HomeOption> l = new ArrayList<>();
		l.add(HomeOption.choice("order", ctx.getString(R.string.home_opt_order), 0,
				ctx.getString(R.string.home_recent_last), ctx.getString(R.string.home_recent_most)));
		l.addAll(super.getOptions());
		l.add(HomeOption.button(ctx.getString(R.string.home_opt_more_settings), () -> open(R.id.car_media_fragment)));
		return l;
	}

	@Override
	protected List<Tile> tiles() {
		List<Song> songs = PlayHistory.get().list();
		if (optInt("order", 0) == MOST) songs.sort((a, b) -> Integer.compare(b.plays, a.plays));
		String name = ctx.getString(R.string.recently_played);
		List<Tile> l = new ArrayList<>(songs.size());
		for (int i = 0; i < songs.size(); i++) l.add(songTile(songs, i, songs.get(i).shownArtist(), name));
		return l;
	}

	@Override
	protected CharSequence emptyText() {
		return ctx.getString(PlayHistory.isRecording() ? R.string.home_recent_empty : R.string.home_recent_off);
	}

	@Override
	protected void listen(Runnable r, boolean on) {
		if (on) PlayHistory.get().addListener(r);
		else PlayHistory.get().removeListener(r);
	}
}
