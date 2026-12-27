package me.aap.fermata.auto.cards;

import static androidx.car.app.media.MediaConstants.ACTION_SHOW_MEDIA_PLAYBACK;

import android.content.Intent;
import android.support.v4.media.MediaBrowserCompat.MediaItem;
import android.support.v4.media.MediaMetadataCompat;
import android.support.v4.media.session.MediaControllerCompat;
import android.support.v4.media.session.MediaSessionCompat;
import android.support.v4.media.session.PlaybackStateCompat;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.car.app.CarAppService;
import androidx.car.app.CarContext;
import androidx.car.app.Screen;
import androidx.car.app.ScreenManager;
import androidx.car.app.Session;
import androidx.car.app.SessionInfo;
import androidx.car.app.media.MediaPlaybackManager;
import androidx.car.app.media.model.MediaPlaybackTemplate;
import androidx.car.app.model.Action;
import androidx.car.app.model.Header;
import androidx.car.app.model.MessageTemplate;
import androidx.car.app.model.SectionedItemTemplate;
import androidx.car.app.model.Tab;
import androidx.car.app.model.TabContents;
import androidx.car.app.model.TabTemplate;
import androidx.car.app.model.Template;
import androidx.car.app.validation.HostValidator;
import androidx.lifecycle.DefaultLifecycleObserver;
import androidx.lifecycle.LifecycleOwner;

import java.util.List;
import java.util.function.Supplier;

import me.aap.fermata.R;
import me.aap.fermata.media.service.CarBrowser;
import me.aap.fermata.media.service.FermataMediaServiceConnection;
import me.aap.fermata.media.service.MediaSessionCallback;
import me.aap.fermata.util.DiagnosticLog;
import me.aap.fermata.util.LogCat;

/**
 * A trial of the car's media screen built from the Car App Library's templates, where the small cards Spotify has are to be had. Off
 * unless switched on (Settings, Android Auto media screen): the service is disabled in the manifest, so no car sees it. The
 * media screen Android Auto draws itself is another and stays as it is.
 */
public class CarCardsService extends CarAppService {

	@NonNull
	@Override
	public HostValidator createHostValidator() {
		return HostValidator.ALLOW_ALL_HOSTS_VALIDATOR;
	}

	@NonNull
	@Override
	public Session onCreateSession(@NonNull SessionInfo info) {
		return new CardsSession();
	}

	private static final class CardsSession extends Session implements DefaultLifecycleObserver {
		@Nullable
		private FermataMediaServiceConnection con;
		@Nullable
		private MediaControllerCompat controller;
		private boolean closed;
		private TabsScreen tabs;
		private final MediaControllerCompat.Callback callback = new MediaControllerCompat.Callback() {
			private int state = -1;

			@Override
			public void onMetadataChanged(MediaMetadataCompat m) {
				if (tabs != null) tabs.playingChanged();
			}

			@Override
			public void onPlaybackStateChanged(PlaybackStateCompat s) {
				int now = CardPages.isPlaying(s) ? 1 : 0;
				if (now == state) return;
				state = now;
				if (tabs != null) tabs.playingChanged();
			}
		};

		CardsSession() {
			getLifecycle().addObserver(this);
		}

		@NonNull
		@Override
		public Screen onCreateScreen(@NonNull Intent intent) {
			CarContext ctx = getCarContext();
			DiagnosticLog.log(LogCat.HOST, "cards screen opened", "level=" + ctx.getCarAppApiLevel(), "action=" + intent.getAction());
			tabs = new TabsScreen(ctx, this);
			FermataMediaServiceConnection.connect(null).main().onCompletion((c, err) -> {
				if (err != null) {
					DiagnosticLog.e(LogCat.HOST, "cards screen has no player", err);
					return;
				}
				if (closed) {
					c.disconnect();
					return;
				}
				con = c;
				connected(c.getMediaSessionCallback().getSession());
			});
			return tabs;
		}

