package me.aap.fermata.ui.home.widget;

import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.text.format.DateUtils;
import android.view.View;
import android.view.animation.LinearInterpolator;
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
import me.aap.fermata.ui.view.TopToast;
import me.aap.fermata.util.NetworkState;
import me.aap.utils.async.FutureSupplier;

/** The latest songs of the artists the user plays, or what is trending: a tap plays it with the others behind it. */
final class NewReleasesWidget extends SongsWidget {
	private static final int TRENDING = 1;
	private boolean loadingTrending;
	private ImageView refresh;
	private ObjectAnimator turning;
	private boolean asked;

	NewReleasesWidget(HomeHost host, HomeWidgetType type) {
		super(host, type);
	}

	private boolean isTrending() {
		return optInt("source", 0) == TRENDING;
	}

	@Override
	protected void addHeaderExtras(LinearLayout head) {
		refresh = iconButton(R.drawable.refresh, 30, ROLE_SECONDARY, R.string.home_refresh, () -> load(true));
		trackSoft(refresh, 15);
		head.addView(refresh);
	}

	@Override
	protected List<HomeOption> getOptions() {
		List<HomeOption> l = new ArrayList<>();
		l.add(HomeOption.choice("source", ctx.getString(R.string.home_opt_based_on), 0,
				ctx.getString(R.string.home_new_artists), ctx.getString(R.string.car_trending)));
		l.addAll(super.getOptions());
		l.add(HomeOption.button(ctx.getString(R.string.home_opt_more_settings), () -> open(R.id.discover_fragment)));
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
		return ctx.getString(NetworkState.isOnline() ? R.string.home_new_empty : R.string.no_network_now);
	}

	@Override
	protected boolean isLoading() {
		return isTrending() ? loadingTrending : NewReleases.get().isLoading();
	}

	@Override
	protected boolean isAsked() {
		return asked;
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

	/** The refresh button turns for as long as it is being looked for, and then comes to rest. */
	@Override
	protected void onWaiting(boolean on) {
		if (!on) asked = false;
		if (refresh == null) return;
		if (turning != null) turning.cancel();
		turning = null;
		if (on) {
			turning = ObjectAnimator.ofFloat(refresh, View.ROTATION, 0f, 360f);
			turning.setDuration(900);
			turning.setRepeatCount(ValueAnimator.INFINITE);
			turning.setInterpolator(new LinearInterpolator());
			turning.start();
		} else {
			float at = refresh.getRotation() % 360f;
			refresh.setRotation(at);
			refresh.animate().rotation((at == 0f) ? 0f : 360f).setDuration(Math.round((360f - at) * 1.6f)).start();
		}
	}

	@Override
	protected void onInactive() {
		super.onInactive();
		// Nothing turns out of sight; it goes on when the card is back and still looking.
		if (turning != null) turning.pause();
	}

	@Override
	protected void onActive() {
		super.onActive();
		if (turning != null) turning.resume();
	}

	private void load(boolean force) {
		if (force && !NetworkState.isOnline()) {
			TopToast.show(R.drawable.network_off, R.string.no_network_now);
			return;
		}
		if (force) {
			asked = true;
			// Already being looked for by itself: seen as asked for from now on.
			if (isLoading()) render();
		}
		if (!isTrending()) {
			FutureSupplier<Integer> f = NewReleases.get().refresh(act().getLib(), force);
			if (force && (f != null)) f.main().onCompletion((n, err) -> {
				if (err != null) TopToast.show(R.drawable.network_weak, R.string.home_new_failed);
				else if (n == 0) TopToast.show(R.drawable.new_releases, R.string.home_new_found_none);
				else TopToast.show(R.drawable.new_releases, ctx.getResources().getQuantityString(R.plurals.home_new_found, n, n));
			});
			return;
		}
		if (loadingTrending || !NetworkState.isOnline()) return;
		loadingTrending = true;
		render();
		Trending.load(force).onCompletion((l, err) -> {
			loadingTrending = false;
			render();
			if (!force) return;
			if ((err != null) || l.isEmpty()) TopToast.show(R.drawable.network_weak, R.string.home_new_failed);
			else TopToast.show(R.drawable.trending, R.string.home_trending_done);
		});
	}
}
