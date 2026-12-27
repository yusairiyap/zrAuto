package me.aap.fermata.auto.cards;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.content.ComponentName;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Looper;
import android.support.v4.media.MediaBrowserCompat.MediaItem;
import android.support.v4.media.MediaDescriptionCompat;
import android.support.v4.media.MediaMetadataCompat;
import android.support.v4.media.session.PlaybackStateCompat;

import androidx.car.app.CarContext;
import androidx.car.app.HandshakeInfo;
import androidx.car.app.Screen;
import androidx.car.app.ScreenManager;
import androidx.car.app.SessionInfo;
import androidx.car.app.Session;
import androidx.car.app.media.MediaConstants;
import androidx.car.app.media.model.MediaPlaybackTemplate;
import androidx.car.app.model.BannerSection;
import androidx.car.app.model.ChipSection;
import androidx.car.app.model.CondensedSection;
import androidx.car.app.model.GridSection;
import androidx.car.app.model.MessageTemplate;
import androidx.car.app.model.RowSection;
import androidx.car.app.model.Section;
import androidx.car.app.model.SectionedItemTemplate;
import androidx.car.app.model.SpotlightSection;
import androidx.car.app.model.TabTemplate;
import androidx.car.app.model.Template;
import androidx.car.app.serialization.Bundler;
import androidx.car.app.testing.SessionController;
import androidx.car.app.testing.TestCarContext;
import androidx.lifecycle.Lifecycle;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowApplication;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import me.aap.fermata.media.service.FermataMediaService;