		private void connected(MediaSessionCompat session) {
			CarContext ctx = getCarContext();
			controller = new MediaControllerCompat(ctx, session.getSessionToken());
			controller.registerCallback(callback);
			if (ctx.getCarAppApiLevel() >= CardPages.MIN_LEVEL) {
				try {
					ctx.getCarService(MediaPlaybackManager.class).registerMediaPlaybackToken(session.getSessionToken());
				} catch (RuntimeException ex) {
					DiagnosticLog.e(LogCat.HOST, "cards screen player refused", ex);
				}
			}
			tabs.load();
		}

		@Override
		public void onNewIntent(@NonNull Intent intent) {
			if (ACTION_SHOW_MEDIA_PLAYBACK.equals(intent.getAction())) showPlayer();
		}

		@Override
		public void onDestroy(@NonNull LifecycleOwner owner) {
			closed = true;
			if (controller != null) controller.unregisterCallback(callback);
			if (con != null) con.disconnect();
			controller = null;
			con = null;
		}

		@Nullable
		MediaSessionCallback player() {
			return (con == null) ? null : con.getMediaSessionCallback();
		}

		void showPlayer() {
			ScreenManager m = getCarContext().getCarService(ScreenManager.class);
			if ((controller == null) || (m.getTop() instanceof PlayerScreen)) return;
			push(new PlayerScreen(getCarContext(), this));
		}

		/** A car takes five screens on each other at most. */
		void push(Screen s) {
			ScreenManager m = getCarContext().getCarService(ScreenManager.class);
			if (m.getStackSize() >= 4) m.pop();
			m.push(s);
		}
	}

	/** What the screens share: what a tap does, and an error in place of a crash. */
	private static abstract class CardsScreen extends Screen implements CardPages.Listener {
		final CardsSession session;
		final CardPages pages;

		CardsScreen(CarContext ctx, CardsSession session) {
			super(ctx);
			this.session = session;
			pages = new CardPages(ctx, ctx.getCarAppApiLevel(), this);
		}

		@NonNull
		@Override
		public final Template onGetTemplate() {
			int level = getCarContext().getCarAppApiLevel();
			if (level < CardPages.MIN_LEVEL) return message(getCarContext().getString(R.string.car_cards_old, level));
			try {
				return template();
			} catch (RuntimeException ex) {
				DiagnosticLog.e(LogCat.HOST, "cards screen failed", "level=" + level, "screen=" + getClass().getSimpleName(), ex);
				return message(getCarContext().getString(R.string.car_cards_failed, level));
			}
		}

		abstract Template template();

		private Template message(String text) {
			return new MessageTemplate.Builder(text).setHeader(new Header.Builder().setTitle(getCarContext().getString(R.string.car_cards))
					.setStartHeaderAction(Action.APP_ICON).build()).build();
		}

		void load(String id, java.util.function.Consumer<List<MediaItem>> to) {
			MediaSessionCallback cb = session.player();
			if (cb == null) return;
			cb.getCarList(id).main().onCompletion((l, err) -> {
				if (err != null) DiagnosticLog.w(LogCat.HOST, "cards screen list failed", "id=" + id, err);
				to.accept((l == null) ? List.of() : l);
				invalidate();
			});
		}

		@Override
		public void onItem(MediaItem i) {
			MediaSessionCallback cb = session.player();
			String id = i.getMediaId();
			if ((cb == null) || (id == null)) return;
			if (i.isBrowsable()) {
				CharSequence t = i.getDescription().getTitle();
				session.push(new FolderScreen(getCarContext(), session, id, (t == null) ? "" : t));
			} else {
				cb.onPlayFromMediaId(id, null);
			}
		}

		@Override
		public void onLook(CardPages.Look l) {
		}

		@Override
		public void onPlayPause() {
			MediaControllerCompat c = session.controller;
			if (c == null) return;
			if (CardPages.isPlaying(c.getPlaybackState())) c.getTransportControls().pause();
			else c.getTransportControls().play();
		}

		@Override
		public void onNext() {
			if (session.controller != null) session.controller.getTransportControls().skipToNext();
		}

		@Override
		public void onPlayer() {
			session.showPlayer();
		}
	}

