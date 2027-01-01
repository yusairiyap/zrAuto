package me.aap.fermata.addon.web.yt;

import static me.aap.fermata.media.pref.MediaPrefs.MEDIA_ENG_YT;
import static me.aap.fermata.util.Utils.dynCtx;
import static me.aap.utils.async.Completed.completed;
import static me.aap.utils.async.Completed.completedVoid;

import android.content.Context;
import android.content.res.Resources;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.net.Uri;
import android.os.SystemClock;
import android.support.v4.media.MediaMetadataCompat;
import android.support.v4.media.session.PlaybackStateCompat;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.res.ResourcesCompat;
import androidx.media.AudioFocusRequestCompat;

import com.google.android.play.core.splitcompat.SplitCompat;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

import me.aap.fermata.addon.music.MusicPlayer;
import me.aap.fermata.addon.music.MusicQueue;
import me.aap.fermata.addon.music.MusicTrackItem;
import me.aap.fermata.addon.web.FermataChromeClient;
import me.aap.fermata.addon.web.R;
import me.aap.fermata.addon.web.yt.YoutubeAddon.VideoScale;
import me.aap.fermata.media.engine.BufferingIndicator;
import me.aap.fermata.media.engine.MediaEngine;
import me.aap.fermata.media.engine.VideoQualityOption;
import me.aap.fermata.media.lib.DefaultMediaLib;
import me.aap.fermata.media.lib.ExtPlayable;
import me.aap.fermata.media.lib.ExtRoot;
import me.aap.fermata.media.lib.MediaLib;
import me.aap.fermata.media.lib.MediaLib.BrowsableItem;
import me.aap.fermata.media.lib.MediaLib.PlayableItem;
import me.aap.fermata.media.pref.BrowsableItemPrefs;
import me.aap.fermata.media.service.MediaSessionCallback;
import me.aap.fermata.media.service.PlaybackResume;
import me.aap.fermata.ui.activity.MainActivityDelegate;
import me.aap.fermata.ui.view.NetworkIssuePopup;
import me.aap.fermata.ui.view.VideoView;
import me.aap.fermata.util.DiagnosticLog;
import me.aap.fermata.util.LogCat;
import me.aap.fermata.util.PlayLog;
import me.aap.fermata.ytdl.YtDownloadMenu;
import me.aap.fermata.ytdl.YtDownloads;
import me.aap.fermata.ytdl.YtOffline;
import me.aap.utils.async.FutureSupplier;
import me.aap.utils.log.Log;
import me.aap.utils.text.SharedTextBuilder;
import me.aap.utils.ui.UiUtils;
import me.aap.utils.ui.fragment.ActivityFragment;
import me.aap.utils.ui.fragment.GenericFragment;
import me.aap.utils.ui.menu.OverlayMenu;
import me.aap.utils.ui.menu.OverlayMenuItem;
import me.aap.utils.vfs.VirtualResource;
import me.aap.utils.vfs.generic.GenericFileSystem;

/**
 * @author Andrey Pavlenko
 */
class YoutubeMediaEngine implements MediaEngine, OverlayMenu.SelectionHandler {
	private static final int VIDEO_QUALITY_MASK = 1 << 31;
	/** Marks a quality menu item's data as a player API level name -- see videoQualityMenu(). */
	private static final String QUALITY_LEVEL_PREFIX = "ytq:";
	/** A Quality card choice from the page's own settings menu, by its index there. */
	private static final String DOM_QUALITY_PREFIX = "ytdom:";
	private static final String ID = "youtube";
	private static final String CURRENT_ID = ID + ":current";
	private static final String NEXT_ID = ID + ":next";
	private static final String PREV_ID = ID + ":prev";
	private static final String END_ID = ID + ":end";
	private final YoutubeWebView web;
	private final MediaSessionCallback cb;
	private final ExtRoot mediaRoot;
	private final YoutubeItem next;
	private final YoutubeItem prev;
	private final YoutubeItem end;
	private YoutubeItem current;
	private String qualityUrl;
	// The video the user picked a quality for by hand (the quality menu): the preferred-quality
	// setting leaves that video alone, see playing().
	@Nullable
	private String manualQualityVideoId;
	private boolean ignorePause;
	// See paused() below: how long after our own start() or the page's own last confirmed playing()
	// a page-reported pause is still treated as suspect, and how many times it's retried before
	// being trusted as a real pause. Kept to one retry -- confirmed on-device that a window too
	// small for YouTube to sustain playback under makes each retry produce its own brief, audible
	// play/stop blip, and doubling that up before giving up sounded worse than the original pause.
	private static final long PLAY_RETRY_GRACE_MS = 2000L;
	private static final int MAX_PLAY_RETRIES = 1;
	// How long a playing() confirmation must hold, with no intervening pause, before the retry
	// budget is considered "spent" and safe to refill -- see playing() below. Without this, a
	// persistent condition the page keeps refusing to stay playing under (e.g. a window too small
	// for YouTube to run video in) turns retrying into an unbounded loop: each retry's own
	// playing() confirmation would otherwise refill the budget right before the next pause spends
	// it again, one attempt at a time, forever.
	private static final long RETRY_BUDGET_REFILL_MS = 4000L;
	private long lastActivePlayTime;
	private long lastPausedTime;
	private int playRetries;
	// Set once the retry above is spent and the page still won't hold playback -- the WebView's
	// size at that moment, so a further pause at the same size (or smaller) skips straight to
	// honoring it instead of re-attempting play() and producing the same blip again. Cleared once
	// the WebView is bigger than this (playing() below) or the user explicitly asks to play again
	// (start() below), either of which deserves a fresh attempt. 0 means not currently blocked.
	private int blockedWidth;
	private int blockedHeight;
	// Attempt counter for YoutubeAddon#getPendingVideoId() corrections -- see playing() below. The
	// target id itself lives on the addon (YoutubeVideoItem#loadInFragment() needs to set it before
	// any YoutubeMediaEngine instance necessarily even exists yet), but this counter is purely this
	// engine/page session's own bookkeeping and doesn't need to be shared.
	private int pendingCorrections;
	private static final int MAX_PENDING_CORRECTIONS = 3;
	// The video id last confirmed actually playing (see playing() below) -- unlike pendingVideoId,
	// always kept up to date once a mismatch settles, so ended()'s Repeat One branch has a reliable
	// answer for "which video am I supposed to be looping" that doesn't depend on reading the page's
	// URL at the exact, possibly-racy moment a video ends (by then YouTube's own navigation may
	// already be underway).
	@Nullable
	private String currentVideoId;
	// Set immediately before asking the page to navigate on its own (prepare()'s next/prev branches,
	// used when there's no queue item -- see queueAwareNextPlayable()/queueAwarePrevPlayable()),
	// where the resulting video id can't be known ahead of time and so can't be armed via
	// YoutubeAddon#setPendingVideoId(). Consumed by the very next playing() call: bypasses both the
	// pendingVideoId and "unexpected transition" checks below entirely and just accepts whatever
	// video comes back as the new legitimate baseline, since the app itself explicitly asked YouTube
	// to navigate -- without this, that same call would misread its own requested navigation as an
	// unrequested one and react to it (see queueTransitionPending below for what that reaction does).
	private boolean expectingPageNav;
	// Set while an "unexpected transition" (see playing() below) is already being resolved through
	// cb.onEngineEnded()'s queue-item branch, up to prepare() re-taking control of navigation.
	// YouTube's own autonav can keep moving through several further videos in the async gap between
	// that onEngineEnded() call and its eventual queueAwareNextPlayable() resolution actually
	// reaching prepare() -- without this flag, every one of those further moves would re-match the
	// same "unexpected transition" condition and stack another concurrent onEngineEnded() resolution
	// on top of the one already in flight, each racing the others to call prepare() with its own idea
	// of what should play next. That runaway cascade is what produced a transition overlay that never
	// clears and rapid, unrelated video changes. While set, playing() just keeps currentVideoId fresh
	// and lets the video play rather than reacting again.
	private boolean queueTransitionPending;
	// The title the player reported for currentVideoId alongside its last "playing" event -- see
	// playing() below. null when the player didn't have one for the current video.
	@Nullable
	private String currentVideoTitle;
	// Whether restoreUserQuality() has run once for this page -- see YoutubeWebView#USER_QUALITY_JS.
	private boolean userQualityChecked;
	// The channel the player reported alongside currentVideoTitle, or null.
	@Nullable
	private String currentVideoAuthor;
	// Set by pause() when the pause came from the app itself (the control panel, a hardware/Bluetooth
	// media button, Android Auto's own transport controls -- anything routed through
	// MediaSessionCallback#onPause()), as opposed to the page pausing on its own. Consumed by
	// paused() below, which is reached either way, to tell those two apart.
	private boolean appRequestedPause;
	// SystemClock.elapsedRealtime() of the last pause the page reported that the app never asked for
	// -- what an Android Auto host interruption (a reversing/360 camera or the car's own system
	// taking the projected screen) looks like from here: the page stops playing on its own, with no
	// transport command behind it and nothing to ever start it again. 0 when the last pause was the
	// app's/user's own, or nothing has paused since the last start(). Read by YoutubeFragment's
	// interruption handling -- see YoutubeFragment#onHostInterruptionEnded().
	private long lastExternalPauseTime;
	// The video the user last tapped on the page (a thumbnail, a search result, a related video) and
	// when (SystemClock.elapsedRealtime()) -- reported by the page the moment the tap happens, see
	// YoutubeWebView's fermataUserPicked(). Kept on this side, rather than only as the page's own
	// 4-second "recent click" flag, because the video a tap leads to can take much longer than that
	// to actually start (an ad first, a slow load) and a full document load wipes the page's flag
	// entirely: in both cases the tapped video used to be mistaken for YouTube's own autonav and
	// swapped for the next Favorites/Playlist item. Cleared once that video is actually playing, when
	// the app itself navigates somewhere (prepare()), or after USER_PICK_WINDOW_MS.
	@Nullable
	private String userPickedVideoId;
	private long userPickedTime;
	private static final long USER_PICK_WINDOW_MS = 90_000L;

	/**
	 * How long the video may sit buffering, while the session says it's playing, before the network
	 * is blamed out loud (see {@link #waiting()}). Long enough that a seek, the start of a video or
	 * an ordinary hiccup never gets there.
	 */
	/**
	 * The same for an ad or a switch to the next video, which load on their own schedule and
	 * shouldn't be blamed on the network right away.
	 */
	// An ad is on the page / the app asked for another video and it hasn't started yet.
	private boolean adActive;
	private boolean switching;
	// When the page last reported buffering with no 'playing' since; 0 when not buffering.
	private long waitingSince;
	private final Runnable stallCheck = this::stallCheck;

	public YoutubeMediaEngine(YoutubeWebView web, MainActivityDelegate a) {
		this.web = web;
		cb = a.getMediaSessionCallback();
		mediaRoot = new ExtRoot("youtube", a.getLib());
		next = new Placeholder(NEXT_ID, "http://youtube.com/next");
		prev = new Placeholder(PREV_ID, "http://youtube.com/prev");
		end = new Placeholder(END_ID, "http://youtube.com/end") {
			@NonNull
			@Override
			public FutureSupplier<PlayableItem> getNextPlayable() {
				return queueAwareNextPlayable();
			}

			@NonNull
			@Override
			public FutureSupplier<PlayableItem> getPrevPlayable() {
				return queueAwarePrevPlayable();
			}
		};
	}

	// The last video that played (what the "end" placeholder stands for between two videos).
	@Nullable
	private Current lastCurrent;

	/** The engine's current item becomes the "between videos" placeholder, showing the video just over. */
	private void toEnd() {
		current = end;
		end.refreshMetadata();
	}

	/**
	 * The page's video stopped to wait for data. Mostly a beat at a seek or a video's start; when it
	 * lasts (see {@code OfflineFallback#stallMs}) while playback is supposed to be going, the connection is lost or
	 * too slow, and the driver is told so rather than left with silence -- see NetworkIssuePopup.
	 */
	void waiting(@Nullable String page) {
		if (cb.getEngine() != this) return;
		if (waitingSince == 0) {
			waitingSince = SystemClock.elapsedRealtime();
			// Whether the page was really hidden (another tab showing) -- see attachListeners().
			DiagnosticLog.log(LogCat.YT, "buffering", "id=" + currentVideoId, "page=" + page);
		}
		web.removeCallbacks(stallCheck);
		web.postDelayed(stallCheck, me.aap.fermata.ytdl.OfflineFallback.stallMs());
		// The spinners (Music tab's play button, the video's own), not the session's state.
		BufferingIndicator.setBuffering(true);
	}

	private void stallCheck() {
		if ((waitingSince == 0) || (cb.getEngine() != this) || !wantsToPlay()) return;
		if (NetworkIssuePopup.isShown()) return;
		long waited = SystemClock.elapsedRealtime() - waitingSince;
		boolean loadingOther = adActive || switching || expectingPageNav ||
				(web.getAddon().getPendingVideoId() != null);
		// Loading the next video or an ad: only blamed on the network once it drags on.
		if (loadingOther && (waited < me.aap.fermata.ytdl.OfflineFallback.startMs())) {
			web.postDelayed(stallCheck, me.aap.fermata.ytdl.OfflineFallback.startMs() - waited);
			return;
		}

		DiagnosticLog.log(LogCat.YT, "stalled", "id=" + currentVideoId, "for=" + (waited / 1000) + 's');
		me.aap.fermata.util.NetworkState.markStalled();
		MainActivityDelegate a = MainActivityDelegate.get(web.getContext());
		// A switch that never got going: it is the video asked for that is stuck, not the one before it.
		String pending = web.getAddon().getPendingVideoId();
		String id = (pending != null) ? pending : currentVideoId;

		// Downloaded: carries on from the file, from the very same spot -- no popup needed.
		if ((id != null) && YtOffline.hasCopy(id)) {
			web.getPosition().main().onCompletion((pos, err) -> {
				if (cb.getEngine() != this) return;
				toFile(a, id, ((pos == null) || (pending != null)) ? 0 : pos);
			});
			return;
		}

		// Settings > Playback asks to go on with what's downloaded by itself.
		if (me.aap.fermata.ytdl.OfflineFallback.onStall(a)) return;

		boolean fullscreen = getFullScreenView() != null;
		if (NetworkIssuePopup.isPlaybackScreen(a, fullscreen) ||
				(a.getActiveFragment() instanceof YoutubeFragment)) {
			NetworkIssuePopup.show(a, web::reload);
		}
	}

	/**
	 * Playing, or on the way to it: a skip leaves the session "skipping" until the next video plays. The stall check only
	 * looked for "playing", so a skip whose video never loaded kept the loading circle for good and said nothing.
	 */
	private boolean wantsToPlay() {
		return switch (cb.getPlaybackState().getState()) {
			case PlaybackStateCompat.STATE_PLAYING, PlaybackStateCompat.STATE_BUFFERING,
					 PlaybackStateCompat.STATE_CONNECTING, PlaybackStateCompat.STATE_SKIPPING_TO_NEXT,
					 PlaybackStateCompat.STATE_SKIPPING_TO_PREVIOUS, PlaybackStateCompat.STATE_SKIPPING_TO_QUEUE_ITEM -> true;
			default -> false;
		};
	}

	/**
	 * The page is about to give way to a downloaded video's file: silence it and take down what it
	 * left on screen -- its fullscreen view, the fade over a switch to the next video and its
	 * spinner -- or they would sit over the file's picture.
	 */
	@Override
	public void yieldToLocal() {
		// Already silenced for the same take-over (the item's engine choice and the session both ask).
		if (yielded && !expectingPageNav && (web.getAddon().getPendingVideoId() == null)) return;
		leavePageForLocal();
	}

	// The page was silenced for another engine (a local file) and nothing has asked it to play since:
	// see playing(), which keeps it from taking the session back on its own.
	private boolean yielded;

	// Until when (SystemClock#elapsedRealtime()) the page the system restored at the app's start keeps
	// quiet even on screen; see quietRestoredPage().
	private long restoredQuietUntil;
	private static final long RESTORED_QUIET_MS = 15_000L;

