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
class RecentWidget extends SongsWidget {
	private View clear;

	RecentWidget(HomeHost host, HomeWidgetType type) {
		super(host, type);
	}

	protected List<Song> songs() {
		return PlayHistory.get().list();
	}

	/** How often {@code s} was played, where that is what the card is about. */
	protected String countOf(Song s) {
		return null;
	}

	@Override
	protected void addHeaderExtras(LinearLayout head) {
		ImageView b = iconButton(R.drawable.delete, 30, ROLE_SECONDARY, R.string.play_history_clear, () ->
				UiUtils.showQuestion(act().getContext(), R.string.play_history_clear, R.string.play_history_clear_question, R.drawable.history)
						.onSuccess(v -> {
							PlayHistory.get().clear();
							TopToast.show(R.drawable.history, R.string.play_history_cleared);
						}));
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
		for (int i = 0; i < songs.size(); i++) l.add(songTile(songs, i, songs.get(i).shownArtist(), name, countOf(songs.get(i))));
		return l;
	}

	@Override
	protected CharSequence emptyText() {
		return ctx.getString(PlayHistory.isRecording() ? emptyRes() : R.string.home_recent_off);
	}

	protected int emptyRes() {
		return R.string.home_recent_empty;
	}

	@Override
	protected void listen(Runnable r, boolean on) {
		if (on) PlayHistory.get().addListener(r);
		else PlayHistory.get().removeListener(r);
	}
}
