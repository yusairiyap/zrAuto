package me.aap.fermata.ui.home.widget;

import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;

import java.util.ArrayList;
import java.util.List;

import me.aap.fermata.R;
import me.aap.fermata.discover.PlayHistory;
import me.aap.fermata.discover.Song;
import me.aap.fermata.ui.home.HomeHost;
import me.aap.fermata.ui.home.HomeOption;
import me.aap.fermata.ui.home.HomeWidgetType;
import me.aap.fermata.ui.view.TopToast;
import me.aap.utils.ui.UiUtils;

/** The songs played last: a tap plays one, with the others behind it. */
public class RecentWidget extends SongsWidget {
	private View clear;

	RecentWidget(HomeHost host, HomeWidgetType type) {
		super(host, type);
	}

	protected List<Song> songs() {
		return PlayHistory.get().recent();
	}

	protected int clearTitle() {
		return R.string.recent_clear;
	}

	/** Asks, and empties Most played or Recently played; the other one stays. */
	public static void clear(android.content.Context ctx, boolean most) {
		int icon = most ? R.drawable.most_played : R.drawable.history;
		UiUtils.showQuestion(ctx, most ? R.string.most_clear : R.string.recent_clear,
				most ? R.string.most_clear_question : R.string.recent_clear_question, icon).onSuccess(v -> {
			if (most) PlayHistory.get().clearMost();
			else PlayHistory.get().clearRecent();
			TopToast.show(icon, most ? R.string.most_cleared : R.string.recent_cleared);
		});
	}

	/** How often {@code s} was played, where that is what the card is about. */
	protected String countOf(Song s) {
		return null;
	}

	@Override
	protected void addHeaderExtras(LinearLayout head) {
		ImageView b = iconButton(R.drawable.delete, 30, ROLE_SECONDARY, clearTitle(), () -> clear(act().getContext(), hasBars()));
		trackSoft(b, 15);
		head.addView(b);
		clear = b;
	}

	@Override
	protected List<HomeOption> getOptions() {
		List<HomeOption> l = super.getOptions();
		l.add(HomeOption.button(ctx.getString(R.string.home_opt_more_settings), () -> open(R.id.discover_fragment)));
		return l;
	}

	@Override
	protected List<Tile> tiles() {
		List<Song> songs = songs();
		clear.setVisibility(songs.isEmpty() ? View.GONE : View.VISIBLE);
		String name = ctx.getString(getType().name);
		List<Tile> l = new ArrayList<>(songs.size());
		int top = 1;
		for (Song s : songs) top = Math.max(top, s.plays);
		for (int i = 0; i < songs.size(); i++) {
			Song s = songs.get(i);
			l.add(songTile(songs, i, s.shownArtist(), name, countOf(s), (float) s.plays / top));
		}
		return l;
	}

	@Override
	protected CharSequence emptyText() {
		return ctx.getString(emptyRes());
	}

	protected int emptyRes() {
		return PlayHistory.isRecording() ? R.string.home_recent_empty : R.string.home_recent_off;
	}

	@Override
	protected void listen(Runnable r, boolean on) {
		if (on) PlayHistory.get().addListener(r);
		else PlayHistory.get().removeListener(r);
	}
}