	/**
	 * The app came back after Android killed it, and the page reloads the video it last showed. That
	 * page plays it by itself as it loads, and with nothing owning the session it took over: the old
	 * YouTube song started on its own when the app was opened. Treated like a page that gave way to a
	 * local file (see playing()) until something asks it to play, even while it's on screen for the
	 * first seconds, when its own autoplay starts.
	 */
	void quietRestoredPage() {
		DiagnosticLog.log(LogCat.YT, "restored page kept quiet until asked");
		yielded = true;
		restoredQuietUntil = SystemClock.elapsedRealtime() + RESTORED_QUIET_MS;
	}

	private void leavePageForLocal() {
		yielded = true;
		// As the engine's own pause() records it: a pause the page reports next is the app's doing.
		lastActivePlayTime = 0;
		appRequestedPause = true;
		// A switch still waiting on its fade-out would load its video after the file has taken over,
		// and the page's playing() would then take the session back from it.
		web.cancelPendingSwitch();
		// Nor is a video wanted any more that the page is still on its way to: with an ad before it (or a slow load) it
		// came up seconds later, passed for the one asked for, and cut into the song that had been started meanwhile.
		String awaited = web.getAddon().getPendingVideoId();
		if (expectingPageNav || (awaited != null)) {
			DiagnosticLog.log(LogCat.YT, "the video on its way is not wanted any more", "id=" + awaited, "ad=" + adActive);
		}
		expectingPageNav = queueTransitionPending = pausedInSwitch = false;
		web.getAddon().setPendingVideoId(null);
		switchWatchGen++;
		web.pause();
		web.clearMediaSession();
		clearStall();
		switching = false;
		YoutubeVideoView v = getFullScreenView();
		if (v != null) v.hideTransitionOverlay();
		FermataChromeClient chrome = web.getWebChromeClient();
		if (chrome instanceof YoutubeChromeClient yc) yc.leaveForLocal();
		else if ((chrome != null) && chrome.isFullScreen()) chrome.onHideCustomView();
	}

	/** Whether this is the phone's page, while the car's screen is where things play now. */
	boolean isLeftOnPhone() {
		return (cb.getEngine() == this) && MainActivityDelegate.get(web.getContext()).isPlaybackOnCar();
	}

	/**
	 * What this page plays was started on the phone before Android Auto connected: it goes on on the car's page, from where
	 * it is. Only silenced here (see playing()), nothing played any more: the session kept asking this page, and each Play
	 * was heard for half a second. False if this isn't such a page, or it has no video.
	 */
	boolean moveToCar(String why) {
		if (!isLeftOnPhone()) return false;
		YoutubeAddon addon = web.getAddon();
		String pending = addon.getPendingVideoId();
		String id = (pending != null) ? pending : currentVideoId;
		if (id == null) return false;
		MainActivityDelegate ui = MainActivityDelegate.get(web.getContext());
		MainActivityDelegate car = ui.getPlaybackDelegate();
		PlayableItem item = currentAsItem(car, id);
		boolean watch = !MusicPlayer.isYoutubeAudioMode();
		DiagnosticLog.log(LogCat.YT, "goes on on the car's page", "id=" + id, "why=" + why, "watch=" + watch);
		leavePageForLocal();
		// (The sound has a page to load first.)
		BufferingIndicator.setBuffering(true);
		web.getPosition().main().onCompletion((pos, err) -> {
			if (cb.getEngine() != this) return;
			long at = ((pos == null) || !id.equals(currentVideoId)) ? 0 : pos;
			if (item instanceof MusicTrackItem t) {
				MusicPlayer.goOn(car, t, at, watch);
				return;
			}
			int tab = me.aap.fermata.R.id.youtube_fragment;
			ActivityFragment f = watch ? car.showFragment(tab) : car.preloadFragment(tab);
			if (!(f instanceof YoutubeFragment) || !(item instanceof MediaLib.ExternallyPlayableItem ext)) {
				BufferingIndicator.setBuffering(false);
				return;
			}
			MusicPlayer.setVideoStartPosition(id, at);
			ext.loadInFragment(f, item);
		});
		return true;
	}

	/** The page started a video that is on the phone: silence it, play the file. */
	private void switchPageToDownload(String videoId) {
		MainActivityDelegate a = MainActivityDelegate.get(web.getContext());
		PlayableItem item = currentAsItem(a, videoId);
		leavePageForLocal();
		web.getPosition().main().onCompletion((pos, err) ->
				YtOffline.switchToDownloaded(a, item, (pos == null) ? 0 : pos));
	}

	/** What's playing now as an item: its queue entry (so next/previous go on) when it is one. */
	private PlayableItem currentAsItem(MainActivityDelegate a, String videoId) {
		YoutubeAddon addon = web.getAddon();
		PlayableItem q = addon.getQueueItem();
		if (videoId.equals(YoutubeVideoItem.extractYoutubeVideoId(q))) return q;
		return new YoutubeVideoItem(videoId, addon.getRootItem((DefaultMediaLib) a.getLib()));
	}

	/** Buffering is over (playing again, paused, stopped): no more stall to report. */
	private void clearStall() {
		waitingSince = 0;
		BufferingIndicator.setBuffering(false);
		web.removeCallbacks(stallCheck);
		NetworkIssuePopup.dismiss();
	}

	void playing(String data) {
		// (Not one the app or the user asked for, which is to hold.)
		boolean ownPauseOver = !lastPauseAsked && !appRequestedPause;
		lastPauseAsked = false;
		lostId = null;
		earlyEndPaused = null;
		// A pause asked of a page that was not playing brings no 'paused' to use this up. Left set, the next pause the page made by
		// itself (how a song ends now and then, see probePagePause()) passed for the app's own and nothing played after it.
		if (appRequestedPause && (SystemClock.elapsedRealtime() - pauseAskedAt > STALE_PAUSE_MS)) appRequestedPause = false;
		boolean wasBuffering = waitingSince != 0;
		clearStall();
		// Every confirmed-playing moment re-arms the retry guard in paused() below -- not just an
		// explicit native start() -- since a page-reported pause can also follow a resize-triggered
		// player restart the app never asked for (confirmed on-device: a window resize alone, with
		// no play/pause tap at all, produces the same rapid playing-then-paused pairs from YouTube's
		// own player settling its layout). The retry budget itself only refills once playback has
		// actually held for a while with no pause in between -- see RETRY_BUDGET_REFILL_MS -- so a
		// persistent block (the page refusing to stay playing no matter how many times we ask, e.g.
		// a window too small to run video in) still gives up instead of retrying forever.
		long now = System.currentTimeMillis();
		if ((lastPausedTime == 0) || (now - lastPausedTime > RETRY_BUDGET_REFILL_MS)) playRetries = 0;
		lastActivePlayTime = now;

		// The page is genuinely holding playback now, at a size at least as big as whatever we
		// previously gave up at -- worth a fresh attempt if it pauses again.
		if ((blockedWidth != 0) && (web.getWidth() > blockedWidth || web.getHeight() > blockedHeight)) {
			blockedWidth = 0;
			blockedHeight = 0;
		}

		// data is "<videoId>|<recentLinkClick 0/1>|<title>|<channel>|<v.currentSrc>" -- see
		// YoutubeWebView#attachListeners()'s fermataCurrentVideoId()/fermataRecentLinkClick(). The id
		// comes straight from the player object, not the WebView's own getUrl(): that outer document
		// URL only catches up with a player.loadVideoById() SPA-internal swap once YouTube's own JS
		// updates the address bar via the History API, well after the <video> element has already
		// switched sources and fired this very "playing" event -- using it here instead used to read
		// the OLD video id for a beat after every queue-driven navigation, triggering a bogus
		// "expected X but page shows <stale>" correction (see the pendingVideoId branch below) that
		// reissued loadVideoById() and was visible on-screen as a flicker back to the old video.
		// Falls back to the old getUrl()-based extraction if the player object wasn't found (e.g.
		// mid-navigation) or didn't report an id.
		String[] parts = data.split("\\|", 5);
		String jsVideoId = (parts.length > 0) ? parts[0] : "";
		boolean recentLinkClick = (parts.length > 1) && "1".equals(parts[1]);
		// URI-encoded on the JS side (see YoutubeWebView#attachListeners()'s
		// fermataCurrentVideoTitle()) so a title containing the payload's own '|' separator can't
		// shift the fields after it.
		String jsTitle = (parts.length > 2) ? Uri.decode(parts[2]) : "";
		String jsAuthor = (parts.length > 3) ? Uri.decode(parts[3]) : "";
		String url = (parts.length > 4) ? parts[4] : "";
		String actualId =
				!jsVideoId.isEmpty() ? jsVideoId : YoutubeVideoItem.extractVideoId(web.getUrl());
		YoutubeAddon addon = web.getAddon();

		// A downloaded video never streams: the file plays instead, from where the page just started. Unless it is
		// streamed on purpose (YtOffline#forceStream: a sound-only download watched, the current video picked in
		// the alternatives); a quality change used to send it back to the file here, and the file was refused.
		// Nor the video being left for another one: the streaming was for as long as it was watched, and it may still
		// report 'playing' while it fades out.
		// One downloaded as sound only that the page went on with by itself (its own next video, or one tapped there) stays a
		// video while videos are watched: the file ended the fullscreen and opened the Music tab.
		String going = addon.getPendingVideoId();
		boolean leaving = (going != null) && !going.equals(actualId) && Objects.equals(actualId, currentVideoId);
		if (!leaving && (cb.getEngine() == this) && Objects.equals(actualId, currentVideoId)) YtOffline.keepForcedStream(actualId);
		if ((actualId != null) && !leaving && YtOffline.useLocal(actualId) && (cb.getEngine() == this) &&
				!MusicPlayer.streamIfWatching(currentAsItem(MainActivityDelegate.get(web.getContext()), actualId), this)) {
			switchPageToDownload(actualId);
			return;
		}

		// Silenced for a local file that plays now, and nobody asked this page for anything since: it
		// resumed by itself (YouTube's player picking up again after a fullscreen exit, a quality change
		// or a buffer refill). Taking the session over here is what made a downloaded song start and
		// then give way to the YouTube video again. A tap on a video on the page, a video the app
		// asked for, or a play pressed on the page while it's on screen still take over.
		if (yielded && (cb.getEngine() != this) && (addon.getPendingVideoId() == null) &&
				!expectingPageNav && !recentLinkClick && !isUserPickPending() &&
				(!isPageInFront() || (SystemClock.elapsedRealtime() < restoredQuietUntil))) {
			MediaEngine owner = cb.getEngine();
			if ((owner == null) || (owner.getId() != MEDIA_ENG_YT)) {
				DiagnosticLog.log(LogCat.YT, "page played by itself after giving way: silenced", "id=" + actualId, "owner=" + ((owner == null) ? null : owner.getClass().getSimpleName()));
				lastActivePlayTime = 0;
				appRequestedPause = true;
				web.pause();
				return;
			}
		}
		boolean wasYielded = yielded;
		yielded = false;

		// The phone's own YouTube page while Android Auto is connected: the car's player is the one
		// that plays (see MainActivityDelegate#getPlaybackDelegate()). A video tapped here is handed
		// over to it, as if tapped in the car; what was playing here when the car connected goes on there;
		// anything else this page starts by itself (autoplay, resuming as the tab opens) is just silenced,
		// never allowed to cut into the car's playback.
		MainActivityDelegate ui = MainActivityDelegate.get(web.getContext());
		if (ui.isPlaybackOnCar()) {
			boolean tapped = recentLinkClick || isUserPickPending();
			clearUserPick();
			if (!tapped && !wasYielded && wantsToPlay() && moveToCar("the phone's page played on")) return;
			lastActivePlayTime = 0; // A pause asked for: paused() mustn't retry play().
			web.pause();
			if (tapped && (actualId != null) &&
					(ui.getPlaybackDelegate().showFragment(me.aap.fermata.R.id.youtube_fragment)
							instanceof YoutubeFragment car)) {
				Log.d("playing(): handing ", actualId, " over to the car's player");
				car.playVideoNow(actualId, jsTitle.isEmpty() ? null : jsTitle);
				UiUtils.showToast(web.getContext(), me.aap.fermata.R.string.playing_on_car,
						jsTitle.isEmpty() ? actualId : jsTitle);
			}
			return;
		}

		String pendingVideoId = addon.getPendingVideoId();
		// The user tapped a video on the page and this is (pickedThis), or may still be on its way to
		// (pickPending: e.g. an ad is playing first), that video -- see userPickedVideoId.
		boolean pickPending = isUserPickPending();
		boolean pickedThis = pickPending && Objects.equals(userPickedVideoId, actualId);
		if (pickedThis) clearUserPick();

		// What the app explicitly decided should play, if it decided anything -- see YoutubeAddon#
		// getPendingVideoId(). A mismatch means YouTube's own navigation won the race (see
		// YoutubeWebView's capture-phase interceptors); re-issue the navigation instead of accepting
		// whatever this is, up to a bounded number of attempts so a genuinely unrelated, legitimate
		// mismatch doesn't get fought forever.
		if (expectingPageNav) {
			// The app itself just asked the page to navigate to a video whose id couldn't be known in
			// advance (prepare()'s next/prev branches) -- accept whatever came back as the new
			// legitimate baseline instead of second-guessing it against pendingVideoId/currentVideoId
			// below, which would misread this app-requested navigation as an unrequested one.
			expectingPageNav = false;
		} else if (pendingVideoId != null) {
			if ((actualId == null) || !actualId.equals(pendingVideoId)) {
				// pickPending rather than just pickedThis: an ad playing ahead of the tapped video
				// reports its own id here, and "correcting" that would drag the page back onto the
				// app's pending video instead of letting the tapped one come up after the ad.
				if (recentLinkClick || pickPending) {
					// The user tapped a video while the app still had one of its own pending. Their tap
					// wins, unconditionally: correcting here would drag the page back off the video they
					// just chose and onto the app's -- repeatedly, since the tap keeps being "wrong" --
					// which from the driver's seat looks exactly like tapping a video and having nothing
					// load at all. Same resolution the unexpected-transition branch below gives a real
					// tap: drop the queue and Repeat One, and take this video as the new baseline.
					Log.d("playing(): user tapped ", actualId, " while ", pendingVideoId,
							" was pending -- honouring the tap");
					addon.setQueueItem(null);
					addon.setRepeatOneEnabled(false);
				} else if (++pendingCorrections <= MAX_PENDING_CORRECTIONS) {
					Log.d("playing(): expected ", pendingVideoId, " but page shows ", actualId,
							" -- correcting, attempt ", pendingCorrections);
					// The cheap in-player swap, not the full page navigation loadVideo() now performs:
					// this fires while the app is already losing a race against YouTube's own
					// navigation, possibly several times in a burst, and answering each round with a
					// page load would make that far worse rather than better.
					web.switchVideoInPlayer(pendingVideoId);
					return;
				} else {
					Log.w("playing(): giving up correcting to ", pendingVideoId, " after ",
							pendingCorrections, " attempts -- accepting ", actualId);
				}
			}
			if ((actualId != null) && actualId.equals(pendingVideoId)) clearUserPick();
			addon.setPendingVideoId(null);
			pendingCorrections = 0;
		} else if (queueTransitionPending) {
			// A further autonav move landed while an earlier "unexpected transition" is still being
			// resolved (see queueTransitionPending's declaration) -- keep the baseline fresh and let
			// this play rather than piling another onEngineEnded() resolution on top of the one already
			// in flight; prepare() clears this flag once it re-takes control of navigation.
			Log.d("playing(): further autonav move while resolving queue transition, from ",
					currentVideoId, " to ", actualId);
		} else if ((currentVideoId != null) && (actualId != null) && !actualId.equals(currentVideoId)) {
			// The video changed to something the app never explicitly navigated to. YouTube's own
			// autonav can transition well before the original video's native "ended" event fires (its
			// "up next" countdown doesn't wait for the video to actually finish), so YoutubeMediaEngine#
			// ended() -- and the capture-phase interceptor that's supposed to feed it -- can end up never
			// running at all for this transition. Treated as if the original video had just ended, but
			// only when the app actually has an opinion about what should play (Repeat One, or an active
			// Favorites/Playlist queue) -- with neither, this is left alone as ordinary page browsing.
			Log.d("playing(): unexpected transition from ", currentVideoId, " to ", actualId,
					" -- repeatOne=", addon.isRepeatOneEnabled(), ", queueItem=", addon.getQueueItem(),
					", recentLinkClick=", recentLinkClick);
			if (recentLinkClick || pickPending) {
				// pickPending: the user tapped a video and this is it -- or something that plays ahead of
				// it (an ad) -- arriving later than recentLinkClick's short window allows for.
				// This transition followed a real user action within the last few seconds -- a tap on a
				// link (a video thumbnail/title/related-video card) or, for YouTube's newer non-anchor
				// video tiles (home feed/search-results grids), any browser-recognized user-initiated
				// navigation -- see YoutubeWebView's fermataRecentLinkClick()/interceptUserNavigationJs().
				// Unlike YouTube's own autonav, which never involves a user gesture at all. The user picked
				// this video on purpose: respect it exactly like an explicit next/prev skip would (see
				// prepare() above) --
				// drop any Favorites/Playlist queue context and Repeat One rather than forcing playback back
				// onto the queue's own next item -- and fall through to just accept it below, same as
				// ordinary page browsing with no queue at all.
				addon.setQueueItem(null);
				addon.setRepeatOneEnabled(false);
			} else if (addon.isRepeatOneEnabled()) {
				addon.setPendingVideoId(currentVideoId);
				pendingCorrections = 0;
				web.switchVideoInPlayer(currentVideoId);
				return;
			} else if ((addon.getQueueItem() != null) || addon.hasUpNext()) {
				// The user's own Up next queue counts too: YouTube's autonav jumping ahead must not
				// skip past the video they explicitly queued. The handoff below resolves through
				// queueAwareNextPlayable(), which plays Up next first.
				// Keep the baseline fresh before handing off -- see queueTransitionPending -- so that if
				// autonav moves again before prepare() re-takes control, that further move is compared
				// against this actualId (the true current state) rather than the now-stale currentVideoId
				// this transition was itself detected from.
				beginEnd("autonav jumped ahead", currentVideoId);
				currentVideoId = actualId;
				queueTransitionPending = true;
				toEnd();
				qualityUrl = null;
				// Cover the handoff: resolving the queue's own next item and navigating to it takes a
				// beat, and if the page leaves fullscreen on the way (a real navigation does), the
				// user would otherwise see the watch page's layout flash up mid-switch. A no-op when
				// not in fullscreen -- see getFullScreenView().
				transitioning();
				cb.onEngineEnded(this);
				return;
			}
		}

		// The player's own title for whatever is actually playing right now -- the only source that's
		// correct at this exact moment (see fermataCurrentVideoTitle()). Everything downstream that
		// shows "what's playing" is fed from here rather than re-reading the page later:
		//  - the media session metadata / notification / control panel, via Current#loadMeta() below;
		//  - the toolbar's title field, which otherwise only ever refreshes on a real page load
		//    (YoutubeWebView#pageLoaded()) and so never updated at all for an SPA-internal switch;
		//  - YoutubeAddon's videoId -> title cache, so this video already has a proper name if it
		//    later gets added to Favorites/a Playlist (or is resolved back out of one).
		currentVideoAuthor = jsAuthor.isEmpty() ? null : MusicTrackItem.cleanArtist(jsAuthor);
		if (actualId != null) addon.setLiveVideoInfo(actualId, currentVideoAuthor, -1);
		if (!jsTitle.isEmpty()) {
			currentVideoTitle = jsTitle;
			if (actualId != null) addon.cacheVideoTitle(actualId, jsTitle);
			web.showTitleInAddressBar(MusicTrackItem.titleWithoutArtist(jsTitle, currentVideoAuthor));
		} else if (!Objects.equals(actualId, currentVideoId)) {
			// A new video, but the player couldn't tell us its title (mid-navigation, or a page shape
			// getVideoData() isn't available on) -- drop the previous video's title rather than
			// labelling this one with it; Current#loadMeta() falls back to reading the document below.
			currentVideoTitle = null;
		}

		currentVideoId = actualId;

		if (url.startsWith("blob:")) url = url.substring(5);
		// The same video going on (after buffering, or the sound warm-up's jump back to 0:00, so on every song): all of it is
		// published already, only its clock moved.
		boolean goesOn = (current instanceof Current c) && (actualId != null) && !pausedInSwitch && (cb.getEngine() == this) &&
				cb.isPlaying() && c.isSame(url, currentVideoTitle, currentVideoAuthor, actualId);
		if (!goesOn) current = lastCurrent = new Current(url, currentVideoTitle, currentVideoAuthor, actualId);
		// A Music tab track learns its real title and channel from the page as it plays.
		if ((addon.getQueueItem() instanceof MusicTrackItem t) &&
				Objects.equals(t.getVideoId(), actualId)) {
			t.setInfo(currentVideoTitle, currentVideoAuthor);
		}

		// Playing as music (the Music tab): the lowest quality -- only the sound matters. Otherwise
		// the user's preferred quality, if they set one.
		boolean music = MusicPlayer.isYoutubeAudioMode();
		String preferred = web.getAddon().preferredQuality();
		if (!music && (preferred == null)) {
			qualityUrl = null;
			if (!userQualityChecked) {
				userQualityChecked = true;
				web.restoreUserQuality();
			}
		} else if (!music && (actualId != null) && actualId.equals(manualQualityVideoId)) {
			// Picked by hand for this video: the setting doesn't override the user's choice.
			qualityUrl = url;
		} else if (!url.isEmpty() && !url.equals(qualityUrl)) {
			qualityUrl = url;
			web.applyQualityPolicy(music ? "lowest" : preferred, false);
		}
		DiagnosticLog.log(LogCat.YT, "playing", "id=" + actualId, "title=" + currentVideoTitle, "afterBuffering=" + wasBuffering,
				"goesOn=" + goesOn);
		if (goesOn) {
			if (ownPauseOver) cb.playedOnByPage();
			cb.syncPosition(this);
			return;
		}
		cb.setEngine(this);
		cb.onEngineStarted(this);
		// The black that covered the page loading after a downloaded video (see
		// MainActivityDelegate#playExternal) is lifted now that the video is up.
		MainActivityDelegate.get(web.getContext()).liftVideoSwitchFade();

		// Reopened where it was left off (see MainActivityDelegate#resumeLastPlayed()): the video is
		// only to be loaded, ready to play, not played.
		if ((actualId != null) && PlaybackResume.takePauseOnStart(YoutubeVideoItem.ID_PREFIX + actualId)) {
			DiagnosticLog.log(LogCat.YT, "resumed paused", "id=" + actualId);
			web.post(cb::onPause);
		} else if (pausedInSwitch) {
			// Pause was pressed while this video was on its way: it is up now, and waits. (Unless it was tapped on the page.)
			if (!recentLinkClick && !pickedThis) {
				DiagnosticLog.log(LogCat.YT, "paused while switching: kept paused", "id=" + actualId);
				web.post(cb::onPause);
			}
		}
		pausedInSwitch = false;
		preloadNextSoon();
	}