/** The screen of cards for a car of each level: what it is sent can be built, sent, and has nothing newer than it. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class CarCardsTest {
	private final CardPages.Listener none = new CardPages.Listener() {
		public void onItem(MediaItem i) {}
		public void onLook(CardPages.Look l) {}
		public void onPlayPause() {}
		public void onNext() {}
		public void onPlayer() {}
	};

	private static List<MediaItem> items() {
		List<MediaItem> l = new ArrayList<>();
		for (int i = 0; i < 9; i++) {
			Bundle b = new Bundle();
			b.putString("android.media.browse.CONTENT_STYLE_GROUP_TITLE_HINT", (i < 5) ? "Recently played" : "Your stations");
			b.putInt("android.media.browse.CONTENT_STYLE_SINGLE_ITEM_HINT", (i < 5) ? 2 : 1);
			l.add(new MediaItem(new MediaDescriptionCompat.Builder().setMediaId("car:" + i).setTitle((i == 3) ? "" : "Song " + i)
					.setSubtitle((i == 2) ? null : "Artist").setIconUri((i == 4) ? null : Uri.parse("content://me.aap.fermata/" + i)).setExtras(b).build(),
					(i == 1) ? MediaItem.FLAG_BROWSABLE : MediaItem.FLAG_PLAYABLE));
		}
		return l;
	}

	private static List<String> kinds(SectionedItemTemplate t) throws Exception {
		Bundler.toBundle(t);
		List<String> l = new ArrayList<>();
		for (Section<?> s : t.getSections()) l.add(s.getClass().getSimpleName());
		return l;
	}

	@Test
	public void eachLookCanBeSent() throws Exception {
		CardPages p = new CardPages(RuntimeEnvironment.getApplication(), 9, none);
		for (CardPages.Look l : CardPages.Look.values()) {
			String s = switch (l) {
				case CARDS -> CondensedSection.class.getSimpleName();
				case LIST -> RowSection.class.getSimpleName();
				default -> GridSection.class.getSimpleName();
			};
			assertEquals(List.of(ChipSection.class.getSimpleName(), s, s), kinds(p.page(items(), l, true)));
		}
		assertEquals(List.of("RowSection"), kinds(p.page(List.of(), CardPages.Look.CARDS, false)));
		assertEquals(List.of("RowSection", "RowSection"), kinds(p.folder("Playlist", items())));
	}

	@Test
	public void samplesHaveEveryPart() throws Exception {
		CardPages p = new CardPages(RuntimeEnvironment.getApplication(), 9, none);
		var m = new MediaMetadataCompat.Builder().putString(MediaMetadataCompat.METADATA_KEY_TITLE, "Song")
				.putString(MediaMetadataCompat.METADATA_KEY_ARTIST, "Artist").putLong(MediaMetadataCompat.METADATA_KEY_DURATION, 1000).build();
		var s = new PlaybackStateCompat.Builder().setState(PlaybackStateCompat.STATE_PLAYING, 500, 1).build();
		assertEquals(List.of(BannerSection.class.getSimpleName(), SpotlightSection.class.getSimpleName(), "CondensedSection", "GridSection",
				"GridSection", "GridSection"), kinds(p.samples(items(), m, s)));
		kinds(p.samples(items(), null, null));
		kinds(p.samples(items().subList(0, 1), m, null));
		kinds(p.samples(List.of(), null, null));
	}

	@Test
	public void anOlderCarGetsRowsAndCovers() throws Exception {
		CardPages p = new CardPages(RuntimeEnvironment.getApplication(), 8, none);
		assertEquals(List.of("GridSection", "RowSection"), kinds(p.page(items(), CardPages.Look.CARDS, false)));
		assertEquals(List.of("RowSection", "RowSection"), kinds(p.folder("Playlist", items())));
	}

	private static void run() {
		for (int i = 0; i < 300; i++) {
			shadowOf(Looper.getMainLooper()).idleFor(10, TimeUnit.MILLISECONDS);
			try {
				Thread.sleep(2);
			} catch (InterruptedException ex) {
				throw new AssertionError(ex);
			}
		}
	}

	private static Template top(CarContext ctx) {
		return ctx.getCarService(ScreenManager.class).getTop().onGetTemplate();
	}

	/** The whole way, from the car opening it to its player, with the app's own lists. */
	@Test
	public void opensInACar() throws Exception {
		FermataMediaService media = Robolectric.setupService(FermataMediaService.class);
		Intent bind = new Intent(FermataMediaService.ACTION_MEDIA_SERVICE).putExtra(FermataMediaService.INTENT_ATTR_NOTIF_COLOR, 0);
		ShadowApplication app = shadowOf(RuntimeEnvironment.getApplication());
		app.setComponentNameAndServiceForBindService(new ComponentName(RuntimeEnvironment.getApplication(), FermataMediaService.class), media.onBind(bind));

		for (int level : new int[]{7, 8, 9}) {
			TestCarContext ctx = TestCarContext.createCarContext(RuntimeEnvironment.getApplication());
			ReflectionHelpers.callInstanceMethod(CarContext.class, ctx, "updateHandshakeInfo",
					ClassParameter.from(HandshakeInfo.class, new HandshakeInfo("car", level)));
			Session s = new CarCardsService().onCreateSession(SessionInfo.DEFAULT_SESSION_INFO);
			SessionController c = new SessionController(s, ctx, new Intent());
			c.moveToState(Lifecycle.State.RESUMED);
			run();
			Template t = top(ctx);
			Bundler.toBundle(t);
			if (level < 8) {
				assertTrue(t instanceof MessageTemplate);
				continue;
			}
			assertTrue(level + ": " + t, t instanceof TabTemplate);
			TabTemplate tabs = (TabTemplate) t;
			assertEquals((level < 9) ? 3 : 4, tabs.getTabs().size());
			SectionedItemTemplate page = (SectionedItemTemplate) tabs.getTabContents().getTemplate();
			assertFalse("lists not loaded", page.isLoading());

			s.onNewIntent(new Intent(MediaConstants.ACTION_SHOW_MEDIA_PLAYBACK));
			run();
			t = top(ctx);
			Bundler.toBundle(t);
			assertTrue(level + ": " + t, t instanceof MediaPlaybackTemplate);
			c.moveToState(Lifecycle.State.DESTROYED);
		}
	}
}