	private static final class TabsScreen extends CardsScreen {
		private static final String SAMPLES = "samples";
		private String tab = CarBrowser.HOME;
		private CardPages.Look look = CardPages.Look.CARDS;
		@Nullable
		private List<MediaItem> items;
		/** The page asked for is another than the one shown: it starts at its top. */
		private boolean fresh = true;

		TabsScreen(CarContext ctx, CardsSession session) {
			super(ctx, session);
		}

		void load() {
			String t = tab;
			// The samples are of the songs on Home.
			load(SAMPLES.equals(t) ? CarBrowser.HOME : t, l -> {
				if (t.equals(tab)) items = l;
			});
		}

		void playingChanged() {
			if (SAMPLES.equals(tab)) invalidate();
		}

		@Override
		public void onLook(CardPages.Look l) {
			look = l;
			DiagnosticLog.log(LogCat.HOST, "cards screen look", "look=" + l);
			invalidate();
		}

		@Override
		Template template() {
			boolean cards = getCarContext().getCarAppApiLevel() >= CardPages.CARDS_LEVEL;
			SectionedItemTemplate page;
			if (items == null) {
				page = new SectionedItemTemplate.Builder().setLoading(true).build();
			} else if (SAMPLES.equals(tab)) {
				MediaControllerCompat c = session.controller;
				page = pages.samples(items, (c == null) ? null : c.getMetadata(), (c == null) ? null : c.getPlaybackState());
			} else {
				page = pages.page(items, look, !fresh);
				fresh = false;
			}
			TabTemplate.Builder b = new TabTemplate.Builder(new TabTemplate.TabCallback() {
				@Override
				public void onTabSelected(@NonNull String id) {
					tab = id;
					items = null;
					fresh = true;
					invalidate();
					load();
				}
			}).setHeaderAction(Action.APP_ICON);
			b.addTab(tab(CarBrowser.HOME, R.string.home, R.drawable.home_page));
			b.addTab(tab(CarBrowser.BROWSE, R.string.car_tab_browse, R.drawable.search));
			b.addTab(tab(CarBrowser.LIBRARY, R.string.car_tab_library, R.drawable.media_library));
			if (cards) {
				b.addTab(tab(SAMPLES, R.string.car_cards_samples, R.drawable.new_releases));
				b.setEndAction(pages.action(R.drawable.music, this::onPlayer));
			}
			return b.setActiveTabContentId(tab).setTabContents(new TabContents.Builder(page).build()).build();
		}

		private Tab tab(String id, int title, int icon) {
			return new Tab.Builder().setContentId(id).setTitle(getCarContext().getString(title)).setIcon(pages.icon(icon)).build();
		}
	}

	private static final class FolderScreen extends CardsScreen {
		private final CharSequence title;
		@Nullable
		private List<MediaItem> items;

		FolderScreen(CarContext ctx, CardsSession session, String id, CharSequence title) {
			super(ctx, session);
			this.title = title;
			load(id, l -> items = l);
		}

		@Override
		Template template() {
			if (items != null) return pages.folder(title, items);
			return new SectionedItemTemplate.Builder().setLoading(true)
					.setHeader(new Header.Builder().setTitle(title).setStartHeaderAction(Action.BACK).build()).build();
		}
	}

	/** The car's own player, of what the media session says. */
	private static final class PlayerScreen extends CardsScreen {

		PlayerScreen(CarContext ctx, CardsSession session) {
			super(ctx, session);
		}

		@Override
		Template template() {
			String queue = getCarContext().getString(R.string.music_queue);
			Supplier<Screen> list = () -> new FolderScreen(getCarContext(), session, CarBrowser.QUEUE, queue);
			return new MediaPlaybackTemplate.Builder().setHeader(new Header.Builder().setStartHeaderAction(Action.BACK)
					.setTitle(getCarContext().getString(R.string.car_cards))
					.addEndHeaderAction(pages.action(R.drawable.queue_music, () -> session.push(list.get()))).build()).build();
		}
	}
}