	// Pause was pressed while the page was on its way to another video; see playing().
	private boolean pausedInSwitch;
	// When the app last asked the page to pause (SystemClock#elapsedRealtime()).
	private long pauseAskedAt;
	private static final long STALE_PAUSE_MS = 1500L;

	/** How far into a song the next one is loaded ahead: by then this one's own start is over. */
	private static final long PRELOAD_DELAY_MS = 15_000L;
	private final Runnable preloadNext = this::preloadNext;

	private void preloadNextSoon() {
		web.removeCallbacks(preloadNext);
		if (web.getAddon().preloadNext()) web.postDelayed(preloadNext, PRELOAD_DELAY_MS);
	}

	/** The YouTube setting "Load the next song ahead" (experimental), see {@link YoutubeWebView#preloadVideo}. */
	private void preloadNext() {
		if ((cb.getEngine() != this) || !cb.isPlaying() || switching || (waitingSince != 0)) return;
		String id = nextQueueVideoId();
		if ((id == null) || id.equals(currentVideoId)) return;
		// A song on the phone plays from its file, unless it goes on as a video (see MusicPlayer#goesOnAsVideo).
		if (YtOffline.useLocal(id) && !MusicPlayer.goesOnAsVideo(new YoutubeVideoItem(id,
				web.getAddon().getRootItem((DefaultMediaLib) cb.getMediaLib())), this)) return;
		web.preloadVideo(id, r -> DiagnosticLog.log(LogCat.YT, "next song loaded ahead", "id=" + id, "result=" + r));
	}

	/** What Up next or the Music tab's queue plays after this video (only read, nothing moves); null when it isn't known. */
	@Nullable
	private String nextQueueVideoId() {
		if (web.getAddon().isRepeatOneEnabled()) return null;
		String up = web.getAddon().peekUpNext();
		if (up != null) return up;
		if (!(web.getAddon().getQueueItem() instanceof MusicTrackItem t)) return null;
		MusicQueue q = t.getParent();
		if (t.getId().equals(q.getPrefs().getRepeatItemPref())) return null;
		List<MusicTrackItem> order = q.getPlayOrder();
		int i = order.indexOf(t);
		if (i < 0) return null;
		if (++i >= order.size()) {
			if (!q.getPrefs().getRepeatPref()) return null;
			i = 0;
		}
		return order.get(i).getVideoId();
	}

	/** Whether this page is what the user is looking at: the YouTube tab in front, page shown. */
	private boolean isPageInFront() {
		if (!web.isShown()) return false;
		MainActivityDelegate a = MainActivityDelegate.getActivityDelegate(web.getContext()).peek();
		return (a != null) && (a.getActiveFragment() instanceof YoutubeFragment);
	}

	/** See {@link #userPickedVideoId}. */
	void userPickedVideo(String videoId) {
		if ((videoId == null) || videoId.isEmpty()) return;
		// The video the app itself is navigating to (the queue's next track, see prepare()): its
		// injected link click can still be reported as a navigation of the page's own, e.g. once the
		// click suppression window has closed. Not a pick: the queue and music mode carry on.
		if (videoId.equals(web.getAddon().getPendingVideoId())) {
			DiagnosticLog.log(LogCat.YT, "ignored pick of the app's own navigation", "id=" + videoId);
			return;
		}
		DiagnosticLog.log(LogCat.YT, "user picked", "id=" + videoId);
		// Picking a video on the page means watching it, not listening to the Music tab's queue.
		MusicPlayer.setYoutubeAudioMode(false);
		userPickedVideoId = videoId;
		userPickedTime = SystemClock.elapsedRealtime();
	}

	/** Whether a tap on the page is still waiting for its video to start -- see {@link #userPickedVideoId}. */
	private boolean isUserPickPending() {
		if (userPickedVideoId == null) return false;
		if (SystemClock.elapsedRealtime() - userPickedTime <= USER_PICK_WINDOW_MS) return true;
		clearUserPick();
		return false;
	}

	private void clearUserPick() {
		userPickedVideoId = null;
		userPickedTime = 0;
	}

	/**
	 * Plays the current video again from the start, in place -- Repeat One, whether YouTube's own
	 * (the video player's menu) or the Music tab's (the queue's Repeat One, which resolves "next" to
	 * this very track, see prepare()). A navigation to the video the page is already on does
	 * nothing at all, which left music mode's Repeat One stuck on the ended video.
	 */
	// See endedEarly(): which video was resumed, and how often.
	@Nullable
	private String earlyEndId;
	private int earlyEndResumes;
	// The "time/length" of an early end that came while paused.
	@Nullable
	private String earlyEndPaused;

	/**
	 * The page's video fired "ended" well before the song's length ({@code data} = "time/length", see
	 * YoutubeWebView#interceptEndedJs): YouTube cut the stream short (seen signed out, ~30 s into a song). It is
	 * loaded again where it stopped, at most twice per video; after that, or when it cannot be, it counts as ended.
	 */
	void endedEarly(String data) {
		String id = currentVideoId;
		double at = 0;
		try {
			at = Double.parseDouble(data.substring(0, data.indexOf('/')));
		} catch (RuntimeException ignore) {
		}
		if ((id == null) || (at <= 0)) {
			ended();
			return;
		}
		// The page also says "ended" right after a pause the app asked for (seen ~10 s into a song): not the end, and loading the
		// song again would start what was just paused. Play picks it up from here (start()).
		if (appRequestedPause || lastPauseAsked) {
			DiagnosticLog.log(LogCat.YT, "video ended early while paused: resumed on play", "id=" + id, "at=" + data);
			earlyEndPaused = data;
			return;
		}
		if (!id.equals(earlyEndId)) {
			earlyEndId = id;
			earlyEndResumes = 0;
		}
		if (++earlyEndResumes > 2) {
			DiagnosticLog.log(LogCat.YT, "video ended early again: going on", "id=" + id, "at=" + data);
			ended("early, resumed twice already");
			return;
		}
		DiagnosticLog.log(LogCat.YT, "video ended early: resuming", "id=" + id, "at=" + data, "try=" + earlyEndResumes);
		lastActivePlayTime = System.currentTimeMillis();
		lastPausedTime = 0;
		playRetries = 0;
		web.getAddon().setPendingVideoId(id);
		pendingCorrections = 0;
		String js = "(function() { var p = document.querySelector('#movie_player') || document.querySelector('.html5-video-player');\n" +
				"  if (!p || !p.loadVideoById) return false;\n" +
				"  p.loadVideoById({videoId: '" + id.replace("'", "") + "', startSeconds: " + at + "});\n" +
				"  return true; })()";
		web.evaluateJavascript(js, r -> {
			if (!"true".equals(r)) {
				DiagnosticLog.log(LogCat.YT, "video ended early: no player to resume in", "id=" + id);
				ended();
			}
		});
	}

	private void replayCurrent() {
		lastActivePlayTime = System.currentTimeMillis();
		lastPausedTime = 0;
		playRetries = 0;
		blockedWidth = 0;
		blockedHeight = 0;
		// Also armed as a pendingVideoId correction target: if YouTube's own autonav wins the race
		// on this same "ended" moment (see YoutubeWebView's capture-phase interceptors -- best
		// effort, not a guarantee) and jumps to a different video before this lightweight seek+play
		// takes effect, playing() above will notice the mismatch against currentVideoId and force a
		// full reload back to it instead of silently looping the wrong video.
		if (currentVideoId != null) {
			web.getAddon().setPendingVideoId(currentVideoId);
			pendingCorrections = 0;
		}
		web.replay();
	}

	/**
	 * The page's video stopped at its very end with no 'ended' (paused there, or waiting for data that
	 * never comes, or put back to 0:00 by YouTube's player under its replay button; see endCheck in
	 * YoutubeWebView#attachListeners()): the end, as far as anyone
	 * listening is concerned. Before the stall check takes it for a lost connection and plays a
	 * download instead. Not when the pause was the app's or the user's own (a pause tapped in the last
	 * seconds), or the video is already over.
	 */
	void stuckAtEnd(String how) {
		if ((cb.getEngine() != this) || (current == null) || (current == end)) return;
		// Already moving on to another video (the old one can still read as ended for a moment).
		if (switching || expectingPageNav) return;
		boolean stalled = waitingSince != 0;
		if (!stalled && lastPauseAsked) return;
		DiagnosticLog.log(LogCat.YT, "stopped at the end with no 'ended': treated as ended", "id=" + currentVideoId, "how=" + how, "state=" + (stalled ? "waiting" : "paused"));
		clearStall();
		ended("stuck " + how);
	}

	void ended() {
		ended("page");
	}

