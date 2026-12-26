package me.aap.fermata.ui.home.widget;

import android.text.format.DateUtils;
import android.widget.ImageView;
import android.widget.LinearLayout;

import java.util.ArrayList;
import java.util.List;

import me.aap.fermata.R;
import me.aap.fermata.discover.NewReleases;
import me.aap.fermata.discover.Song;
import me.aap.fermata.discover.Trending;
import me.aap.fermata.ui.home.HomeHost;
import me.aap.fermata.ui.home.HomeOption;
import me.aap.fermata.ui.home.HomeWidgetType;
import me.aap.fermata.util.NetworkState;

/** The latest songs of the artists the user plays, or what is trending: a tap plays it with the others behind it. */
final class NewReleasesWidget extends SongsWidget {
	private static final int TRENDING = 1;
	private boolean loadingTrending;

	NewReleasesWidget(HomeHost host, HomeWidgetType type) {
		super(host, type);
	}

	private boolean isTrending() {
		return optInt("source", 0) == TRENDING;
	}

	@Override
	protected void addHeaderExtras(LinearLayout head) {
		ImageView refresh = iconButton(R.drawable.refresh, 30, ROLE_SECONDARY, R.string.home_refresh, () -> load(true));
		head.addView(refresh);
	}

	@Override
	protected List<HomeOption> getOptions() {
		List<HomeOption> l = new ArrayList<>();
		l.add(HomeOption.choice("source", ctx.getString(R.string.home_opt_based_on), 0,
				ctx.getString(R.string.home_new_artists), ctx.getString(R.string.car_trending)));
		l.addAll(super.getOptions());
		l.add(HomeOption.button(ctx.getString(R.string.home_opt_more_settings), () -> open(R.id.car_media_fragment)));
		return l;
	}

	@Override
	protected List<Tile> tiles() {
		boolean trending = isTrending();
		List<Song> songs = trending ? Trending.cached() : NewReleases.get().list();
		String name = ctx.getString(trending ? R.string.car_trending : R.string.new_releases);
		boolean dates = !trending && !NewReleases.get().isGeneral();
		long now = System.currentTimeMillis();
		List<Tile> l = new ArrayList<>(songs.size());
		for (int i = 0; i < songs.size(); i++) {
			Song s = songs.get(i);
			String sub = s.shownArtist();
			if (dates && (s.time > 0)) {
				CharSequence ago = DateUtils.getRelativeTimeSpanString(s.time, now, DateUtils.DAY_IN_MILLIS, DateUtils.FORMAT_ABBREV_ALL);
				sub = (sub == null) ? ago.toString() : sub + " · " + ago;
			}
			l.add(songTile(songs, i, sub, name));
		}
		return l;
	}

	@Override
	protected CharSequence emptyText() {
		return ctx.getString(NetworkState.isOnline() ? R.string.home_new_empty : R.string.radio_needs_network);
	}

	@Override
	protected boolean isLoading() {
		return isTrending() ? loadingTrending : NewReleases.get().isLoading();
	}

	@Override
	protected void listen(Runnable r, boolean on) {
		if (on) NewReleases.get().addListener(r);
		else NewReleases.get().removeListener(r);
	}

	@Override
	protected void freshen() {
		load(false);
	}

	private void load(boolean force) {
		if (!isTrending()) {
			NewReleases.get().refresh(act().getLib(), force);
			return;
		}
		if (loadingTrending || !NetworkState.isOnline()) return;
		loadingTrending = true;
		render();
		Trending.load().onCompletion((l, err) -> {
			loadingTrending = false;
			render();
		});
	}
}
