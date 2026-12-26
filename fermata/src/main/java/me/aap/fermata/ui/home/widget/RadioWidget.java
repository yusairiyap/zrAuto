package me.aap.fermata.ui.home.widget;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import me.aap.fermata.R;
import me.aap.fermata.action.Action;
import me.aap.fermata.discover.Mood;
import me.aap.fermata.discover.RadioPlayer;
import me.aap.fermata.discover.Song;
import me.aap.fermata.ui.home.HomeHost;
import me.aap.fermata.ui.home.HomeOption;
import me.aap.fermata.ui.home.HomeWidgetType;

/** Radio: from the song that plays, the stations started before, and moods. */
final class RadioWidget extends SongsWidget {
	RadioWidget(HomeHost host, HomeWidgetType type) {
		super(host, type);
	}

	@Override
	protected List<HomeOption> getOptions() {
		List<HomeOption> l = new ArrayList<>();
		l.add(HomeOption.sw("now", ctx.getString(R.string.radio_from_playing), true));
		l.add(HomeOption.sw("recent", ctx.getString(R.string.radio_recent), true));
		l.add(HomeOption.sw("moods", ctx.getString(R.string.radio_moods), true));
		l.addAll(super.getOptions());
		return l;
	}

	@Override
	protected List<Tile> tiles() {
		List<Tile> l = new ArrayList<>();
		Set<String> seen = new HashSet<>();
		if (optBool("now", true)) {
			Song s = Song.of(Action.getFavoritableItem(act()));
			if ((s != null) && (s.videoId() != null)) {
				seen.add(s.id);
				l.add(new Tile("now " + s.id, ctx.getString(R.string.radio_from_playing), s.shownTitle(), s, 0, 0, true, () -> startRadio(s), null));
			}
		}
		boolean moods = optBool("moods", true);
		if (optBool("recent", true)) {
			for (Song s : RadioPlayer.get().list()) {
				Mood m = RadioPlayer.moodOf(s);
				if (((m != null) && moods) || !seen.add(s.id)) continue;
				if (m != null) l.add(mood(m));
				else l.add(new Tile(s.id, RadioPlayer.nameOf(ctx, s), s.shownArtist(), s, 0, 0, true, () -> startRadio(s), () -> showMenu(s)));
			}
		}
		if (moods) for (Mood m : Mood.values()) l.add(mood(m));
		return l;
	}

	private Tile mood(Mood m) {
		Song s = RadioPlayer.stationOf(m);
		return new Tile(s.id, ctx.getString(m.title), null, null, m.icon, m.color, true, () -> startRadio(s), null);
	}

	private void showMenu(Song s) {
		act().getContextMenu().show(b -> {
			b.setTitle(RadioPlayer.nameOf(ctx, s));
			b.addItem(R.id.radio_start, R.drawable.radio, R.string.radio_start).setHandler(i -> {
				startRadio(s);
				return true;
			});
			b.addItem(R.id.radio_forget, R.drawable.home_row_remove, R.string.radio_forget).setHandler(i -> {
				RadioPlayer.get().forget(s.id);
				return true;
			});
		});
	}

	@Override
	protected CharSequence emptyText() {
		return ctx.getString(R.string.radio_nothing_playing);
	}

	@Override
	protected void listen(Runnable r, boolean on) {
		if (on) RadioPlayer.get().addListener(r);
		else RadioPlayer.get().removeListener(r);
	}
}