	/**
	 * Opens the PLAY trail for this end, with what decides whether the next song can start on this page: its size and
	 * whether it is on screen (the phone and the car screen give the page much less room than the tablet), and, a few
	 * seconds later if nothing started, what the player says (see {@link #probePage}).
	 */
	private void beginEnd(String how, @Nullable String id) {
		int n = PlayLog.begin(how, "id=" + id, "size=" + web.getWidth() + 'x' + web.getHeight(),
				"shown=" + web.isShown(), "front=" + isPageInFront(), "music=" + MusicPlayer.isYoutubeAudioMode(),
				"ad=" + adActive, "queueItem=" + (web.getAddon().getQueueItem() != null));
		web.postDelayed(() -> {
			if (PlayLog.isOpen() && (PlayLog.current() == n)) probePage();
		}, PlayLog.WATCH_MS - 500);
	}

	/** What the page's player looks like now, for a song that ended and nothing followed: one PLAY line. */
	private void probePage() {
		String js = "(function() { try {\n" +
				"  var v = document.querySelector('video'), p = document.querySelector('#movie_player') || document.querySelector('.html5-video-player');\n" +
				"  var c = function(n) { return !!(p && p.classList && p.classList.contains(n)); };\n" +
				"  return JSON.stringify({ps: (p && p.getPlayerState) ? p.getPlayerState() : -1, endScreen: c('ended-mode'),\n" +
				"    ad: c('ad-showing') || c('ad-interrupting'), paused: v ? v.paused : null, ready: v ? v.readyState : null,\n" +
				"    t: v ? +v.currentTime.toFixed(1) : null, len: (v && isFinite(v.duration)) ? Math.round(v.duration) : null,\n" +
				"    hidden: document.hidden, vw: window.innerWidth, vh: window.innerHeight, page: location.pathname + location.search.slice(0, 40)});\n" +
				"} catch (x) { return 'error ' + x; } })()";
		web.evaluateJavascript(js, r -> PlayLog.warn("page state while waiting for the next song", "page=" + r,
				"id=" + currentVideoId, "switching=" + switching, "expectingNav=" + expectingPageNav,
				"pending=" + web.getAddon().getPendingVideoId(), "size=" + web.getWidth() + 'x' + web.getHeight()));
	}

	void ended(String how) {
		// A page that gave way to another player has nothing to say about what plays next (and would leave the loading circle on).
		if (cb.getEngine() != this) {
			DiagnosticLog.log(LogCat.YT, "end ignored: the page is not the player", "id=" + currentVideoId, "how=" + how);
			return;
		}
		endsSeen++;
		// Repeat One loops whatever video is currently playing, regardless of whether it's part of a
		// Favorites/Playlist queue (see YoutubeAddon#isRepeatOneEnabled()) -- handled here directly,
		// short-circuiting before current becomes end/cb.onEngineEnded() runs, so it works the exact
		// same way whether or not a queue item exists (unlike "repeat the whole playlist", which
		// necessarily needs one -- see queueAwareNextPlayable/PrevPlayable below).
		if (web.getAddon().isRepeatOneEnabled()) {
			// Reset the same retry-guard bookkeeping start() does: currentTime=0 on an "ended" video
			// can itself fire a native "pause" event as a side effect (the video is technically paused
			// again at the new position until play() actually resumes it) -- without this reset,
			// paused() below sees lastActivePlayTime as long-stale (set when this loop iteration's
			// playback originally started, possibly minutes ago) and treats that pause as genuine,
			// calling cb.onPause() instead of retrying -- which is exactly why the loop would play once
			// and then just sit there paused instead of looping again.
			replayCurrent();
			return;
		}

		beginEnd(how, currentVideoId);
		toEnd();
		qualityUrl = null;
		// Same reasoning as the unexpected-transition handoff in playing() above: whatever comes next
		// is resolved asynchronously, and the page must not be visible while it is.
		transitioning();
		cb.onEngineEnded(this);
	}

	/**
	 * The user tapped YouTube's own on-screen prev/next button (see {@link YoutubeWebView}'s
	 * capture-phase click interceptor) rather than the app's control panel -- routed through the
	 * exact same {@link MediaSessionCallback#onSkipToNext()}/{@link
	 * MediaSessionCallback#onSkipToPrevious()} entry points the control panel's own buttons use (see
	 * {@code FermataServiceUiBinder#onPrevNextButtonClick}), so both end up going through {@link
	 * #queueAwareNextPlayable()}/{@link #queueAwarePrevPlayable()} and land on the same video either
	 * way, instead of YouTube's own page-internal next/prev (whatever it auto-picks, unrelated to the
	 * app's Favorites/Playlist order) that a native button tap would otherwise trigger directly.
	 */
	void skipRequested(boolean next) {
		if (next) cb.onSkipToNext();
		else cb.onSkipToPrevious();
	}

	/** The page-side ad detector (see {@link YoutubeWebView}) just started muting/skipping an ad. */
	void adShowing() {
		adActive = true;
		YoutubeVideoView v = getFullScreenView();
		if (v != null) v.showTransitionOverlay(true);
	}

	/** The page-side ad detector cleared -- either the ad ended or it was never really one. */
	void adEnded() {
		adActive = false;
		YoutubeVideoView v = getFullScreenView();
		if (v != null) v.hideTransitionOverlay();
	}

	/**
	 * A next/prev switch was just requested (see {@link #prepare}) -- covers the switch with a
	 * plain fade (no spinner, unlike {@link #adShowing()}: this is a deliberate transition, not an
	 * indeterminate wait) until {@link #contentPlaying()} confirms the new video is actually up.
	 */
	private void transitioning() {
		switching = true;
		switchStartedAt = SystemClock.elapsedRealtime();
		// A new video is asked for: any pause the app asked for before is over (see isSwitchPause, which a stale one
		// turned off, so a pause during this switch paused the session).
		appRequestedPause = false;
		pausedInSwitch = false;
		adPauses = 0;
		web.removeCallbacks(preloadNext);
		YoutubeVideoView v = getFullScreenView();
		if (v != null) v.showTransitionOverlay(false);
		// The next video is loading: the play/pause button gives way to the loading circle, as for a
		// seek, rather than sitting there as "pause" until the new video plays. playing() (via
		// clearStall()) or contentPlaying() puts it back.
		BufferingIndicator.setBuffering(true);
	}

	/**
	 * The page's {@code <video>} element fired a real (non-ad) "playing" event -- see {@link
	 * YoutubeWebView}'s {@code JS_CONTENT_PLAYING}. Hides whichever of {@link #transitioning()}/
	 * {@link #adShowing()} is currently covering the screen; a no-op if neither is.
	 */
	void contentPlaying() {
		switching = false;
		YoutubeVideoView v = getFullScreenView();
		if (v != null) v.hideTransitionOverlay();
		// The new video is up: the button back, unless the page is still waiting for data (see waiting()).
		if (waitingSince == 0) BufferingIndicator.setBuffering(false);
	}

	/**
	 * The page started fading out the last moments of the current video (see {@code
	 * youtube_fade.js}) -- fade the picture to black over the same stretch, so by the time the
	 * video actually ends and {@link #ended()} puts up its transition cover, the cover is already
	 * there and the switch reads as one continuous fade-out/fade-in instead of a hard cut to black.
	 * {@code data} is the remaining time in ms, or a negative value when the page undid the fade
	 * (seeked back or paused before the end), which takes the cover back down.
	 * <p>
	 * Skipped for Repeat One: the same video just restarts, so darkening the screen for it would
	 * only be a blink.
	 */
	void videoEnding(String data) {
		long ms;
		try {
			ms = Long.parseLong(data);
		} catch (NumberFormatException ex) {
			return;
		}
		YoutubeVideoView v = getFullScreenView();
		if (v == null) return;
		if (ms < 0) {
			if (v.isTransitionCoverShowing()) v.hideTransitionOverlay();
		} else if (!web.getAddon().isRepeatOneEnabled()) {
			v.showTransitionOverlay(false, ms);
		}
	}

	@Nullable
	private YoutubeVideoView getFullScreenView() {
		FermataChromeClient chrome = web.getWebChromeClient();
		// YoutubeChromeClient#getFullScreenView() returns the same persistent, activity-level overlay
		// view (see YoutubeFragment#getOrCreateVideoViewOverlay()) whether or not it's actually being
		// shown right now -- MainActivityDelegate#showFragment() exits native fullscreen (chrome#
		// isFullScreen() goes false and the overlay crossfades to GONE) whenever the user switches to a
		// different tab while a YouTube video keeps playing in the background. Without this check, a
		// next/prev switch triggered from that other tab's control panel would still resolve this same
		// view and forcibly show it again (see showTransitionOverlay()'s explicit setVisibility(VISIBLE),
		// there specifically to counter a *different*, legitimate GONE case) -- popping the video
		// overlay back on top of whatever tab the user is actually looking at, uninteractive until they
		// dug back into fullscreen themselves. Checking isFullScreen() here instead makes adShowing()/
		// transitioning()/contentPlaying() all correctly no-op while the user isn't looking at it.
		// isFullScreenExitDeferred() is the one case where isFullScreen() is false and the overlay is
		// nonetheless the thing on screen: a video switch tore the page out of fullscreen while the
		// black transition cover was up, and YoutubeChromeClient is holding that cover in place until
		// the new video re-enters (see its doc comment). contentPlaying() has to be able to take the
		// cover back down from there, or it would sit until its own timeout.
		if (!(chrome instanceof YoutubeChromeClient yt) ||
				!(chrome.isFullScreen() || yt.isFullScreenExitDeferred())) return null;
		VideoView v = yt.getFullScreenView();
		return (v instanceof YoutubeVideoView yv) ? yv : null;
	}

	/** See {@link YoutubeWebView#getPageState()} -- what the page's video element is really doing,
	 * as opposed to what the media session last published. */
	FutureSupplier<YoutubeWebView.PageState> getPageState() {
		return web.getPageState();
	}

	/**
	 * The page's video is sitting paused while the media session still believes playback is live --
	 * put the page back in step with the session, without touching the session's own state (nothing
	 * about it was wrong; only the page stopped). Used by
	 * {@code YoutubeFragment#reconcileAfterHostInterruption}, which is the only thing that can tell
	 * that apart from an ordinary pause.
	 * <p>
	 * Resets the same bookkeeping {@link #start()} does, so {@link #paused()}'s retry guard treats
	 * whatever the page reports next as belonging to this fresh attempt rather than to playback that
	 * stopped minutes ago -- without that, the first pause event after this would be trusted
	 * immediately and the session would flip to PAUSED right after we asked it to play.
	 *
	 * @param restorePositionMs where to resume from, or a negative value to play from wherever the
	 *                          page's element currently is.
	 */
	void resumePageAfterInterruption(long restorePositionMs) {
		DiagnosticLog.log(LogCat.YT, "re-starting page playback", "id=" + currentVideoId, "restorePos=" + restorePositionMs);
		lastActivePlayTime = System.currentTimeMillis();
		lastPausedTime = 0;
		playRetries = 0;
		blockedWidth = 0;
		blockedHeight = 0;
		appRequestedPause = false;
		lastExternalPauseTime = 0;
		// Idempotent, and the one thing that would silently swallow a play() if it had happened: a
		// WebView left paused renders and decodes nothing no matter what the page is asked to do.
		// WebBrowserFragment already calls this on every fullscreen recovery for the same reason, but
		// a focus-only takeover never goes through that path.
		web.onResume();
		web.resumeAt(restorePositionMs);
	}

	/**
	 * The page is about to be resized by the app (fullscreen entered or left, e.g. on a switch to
	 * another tab while the video plays on). YouTube's player answers a resize by pausing for a beat;
	 * with the last 'playing' minutes back, paused() took that for a real pause and the session went
	 * PAUSED until the player picked up again by itself: a gap in the sound on every tab change.
	 * Arms paused()'s retry as start() does, so that pause is answered with a play straight away.
	 */
	void layoutChanging() {
		// Not while a pause asked for (the user's, or giving way to a local file) is on its way.
		if ((cb.getEngine() != this) || !wantsToPlay() || yielded || appRequestedPause) return;
		lastActivePlayTime = System.currentTimeMillis();
		lastPausedTime = 0;
		playRetries = 0;
	}

	// When the switch to another video (see transitioning()) began.
	private long switchStartedAt;
	private static final long SWITCH_PAUSE_IGNORE_MS = 15_000L;

	/**
	 * The page paused its video on its own while the app is switching to another one (a skip,
	 * especially several in a row: the old video is stopped as the next one is loaded). Not a pause
	 * anyone asked for: mirrored into the session it paused playback, and the next video started
	 * anyway -- play, pause, play. The user's own pause always goes through (appRequestedPause).
	 */
	private boolean isSwitchPause() {
		if (appRequestedPause) return false;
		return isVideoOnItsWay() && ((SystemClock.elapsedRealtime() - switchStartedAt < SWITCH_PAUSE_IGNORE_MS) || isAdPause());
	}

	private boolean isVideoOnItsWay() {
		return switching || expectingPageNav || (web.getAddon().getPendingVideoId() != null);
	}

	// Pauses during the ads before the video asked for, see isAdPause().
	private int adPauses;
	private static final int MAX_AD_PAUSES = 3;
	private static final long AD_PAUSE_CHECK_MS = 1500L;

	/**
	 * The ads before the next video can take longer than {@link #SWITCH_PAUSE_IGNORE_MS}, and pause at their end or when the tab is
	 * left: the session showed "paused" with the video still to come. A page that really stays paused is played on.
	 */
	private boolean isAdPause() {
		if (!adActive || !wantsToPlay() || (adPauses >= MAX_AD_PAUSES)) return false;
		adPauses++;
		me.aap.utils.app.App.get().getHandler().postDelayed(() -> {
			if (!isAdPauseOver()) web.getPageState().main().onSuccess(st -> {
				if (!st.hasVideo || !st.paused || st.ended || isAdPauseOver()) return;
				DiagnosticLog.log(LogCat.YT, "paused in the ad before the video: play on", "id=" + st.videoId);
				web.play();
			});
		}, AD_PAUSE_CHECK_MS);
		return true;
	}

	/** The video plays, something else does, or the user paused. */
	private boolean isAdPauseOver() {
		return (cb.getEngine() != this) || !isVideoOnItsWay() || !wantsToPlay() || yielded || appRequestedPause || pausedInSwitch;
	}

	// Whether the last pause paused() passed on was asked for by the app (see stuckAtEnd()).
	private boolean lastPauseAsked;

	void paused() {
		// Silenced because another engine took over (see acceptQueueResolved() and the Music tab's
		// MusicPlayer#playTrack()): that pause must not pause the engine that's playing now.
		if (cb.getEngine() != this) {
			// The app's own pause of a page that gave way (silenced it) is used up here: left set, it made the next
			// pause the page made by itself (one during a song switch, back on YouTube) count as the app's, and the
			// session paused there (a song that stopped after coming back to the app until play was pressed).
			appRequestedPause = false;
			return;
		}
		lastPauseAsked = appRequestedPause;
		if (isSwitchPause()) {
			DiagnosticLog.log(LogCat.YT, "page paused during a switch: ignored", "id=" + currentVideoId);
			return;
		}

		// Confirmed on-device (window-resize repro): YouTube's own player can auto-pause the
		// <video> element for a beat right after it (or we) told it to play -- its internal layout
		// is still settling from a container-size change, and the pause DOM event this fires is
		// indistinguishable from a real one. Only second-guess it when nothing on the native side
		// asked for a pause since the last confirmed playing() (see pause()/stop() below, which
		// clear lastActivePlayTime), and only for a short grace window / bounded number of attempts
		// -- capped across the whole storm, not per playing() confirmation (see playing() above) --
		// so a genuine pause, or a persistent condition the page won't play under at all, still gets
		// honored instead of retrying indefinitely.
		long now = System.currentTimeMillis();
		lastPausedTime = now;

		// Already known to be too small at this size (or smaller) -- don't repeat the same failed
		// play() attempt and its audible blip, just honor the pause silently (the toast already
		// told the user why, below, the first time this happened).
		boolean stillBlocked = (blockedWidth != 0) &&
				(web.getWidth() <= blockedWidth) && (web.getHeight() <= blockedHeight);

		if (!stillBlocked && !ignorePause && (lastActivePlayTime != 0) &&
				(playRetries < MAX_PLAY_RETRIES) && (now - lastActivePlayTime < PLAY_RETRY_GRACE_MS)) {
			playRetries++;
			Log.i("YoutubeMediaEngine.paused(): retrying play(), attempt ", playRetries);
			DiagnosticLog.log(LogCat.YT, "page paused right after play: play again", "attempt=" + playRetries, "id=" + currentVideoId, "size=" + web.getWidth() + 'x' + web.getHeight());
			web.play();
			return;
		}

		// Only a page that is really small: YouTube's player pauses under ~200 CSS px. A big page that pauses again
		// right after the retry has another reason (its "Continue watching?" prompt, see YoutubeWebView
		// #hideAppPromoBanners), and the toast blamed the window size for it.
		if (!stillBlocked && !ignorePause && (lastActivePlayTime != 0) &&
				(playRetries >= MAX_PLAY_RETRIES) && !YoutubeFragment.isInPictureInPicture() && isPageSmall()) {
			// The retry just above didn't stick -- assume the current size is the reason and stop
			// asking the page to play at it until it grows (see playing() above) or the user
			// explicitly taps play again (see start() below).
			blockedWidth = web.getWidth();
			blockedHeight = web.getHeight();
			Toast.makeText(web.getContext(), R.string.youtube_window_too_small, Toast.LENGTH_LONG)
					.show();
		}

		// Which of the two kinds of pause this is decides whether it's ever automatically undone --
		// see lastExternalPauseTime's declaration and YoutubeFragment#onHostInterruptionEnded().
		// The page pausing with nothing on the app side having asked for it is the exact signature of
		// a host takeover, so it's called out loudly in the trace rather than logged as a plain pause.
		DiagnosticLog.logAndToast(LogCat.YT, "paused", "by=" + (appRequestedPause ? "app" : "PAGE"), "id=" + currentVideoId, "size=" + web.getWidth() + 'x' + web.getHeight());
		boolean stalled = waitingSince != 0;
		clearStall();
		if (appRequestedPause) {
			appRequestedPause = false;
			lastExternalPauseTime = 0;
		} else {
			lastExternalPauseTime = SystemClock.elapsedRealtime();
			probePagePause();
		}

		if (!lastPauseAsked && cb.isPlaying() && (currentVideoId != null) && (cb.getEstimatedPosition() > 3000)) {
			lostId = currentVideoId;
			lostPos = cb.getEstimatedPosition();
			web.removeCallbacks(lostCheck);
			web.postDelayed(lostCheck, 3000);
		}

		ignorePause = true;
		cb.pausedByPage();
		ignorePause = false;
	}

	// The video that was playing when the page paused itself, and how far it was: see lostCheck().
	@Nullable
	private String lostId;
	private long lostPos;
	private final Runnable lostCheck = this::lostCheck;

	/**
	 * The page paused itself mid-song. When the connection gives out it can lose the video altogether (0:00, not started, nothing
	 * loaded), and then no Play brings it back: a downloaded song goes on from its file, from where it was.
	 */
	private void lostCheck() {
		String id = lostId;
		if (!isLost(id)) return;
		web.evaluateJavascript("(function() { try {\n" +
				"  var v = document.querySelector('video'), p = document.querySelector('#movie_player') || document.querySelector('.html5-video-player');\n" +
				"  return !!v && v.paused && (v.readyState === 0) && (!p || !p.getPlayerState || (p.getPlayerState() === -1)) && (location.href.indexOf('" + id + "') >= 0);\n" +
				"} catch (x) { return false; } })()", r -> {
			if (!"true".equals(r) || !isLost(id)) return;
			DiagnosticLog.w(LogCat.YT, "the page lost the video: from the file", "id=" + id, "pos=" + lostPos);
			me.aap.fermata.util.NetworkState.hintFailure();
			toFile(MainActivityDelegate.get(web.getContext()), id, lostPos);
		});
	}

	private boolean isLost(@Nullable String id) {
		return (id != null) && id.equals(lostId) && id.equals(currentVideoId) && (cb.getEngine() == this) && !lastPauseAsked && !switching &&
				(cb.getPlaybackState().getState() == PlaybackStateCompat.STATE_PAUSED) && YtOffline.hasCopy(id);
	}

	/** Goes on with the downloaded copy of {@code id}. */
	private void toFile(MainActivityDelegate a, String id, long pos) {
		// Streamed on purpose (forceStream) but the connection gave out: the file after all.
		if (YtOffline.isForcedStream(id)) YtOffline.clearForcedStream();
		// (Once the page lost the video its own position is 0:00.)
		long at = ((pos < 1000) && id.equals(lostId)) ? lostPos : pos;
		lostId = null;
		YtOffline.switchToDownloaded(a, currentAsItem(a, id), at);
	}

	// When the page's own pause was last looked into (SystemClock#elapsedRealtime()), see probePagePause().
	private long lastPauseProbeAt;

	/**
	 * The page paused itself (nothing on the app side asked for it). One of the ways a song ends: YouTube puts it back to
	 * 0:00 under its replay button, or starts its own next video behind an ad, without an 'ended' event, and on a page that
	 * is not on screen (the Home and Music tabs) the in-page end check, a timer re-armed by every pause and wait event, did
	 * not report it (Oct 30: a song ended, the page paused by itself, position 0, nothing played next). So the app looks at
	 * the page itself, a moment after the pause, and writes what it finds to the PLAY log either way.
	 */
	private void probePagePause() {
		long now = SystemClock.elapsedRealtime();
		if (now - lastPauseProbeAt < 3000) return;
		lastPauseProbeAt = now;
		probePageAfter(currentVideoId, endsSeen, 500, 0);
	}

	// How many ends of a song were told. One told since the pause is this pause's: the song may be playing again by now (on repeat),
	// was taken for over once more at its first half second, and began twice.
	private int endsSeen;

	private void probePageAfter(final String id, final int ends, long delayMs, final int attempt) {
		web.postDelayed(() -> {
			if ((cb.getEngine() != this) || !Objects.equals(id, currentVideoId) || (ends != endsSeen)) return;
			String js = "(function() { try {\n" +
					"  var v = document.querySelector('video'), p = document.querySelector('#movie_player') || document.querySelector('.html5-video-player');\n" +
					"  var c = function(n) { return !!(p && p.classList && p.classList.contains(n)); };\n" +
					"  var ps = (p && p.getPlayerState) ? p.getPlayerState() : -1;\n" +
					"  var near = (v && v.__fermataNearEndAt) ? Math.round((Date.now() - v.__fermataNearEndAt) / 1000) : -1;\n" +
					"  var same = (v && (typeof fermataCurrentVideoId === 'function')) ? (fermataCurrentVideoId() === v.__fermataNearEndId) : false;\n" +
					"  var d = (p && p.getDuration) ? p.getDuration() : (v ? v.duration : 0);\n" +
					"  return [ps, c('ended-mode') ? 1 : 0, (window.__fermataAdShowing || c('ad-showing') || c('ad-interrupting')) ? 1 : 0,\n" +
					"    v ? (v.paused ? 1 : 0) : -1, v ? v.currentTime.toFixed(1) : -1, isFinite(d) ? Math.round(d) : 0, near, same ? 1 : 0,\n" +
					"    document.hidden ? 1 : 0].join('|');\n" +
					"} catch (x) { return 'error ' + x; } })()";
			web.evaluateJavascript(js, r -> {
				if (ends != endsSeen) return;
				String s = (r == null) ? "" : r.replace("\"", "");
				String[] a = s.split("\\|");
				boolean end = false, justEnded = false;
				if (a.length >= 9) {
					try {
						int ps = Integer.parseInt(a[0]);
						boolean endScreen = "1".equals(a[1]), ad = "1".equals(a[2]), paused = "1".equals(a[3]);
						double t = Double.parseDouble(a[4]);
						int len = Integer.parseInt(a[5]), near = Integer.parseInt(a[6]);
						boolean same = "1".equals(a[7]);
						// The song was in its last seconds a moment ago on this video and is back at the start: the end, ad flag or
						// not (that memory is never taken while an ad shows; Oct 30: replay screen up with the ad flag set, ad=1 end=false,
						// no next song). The weaker signs still need no ad.
						justEnded = (near >= 0) && (near <= 20) && same;
						// Oct 30, third song: the page had already gone on by itself (ad flag set, playing, clock at 15 s) when it was
						// looked at 0.5 s after the pause, so "paused near 0:00" never held. Seen in its last seconds a moment ago on this
						// video and then pausing itself, with the page back near the start, at its end again, or showing an ad: its end.
						end = (justEnded && ((t < 2) || ad || ((len > 30) && (len - t <= 3)))) ||
								(paused && !ad && ((ps == 0) || endScreen || ((len > 30) && (len - t <= 3))));
					} catch (RuntimeException ignore) {
					}
				}
				DiagnosticLog.log(LogCat.PLAY, "page paused by itself", "id=" + id, "page=" + s, "end=" + end,
						"size=" + web.getWidth() + 'x' + web.getHeight(), "shown=" + web.isShown(),
						"front=" + isPageInFront(), "music=" + MusicPlayer.isYoutubeAudioMode());
				if (end) stuckAtEnd("page pause probe");
				// The replay screen can come a moment after the pause: one more look when the song had just ended.
				else if (justEnded && (attempt == 0)) probePageAfter(id, ends, 1500, 1);
			});
		}, delayMs);
	}

	/** The page is under YouTube's minimum player size (200 CSS px, with some room). */
	private boolean isPageSmall() {
		float density = web.getResources().getDisplayMetrics().density;
		int min = Math.min(web.getWidth(), web.getHeight());
		return (min > 0) && (min / density < 240f);
	}

	/**
	 * When the page last paused itself with nothing on the app side having asked it to
	 * ({@link SystemClock#elapsedRealtime()}), or 0 if the last pause was the app's/user's own (or
	 * nothing has paused since playback last started). See {@link #lastExternalPauseTime}.
	 */
	long getLastExternalPauseTime() {
		return lastExternalPauseTime;
	}

	@Override
	public int getId() {
		return MEDIA_ENG_YT;
	}

	@Override
	public boolean isVideoModeRequired() {
		// YouTube renders into its own WebView, not the app's native VideoView surface -- forcing
		// video mode would just show an empty black VideoView on top of the real content.
		return false;
	}

	@Override
	public void prepare(PlayableItem source) {
		// A queue-resolved sibling is a Favorites/Playlist entry -- an exported wrapper (see
		// ExportedItem), never a YoutubeVideoItem itself -- so this is what actually recognizes it,
		// not an instanceof check. Computed once up front since it's needed by both the Repeat One
		// reset below and the navigation branch further down.
		String queueVideoId = YoutubeVideoItem.extractYoutubeVideoId(source);

		// prepare() re-taking control of navigation, one way or another, is what queueTransitionPending
		// waits for -- see its declaration and playing()'s "unexpected transition" handling above.
		queueTransitionPending = false;
		// Asked to play here again: whatever this page plays next is wanted.
		yielded = false;

		if ((source == next) || (source == prev) || (queueVideoId != null)) {
			// The app is choosing what plays next now; an earlier tap on the page no longer applies.
			clearUserPick();
			// Every one of these three branches is reached only for a deliberate next/prev-style skip
			// (the control panel, a hardware/Bluetooth media button, or a tap on YouTube's own on-screen
			// button -- see YoutubeWebView's capture-phase click interceptor): a natural end-of-video
			// advance never reaches here while Repeat One is on, since ended() short-circuits into its
			// own replay before ever calling cb.onEngineEnded() (the only other path that lands here).
			// So an explicit skip is exactly the moment a user would expect Repeat One to just get out
			// of the way and let the video actually change, rather than looping the old one forever --
			// most media players turn a track-level repeat off on a manual skip for the same reason.
			web.getAddon().setRepeatOneEnabled(false);
		}

		if (source == next) {
			Log.d("prepare(): no queue item -- asking the page for its own next video");
			transitioning();
			// The resulting video id is whatever the page itself picks -- unknowable ahead of time, so
			// it can't be armed via pendingVideoId; expectingPageNav is playing()'s equivalent for this
			// case. See its declaration.
			expectingPageNav = true;
			web.afterAudioFadeOut(web::next);
		} else if (source == prev) {
			Log.d("prepare(): no queue item -- asking the page for its own previous video");
			transitioning();
			expectingPageNav = true;
			previousOrRestart();
		} else if (source instanceof UpNextItem) {
			// The user's Up next queue (see queueAwareNextPlayable()). Taken off the queue only now
			// that it's really about to play -- getNextPlayable() is also called speculatively (e.g.
			// MediaSessionCallback#setLastPlayed() near the end of a video), so it only peeks.
			// Unlike the Favorites/Playlist branch below, the queue item is deliberately left alone:
			// once Up next runs dry, next continues the list from the entry that was playing before.
			Log.d("prepare(): playing Up next ", queueVideoId);
			web.getAddon().removeUpNext(queueVideoId);
			transitioning();
			web.getAddon().setPendingVideoId(queueVideoId);
			pendingCorrections = 0;
			// From 0:00, not wherever YouTube would resume it -- see YoutubeWebView#loadVideo.
			loadQueueVideo(queueVideoId);
		} else if ((queueVideoId != null) && queueVideoId.equals(currentVideoId) &&
				!web.getAddon().isRepeatOneEnabled()) {
			// The queue resolved to the video that's on the page already -- the Music tab's Repeat One
			// (or the same video queued twice): replay it in place, see replayCurrent().
			Log.d("prepare(): replaying ", queueVideoId, " (", source.getName(), ")");
			web.getAddon().setQueueItem(source);
			replayCurrent();
		} else if ((queueVideoId != null) && YtOffline.useLocal(queueVideoId)) {
			// The next entry is downloaded and there's no usable connection: it plays from its file
			// (its resource points there, see YoutubeVideoItem#getResource()). Posted, since playing
			// it replaces this engine, which is in the middle of being prepared.
			Log.d("prepare(): playing the downloaded copy of ", queueVideoId);
			web.getAddon().setQueueItem(source);
			leavePageForLocal();
			web.post(() -> YtOffline.tryPlayLocal(MainActivityDelegate.get(web.getContext()), source, 0));
		} else if (queueVideoId != null) {
			// Reached from MediaSessionCallback.skipTo()/engineEnded() when queueAwareNextPlayable()/
			// PrevPlayable() below resolved a real sibling from the app's own Favorites/Playlist --
			// navigate straight to it (same as the initial tap-to-play in YoutubeVideoItem#
			// loadInFragment()) instead of asking the page for its own next/prev, which has no idea
			// this item even exists. YouTube's own autoplay-on-load takes it from there and playing()
			// above reports back once the new video is actually up, same as any other navigation.
			Log.d("prepare(): navigating queue to ", queueVideoId, " (", source.getName(), ")");
			transitioning();
			// source itself (the resolved sibling, exported wrapper included), not some re-derived
			// item -- its getParent() is the real Favorites/Playlist, exactly what the *next* next/prev
			// needs to keep walking the same list. See YoutubeAddon#getQueueItem()'s contract.
			web.getAddon().setQueueItem(source);
			// Armed as a pendingVideoId correction target -- see playing() above -- in case YouTube's
			// own autonav (see YoutubeWebView's capture-phase interceptors) still wins whatever race is
			// in play here (this is reached for a natural end-of-video advance too, which is exactly
			// when that race happens) and lands the page on a different video of its own choosing.
			web.getAddon().setPendingVideoId(queueVideoId);
			pendingCorrections = 0;
			// From 0:00, not wherever YouTube would resume it -- see YoutubeWebView#loadVideo.
			loadQueueVideo(queueVideoId);
		} else {
			cb.onEnginePrepared(this);
		}
	}

	/** How long the page has to move to its previous video before Previous restarts this one. */
	private static final long PREV_WAIT_MS = 3500L;

	/**
	 * Previous with no queue behind the video (one that has played a few seconds was already started over, when the setting
	 * says so: MediaSessionCallback#onSkipToPrevious): the player's previous video -- or, when it has none (a video
	 * opened on its own), this one from the start. It used to only ask the page, which on a first video
	 * did nothing at all: the loading circle turned for good and the session stayed "skipping".
	 */
	private void previousOrRestart() {
		String before = currentVideoId;
		int gen = ++switchWatchGen;
		web.afterAudioFadeOut(() -> {
			if ((gen != switchWatchGen) || (cb.getEngine() != this)) return;
			web.previousInPlayer(asked -> {
				if (gen != switchWatchGen) return;
				if (!asked) {
					restartForPrevious("no previous in the player");
					return;
				}
				me.aap.utils.app.App.get().getHandler().postDelayed(() -> {
					if ((gen != switchWatchGen) || (cb.getEngine() != this) || !expectingPageNav) return;
					if (!java.util.Objects.equals(before, currentVideoId)) return;
					restartForPrevious("the player stayed on this video");
				}, PREV_WAIT_MS);
			});
		});
	}

	private void restartForPrevious(String why) {
		DiagnosticLog.log(LogCat.YT, "previous: this video from the start", "id=" + currentVideoId, "why=" + why);
		expectingPageNav = false;
		replayCurrent();
		int gen = switchWatchGen;
		// The replay may not bring a new 'playing' (the video was playing already): the session and
		// the screen are put back as playing all the same, never left on the loading circle.
		me.aap.utils.app.App.get().getHandler().postDelayed(() -> {
			if ((gen != switchWatchGen) || (cb.getEngine() != this) || cb.isPlaying()) return;
			if (cb.getPlaybackState().getState() == PlaybackStateCompat.STATE_PAUSED) return;
			contentPlaying();
			clearStall();
			web.getAddon().setPendingVideoId(null);
			cb.onEngineStarted(this);
		}, 1500);
	}

	// Identifies the latest queue switch watched by watchSwitch().
	private int switchWatchGen;
	private static final long SWITCH_WATCH_MS = 8000L;

	/** The queue's next video, from 0:00, once the sound has faded; watched until it plays. */
	private void loadQueueVideo(String videoId) {
		int gen = ++switchWatchGen;
		long asked = SystemClock.elapsedRealtime();
		web.afterAudioFadeOut(() -> {
			if (gen != switchWatchGen) return;
			DiagnosticLog.log(LogCat.YT, "queue switch after the fade", "id=" + videoId, "waited=" + (SystemClock.elapsedRealtime() - asked) + "ms");
			web.loadVideo(videoId, true);
			nudgeSwitch(videoId, gen);
			watchSwitch(videoId, gen, 0);
		});
	}

	private static final long SWITCH_NUDGE_MS = 2000L;

	/**
	 * A first look at a queue switch, well before {@link #watchSwitch} gives up on it: YouTube's player now and then takes the new
	 * video but leaves it paused (after its replay screen; that pause is ignored as part of the switch, see isSwitchPause()), or
	 * stays on the old one. Either was {@link #SWITCH_WATCH_MS} of silence between two songs.
	 */
	private void nudgeSwitch(String videoId, int gen) {
		web.postDelayed(() -> {
			if (!isSwitchUnderWay(videoId, gen) || adActive) return;
			web.nudgeSwitch(videoId, r -> {
				if ("playing".equals(r) || "loading".equals(r) || !isSwitchUnderWay(videoId, gen)) return;
				DiagnosticLog.log(LogCat.YT, "switch looked at", "id=" + videoId, "page=" + r);
				// In video mode YouTube's router may still be on its way there (see navigateToVideoJs()).
				if ("other".equals(r) && MusicPlayer.isYoutubeAudioMode()) web.switchVideoInPlayer(videoId, true);
			});
		}, SWITCH_NUDGE_MS);
	}

	/** The queue switch {@code gen} to {@code videoId} is the latest one, its video hasn't played yet, and nobody paused. */
	private boolean isSwitchUnderWay(String videoId, int gen) {
		return (gen == switchWatchGen) && (cb.getEngine() == this) &&
				videoId.equals(web.getAddon().getPendingVideoId()) && wantsToPlay();
	}

	/**
	 * A queue switch that never got its video playing: the page's navigation was swallowed or held
	 * back (its router waits for a hidden page to be shown, e.g. under Android Auto with the Music tab
	 * up), which left the loading circle on for good -- and next/previous only asked for the same kind
	 * of navigation again. The player is told to swap the video itself, then, as a last resort, the
	 * watch page is loaded. Nothing is done once the video plays (playing() clears the pending id),
	 * another switch was asked for, or the user paused.
	 */
	private void watchSwitch(String videoId, int gen, int attempt) {
		me.aap.utils.app.App.get().getHandler().postDelayed(() -> {
			if (!isSwitchUnderWay(videoId, gen)) return;
			// An ad first, or the video loading on a slow connection: under way, not stuck. Not for ever, though: nearly every
			// switch begins with a 'waiting', so one that got no further was never tried again. After a new try that waits too, it
			// is the connection, which the stall check speaks up about.
			boolean slow = (waitingSince != 0) && (attempt == 0) &&
					(SystemClock.elapsedRealtime() - switchStartedAt < me.aap.fermata.ytdl.OfflineFallback.startMs());
			if (adActive || slow) {
				watchSwitch(videoId, gen, attempt);
				return;
			}
			if ((waitingSince != 0) && (attempt > 0)) return;
			if (attempt == 0) {
				DiagnosticLog.log(LogCat.YT, "switch not started: swapping in the player", "id=" + videoId);
				web.switchVideoInPlayer(videoId, true);
				watchSwitch(videoId, gen, 1);
			} else if (attempt == 1) {
				DiagnosticLog.log(LogCat.YT, "switch not started: loading the watch page", "id=" + videoId);
				web.loadUrl(YoutubeVideoItem.watchUrl(videoId) + "&t=0s");
			}
		}, SWITCH_WATCH_MS);
	}

	/**
	 * Re-applies the video quality policy to what's playing now -- the Music tab switching between
	 * playing this as music (lowest quality) and as video (see
	 * {@link MusicPlayer#setYoutubeAudioMode}).
	 */
	void applyQuality() {
		qualityUrl = null;
		manualQualityVideoId = null;
		String preferred = web.getAddon().preferredQuality();
		web.syncPlayMode();
		// Switched by the user (into music or back to video): at once, the song playing too.
		if (MusicPlayer.isYoutubeAudioMode()) web.applyQualityPolicy("lowest");
		else if (preferred != null) web.applyQualityPolicy(preferred);
		else web.clearQualityPolicy();
	}

	@Override
	public boolean showOwnAudioEffects() {
		return showEqualizer();
	}

	/**
	 * The Favorites/Playlist/Music queue entry this video was started from, if it's still the one
	 * playing -- what the Music tab's "Play as music" builds its queue around.
	 */
	@Nullable
	@Override
	public PlayableItem getQueueItem() {
		PlayableItem q = web.getAddon().getQueueItem();
		// Between videos (the "end" placeholder is current): the queue item as it stands, i.e. the
		// track that just played until the next one is on its way, never the placeholder.
		if ((q != null) && (current == end)) return q;
		String id = YoutubeVideoItem.extractYoutubeVideoId(q);
		// Also while switching to it (skipping to the next track): the previous video is still the
		// current one until the new one plays, which would otherwise read as "not the queue's".
		boolean queued = (id != null) &&
				(id.equals(currentVideoId) || id.equals(web.getAddon().getPendingVideoId()));
		return queued ? q : getFavoritableItem();
	}

	@Override
	public void start() {
		DiagnosticLog.log(LogCat.YT, "engine start()", "id=" + currentVideoId);
		yielded = false;
		lastActivePlayTime = System.currentTimeMillis();
		lastPausedTime = 0;
		playRetries = 0;
		blockedWidth = 0;
		blockedHeight = 0;
		appRequestedPause = false;
		pausedInSwitch = false;
		lastExternalPauseTime = 0;
		String early = earlyEndPaused;
		if (early != null) {
			earlyEndPaused = null;
			lastPauseAsked = false;
			endedEarly(early);
			return;
		}
		if (moveToCar("play")) return;
		web.play();
	}

	@Override
	public void stop() {
		DiagnosticLog.log(LogCat.YT, "engine stop()", "id=" + currentVideoId);
		clearStall();
		lastActivePlayTime = 0;
		appRequestedPause = false;
		lastExternalPauseTime = 0;
		if ((current == null) || (current == end)) return;
		current = null;
		qualityUrl = null;
		web.stop();
	}

	@Override
	public void pause() {
		DiagnosticLog.log(LogCat.YT, "engine pause()", "id=" + currentVideoId, "reentrant=" + ignorePause);
		if (!ignorePause) clearStall();
		lastActivePlayTime = 0;
		// ignorePause is set only while paused() above is re-entering through
		// MediaSessionCallback#onPause() for a pause the PAGE reported; anything else reaching here is
		// the app asking the page to pause, which is exactly what lastExternalPauseTime must not count.
		if (!ignorePause) {
			appRequestedPause = true;
			pauseAskedAt = SystemClock.elapsedRealtime();
			// On the way to another video, which would start as if nothing had been pressed: see playing().
			pausedInSwitch = switching || expectingPageNav || (web.getAddon().getPendingVideoId() != null);
			web.pause();
		}
	}

	@Override
	public void fadeOut(long ms, Runnable then) {
		// The page's own fade; pausing afterwards is the caller's.
		web.afterAudioFadeOut((int) ms, then);
	}

	@Override
	public void abortFadeOut() {
		web.cancelPendingSwitch();
		web.fadeBackIn();
	}

	@Override
	public PlayableItem getSource() {
		return current;
	}

	/**
	 * The Favorites/Playlist entry playback returns to while something from outside it plays (an Up
	 * next video, see prepare()) -- so "Play as music" keeps the list. Not for the Music tab's own
	 * queue, which already is the music queue.
	 */
	/** See {@link MediaEngine#takeUpNext()}: "Play as music" takes the Up next queue over. */
	@Override
	public List<PlayableItem> takeUpNext() {
		YoutubeAddon addon = web.getAddon();
		List<String> ids = addon.getUpNext();
		if (ids.isEmpty() || !(mediaRoot.getLib() instanceof DefaultMediaLib lib)) {
			return Collections.emptyList();
		}
		List<PlayableItem> items = new ArrayList<>(ids.size());
		for (String id : ids) items.add(new YoutubeVideoItem(id, addon.getRootItem(lib)));
		addon.clearUpNext();
		return items;
	}

	@Nullable
	@Override
	public PlayableItem getQueueContextItem() {
		PlayableItem q = web.getAddon().getQueueItem();
		if ((q == null) || (q instanceof MusicTrackItem)) return null;
		String id = YoutubeVideoItem.extractYoutubeVideoId(q);
		if ((id == null) || id.equals(currentVideoId)) return null;
		return q;
	}

	/**
	 * {@link #getSource()} is a placeholder ({@link Current}) that can't be persisted as a favorite;
	 * hand out the real, library-resolvable video item for whatever is playing instead -- the same
	 * item YoutubeFragment's own toolbar favorites button adds.
	 */
	@Nullable
	@Override
	public PlayableItem getFavoritableItem() {
		String id = currentVideoId;
		if ((id == null) || id.isEmpty()) return null;
		if (!(mediaRoot.getLib() instanceof DefaultMediaLib lib)) return null;
		return new YoutubeVideoItem(id, web.getAddon().getRootItem(lib));
	}

	@Override
	public FutureSupplier<Long> getDuration() {
		return web.getDuration();
	}

	@Override
	public FutureSupplier<Long> getPosition() {
		return web.getPosition();
	}

	@Override
	public void setPosition(long position) {
		// Which part of the app seeks, for a seek heard as a stutter at a song's start (the page's trace shows the seek itself).
		if (!me.aap.fermata.util.PlaybackCalm.isSteady()) {
			StackTraceElement[] st = new Throwable().getStackTrace();
			DiagnosticLog.log(LogCat.YT, "seek while starting", "pos=" + position, "caller1=" + ((st.length > 1) ? st[1] : "-"), "caller2=" + ((st.length > 2) ? st[2] : "-"));
		}
		web.setPosition(position);
	}

	@Override
	public FutureSupplier<Float> getSpeed() {
		return web.getSpeed();
	}

	@Override
	public void setSpeed(float speed) {
		web.setSpeed(speed);
	}

	@Override
	public void setVideoView(VideoView view) {
	}

	@Override
	public float getVideoWidth() {
		return 0;
	}

	@Override
	public float getVideoHeight() {
		return 0;
	}

	@Override
	public void close() {
	}

	// True no-ops, not "best-effort real request, ignore the result": actually making the real
	// AudioManagerCompat call (as a prior attempt at this did) registers MediaSessionCallback's
	// OnAudioFocusChangeListener for real, which makes its AUDIOFOCUS_LOSS_TRANSIENT-triggered
	// auto-pause path live for YouTube -- and since that pref request is a single object reused for
	// the whole session and never released except on a full stop, every resume-from-pause ends up
	// issuing a duplicate real focus request for a grant already held. Confirmed on-device this
	// broke pause/resume under Android Auto outright (not just during a display-takeover edge case),
	// with no interruption needed to trigger it -- staying fully inert here, as this class always
	// has, avoids the whole mechanism rather than trying to tune it further.
	@Override
	public boolean requestAudioFocus(@Nullable AudioManager audioManager,
																		@Nullable AudioFocusRequestCompat audioFocusReq) {
		return true;
	}

	@Override
	public void releaseAudioFocus(@Nullable AudioManager audioManager,
																 @Nullable AudioFocusRequestCompat audioFocusReq) {
	}

	@Override
	public boolean hasVideoMenu() {
		return true;
	}

	@Override
	public void contributeToMenu(OverlayMenu.Builder b) {
		Context ctx = dynCtx(web.getContext());
		Resources r = ctx.getResources();
		SplitCompat.install(ctx);
		// Labelled "Quality"/"Scale" here rather than "Video quality"/"Video scaling" -- these items
		// are now nested inside the control panel's own "Video" category (see
		// ControlPanelView.MenuHandler.buildVideoCategory), where the parent category already
		// supplies the "Video" context.
		b.addItem(R.id.video_quality,
				ResourcesCompat.getDrawable(r, R.drawable.video_quality, ctx.getTheme()),
				r.getString(me.aap.fermata.R.string.quality)).setFutureSubmenu(this::videoQualityMenu);
		b.addItem(me.aap.fermata.R.id.video_scaling,
				ResourcesCompat.getDrawable(r, R.drawable.video_scaling, ctx.getTheme()),
				r.getString(me.aap.fermata.R.string.scale)).setSubmenu(this::videoScalingMenu);
	}

	@Override
	public void contributeToPlaybackMenu(OverlayMenu.Builder b) {
		Context ctx = dynCtx(web.getContext());
		Resources r = ctx.getResources();

		// This is also the app's normal control panel "..." menu (it shows over fullscreen YouTube
		// playback too, see YoutubeFragment's video-view overlay elevation), which otherwise never
		// offers Repeat/Shuffle for YouTube: PlayableItem#isExternal() is true for every YouTube item,
		// and ControlPanelView's own repeat/shuffle menu entries are gated on that being false.
		//
		// Repeat One (see YoutubeAddon#isRepeatOneEnabled()) is a property of "whatever video is
		// playing right now" -- shown unconditionally, unlike Shuffle and "repeat the whole playlist"
		// below, which only mean something with a real Favorites/Playlist queue behind the current
		// video (see YoutubeAddon#getQueueItem()).
		YoutubeAddon addon = web.getAddon();
		PlayableItem q = addon.getQueueItem();
		boolean repeatFolder = (q != null) && q.getParent().getPrefs().getRepeatPref();
		if (addon.isRepeatOneEnabled() || repeatFolder) {
			b.addItem(me.aap.fermata.R.id.repeat,
					ResourcesCompat.getDrawable(r, me.aap.fermata.R.drawable.repeat_filled, ctx.getTheme()),
					r.getString(me.aap.fermata.R.string.repeat)).setSubmenu(this::repeatMenu);
		} else {
			b.addItem(me.aap.fermata.R.id.repeat_enable,
					ResourcesCompat.getDrawable(r, me.aap.fermata.R.drawable.repeat, ctx.getTheme()),
					r.getString(me.aap.fermata.R.string.repeat)).setSubmenu(this::repeatMenu);
		}

		if (q != null) {
			BrowsableItemPrefs p = q.getParent().getPrefs();
			if (p.getShufflePref()) {
				b.addItem(me.aap.fermata.R.id.shuffle_disable,
						ResourcesCompat.getDrawable(r, me.aap.fermata.R.drawable.shuffle_filled, ctx.getTheme()),
						r.getString(me.aap.fermata.R.string.shuffle_disable)).setHandler(i -> {
					p.setShufflePref(false);
					return true;
				});
			} else {
				b.addItem(me.aap.fermata.R.id.shuffle_enable,
						ResourcesCompat.getDrawable(r, me.aap.fermata.R.drawable.shuffle, ctx.getTheme()),
						r.getString(me.aap.fermata.R.string.shuffle)).setHandler(i -> {
					p.setShufflePref(true);
					return true;
				});
			}
		}
	}

	/**
	 * Repeat submenu -- mirrors ControlPanelView's own repeat menu, but "Current track" toggles
	 * {@link YoutubeAddon#setRepeatOneEnabled} (works with or without a queue item) while "Current
	 * folder" reads/writes the queue item's parent prefs ({@link YoutubeAddon#getQueueItem()}) rather
	 * than {@link #getSource()}'s (a transient, internally parented placeholder -- see {@link
	 * YoutubeItem}), which is what {@code ControlPanelView.MenuHandler} would otherwise use, and is
	 * omitted entirely when there's no queue item to repeat around. Each item gets its own {@link
	 * OverlayMenuItem#setHandler}, same as {@link #showEqualizer()} below, so this stays independent
	 * of whatever selection handler the surrounding (shared, control-panel-owned) menu already has.
	 */
	private void repeatMenu(OverlayMenu.Builder b) {
		YoutubeAddon addon = web.getAddon();
		b.addItem(me.aap.fermata.R.id.repeat_track, me.aap.fermata.R.string.current_track)
				.setHandler(i -> {
					addon.setRepeatOneEnabled(true);
					return true;
				});

		PlayableItem q = addon.getQueueItem();
		if (q != null) {
			b.addItem(me.aap.fermata.R.id.repeat_folder, me.aap.fermata.R.string.current_folder)
					.setHandler(i -> {
						addon.setRepeatOneEnabled(false);
						q.getParent().getPrefs().setRepeatPref(true);
						return true;
					});
		}

		b.addItem(me.aap.fermata.R.id.repeat_disable_all, me.aap.fermata.R.string.repeat_disable)
				.setHandler(i -> {
					addon.setRepeatOneEnabled(false);
					if (q != null) q.getParent().getPrefs().setRepeatPref(false);
					return true;
				});
	}

	/**
	 * Search and the Up next queue, below Speed/Timer -- reachable from here over fullscreen video and
	 * from other tabs too (see YoutubeFragment#openSearch()). Neither interrupts what's playing.
	 */
	@Override
	public void contributeToPlaybackMenuEnd(OverlayMenu.Builder b) {
		Context ctx = dynCtx(web.getContext());
		Resources r = ctx.getResources();
		// Download what's playing (asks what as), unless it's on the phone or on its way already.
		String id = currentVideoId;
		if ((id != null) && !YtDownloads.get().isDownloaded(id) && !YtDownloads.get().isActive(id)) {
			b.addItem(me.aap.fermata.R.id.ytdl_download,
					ResourcesCompat.getDrawable(r, me.aap.fermata.R.drawable.download, ctx.getTheme()),
					r.getString(me.aap.fermata.R.string.ytdl_download)).setHandler(i -> {
				MainActivityDelegate a = MainActivityDelegate.get(web.getContext());
				// Posted: this menu is still closing.
				web.post(() -> YtDownloadMenu.pickAndDownload(a, id, web.getAddon().getVideoTitle(id)));
				return true;
			});
		}
		if ((id != null) && me.aap.fermata.discover.RadioPlayer.isAvailable()) {
			b.addItem(me.aap.fermata.R.id.radio_start,
					ResourcesCompat.getDrawable(r, me.aap.fermata.R.drawable.radio, ctx.getTheme()),
					r.getString(me.aap.fermata.R.string.radio_start)).setHandler(i -> {
				web.post(() -> me.aap.fermata.discover.RadioMenu.start(MainActivityDelegate.get(web.getContext()), id,
						web.getAddon().getVideoTitle(id)));
				return true;
			});
		}
		if (id != null) {
			b.addItem(me.aap.fermata.R.id.youtube_channel,
					ResourcesCompat.getDrawable(r, me.aap.fermata.R.drawable.account, ctx.getTheme()),
					r.getString(me.aap.fermata.R.string.youtube_channel)).setHandler(i -> {
				web.post(() -> me.aap.fermata.ytdl.YtChannelMenu.open(MainActivityDelegate.get(web.getContext()), id));
				return true;
			});
		}
		b.addItem(me.aap.fermata.R.id.youtube_search,
				ResourcesCompat.getDrawable(r, me.aap.fermata.R.drawable.search, ctx.getTheme()),
				r.getString(me.aap.fermata.R.string.search)).setHandler(i -> {
			YoutubeFragment.openSearch(web.getContext(), false);
			return true;
		});
		int upNext = web.getAddon().getUpNext().size();
		b.addItem(me.aap.fermata.R.id.youtube_up_next,
				ResourcesCompat.getDrawable(r, me.aap.fermata.R.drawable.up_next, ctx.getTheme()),
				(upNext == 0) ? r.getString(me.aap.fermata.R.string.youtube_up_next) :
						r.getString(me.aap.fermata.R.string.youtube_up_next_count, upNext)).setHandler(i -> {
			YoutubeFragment.openSearch(web.getContext(), true);
			return true;
		});
	}

	@Override
	public void contributeToMenuEnd(OverlayMenu.Builder b) {
		Context ctx = dynCtx(web.getContext());
		Resources r = ctx.getResources();
		// Labelled "Effects" here rather than "Audio effects" -- this item is now nested inside the
		// control panel's own "Audio" category (see ControlPanelView.MenuHandler.buildAudioCategory),
		// where the parent category already supplies the "Audio" context.
		b.addItem(R.id.youtube_equalizer,
				ResourcesCompat.getDrawable(r, me.aap.fermata.R.drawable.equalizer, ctx.getTheme()),
				r.getString(me.aap.fermata.R.string.effects)).setHandler(item -> showEqualizer());
	}

	/**
	 * Opens the Equalizer/Bass Boost/Virtualizer panel as a full-screen {@link GenericFragment}
	 * instead of an {@link OverlayMenu} submenu -- the submenu is a narrow, edge-docked popup
	 * ({@code wrap_content}), too cramped for 10 band sliders, especially on Android Auto's wider
	 * screen. {@link GenericFragment} is reused (not a new addon-registered fragment) since
	 * addon fragment routing is one-fragment-per-addon and {@link YoutubeAddon} already owns its
	 * id for {@link YoutubeFragment}.
	 * <p>
	 * Uses {@link MainActivityDelegate#getActivityDelegate} rather than the synchronous
	 * {@code MainActivityDelegate.get()} -- a menu tap can be delivered after the Activity backing
	 * this WebView's Context has already been destroyed/recreated (e.g. a rotation or an Android
	 * Auto reconnect while the menu was open), in which case {@code get()} throws
	 * {@code ActivityDestroyedException} instead of returning; {@code onSuccess} simply no-ops
	 * there instead of crashing.
	 */
	private boolean showEqualizer() {
		// The shared effects card (switches and sliders), not the equalizer page.
		MainActivityDelegate.getActivityDelegate(web.getContext()).main().onSuccess(me.aap.fermata.ui.view.SidePanels::effects);
		return true;
	}

	private FutureSupplier<Void> videoQualityMenu(OverlayMenu.Builder b) {
		b.setSelectionHandler(this);
		// The player API first: it lists every level in and out of fullscreen. The page's own
		// settings menu is only the fallback -- it can't be opened over fullscreen video, which left
		// just "Auto" there.
		return web.getPlayerQualities().timeout(1100).main()
				.ifFail(err -> {
					Log.e(err, "Failed to load player qualities");
					return null;
				})
				.then(levels -> {
					if ((levels != null) && !levels.isEmpty()) {
						String[] all = levels.split(";");
						for (int i = 0; i < all.length; i++) {
							String l = all[i];
							boolean checked = l.startsWith("*");
							if (checked) l = l.substring(1);
							b.addItem(UiUtils.getArrayItemId(i), null, qualityLabel(l)).setChecked(checked, true)
									.setData(QUALITY_LEVEL_PREFIX + l);
						}
						return completedVoid();
					}
					return domVideoQualityMenu(b);
				});
	}

	/**
	 * For the Quality card: the player API's levels (Auto among them), or, when the player doesn't
	 * list them, the page's own settings menu's.
	 */
	@Override
	public FutureSupplier<List<VideoQualityOption>> getVideoQualityOptions() {
		return web.getPlayerQualities().timeout(1100).main()
				.ifFail(err -> {
					Log.e(err, "Failed to load player qualities");
					return null;
				})
				.then(levels -> {
					if ((levels != null) && !levels.isEmpty()) {
						List<VideoQualityOption> l = new ArrayList<>();
						VideoQualityOption auto = null;
						boolean audio = MusicPlayer.isYoutubeAudioMode();
						for (String q : levels.split(";")) {
							boolean sel = q.startsWith("*");
							if (sel) q = q.substring(1);
							// Playing as music, the lowest quality is the sound alone: says so.
							String label = (audio && q.equals("tiny")) ?
									web.getContext().getString(me.aap.fermata.R.string.quality_audio) : qualityLabel(q);
							VideoQualityOption o = new VideoQualityOption(QUALITY_LEVEL_PREFIX + q,
									label, sel, q.equals("auto"));
							if (o.auto) auto = o;
							else l.add(o);
						}
						// Auto first, then the rest from the highest down, as the player lists them.
						if (auto != null) l.add(0, auto);
						return completed(l);
					}
					return web.getVideoQualities().timeout(1100).main()
							.ifFail(err -> {
								Log.e(err, "Failed to load video qualities");
								return null;
							})
							.map(qualities -> {
								List<VideoQualityOption> l = new ArrayList<>();
								if ((qualities == null) || qualities.isEmpty()) return l;
								String[] all = qualities.split(";");
								boolean audio = MusicPlayer.isYoutubeAudioMode();
								for (int i = 0; i < all.length; i++) {
									String q = all[i];
									boolean sel = q.startsWith("*");
									if (sel) q = q.substring(1);
									if (audio && q.startsWith("144")) {
										q = web.getContext().getString(me.aap.fermata.R.string.quality_audio);
									}
									boolean auto = q.toLowerCase().startsWith("auto");
									l.add(new VideoQualityOption(DOM_QUALITY_PREFIX + i, q, sel, auto));
								}
								return l;
							});
				});
	}

	@Override
	public void setVideoQuality(VideoQualityOption q) {
		// Same as the quality menu's items, see menuItemSelected().
		if (q.id.startsWith(QUALITY_LEVEL_PREFIX)) {
			manualQualityVideoId = currentVideoId;
			web.setPlayerQuality(q.id.substring(QUALITY_LEVEL_PREFIX.length()));
		} else if (q.id.startsWith(DOM_QUALITY_PREFIX)) {
			manualQualityVideoId = currentVideoId;
			web.stopQualityPolicy();
			web.setVideoQuality(Integer.parseInt(q.id.substring(DOM_QUALITY_PREFIX.length())));
		}
	}

	/** A player API quality level's name as the viewer knows it, e.g. "hd720" -> "720p". */
	private String qualityLabel(String level) {
		switch (level) {
			case "auto":
				return web.getContext().getString(me.aap.fermata.R.string.auto);
			case "highres":
				return "4320p";
			case "hd2880":
				return "2880p";
			case "hd2160":
				return "2160p";
			case "hd1440":
				return "1440p";
			case "hd1080":
				return "1080p";
			case "hd720":
				return "720p";
			case "large":
				return "480p";
			case "medium":
				return "360p";
			case "small":
				return "240p";
			case "tiny":
				return "144p";
			default:
				return level;
		}
	}

	private FutureSupplier<Void> domVideoQualityMenu(OverlayMenu.Builder b) {
		return web.getVideoQualities().timeout(1100).main()
				.onFailure(err -> Log.e(err, "Failed to load video qualities"))
				.map(qualities -> {
					if ((qualities == null) || (qualities.isEmpty())) {
						b.addItem(me.aap.fermata.R.id.auto, null, me.aap.fermata.R.string.auto)
								.setChecked(true, true);
						return null;
					}

					String[] all = qualities.split(";");
					for (int i = 0; i < all.length; i++) {
						String q = all[i];
						if (q.startsWith("*")) q = q.substring(1);
						//noinspection StringEquality
						b.addItem(UiUtils.getArrayItemId(i), null, q).setChecked(q != all[i], true)
								.setData(i | VIDEO_QUALITY_MASK);
					}
					return null;
				});
	}

	private void videoScalingMenu(OverlayMenu.Builder b) {
		VideoScale scale = web.getAddon().getScale();
		b.addItem(me.aap.fermata.R.id.video_scaling_best, null, me.aap.fermata.R.string.video_scaling_best)
				.setChecked(scale == VideoScale.CONTAIN, true);
		b.addItem(me.aap.fermata.R.id.video_scaling_fill, null, me.aap.fermata.R.string.video_scaling_fill)
				.setChecked(scale == VideoScale.FILL, true);
		b.addItem(R.id.video_scaling_fill_proportional, null, R.string.video_scaling_fill_proportional)
				.setChecked(scale == VideoScale.COVER, true);
		b.addItem(me.aap.fermata.R.id.video_scaling_orig, null, me.aap.fermata.R.string.video_scaling_orig)
				.setChecked(scale == VideoScale.NONE, true);
		b.setSelectionHandler(this);
	}

	@Override
	public boolean menuItemSelected(OverlayMenuItem item) {
		int itemId = item.getItemId();
		if (itemId == me.aap.fermata.R.id.video_scaling_best) {
			web.setScale(VideoScale.CONTAIN);
			return true;
		} else if (itemId == me.aap.fermata.R.id.video_scaling_fill) {
			web.setScale(VideoScale.FILL);
			return true;
		} else if (itemId == R.id.video_scaling_fill_proportional) {
			web.setScale(VideoScale.COVER);
			return true;
		} else if (itemId == me.aap.fermata.R.id.video_scaling_orig) {
			web.setScale(VideoScale.NONE);
			return true;
		} else if ((item.getData() instanceof String l) && l.startsWith(QUALITY_LEVEL_PREFIX)) {
			manualQualityVideoId = currentVideoId;
			web.setPlayerQuality(l.substring(QUALITY_LEVEL_PREFIX.length()));
		} else if (item.getData() instanceof Integer) {
			int d = item.getData();
			if ((d & VIDEO_QUALITY_MASK) != 0) {
				// The preferred-quality policy re-applies itself on every buffering; stop it first, or
				// the page's own quality menu choice is undone moments later.
				manualQualityVideoId = currentVideoId;
				web.stopQualityPolicy();
				web.setVideoQuality(d & ~VIDEO_QUALITY_MASK);
			}
		}
		return false;
	}

	static boolean isPlaceholderId(String id) {
		return CURRENT_ID.equals(id) || NEXT_ID.equals(id) || PREV_ID.equals(id) || END_ID.equals(id);
	}

	static boolean isYoutubeItem(MediaLib.Item i) {
		return (i instanceof YoutubeItem);
	}

	private static class YoutubeItem extends ExtPlayable {
		public YoutubeItem(String id, @NonNull BrowsableItem parent, @NonNull VirtualResource resource) {
			super(id, parent, resource);
		}

		// Bypasses MediaEngineManager's generic, preference-driven engine selection (which can be
		// overridden by unrelated prefs such as SubGenAddon.ENABLED, forcing ExoPlayer regardless of
		// getVideoEnginePref()) -- these items (current/next/prev/end) must always stay on the live
		// YoutubeMediaEngine. next/prev's resource is a fake URL (http://youtube.com/next) that exists
		// only to carry a JS button-click signal; handing it to a real player engine instead makes it
		// genuinely try to open that URL and fail with a "Source error" toast. Returning null when
		// there's no live YoutubeMediaEngine yet preserves default engine selection for a fresh start.
		@Nullable
		@Override
		public MediaEngine getMediaEngine(@Nullable MediaEngine current, MediaEngine.Listener listener) {
			return (current instanceof YoutubeMediaEngine) ? current : null;
		}

		@Override
		public boolean isSeekable() {
			return true;
		}

		@Override
		public boolean isVideo() {
			return true;
		}

		@Override
		public int getVideoEnginePref() {
			return MEDIA_ENG_YT;
		}

		@Override
		public boolean equals(@Nullable Object obj) {
			return obj == this;
		}

		@Override
		protected String buildSubtitle(MediaMetadataCompat md, SharedTextBuilder tb) {
			return null;
		}

		/**
		 * Nothing to look up for the next/prev/end placeholders: their resource is a made-up address
		 * (http://youtube.com/next). The default asked the metadata retriever to open it, and the
		 * session waits for an item's duration before it plays it (up to 5 s, see
		 * MediaSessionCallback#prepareResolvedItem): a next/previous outside a Favorites/Playlist queue
		 * sat there with no loading circle before the page was even asked to move on. A failed lookup
		 * isn't kept, so every skip paid it again. Current has its own.
		 */
		@NonNull
		@Override
		protected FutureSupplier<MediaMetadataCompat> loadMeta() {
			return completed(new MediaMetadataCompat.Builder().build());
		}
	}

	/**
	 * The next/prev/end stand-ins. Between two videos the "end" one is what plays as far as the
	 * session knows, so it is what the Music tab, the notification and the car show for a moment:
	 * its made-up address ("http://youtube.com/end") used to be the title there. It shows the video
	 * that just ended instead -- its title, channel and picture -- until the next one plays.
	 */
	private class Placeholder extends YoutubeItem {
		Placeholder(String id, String url) {
			super(id, mediaRoot, GenericFileSystem.getInstance().create(url));
		}

		@NonNull
		@Override
		public String getName() {
			Current c = lastCurrent;
			return (c != null) ? c.getName() : web.getContext().getString(me.aap.fermata.R.string.youtube);
		}

		@NonNull
		@Override
		protected FutureSupplier<MediaMetadataCompat> loadMeta() {
			// Only what is known already: the session waits for this before a skip goes on.
			Current c = lastCurrent;
			if (c != null) {
				FutureSupplier<MediaMetadataCompat> m = c.getMediaData();
				if (m.isDone() && !m.isFailed()) return m;
			}
			MediaMetadataCompat.Builder b = new MediaMetadataCompat.Builder();
			b.putString(MediaMetadataCompat.METADATA_KEY_TITLE, getName());
			return completed(b.build());
		}
	}

	private final class Current extends YoutubeItem {
		@Nullable
		private final String title;
		@Nullable
		private final String author;
		@Nullable
		private final String videoId;

		public Current(String url, @Nullable String title, @Nullable String author,
									 @Nullable String videoId) {
			super(CURRENT_ID, mediaRoot, GenericFileSystem.getInstance().create(url));
			this.title = title;
			this.author = author;
			this.videoId = videoId;
		}

		/** This very video, with everything the session shows about it known already (its length too). */
		boolean isSame(String url, @Nullable String title, @Nullable String author, String videoId) {
			if (!videoId.equals(this.videoId) || (title == null) || !title.equals(this.title) || !Objects.equals(author, this.author) ||
					!getResource().getRid().toString().equals(GenericFileSystem.getInstance().create(url).getRid().toString())) return false;
			FutureSupplier<MediaMetadataCompat> md = getMediaData();
			if (!md.isDone() || md.isFailed()) return false;
			MediaMetadataCompat m = md.peek();
			return (m != null) && (m.getLong(MediaMetadata.METADATA_KEY_DURATION) > 0);
		}

		/**
		 * Resumed as the Favorites/Playlist/Music queue entry it was started from, if that's what's
		 * playing (so a Music tab track comes back as music), else as the bare video.
		 */
		@Nullable
		@Override
		public String getResumeId() {
			if ((videoId == null) || videoId.isEmpty()) return null;
			PlayableItem q = web.getAddon().getQueueItem();
			if ((q != null) && videoId.equals(YoutubeVideoItem.extractYoutubeVideoId(q))) {
				String id = q.getResumeId();
				if (id != null) return id;
			}
			return YoutubeVideoItem.ID_PREFIX + videoId;
		}

		// The resource this item is built around is the <video> element's own currentSrc -- an opaque
		// blob:/googlevideo URL, which is what the inherited getName() would otherwise hand to
		// anything asking this item what it is.
		@NonNull
		@Override
		public String getName() {
			return (title != null) ? MusicTrackItem.titleWithoutArtist(title, author) : super.getName();
		}

		@NonNull
		@Override
		protected FutureSupplier<MediaMetadataCompat> loadMeta() {
			// Prefer the title the player itself reported alongside the "playing" event this item was
			// created from -- see YoutubeMediaEngine#playing(). Only fall back to reading the document
			// when the player didn't have one: document.title lags SPA navigation between videos, so it
			// reports the PREVIOUS video here, and carries YouTube's own " - YouTube" suffix.
			//
			// Deliberately no network call of any kind, including for artwork below: this Future is
			// also what PlayableItem#getDuration() resolves through, which FermataServiceUiBinder
			// awaits before it will show the seek bar/time labels for a newly playing item at all.
			// Chaining a thumbnail *fetch* into this same Future (an earlier version of this feature)
			// delayed both of those by however long a slow/failing image load took; resolving one
			// asynchronously afterward and merging it into the session's live metadata (the version
			// after that) raced MediaSessionCallback's own metadata write for this same item -- whichever
			// of the two finished last silently won, so the real thumbnail was as likely to be clobbered
			// by the placeholder default image as to replace it. Just the URI, put synchronously here
			// with no lookup at all, threads the needle: MediaSessionCallback#buildMetadata() (the one
			// and only writer of this item's session metadata) already resolves ALBUM_ART_URI into a
			// bitmap asynchronously on its own -- for every item in the app, not just YouTube's -- as a
			// later step of that SAME write, never a second one, so there's nothing left to race.
			//
			// maxresdefault.jpg rather than hqdefault.jpg: the latter is a fixed 4:3 canvas with the
			// real 16:9 frame letterboxed inside it, which is exactly what showed up as black bars
			// above/below the artwork once it reached a full-bleed surface like the notification's own
			// background. maxresdefault.jpg is the true source-resolution 16:9 frame, but doesn't exist
			// for a video that was never available above 720p -- a miss on it, on this single-URI
			// pipeline with no fallback of its own, falls all the way to the generic icon rather than
			// to hqdefault. Trading a small chance of that (an older/lower-quality video) for a real,
			// unletterboxed thumbnail everywhere else.
			FutureSupplier<String> getTitle = (title != null) ? completed(title) : web.getVideoTitle();
			return web.getDuration().then(dur -> getTitle.map(t -> {
				// Kept for if this video is added to Favorites/a Playlist while (or after) playing.
				if (videoId != null) web.getAddon().setLiveVideoInfo(videoId, author, dur);
				MediaMetadataCompat.Builder b = new MediaMetadataCompat.Builder();
				// Without the channel in front: it's the artist line right under it.
				b.putString(MediaMetadataCompat.METADATA_KEY_TITLE,
						MusicTrackItem.titleWithoutArtist(t, author));
				if (author != null) b.putString(MediaMetadataCompat.METADATA_KEY_ARTIST, author);
				b.putLong(MediaMetadata.METADATA_KEY_DURATION, dur);
				if ((videoId != null) && !videoId.isEmpty()) {
					b.putString(MediaMetadataCompat.METADATA_KEY_ALBUM_ART_URI,
							YoutubeVideoItem.thumbnailUrl(videoId, true));
				}
				return b.build();
			}));
		}

		@NonNull
		@Override
		public FutureSupplier<PlayableItem> getPrevPlayable() {
			return queueAwarePrevPlayable();
		}

		@NonNull
		@Override
		public FutureSupplier<PlayableItem> getNextPlayable() {
			return queueAwareNextPlayable();
		}
	}

	/**
	 * When the currently loaded video was selected from a Favorites/Playlist list (see {@link
	 * YoutubeAddon#getQueueItem()}), resolves the previous item in that list -- honoring its
	 * shuffle/repeat prefs via {@link PlayableItem#getPrevPlayable()}'s normal sibling-based logic --
	 * instead of {@link #prev}, whose {@link #prepare} handling just asks the page for its own
	 * page-internal previous video. Falls back to {@link #prev} when there's no queue context (plain
	 * YouTube browsing) or the list has no previous item, clearing the queue item in the latter case
	 * -- see {@link #acceptQueueResolved}.
	 */
	@NonNull
	private FutureSupplier<PlayableItem> queueAwarePrevPlayable() {
		PlayableItem q = web.getAddon().getQueueItem();
		Log.d("queueAwarePrevPlayable(): queueItem=", q, " parent=", (q != null) ? q.getParent() : null);
		if (q == null) return completed(prev);
		BrowsableItem container = q.getParent();
		return q.getPrevPlayable().map(pi -> {
			Log.d("queueAwarePrevPlayable(): resolved ", pi);
			return acceptQueueResolved(pi, container, prev);
		});
	}

	/** Next-direction counterpart of {@link #queueAwarePrevPlayable()} -- see there for details. */
	@NonNull
	private FutureSupplier<PlayableItem> queueAwareNextPlayable() {
		// The user's Up next queue always goes first -- before the Favorites/Playlist queue's own next
		// entry and before YouTube's page-internal next. Peeked, not taken: see prepare().
		UpNextItem upNext = upNextItem();
		if (upNext != null) return completed(upNext);
		PlayableItem q = web.getAddon().getQueueItem();
		Log.d("queueAwareNextPlayable(): queueItem=", q, " parent=", (q != null) ? q.getParent() : null);
		if (q == null) return completed(next);
		BrowsableItem container = q.getParent();
		return q.getNextPlayable().map(pi -> {
			Log.d("queueAwareNextPlayable(): resolved ", pi);
			return acceptQueueResolved(pi, container, next);
		});
	}

	@Nullable
	private UpNextItem upNextItem() {
		String id = web.getAddon().peekUpNext();
		if ((id == null) || !(mediaRoot.getLib() instanceof DefaultMediaLib lib)) return null;
		return new UpNextItem(id, web.getAddon().getRootItem(lib));
	}

	/**
	 * An entry of the user's Up next queue (see {@link YoutubeAddon#getUpNext()}) -- a plain video
	 * item, only marked so {@link #prepare} can tell it apart from a Favorites/Playlist sibling.
	 */
	private static final class UpNextItem extends YoutubeVideoItem {
		UpNextItem(String videoId, @NonNull BrowsableItem parent) {
			super(videoId, parent);
		}
	}

	/**
	 * Whether a YouTube video is what the app is currently playing through this engine -- i.e.
	 * whether a queued video will ever be reached by "next", or should just start now instead.
	 */
	boolean isActive() {
		return (cb.getEngine() == this) && (current != null);
	}

	/**
	 * Plays {@code videoId} right away, as if the user had tapped it on the page: it leaves any
	 * Favorites/Playlist queue (the Up next queue stays). Used by the search panel.
	 */
	void playNow(String videoId) {
		DiagnosticLog.log(LogCat.YT, "play now", "id=" + videoId);
		yielded = false;
		YoutubeAddon addon = web.getAddon();
		MusicPlayer.setYoutubeAudioMode(false);
		addon.setQueueItem(null);
		addon.setRepeatOneEnabled(false);
		addon.removeUpNext(videoId);
		clearUserPick();
		queueTransitionPending = false;
		addon.setPendingVideoId(videoId);
		pendingCorrections = 0;
		transitioning();
		web.afterAudioFadeOut(() -> web.loadVideo(videoId));
	}

	/**
	 * "Play next in queue"/"Add to queue" picked in YouTube's own menu -- see YoutubeWebView#
	 * interceptQueueMenu(). Goes into the app's queue (the Music tab's while playing as music, else
	 * Up next) exactly like the app's own Play next/Add to Up next, instead of YouTube's page-only
	 * queue, which the app never saw: it played next, but never showed in the Music tab's queue.
	 */
	void videoQueueRequested(String data) {
		String[] parts = data.split("\\|", 3);
		if ((parts.length < 2) || parts[1].isEmpty()) return;
		String title = (parts.length > 2) ? Uri.decode(parts[2]).trim() : "";
		YoutubeFragment.onVideoQueueRequested(web, parts[1], title.isEmpty() ? null : title,
				"next".equals(parts[0]));
	}

	/** The user long-pressed a video on the page -- see {@link YoutubeWebView}'s injected menu hook. */
	void videoLongPressed(String data) {
		String[] parts = data.split("\\|", 2);
		String id = parts[0];
		if (id.isEmpty()) return;
		String title = (parts.length > 1) ? Uri.decode(parts[1]).trim() : "";
		YoutubeFragment.onVideoLongPressed(web, id, title.isEmpty() ? null : title);
	}

	/**
	 * {@link MediaLib.Item#getPlayable}'s generic sibling logic -- what {@link
	 * #queueAwarePrevPlayable()}/{@link #queueAwareNextPlayable()} above resolve the queue item's
	 * neighbor through -- is written for local media libraries, where running off the end of one
	 * folder/playlist is meant to spill into the next one over (see its own {@code
	 * parent.getPlayable(next)} recursive fallback). Applied to a Favorites/Playlist queue here, that
	 * spillover is wrong: it can walk straight out of the current list into a sibling Favorites entry
	 * or an entirely different Playlist and hand back the first video of THAT, which is a YouTube
	 * video too -- so the existing "is this even a YouTube item" check alone happily accepted it,
	 * producing exactly the "next/prev jumps to a random unrelated video" symptom. A resolved sibling
	 * only counts as a real continuation of the current queue when it's still parented by {@code
	 * container} -- the queue item's own container -- same as {@code idx} staying within {@code
	 * children} in the generic logic before it would have bubbled up. Anything else (no next item at
	 * all, a non-YouTube neighbor, or a spillover into a different container) means this queue has
	 * nothing left to say about what plays next: falls back to {@code fallback} ({@link #prev}/{@link
	 * #next}, i.e. page-internal navigation) AND clears the queue item, so YouTube's own subsequent
	 * page-driven navigation (or ordinary manual browsing) is no longer mistaken for still being
	 * inside this queue -- see {@link #playing}'s "unexpected transition" handling, which otherwise
	 * kept reacting to every further page navigation as if this exhausted queue were still active.
	 */
	@NonNull
	private PlayableItem acceptQueueResolved(@Nullable PlayableItem pi, @Nullable BrowsableItem container,
																						@NonNull PlayableItem fallback) {
		if ((pi != null) && Objects.equals(pi.getParent(), container)) {
			if (YoutubeVideoItem.extractYoutubeVideoId(pi) != null) return pi;
			// The Music tab's queue can mix in local songs: another engine plays that one, so this
			// page has to go quiet (this engine's close() is deliberately inert).
			if (container instanceof MusicQueue) {
				web.pause();
				return pi;
			}
		}
		web.getAddon().setQueueItem(null);
		return fallback;
	}
}
