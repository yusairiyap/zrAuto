package me.aap.fermata.media.service;

import static android.media.AudioManager.ACTION_AUDIO_BECOMING_NOISY;
import static android.media.AudioManager.AUDIOFOCUS_GAIN;
import static android.media.AudioManager.AUDIOFOCUS_LOSS_TRANSIENT;
import static android.media.AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK;
import static android.support.v4.media.MediaMetadataCompat.METADATA_KEY_ALBUM_ART;
import static android.support.v4.media.MediaMetadataCompat.METADATA_KEY_ALBUM_ART_URI;
import static android.support.v4.media.MediaMetadataCompat.METADATA_KEY_ARTIST;
import static android.support.v4.media.MediaMetadataCompat.METADATA_KEY_ALBUM;
import static android.support.v4.media.MediaMetadataCompat.METADATA_KEY_DISPLAY_SUBTITLE;
import static android.support.v4.media.MediaMetadataCompat.METADATA_KEY_DISPLAY_TITLE;
import static android.support.v4.media.MediaMetadataCompat.METADATA_KEY_DURATION;
import static android.support.v4.media.session.PlaybackStateCompat.ACTION_FAST_FORWARD;
import static android.support.v4.media.session.PlaybackStateCompat.ACTION_PAUSE;
import static android.support.v4.media.session.PlaybackStateCompat.ACTION_PLAY;
import static android.support.v4.media.session.PlaybackStateCompat.ACTION_PLAY_FROM_MEDIA_ID;
import static android.support.v4.media.session.PlaybackStateCompat.ACTION_PLAY_FROM_SEARCH;
import static android.support.v4.media.session.PlaybackStateCompat.ACTION_PLAY_FROM_URI;
import static android.support.v4.media.session.PlaybackStateCompat.ACTION_PLAY_PAUSE;
import static android.support.v4.media.session.PlaybackStateCompat.ACTION_REWIND;
import static android.support.v4.media.session.PlaybackStateCompat.ACTION_SEEK_TO;
import static android.support.v4.media.session.PlaybackStateCompat.ACTION_SET_REPEAT_MODE;
import static android.support.v4.media.session.PlaybackStateCompat.ACTION_SET_SHUFFLE_MODE;
import static android.support.v4.media.session.PlaybackStateCompat.ACTION_SKIP_TO_NEXT;
import static android.support.v4.media.session.PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS;
import static android.support.v4.media.session.PlaybackStateCompat.ACTION_SKIP_TO_QUEUE_ITEM;
import static android.support.v4.media.session.PlaybackStateCompat.ACTION_STOP;
import static android.support.v4.media.session.PlaybackStateCompat.REPEAT_MODE_ALL;
import static android.support.v4.media.session.PlaybackStateCompat.REPEAT_MODE_GROUP;
import static android.support.v4.media.session.PlaybackStateCompat.REPEAT_MODE_NONE;
import static android.support.v4.media.session.PlaybackStateCompat.REPEAT_MODE_ONE;
import static android.support.v4.media.session.PlaybackStateCompat.SHUFFLE_MODE_ALL;
import static android.support.v4.media.session.PlaybackStateCompat.SHUFFLE_MODE_NONE;
import static android.support.v4.media.session.PlaybackStateCompat.STATE_BUFFERING;
import static android.support.v4.media.session.PlaybackStateCompat.STATE_CONNECTING;
import static android.support.v4.media.session.PlaybackStateCompat.STATE_ERROR;
import static android.support.v4.media.session.PlaybackStateCompat.STATE_FAST_FORWARDING;
import static android.support.v4.media.session.PlaybackStateCompat.STATE_NONE;
import static android.support.v4.media.session.PlaybackStateCompat.STATE_PAUSED;
import static android.support.v4.media.session.PlaybackStateCompat.STATE_PLAYING;
import static android.support.v4.media.session.PlaybackStateCompat.STATE_REWINDING;
import static android.support.v4.media.session.PlaybackStateCompat.STATE_SKIPPING_TO_NEXT;
import static android.support.v4.media.session.PlaybackStateCompat.STATE_SKIPPING_TO_PREVIOUS;
import static android.support.v4.media.session.PlaybackStateCompat.STATE_STOPPED;
import static me.aap.fermata.action.KeyEventHandler.handleKeyEvent;
import static me.aap.fermata.media.engine.MediaEngine.NO_SUBTITLES;
import static me.aap.fermata.media.pref.MediaPrefs.AE_ENABLED;
import static me.aap.fermata.media.pref.MediaPrefs.BASS_ENABLED;
import static me.aap.fermata.media.pref.MediaPrefs.BASS_STRENGTH;
import static me.aap.fermata.media.pref.MediaPrefs.EQ_BANDS;
import static me.aap.fermata.media.pref.MediaPrefs.EQ_ENABLED;
import static me.aap.fermata.media.pref.MediaPrefs.EQ_PRESET;
import static me.aap.fermata.media.pref.MediaPrefs.EQ_USER_PRESETS;
import static me.aap.fermata.media.pref.MediaPrefs.REVERB_ENABLED;
import static me.aap.fermata.media.pref.MediaPrefs.REVERB_STRENGTH;
import static me.aap.fermata.media.pref.MediaPrefs.VIRT_ENABLED;
import static me.aap.fermata.media.pref.MediaPrefs.VIRT_MODE;
import static me.aap.fermata.media.pref.MediaPrefs.VIRT_STRENGTH;
import static me.aap.fermata.media.pref.MediaPrefs.VOL_BOOST_ENABLED;
import static me.aap.fermata.media.pref.MediaPrefs.VOL_BOOST_STRENGTH;
import static me.aap.fermata.media.pref.MediaPrefs.getUserPresetBands;
import static me.aap.fermata.media.pref.PlaybackControlPrefs.getTimeMillis;
import static me.aap.utils.async.Completed.completed;
import static me.aap.utils.async.Completed.completedNull;
import static me.aap.utils.async.Completed.completedVoid;
import static me.aap.utils.function.ResultConsumer.Cancel.isCancellation;
import static me.aap.utils.function.CheckedRunnable.runWithRetry;
import static me.aap.utils.misc.Assert.assertNotNull;
import static me.aap.utils.misc.MiscUtils.ifNotNull;

import android.annotation.SuppressLint;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.media.AudioManager;
import android.media.audiofx.BassBoost;
import android.media.audiofx.Equalizer;
import android.media.audiofx.LoudnessEnhancer;
import android.media.audiofx.PresetReverb;
import android.media.audiofx.Virtualizer;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.SystemClock;
import android.support.v4.media.MediaDescriptionCompat;
import android.support.v4.media.MediaMetadataCompat;
import android.support.v4.media.session.MediaSessionCompat;
import android.support.v4.media.session.MediaSessionCompat.QueueItem;
import android.support.v4.media.session.PlaybackStateCompat;
import android.text.TextUtils;
import android.view.KeyEvent;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.media.AudioAttributesCompat;
import androidx.media.AudioFocusRequestCompat;
import androidx.media.AudioManagerCompat;

import java.io.Closeable;
import java.util.Collection;
import java.util.Iterator;
import java.util.LinkedList;
import java.util.List;
import java.util.PriorityQueue;
import java.util.Queue;

import me.aap.fermata.BuildConfig;
import me.aap.fermata.FermataApplication;
import me.aap.fermata.R;
import me.aap.fermata.action.Action;
import me.aap.fermata.action.Key;
import me.aap.fermata.action.KeyTester;
import me.aap.fermata.addon.music.MusicPlayer;
import me.aap.fermata.addon.music.MusicTrackItem;
import me.aap.fermata.discover.DiscoverPrefs;
import me.aap.fermata.media.engine.AudioEffects;
import me.aap.fermata.media.engine.EffectsPrefs;
import me.aap.fermata.media.engine.BufferingIndicator;
import me.aap.fermata.media.engine.MediaEngine;
import me.aap.fermata.media.engine.MediaEngineManager;
import me.aap.fermata.media.engine.MediaEngineProvider;
import me.aap.fermata.media.engine.SubtitleStreamInfo;
import me.aap.fermata.media.engine.loudness.Loudness;
import me.aap.fermata.media.lib.MediaLib;
import me.aap.fermata.media.lib.MediaLib.BrowsableItem;
import me.aap.fermata.media.lib.MediaLib.Favorites;
import me.aap.fermata.media.lib.MediaLib.Item;
import me.aap.fermata.media.lib.MediaLib.PlayableItem;
import me.aap.fermata.media.lib.MediaLib.StreamItem;
import me.aap.fermata.media.pref.BrowsableItemPrefs;
import me.aap.fermata.media.pref.MediaLibPrefs;
import me.aap.fermata.media.pref.MediaPrefs;
import me.aap.fermata.media.pref.PlayableItemPrefs;
import me.aap.fermata.media.pref.PlaybackControlPrefs;
import me.aap.fermata.media.sub.SubGrid;
import me.aap.fermata.media.sub.Subtitles;
import me.aap.fermata.ui.view.VideoView;
import me.aap.fermata.util.DiagnosticLog;
import me.aap.fermata.util.LogCat;
import me.aap.fermata.util.PlayLog;
import me.aap.fermata.util.PlaybackCalm;
import me.aap.fermata.ytdl.YtDownloads;
import me.aap.fermata.ytdl.YtOffline;
import me.aap.utils.app.App;
import me.aap.utils.async.FutureSupplier;
import me.aap.utils.collection.CollectionUtils;
import me.aap.utils.event.EventBroadcaster;
import me.aap.utils.function.BiConsumer;
import me.aap.utils.function.Consumer;
import me.aap.utils.holder.Holder;
import me.aap.utils.log.Log;
import me.aap.utils.net.NetServer;
import me.aap.utils.pref.PreferenceStore;
import me.aap.utils.ui.UiUtils;
import me.aap.utils.ui.activity.ActivityDelegate;

/**
 * @author Andrey Pavlenko
 */
public class MediaSessionCallback extends MediaSessionCompat.Callback
		implements MediaSessionCallbackAssistant, MediaEngine.Listener,
		AudioManager.OnAudioFocusChangeListener, EventBroadcaster<MediaSessionCallback.Listener>,
		BiConsumer<SubGrid.Position, Subtitles.Text>, Closeable {
	public static final String EXTRA_POS = "me.aap.fermata.extra.pos";
	private static final String CUSTOM_ACTION_RW = "me.aap.fermata.action.rewind";
	private static final String CUSTOM_ACTION_FF = "me.aap.fermata.action.fastForward";
	private static final String CUSTOM_ACTION_REPEAT_ENABLE = "me.aap.fermata.action.repeat.enable";
	private static final String CUSTOM_ACTION_REPEAT_DISABLE =
			"me.aap.fermata.action.repeat" + ".disable";
	private static final String CUSTOM_ACTION_SHUFFLE_ENABLE =
			"me.aap.fermata.action.shuffle" + ".enable";
	private static final String CUSTOM_ACTION_SHUFFLE_DISABLE =
			"me.aap.fermata.action.shuffle.disable";
	private static final String CUSTOM_ACTION_RADIO = "me.aap.fermata.action.radio";
	private static final String CUSTOM_ACTION_PLAYLIST = "me.aap.fermata.action.playlist.add";
	private static final String CUSTOM_ACTION_TIMER = "me.aap.fermata.action.timer";
	private static final String CUSTOM_ACTION_SPEED = "me.aap.fermata.action.speed";
	private static final int[] TIMER_STEPS = {15, 30, 45, 60};
	private static final float[] SPEED_STEPS = {1f, 1.25f, 1.5f, 2f, 0.75f};
	private static final long CAR_MESSAGE_MS = 4000;
	/** When a length not known at the start of a song is asked for again: an advert before it can take a minute. */
	private static final long[] LENGTH_AGAIN_MS = {400, 1000, 2000, 4000, 8000, 15000, 30000, 60000};
	private static final String CUSTOM_ACTION_FAVORITES_ADD = "me.aap.fermata.action.favorites.add";
	private static final String CUSTOM_ACTION_FAVORITES_REMOVE =
			"me.aap.fermata.action.favorites.remove";
	private static final long SUPPORTED_ACTIONS =
			ACTION_PLAY | ACTION_STOP | ACTION_PAUSE | ACTION_PLAY_PAUSE | ACTION_PLAY_FROM_MEDIA_ID |
					ACTION_PLAY_FROM_SEARCH | ACTION_PLAY_FROM_URI | ACTION_SKIP_TO_PREVIOUS |
					ACTION_SKIP_TO_NEXT | ACTION_SKIP_TO_QUEUE_ITEM | ACTION_REWIND | ACTION_FAST_FORWARD |
					ACTION_SEEK_TO | ACTION_SET_REPEAT_MODE | ACTION_SET_SHUFFLE_MODE;
	private final Collection<ListenerRef<MediaSessionCallback.Listener>> listeners =
			new LinkedList<>();
	private final MediaLib lib;
	private final FermataMediaService service;
	private final MediaSessionCompat session;
	private final PlaybackControlPrefs playbackControlPrefs;
	private final Handler handler;
	private final AudioManager audioManager;
	private final AudioFocusRequestCompat audioFocusReq;
	private final PlaybackStateCompat.CustomAction customRewind;
	private final PlaybackStateCompat.CustomAction customRadio;
	private final PlaybackStateCompat.CustomAction customFastForward;
	private final PlaybackStateCompat.CustomAction customRepeatEnable;
	private final PlaybackStateCompat.CustomAction customRepeatDisable;
	private final PlaybackStateCompat.CustomAction customShuffleEnable;
	private final PlaybackStateCompat.CustomAction customShuffleDisable;
	private final PlaybackStateCompat.CustomAction customFavoritesAdd;
	private final PlaybackStateCompat.CustomAction customFavoritesRemove;
	private final BroadcastReceiver onNoisy;
	private MediaEngine engine;
	private boolean playOnPrepared;
	/** A controller's command is running as a key binding: see interceptTransport(). */
	private boolean routingTransport;
	private boolean playOnAudioFocus;
	/** Paused only for as long as another app has the sound, see {@link #isAwaitingFocus}. */
	private boolean awaitingFocus;
	private boolean isMuted;
	private boolean tryAnotherEngine;
	@NonNull
	private PlaybackStateCompat currentState;
	private Queue<Prioritized<VideoView>> videoView;
	private Queue<Prioritized<MediaSessionCallbackAssistant>> assistants;
	private FutureSupplier<?> playerTask = completedVoid();
	// The playing item's own metadata (no subtitle text in it), and the item it is for.
	private MediaMetadataCompat metadata;
	private PlayableItem metadataItem;
	// What was last played, restored by prepare() as a paused, not yet loaded item -- see there.
	// Only meaningful while there is no engine: the first engine to be created takes over.
	@Nullable
	private PlayableItem resumeItem;
	private long resumePos;

	public MediaSessionCallback(FermataMediaService service, MediaSessionCompat session,
															MediaLib lib,
															PlaybackControlPrefs playbackControlPrefs, Handler handler) {
		this.lib = lib;
		this.service = service;
		this.session = session;
		this.playbackControlPrefs = playbackControlPrefs;
		this.handler = handler;
		Context ctx = lib.getContext();

		customRewind = new PlaybackStateCompat.CustomAction.Builder(CUSTOM_ACTION_RW,
				ctx.getString(R.string.rewind), R.drawable.rw).build();
		customFastForward = new PlaybackStateCompat.CustomAction.Builder(CUSTOM_ACTION_FF,
				ctx.getString(R.string.fast_forward), R.drawable.ff).build();
		customRepeatEnable = new PlaybackStateCompat.CustomAction.Builder(CUSTOM_ACTION_REPEAT_ENABLE,
				ctx.getString(R.string.repeat), R.drawable.car_repeat).build();
		customRepeatDisable =
				new PlaybackStateCompat.CustomAction.Builder(CUSTOM_ACTION_REPEAT_DISABLE,
						ctx.getString(R.string.repeat_disable), R.drawable.car_repeat_on).build();
		customShuffleEnable =
				new PlaybackStateCompat.CustomAction.Builder(CUSTOM_ACTION_SHUFFLE_ENABLE,
						ctx.getString(R.string.shuffle), R.drawable.car_shuffle).build();
		customShuffleDisable =
				new PlaybackStateCompat.CustomAction.Builder(CUSTOM_ACTION_SHUFFLE_DISABLE,
						ctx.getString(R.string.shuffle_disable), R.drawable.car_shuffle_on).build();
		me.aap.fermata.media.lib.ItemContainer.addContentListener(favoritesListener);
		customFavoritesAdd = new PlaybackStateCompat.CustomAction.Builder(CUSTOM_ACTION_FAVORITES_ADD,
				ctx.getString(R.string.favorites_add), R.drawable.favorite).build();
		customFavoritesRemove =
				new PlaybackStateCompat.CustomAction.Builder(CUSTOM_ACTION_FAVORITES_REMOVE,
						ctx.getString(R.string.favorites_remove), R.drawable.favorite_filled).build();

		customRadio = new PlaybackStateCompat.CustomAction.Builder(CUSTOM_ACTION_RADIO, ctx.getString(R.string.radio_start),
				R.drawable.radio).build();

		currentState = new PlaybackStateCompat.Builder().setActions(SUPPORTED_ACTIONS).build();
		setPlaybackState(currentState);
		session.setActive(true);

		audioManager = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);

		if (audioManager != null) {
			AudioAttributesCompat focusAttrs =
					new AudioAttributesCompat.Builder().setUsage(AudioAttributesCompat.USAGE_MEDIA)
							.setContentType(AudioAttributesCompat.CONTENT_TYPE_MUSIC).build();
			audioFocusReq = new AudioFocusRequestCompat.Builder(
					AudioManagerCompat.AUDIOFOCUS_GAIN).setAudioAttributes(focusAttrs)
					.setWillPauseWhenDucked(false).setOnAudioFocusChangeListener(this).build();
		} else {
			audioFocusReq = null;
		}

		onNoisy = new BroadcastReceiver() {
			@Override
			public void onReceive(Context context, Intent intent) {
				if (ACTION_AUDIO_BECOMING_NOISY.equals(intent.getAction())) {
					Log.i("Received ACTION_AUDIO_BECOMING_NOISY event");
					DiagnosticLog.log(LogCat.FOCUS, "audio output changed, pausing", "playing=" + isPlaying());
					onPause();
					MediaEngine eng = getEngine();
					if (eng != null) eng.soundOutputChanged();
				}
			}
		};
		ctx.registerReceiver(onNoisy, new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY));
	}

	public Context getContext() {
		var ctx = getMediaLib().getContext();
		if (BuildConfig.AUTO) {
			var f = ActivityDelegate.getContextToDelegate();
			if (f != null) {
				var d = f.apply(ctx);
				if (d != null) ctx = d.getContext();
			}
		}
		return ctx;
	}

	public MediaLib getMediaLib() {
		return lib;
	}

	public MediaEngineManager getEngineManager() {
		return lib.getMediaEngineManager();
	}

	@Nullable
	public MediaEngine getEngine() {
		return engine;
	}

	/**
	 * Another engine takes over and goes on playing at once (the YouTube player once its video plays):
	 * the one before is stopped and closed, but the session is not taken through STOPPED on the way.
	 * It used to be (a full onStop()), which for a moment deactivated the session and dropped the
	 * notification and the playback wake lock, only to put them back a few milliseconds later.
	 */
	public void setEngine(MediaEngine engine) {
		if (this.engine == engine) return;
		playerTask.cancel();
		MediaEngine old = this.engine;
		this.engine = engine;
		if (old == null) return;
		PlayableItem i = old.getSource();
		if ((i != null) && !i.isExternal()) {
			Long pos = old.getPosition().peek();
			if (pos != null) setLastPlayed(i, pos);
		}
		old.stop();
		old.releaseAudioFocus(audioManager, audioFocusReq);
		old.close();
	}

	@Nullable
	public PlayableItem getCurrentItem() {
		MediaEngine eng = getEngine();
		return (eng == null) ? null : eng.getSource();
	}

	/**
	 * {@code state} with Next / Previous among its actions only where they lead somewhere (see
	 * {@link #isAtListEdge}): Android Auto and the system media controls dim or hide them then. States
	 * are often built from the one before, so both are put back first and only then left out.
	 */
	private PlaybackStateCompat withSkipActions(PlaybackStateCompat state) {
		long actions = state.getActions();
		if (actions == 0) return state;
		long want = actions | ACTION_SKIP_TO_PREVIOUS | ACTION_SKIP_TO_NEXT;
		if (!isPreviousAvailable()) want &= ~ACTION_SKIP_TO_PREVIOUS;
		if (isAtListEnd()) want &= ~ACTION_SKIP_TO_NEXT;
		return (want == actions) ? state : new PlaybackStateCompat.Builder(state).setActions(want).build();
	}

	/** Whether Previous has nowhere to go, see {@link #isAtListEdge}. */
	public boolean isAtListStart() {
		return isAtListEdge(false);
	}

	/** Whether the Previous button does anything: there is a track before this one, or it starts this one over. */
	public boolean isPreviousAvailable() {
		return !isAtListStart() || isRestartable();
	}

	/** Whether Next has nowhere to go, see {@link #isAtListEdge}. */
	public boolean isAtListEnd() {
		return isAtListEdge(true);
	}

	/**
	 * Whether what plays is the last ({@code last}) or first song of the Music queue (in its play
	 * order), a playlist or Favorites, with Repeat off (and, for a playlist or Favorites, Shuffle off,
	 * where there is no fixed order): Next / Previous have nowhere to go. They are then dimmed in the
	 * UI, left out of the session's actions (Android Auto, the system media controls) and ignored
	 * from media buttons, rather than fading the song out and back in. Reads only, never moves a
	 * shuffle. For YouTube it is the queue item the page plays; a video on its own has YouTube's own.
	 */
	private boolean isAtListEdge(boolean last) {
		MediaEngine eng = getEngine();
		if (eng == null) return false;
		PlayableItem cur = (eng.getId() == MediaPrefs.MEDIA_ENG_YT) ? eng.getQueueItem() : eng.getSource();
		if (cur == null) return false;
		BrowsableItem parent = cur.getParent();
		if (parent == null) return false;
		BrowsableItemPrefs p = parent.getPrefs();
		if (p.getRepeatPref()) return false;
		if (parent instanceof me.aap.fermata.addon.music.MusicQueue q) {
			int idx = q.indexInPlayOrder(cur);
			return (idx != -1) && (idx == (last ? q.size() - 1 : 0));
		}
		if (!(parent instanceof Favorites) && !(parent instanceof MediaLib.Playlist)) return false;
		if (p.getShufflePref()) return false;
		List<Item> children = parent.<Item>getChildren().peek();
		if ((children == null) || children.isEmpty()) return false;
		return children.get(last ? children.size() - 1 : 0).equals(cur);
	}

	/** What was restored paused at the start (the last played item), not played yet; else null. */
	@Nullable
	public PlayableItem getResumeItem() {
		return (getEngine() == null) ? resumeItem : null;
	}

	/** Where {@link #getResumeItem()} was left off. */
	public long getResumePosition() {
		return resumePos;
	}

	public MediaSessionCompat getSession() {
		return session;
	}

	@NonNull
	public PlaybackControlPrefs getPlaybackControlPrefs() {
		return playbackControlPrefs;
	}

	@Override
	public Collection<ListenerRef<Listener>> getBroadcastEventListeners() {
		return listeners;
	}

	public void addVideoView(VideoView view, int priority) {
		if (this.videoView == null) {
			videoView = new PriorityQueue<>(2);
		} else {
			for (Prioritized<VideoView> s : videoView) {
				if (s.obj != view) continue;
				// Already known, its surface made again (shown after being hidden without the destroy
				// being seen): the player is given it again all the same, or it keeps the dead one.
				MediaEngine eng = getEngine();
				PlayableItem i = (eng == null) ? null : eng.getSource();
				if ((i != null) && i.isVideo() && (getVideoView() == view)) eng.setVideoView(view);
				return;
			}
		}

		videoView.add(new Prioritized<>(view, priority));
		MediaEngine eng = getEngine();

		if (eng != null) {
			PlayableItem i = eng.getSource();
			if (i.isVideo()) eng.setVideoView(getVideoView());
		}
	}

	public void removeVideoView(VideoView view) {
		MediaEngine eng = getEngine();

		if (removeFromQueue(videoView, view)) {
			if (videoView.isEmpty()) {
				videoView = null;
				if (eng != null) eng.setVideoView(null);
			} else if (eng != null) {
				eng.setVideoView(getVideoView());
			}
		}
	}

	@Nullable
	public VideoView getVideoView() {
		if (videoView == null) return null;
		Prioritized<VideoView> w = videoView.peek();
		return (w == null) ? null : w.obj;
	}

	public void addAssistant(MediaSessionCallbackAssistant a, int priority) {
		if (assistants == null) assistants = new PriorityQueue<>(2);
		assistants.add(new Prioritized<>(a, priority));
	}

	/** Of several with the same priority (two of the phone's screens) {@code a} is the one asked from now on. */
	public void bringAssistantToFront(MediaSessionCallbackAssistant a) {
		if ((assistants == null) || (assistants.size() < 2) || (getAssistant() == a)) return;
		for (Prioritized<MediaSessionCallbackAssistant> p : assistants) {
			if (p.obj != a) continue;
			assistants.remove(p);
			assistants.add(new Prioritized<>(a, p.priority, --frontOrder));
			return;
		}
	}

	private int frontOrder;

	public void removeAssistant(MediaSessionCallbackAssistant a) {
		removeFromQueue(assistants, a);
	}

	@NonNull
	public Handler getHandler() {
		return handler;
	}

	@NonNull
	public MediaSessionCallbackAssistant getAssistant() {
		if (assistants == null) return this;
		Prioritized<MediaSessionCallbackAssistant> w = assistants.peek();
		return (w == null) ? this : w.obj;
	}

	public boolean hasCustomEngineProvider() {
		return getEngineManager().hasCustomEngineProvider();
	}

	public void setCustomEngineProvider(@NonNull MediaEngineProvider engineProvider) {
		getEngineManager().setCustomEngineProvider(engineProvider);
		if (getEngine() != null) {
			if (isPlaying()) onStop(true).onSuccess(v -> handler.post(this::play));
			else onStop(true);
		}
	}

	public void removeCustomEngineProvider(MediaEngineProvider engineProvider) {
		if (getEngineManager().removeCustomEngineProvider(engineProvider)) {
			if (isPlaying()) onStop(true).onSuccess(v -> handler.post(this::play));
			else onStop(true);
		}
	}

	@NonNull
	@Override
	public FutureSupplier<PlayableItem> getPrevPlayable(Item i) {
		MediaSessionCallbackAssistant a = getAssistant();
		return (a == this) ? MediaSessionCallbackAssistant.super.getPrevPlayable(i) :
				a.getPrevPlayable(i);
	}

	@NonNull
	@Override
	public FutureSupplier<PlayableItem> getNextPlayable(Item i) {
		MediaSessionCallbackAssistant a = getAssistant();
		return (a == this) ? MediaSessionCallbackAssistant.super.getNextPlayable(i) :
				a.getNextPlayable(i);
	}

	private static <T> boolean removeFromQueue(Queue<Prioritized<T>> q, T t) {
		if (q == null) return false;
		for (Iterator<Prioritized<T>> it = q.iterator(); it.hasNext(); ) {
			if (it.next().obj == t) {
				it.remove();
				return true;
			}
		}
		return false;
	}

	@Override
	public boolean onMediaButtonEvent(Intent mediaButtonEvent) {
		KeyEvent e = mediaButtonEvent.getParcelableExtra(Intent.EXTRA_KEY_EVENT);
		if (e == null) return super.onMediaButtonEvent(mediaButtonEvent);
		return handleKeyEvent(this, e, (i, ke) -> super.onMediaButtonEvent(mediaButtonEvent));
	}

	public void close() {
		// Timers still posted would otherwise fire into a closed session (the service is gone).
		if (playbackTimer != null) handler.removeCallbacks(playbackTimer);
		playbackTimer = null;
		if (timer != null) handler.removeCallbacks(timer);
		timer = null;
		onStop(true);
		session.setActive(false);
		lib.getContext().unregisterReceiver(onNoisy);
		removeBroadcastListeners();
		me.aap.fermata.media.lib.ItemContainer.removeContentListener(favoritesListener);
		metadata = null;
	}

	@Override
	public void onPrepare() {
		playerTask.cancel();
		playerTask = prepare();
	}

	/**
	 * Restores what was last played -- a library item, a YouTube video or a Music tab track -- at
	 * the position it was left at, paused: shown with its metadata (e.g. on the Android Auto media
	 * screen as soon as it connects), ready for play/pause and the steering wheel buttons, but not
	 * played. An audio file gets its engine prepared right away; a video or an external item (which
	 * plays in its own player) is loaded on play -- see {@link #resume()}.
	 */
	private FutureSupplier<Void> prepare() {
		int st = getPlaybackState().getState();

		if ((st != PlaybackState.STATE_NONE) && (st != PlaybackState.STATE_ERROR) &&
				(st != PlaybackState.STATE_STOPPED)) {
			return completedVoid();
		}
		if (getEngine() != null) return completedVoid();

		MediaLibPrefs prefs = lib.getPrefs();
		String extId = prefs.getResumeExtItemPref();
		FutureSupplier<PlayableItem> getLast;

		if (extId != null) {
			long extPos = prefs.getResumeExtPosPref();
			getLast = lib.getItem(extId).then(i -> {
				if (i instanceof PlayableItem pi) return completed(pi);
				// Gone (e.g. the track was removed from the Music queue): the library's last item.
				return lib.getLastPlayedItem();
			}).ifFail(err -> {
				Log.e(err, "Failed to resolve the item to resume: ", extId);
				return null;
			}).main();
			getLast = getLast.then(i -> {
				if ((i == null) || !i.isExternal()) return completed(i);
				if (getEngine() == null) setResumeState(i, extPos);
				return completedNull();
			});
		} else {
			getLast = lib.getLastPlayedItem();
		}

		return getLast.then(this::prepareItem).then(i -> {
			if (i == null) return completedVoid();
			if (getEngine() != null) return completedVoid();
			if (i.isVideo() || !i.isSeekable()) {
				setResumeState(i, i.isSeekable() ? lib.getLastPlayedPosition(i) : 0);
				return completedVoid();
			}

			engine = getEngineManager().createEngine(engine, i, this);
			Log.d("MediaEngine ", engine + " created for ", i);
			if (engine == null) return completedVoid();

			playOnPrepared = false;
			if (i.isVideo() && (videoView != null)) engine.setVideoView(getVideoView());
			tryAnotherEngine = true;
			ensureAudioEffectsBeforePrepare(engine, i);
			engine.prepare(i);
			return completedVoid();
		});
	}

	/** Shows {@code i} paused at {@code pos}, to be loaded and played by {@link #resume()}. */
	private void setResumeState(PlayableItem i, long pos) {
		resumeItem = i;
		resumePos = pos;
		DiagnosticLog.log(LogCat.RESUME, "restored paused", "item=" + i, "pos=" + (pos / 1000) + 's');
		setPlaybackState(createPlayingState(i, STATE_PAUSED, 0, pos, 1f));
		// Its title and cover, or Android Auto's card has only the app's name, "Tap to open" and dead buttons.
		i.getMediaData().main().then(md -> i.getMediaDescription().main().then(dsc -> {
			MediaMetadataCompat.Builder b = new MediaMetadataCompat.Builder(md);
			FutureSupplier<MediaMetadataCompat> full = buildMetadata(i, b, md, dsc);
			// The words do not wait for the cover, which may have to be fetched.
			if (!full.isDone()) publishResumed(b.build(), i);
			return full.main().then(m -> {
				publishResumed(m, i);
				return completedVoid();
			});
		})).onFailure(err -> DiagnosticLog.w(LogCat.RESUME, "nothing to show of the restored item", "item=" + i, err));
		nameResumed(i, pos);
	}

	/** A video whose title was never heard of shows as its id: asked for, once. */
	private void nameResumed(PlayableItem i, long pos) {
		String id = YtDownloads.videoIdOf(i);
		if ((id == null) || (i instanceof MusicTrackItem) || !id.equals(i.getName()) || !me.aap.fermata.util.NetworkState.isOnline()) return;
		App.get().getExecutor().submitTask(() -> me.aap.fermata.spotify.YoutubeSearch.lookUpById(id)).main().onSuccess(v -> {
			if ((v == null) || id.equals(v.title)) return;
			me.aap.fermata.addon.VideoTitleCache.fill(id, v.title, v.channel, -1);
			if ((resumeItem == i) && (getEngine() == null) && !id.equals(i.getName())) setResumeState(i, pos);
		});
	}

	private void publishResumed(MediaMetadataCompat md, PlayableItem i) {
		if ((resumeItem != i) || (getEngine() != null)) return;
		publishMetadata(md, i);
		// The notification is built from it.
		setPlaybackState(getPlaybackState());
	}

	// A car asked for the media screen in this run of the app.
	private boolean carConnected;
	// Something was heard since the start or the last stop: what is on the card is no longer just what was played last.
	private boolean played;

	/**
	 * A car's media screen connected: after a stop there is nothing on its card, so what was played last is offered again,
	 * paused, unless the user wants the card empty (DiscoverPrefs#CAR_LAST).
	 */
	void onCarConnected() {
		carConnected = true;
		if (!DiscoverPrefs.is(DiscoverPrefs.CAR_LAST)) {
			sendMetadata();
			return;
		}
		int st = getPlaybackState().getState();
		// (Before the first state the start's own prepare() is on its way.)
		if ((getEngine() == null) && ((st == STATE_STOPPED) || (st == STATE_ERROR))) onPrepare();
	}

	/** The setting was switched: the card follows at once. */
	void onCarLastChanged() {
		if (!carConnected) return;
		if (DiscoverPrefs.is(DiscoverPrefs.CAR_LAST)) onCarConnected();
		sendMetadata();
	}

	private void sendMetadata() {
		MediaMetadataCompat m = publishedMetadata;
		if (carConnected && !played && !DiscoverPrefs.is(DiscoverPrefs.CAR_LAST)) m = null;
		else if (m != null) m = forCar(m);
		sentMetadata = m;
		session.setMetadata(m);
	}

	@Nullable
	private MediaMetadataCompat sentMetadata;

	/** What the session, and so the car, has. */
	@Nullable
	MediaMetadataCompat getSentMetadata() {
		return sentMetadata;
	}


	/** Plays the item {@link #prepare()} restored, from where it was left off. */
	private FutureSupplier<Void> resume() {
		PlayableItem i = resumeItem;
		long pos = resumePos;
		resumeItem = null;
		if (i == null) return completedVoid();
		DiagnosticLog.log(LogCat.RESUME, "play", "item=" + i, "pos=" + (pos / 1000) + 's');

		if (!i.isExternal()) {
			return prepareItem(i).then(pi -> {
				if (pi != null) playPreparedItem(pi, pos);
				return completedVoid();
			});
		}

		// Plays in its own player (the YouTube tab, the Music tab), which lives in the UI.
		MediaSessionCallbackAssistant a = getAssistant();
		if ((a != this) && a.playExternal(i, pos)) return completedVoid();
		// A Music queue song plays without a window too: from its file, or directly.
		if (i instanceof MusicTrackItem t) {
			MusicPlayer.startWithoutWindow(this, t, pos);
			return completedVoid();
		}

		// So does any other YouTube video, as music.
		if (playWithoutWindow(i, pos)) return completedVoid();
		openAppToPlay(i, pos);
		return completedVoid();
	}

	/** No UI to play it in (e.g. only the car's own media screen is connected): keeps offering it. */
	private void openAppToPlay(PlayableItem i, long pos) {
		resumeItem = i;
		resumePos = pos;
		String msg = lib.getContext().getString(R.string.err_open_app_to_resume, i.getName());
		Log.w(msg);
		setPlaybackState(new PlaybackStateCompat.Builder(createPlayingState(i, STATE_PAUSED, 0, pos,
				1f)).setErrorMessage(PlaybackStateCompat.ERROR_CODE_APP_ERROR, msg).build());
	}

	// What playWithoutWindow() reads the list of.
	@Nullable
	private PlayableItem listAskedFor;

	/**
	 * A YouTube video (of Favorites, a playlist, a search) with only Android Auto's own media screen there: YouTube's page has no
	 * window to play in, and no player can do anything with the page's address (it "ended" after a moment, under the video's
	 * id). It plays as music from the Music tab's queue, with the list it is in behind it.
	 */
	private boolean playWithoutWindow(PlayableItem i, long pos) {
		if (!i.isExternal() || (i instanceof MusicTrackItem) || (YtDownloads.videoIdOf(i) == null) || (getAssistant() != this)) return false;
		if (!me.aap.fermata.discover.RadioPlayer.isAvailable()) {
			openAppToPlay(i, pos);
			return true;
		}
		BrowsableItem p = i.getParent();
		listAskedFor = i;
		FutureSupplier<List<PlayableItem>> list = (p instanceof me.aap.fermata.media.lib.ItemContainer) ? p.getPlayableChildren(false) :
				completed(java.util.Collections.singletonList(i));
		list.main().onCompletion((l, err) -> {
			if (listAskedFor != i) return;
			listAskedFor = null;
			int idx = (l == null) ? -1 : l.indexOf(i);
			DiagnosticLog.log(LogCat.TRANSPORT, "YouTube video without a window: as music", "item=" + i, "of=" + ((l == null) ? 0 : l.size()));
			if (idx == -1) MusicPlayer.playList(this, java.util.Collections.singletonList(i), 0, pos);
			else MusicPlayer.playList(this, l, idx, pos);
			// Nothing of it can be played without a connection.
			if ((getEngine() == null) && me.aap.fermata.util.NetworkState.isUnavailable(i) && (getPlaybackState().getState() != STATE_CONNECTING)) {
				showLookingUp();
				lookUpFailed(lib.getContext().getString(R.string.network_item_unavailable));
			}
		});
		return true;
	}

	/**
	 * Play/pause/next/... from Android Auto or a head unit (a controller of the session, not this
	 * app's own code): shown in the key tester and blocked while it's open, or, with
	 * {@link Key#BIND_TRANSPORT} on, run as the matching media key's click binding.
	 *
	 * @return true if the command was handled here and must not run as usual
	 */
	private boolean interceptTransport(KeyTester.Transport t) {
		if (routingTransport) return false;
		String pkg;
		try {
			var info = session.getCurrentControllerInfo();
			if (info == null) return false;
			pkg = info.getPackageName();
		} catch (Throwable ignore) {
			return false; // A direct call, not from a controller.
		}
		if (KeyTester.onTransport(t)) return true;
		if (((t == KeyTester.Transport.NEXT) || (t == KeyTester.Transport.PREV)) &&
				me.aap.fermata.action.CarNav.onTransport(t == KeyTester.Transport.NEXT)) {
			return true;
		}
		if (!Key.getPrefs().getBooleanPref(Key.BIND_TRANSPORT)) return false;
		// This app's own controls mean exactly what they say.
		if (lib.getContext().getPackageName().equals(pkg)) return false;
		Action a = t.key.getClickAction();
		if (a == null) return false;
		DiagnosticLog.log(LogCat.TRANSPORT, "bound command", "cmd=" + t, "action=" + a, "from=" + pkg);
		routingTransport = true;
		try {
			a.getHandler().handle(this, null, SystemClock.uptimeMillis());
		} finally {
			routingTransport = false;
		}
		return true;
	}

	@Override
	public void onPlay() {
		if (interceptTransport(KeyTester.Transport.PLAY)) return;
		DiagnosticLog.log(LogCat.TRANSPORT, "onPlay", "state=" + stateName(getPlaybackState().getState()));
		playerTask.cancel();
		playerTask = play();
	}

	/** Plays what is paused (or was played last), asked for on a screen: never a key the user bound to something else. */
	public void goOn() {
		playerTask.cancel();
		playerTask = play();
	}

	/**
	 * Who asked for a pause, for the diagnostic trace: the controlling app when the command came
	 * through the media session (Android Auto, a Bluetooth head unit, the notification), else the
	 * first app class up the call stack. A pause nobody on screen asked for is otherwise
	 * indistinguishable in the trace from one the user did ask for.
	 */
	private String pauseSource() {
		if (!DiagnosticLog.isEnabled()) return "?";
		StringBuilder sb = new StringBuilder();
		try {
			var info = session.getCurrentControllerInfo();
			if (info != null) sb.append(info.getPackageName()).append(' ');
		} catch (Throwable ignore) {
			// Only valid inside a session callback -- a direct call has no controller.
		}
		for (StackTraceElement e : new Throwable().getStackTrace()) {
			String c = e.getClassName();
			if (!c.startsWith("me.aap.") || c.startsWith(MediaSessionCallback.class.getName())) continue;
			sb.append(c.substring(c.lastIndexOf('.') + 1)).append('.').append(e.getMethodName())
					.append(':').append(e.getLineNumber());
			break;
		}
		return (sb.length() == 0) ? "session" : sb.toString().trim();
	}

	/**
	 * Readable {@link PlaybackStateCompat} state for the diagnostic trace -- a bare int is what this
	 * log exists to save the reader from decoding.
	 */
	private static String stateName(int state) {
		return switch (state) {
			case STATE_NONE -> "NONE";
			case STATE_STOPPED -> "STOPPED";
			case STATE_PAUSED -> "PAUSED";
			case STATE_PLAYING -> "PLAYING";
			case STATE_BUFFERING -> "BUFFERING";
			case STATE_ERROR -> "ERROR";
			case STATE_CONNECTING -> "CONNECTING";
			default -> "state(" + state + ')';
		};
	}

	private FutureSupplier<Void> playLast() {
		return lib.getLastPlayedItem().then(this::prepareItem).then(i -> {
			if (i != null) playPreparedItem(i, lib.getLastPlayedPosition(i));
			return completedVoid();
		});
	}

	@SuppressLint("SwitchIntDef")
	public FutureSupplier<Void> play() {
		PlaybackStateCompat state = getPlaybackState();

		switch (state.getState()) {
			case STATE_NONE, STATE_STOPPED, STATE_ERROR -> {
				// A YouTube or Music queue song is not in the library's own record: what is in there was played before it.
				String ext = lib.getPrefs().getResumeExtItemPref();
				if (ext == null) return playLast();
				long pos = lib.getPrefs().getResumeExtPosPref();
				return lib.getItem(ext).ifFail(err -> null).main().then(i -> {
					if (getPlaybackState().getState() != state.getState()) return completedVoid();
					if (!(i instanceof PlayableItem pi) || !pi.isExternal()) return playLast();
					resumeItem = pi;
					resumePos = pos;
					return resume();
				});
			}
			case STATE_PAUSED -> {
				MediaEngine eng = getEngine();
				if ((eng == null) || (eng.getSource() == null)) return resume();
				// Refused (a call is on): it still goes on by itself afterwards.
				if (!takeFocus(eng, eng.getSource())) return completedVoid();
				playOnAudioFocus = awaitingFocus = false;
				long pos = state.getPosition();
				PlayableItem waiting = takeWaiting(eng, pos);
				if (waiting != null) {
					DiagnosticLog.log(LogCat.NETWORK, "connected again: going on with the next song", "item=" + waiting);
					playItem(waiting, 0);
					// (The task itself: cancelling one made from it would let it play over what is tapped next.)
					//noinspection unchecked
					return (FutureSupplier<Void>) playerTask;
				}
				float speed = getSpeed(engine.getSource());
				setPlaybackState(new PlaybackStateCompat.Builder(state).setState(PlaybackStateCompat.STATE_PLAYING, pos,
						speed).build());
				eng.setPosition(pos);
				start(eng, speed);
			}
			default -> {
			}
		}

		return completedVoid();
	}

	@Override
	public void onPlayFromMediaId(String mediaId, Bundle extras) {
		if (CarBrowser.isCarId(mediaId)) {
			service.carBrowser.play(mediaId);
			return;
		}
		playerTask.cancel();
		playerTask = playFromMediaId(mediaId, extras);
	}

	private FutureSupplier<Void> playFromMediaId(String mediaId, Bundle extras) {
		return lib.getItem(mediaId).then(i -> {
			if (i instanceof PlayableItem) {
				return completed((PlayableItem) i);
			} else if (i instanceof BrowsableItem) {
				return ((BrowsableItem) i).getFirstPlayable();
			} else {
				return completedNull();
			}
		}).then(this::prepareItem).then(pi -> {
			if (pi != null) {
				long pos = (extras == null) ? 0 : extras.getLong(EXTRA_POS, 0);
				playPreparedItem(pi, pos);
			} else {
				String msg =
						lib.getContext().getResources().getString(R.string.err_failed_to_play, mediaId);
				Log.w(msg);
				PlaybackStateCompat state = new PlaybackStateCompat.Builder().setActions(SUPPORTED_ACTIONS)
						.setState(STATE_ERROR, 0, 1.0f)
						.setErrorMessage(PlaybackStateCompat.ERROR_CODE_UNKNOWN_ERROR, msg).build();
				setPlaybackState(state);
			}

			return completedVoid();
		});
	}

	@Override
	public void onPlayFromSearch(String query, Bundle extras) {
		Log.i("Search query received: " + query);
		// "Play music", with nothing named: what was played last goes on.
		if ((query == null) || query.trim().isEmpty()) {
			goOn();
			return;
		}
		getMediaLib().getMetadataRetriever().queryId(query).main().onSuccess(id -> {
			if (id != null) {
				Log.i("Playing media from search: " + id);
				onPlayFromMediaId(id, null);
			} else {
				me.aap.fermata.discover.RadioPlayer.get().startFound(this, query);
			}
		});
	}

	/**
	 * Something is being looked up to play (a radio) with nothing playing yet: Android Auto's media screen, where the app can
	 * show nothing of its own, says so.
	 */
	public void showLookingUp() {
		if (getEngine() != null) return;
		lookingUp = true;
		setPlaybackState(new PlaybackStateCompat.Builder().setActions(SUPPORTED_ACTIONS).setState(STATE_CONNECTING, 0, 1.0f).build());
	}

	/** What was looked up ({@link #showLookingUp}) could not be had. */
	public void lookUpFailed(String msg) {
		lookingUp = false;
		if (getEngine() != null) {
			carMessage(msg, false);
			return;
		}
		if (getPlaybackState().getState() != STATE_CONNECTING) return;
		PlaybackStateCompat.Builder b = (resumeItem != null) ? new PlaybackStateCompat.Builder(createPlayingState(resumeItem, STATE_PAUSED, 0, resumePos, 1f)) :
				new PlaybackStateCompat.Builder().setActions(SUPPORTED_ACTIONS).setState(STATE_ERROR, 0, 1.0f);
		setPlaybackState(b.setErrorMessage(PlaybackStateCompat.ERROR_CODE_APP_ERROR, msg).build());
	}

	// showLookingUp() put the session in "connecting".
	private boolean lookingUp;

	/** Paused before what is looked up was there: what the card showed before is back. */
	private void endLookUp() {
		if (!lookingUp) return;
		lookingUp = false;
		if ((getEngine() != null) || (getPlaybackState().getState() != STATE_CONNECTING)) return;
		setPlaybackState((resumeItem != null) ? createPlayingState(resumeItem, STATE_PAUSED, 0, resumePos, 1f) :
				new PlaybackStateCompat.Builder().setActions(SUPPORTED_ACTIONS).setState(STATE_STOPPED, 0, 1.0f).build());
	}

	@Override
	public void onPause() {
		if (interceptTransport(KeyTester.Transport.PAUSE)) return;
		me.aap.fermata.discover.RadioPlayer.get().dropStart("paused");
		listAskedFor = null;
		endLookUp();
		pausedByPage();
	}

	/** YouTube's page paused, by itself or as it was asked to: the same, but not a word of the user's about what is still loading. */
	public void pausedByPage() {
		handler.removeCallbacks(goOnStored);
		// The user's own: another app giving the sound back does not start it again.
		playOnAudioFocus = awaitingFocus = false;
		doPause();
	}

	/** Paused by another app that needs the sound for a moment (a call, a voice prompt): playback goes on by itself after it. */
	boolean isAwaitingFocus() {
		return awaitingFocus;
	}

	// Bumped when the page plays again after a pause of its own: that pause is over, whatever of it is still to be published.
	private int pagePausesOver;

	/**
	 * YouTube's page plays again right after it paused by itself (it does as picture-in-picture starts, a few ms apart). The position of
	 * that pause was still being asked for then, and came after: "paused" for as long as the video played on.
	 */
	public void playedOnByPage() {
		pagePausesOver++;
	}

	private void doPause() {
		DiagnosticLog.log(LogCat.TRANSPORT, "onPause", "state=" + stateName(getPlaybackState().getState()), "from=" + pauseSource());
		PlayableItem i;
		MediaEngine eng = getEngine();
		if ((eng == null) || ((i = eng.getSource()) == null)) return;

		if (!eng.canPause()) {
			onStop(true);
			return;
		}

		int over = pagePausesOver;
		eng.pause();
		eng.getPosition().and(eng.getSpeed()).main().onSuccess(h -> {
			if ((eng != getEngine()) || (over != pagePausesOver)) return;
			// The position comes back asynchronously. An engine that plays everything in one page (the
			// YouTube player) can have moved on to the next track by then -- the pause the ended track's
			// own page reported -- and this stale answer must not stop that one, nor make its record
			// the one to resume from.
			if (!isSameSource(eng.getSource(), i)) return;
			long qid = currentState.getActiveQueueItemId();
			setLastPlayed(i, h.value1);
			PlaybackStateCompat state = createPlayingState(i, true, qid, h.value1, h.value2);
			setPlaybackState(state);
		});
	}

	private static boolean isSameSource(@Nullable PlayableItem a, @Nullable PlayableItem b) {
		if (a == b) return true;
		if ((a == null) || (b == null)) return false;
		return a.getId().equals(b.getId()) && java.util.Objects.equals(a.getResumeId(), b.getResumeId());
	}

	@Override
	public void onStop() {
		if (interceptTransport(KeyTester.Transport.STOP)) return;
		me.aap.fermata.discover.RadioPlayer.get().dropStart("stopped");
		handler.removeCallbacks(goOnStored);
		onStop(true);
	}

	private FutureSupplier<?> onStop(boolean setPosition) {
		MediaEngine eng = getEngine();

		if (setPosition && (eng != null)) {
			PlayableItem i = eng.getSource();
			if ((i != null) && i.isExternal()) {
				// Its player may already be going away (e.g. the YouTube tab's page, torn down with the
				// app), so the position is taken from the session state rather than asked for.
				String id = i.getResumeId();
				if (id != null) lib.getPrefs().setResumeExtPref(id, getEstimatedPosition());
				return onStop(eng, -1);
			}
			else return eng.getPosition().main().then(pos -> onStop(eng, pos));
		} else {
			return onStop(eng, -1);
		}
	}

	private FutureSupplier<?> onStop(MediaEngine eng, long pos) {
		if (eng != null) {
			if (pos != -1) {
				PlayableItem i = eng.getSource();
				if (i != null) setLastPlayed(i, pos);
			}

			eng.stop();
			eng.releaseAudioFocus(audioManager, audioFocusReq);
			eng.close();
			if (eng == engine) engine = null;
		}

		stopped();
		return completedVoid();
	}

	private void stopped() {
		if (getPlaybackState().getState() != STATE_STOPPED) {
			PlaybackStateCompat state = new PlaybackStateCompat.Builder().setActions(SUPPORTED_ACTIONS)
					.setState(STATE_STOPPED, 0, 1.0f).build();
			setPlaybackState(state);
		}

		played = false;
		if (carConnected && !DiscoverPrefs.is(DiscoverPrefs.CAR_LAST)) sendMetadata();
		dropSessionQueue();
		session.setActive(false);
	}

	@Override
	public void onSeekTo(long position) {
		MediaEngine eng = getEngine();
		if ((eng == null) || (eng.getSource() == null)) return;

		eng.getSpeed().onSuccess(speed -> {
			PlaybackStateCompat state = getPlaybackState();
			eng.setPosition(position);
			PlaybackStateCompat.Builder b = new PlaybackStateCompat.Builder(state);
			b.setState(state.getState(), position, speed);
			setPlaybackState(b.build());
		});
	}

	@Override
	public void onSkipToPrevious() {
		if (interceptTransport(KeyTester.Transport.PREV)) return;
		int gen = ++previousGen;
		MediaEngine eng = getEngine();
		if (!canRestart() || (SystemClock.uptimeMillis() < skipFadingUntil)) {
			skipToPreviousTrack();
			return;
		}
		// The first song has nothing before it: from its start, however far it is.
		if (isAtListStart()) {
			restartSong(0);
			return;
		}
		PlayableItem i = eng.getSource();
		eng.getPosition().main().onCompletion((pos, err) -> {
			if (gen != previousGen) return;
			previousGen++;
			if ((getEngine() != eng) || (eng.getSource() != i)) return;
			if ((pos != null) && (pos > PREV_RESTART_MS)) restartSong(pos);
			else skipToPreviousTrack();
		});
		// YouTube's page is asked where it is; one that does not answer must not leave the button dead.
		me.aap.utils.app.App.get().getHandler().postDelayed(() -> {
			if (gen != previousGen) return;
			previousGen++;
			skipToPreviousTrack();
		}, 700);
	}

	/** Further in than this, Previous starts the song over (when its setting says so) rather than going to the one before. */
	public static final long PREV_RESTART_MS = 3000L;
	// The Previous press whose song position is still being asked for, see onSkipToPrevious().
	private int previousGen;

	/** Whether Previous may go to the start of this song now: not while another is on its way, the position is still the old one's. */
	public boolean canRestart() {
		int st = getPlaybackState().getState();
		return ((st == STATE_PLAYING) || (st == STATE_PAUSED) || (st == STATE_BUFFERING)) && isRestartable();
	}

	/** Whether Previous goes to the start of a song like this one first (Settings > Playback control): not for a live stream. */
	private boolean isRestartable() {
		if (!getPlaybackControlPrefs().getPrevRestartsPref()) return false;
		MediaEngine eng = getEngine();
		PlayableItem i = (eng == null) ? null : eng.getSource();
		return (i != null) && !(i instanceof StreamItem) && !i.isStream() && i.isSeekable() && (eng != handOverFrom);
	}

	private void restartSong(long pos) {
		DiagnosticLog.log(LogCat.TRANSPORT, "previous: this song from the start", "pos=" + pos);
		onSeekTo(0);
	}

	/** To the track before this one whatever the setting: a cover swiped back. */
	public void skipToPreviousTrack() {
		if (isAtListStart()) {
			DiagnosticLog.log(LogCat.TRANSPORT, "previous ignored: first in the list");
			return;
		}
		skipWithFade(false);
	}

	// A skip is waiting for the sound to fade out -- see skipWithFade().
	// (until when -- a fade that gets cancelled never calls back, and must not leave the buttons dead)
	private long skipFadingUntil;

	/**
	 * Next/previous: the sound fades out first (as YouTube's does, see MediaEngine#fadeOut), then the
	 * next item starts and fades in. A second press during the fade is the same skip, not another.
	 */
	private void skipWithFade(boolean next) {
		if (SystemClock.uptimeMillis() < skipFadingUntil) return;
		clearRepeatOneOnSkip();
		playerTask.cancel();
		MediaEngine eng = getEngine();
		// YouTube's next video takes a moment to come: the loading circle shows from the press on,
		// not only once the page is asked to move (playing, an error or a pause takes it down).
		if ((eng != null) && (eng.getId() == MediaPrefs.MEDIA_ENG_YT)) BufferingIndicator.setBuffering(true);

		if ((eng == null) || !isPlaying()) {
			playerTask = skipTo(next, false);
			return;
		}

		long fadeStart = SystemClock.uptimeMillis();
		skipFadingUntil = fadeStart + 700;
		notifySkipFade(eng);
		eng.fadeOut(() -> {
			skipFadingUntil = 0;
			// Whatever took over while it faded (a stop, another item) wins.
			if (getEngine() != eng) return;
			playerTask.cancel();
			playerTask = skipTo(next, false);
			// Nothing took the engine's place (no next item, a failed hand-over): sound again.
			me.aap.utils.app.App.get().getHandler().postDelayed(() -> {
				// Not while the next item is being handed to YouTube's page: it takes over (and closes
				// this engine) a moment later, and the sound coming back first was the stutter.
				if (getEngine() != eng) return;
				if (handedOverAt >= fadeStart) {
					DiagnosticLog.log(LogCat.TRANSPORT, "hand-over pending: volume stays down");
					return;
				}
				eng.restoreVolume();
			}, 3000);
		});
	}

	// When an item was last handed to another player (YouTube's page), see skipWithFade() and watchHandOver().
	private volatile long handedOverAt;
	// The local engine that waits, silent, for YouTube's page to take over, see watchHandOver().
	@Nullable
	private MediaEngine handOverFrom;
	// Whether something played when playItemNow() was asked for another item.
	private boolean playedBeforeItem;

	/** The video screen is put right if the picture's player lost it (see {@code MediaEngine#setVideoView}). */
	public void reattachVideoView() {
		MediaEngine eng = getEngine();
		VideoView v = getVideoView();
		if ((eng == null) || (v == null) || (eng.getId() == MediaPrefs.MEDIA_ENG_YT)) return;
		PlayableItem i = eng.getSource();
		if ((i != null) && i.isVideo()) eng.setVideoView(v);
	}

	private void notifySkipFade(@Nullable MediaEngine eng) {
		if (eng == null) return;
		MediaSessionCallbackAssistant a = getAssistant();
		if (a != this) a.skipFadeStarted(eng);
	}

	/**
	 * An explicit skip (next/previous) turns Repeat One off, so the track actually changes -- as
	 * YouTube's own Repeat One already did. Left on, a skip resolved to the very same track: music
	 * mode's queue replayed it (or, for YouTube, sat on the loading cover) instead of moving on.
	 * Covers the session's item and, for YouTube in music mode, the queue track behind it.
	 */
	private void clearRepeatOneOnSkip() {
		clearRepeatOne(getCurrentItem());
		clearRepeatOne(me.aap.fermata.addon.music.MusicPlayer.getCurrentTrack(this));
	}

	private static void clearRepeatOne(@Nullable PlayableItem i) {
		if (i == null) return;
		BrowsableItemPrefs p = i.getParent().getPrefs();
		if (i.getId().equals(p.getRepeatItemPref())) {
			DiagnosticLog.log(LogCat.TRANSPORT, "skip turns Repeat One off", "item=" + i);
			p.setRepeatItemPref(null);
		}
	}

	public void onSkipToPreviousFolder() {
		playerTask.cancel();
		playerTask = skipTo(false, true);
	}

	@Override
	public void onSkipToNext() {
		if (interceptTransport(KeyTester.Transport.NEXT)) return;
		if (isAtListEnd()) {
			DiagnosticLog.log(LogCat.TRANSPORT, "next ignored: last in the list");
			return;
		}
		skipWithFade(true);
	}

	public void onSkipToNextFolder() {
		playerTask.cancel();
		playerTask = skipTo(true, true);
	}

	private FutureSupplier<Void> skipTo(boolean next, boolean folder) {
		MediaEngine eng = getEngine();
		PlayableItem src = (eng == null) ? null : eng.getSource();
		if (src == null) {
			// Nothing loaded yet, only the restored item shown: next/prev from there (a library
			// item; an external one plays in its own player, so it's just resumed).
			src = resumeItem;
			if (src == null) return completedVoid();
			if (src.isExternal()) return resume();
		}
		PlayableItem i = src;

		FutureSupplier<PlayableItem> getItem;
		if (folder) {
			var parent = i.getParent();
			getItem = parent.getPlayableChildren(false, true).main().map(children -> {
				if (children == null || children.isEmpty()) return i;
				return next ? children.get(children.size() - 1) : children.get(0);
			});
		} else {
			getItem = completed(i);
		}

		return getItem.then(
				item -> (next ? getNextPlayable(item) : getPrevPlayable(item)).then(this::prepareNext)
						.then(pi -> {
							if (pi != null) {
								skipTo(next, pi, false);
							} else {
								// Nothing to skip to: the song goes on as it was, not faded out and back in.
								BufferingIndicator.setBuffering(false);
								MediaEngine e = getEngine();
								if (e != null) e.restoreVolume();
							}
							return completedVoid();
						}));
	}

	/** {@code ended}: the song before it played to its end, it was not skipped. */
	private void skipTo(boolean next, PlayableItem i, boolean ended) {
		// No connection and the next one is not on the phone: it would load for ever. With "play downloaded when the connection
		// stalls" on, the list goes on with its next downloaded item; otherwise the song carries on (or, at its end, waits) and
		// the user is told.
		if (me.aap.fermata.util.NetworkState.isUnavailable(i)) {
			var ui = me.aap.fermata.ui.activity.MainActivityDelegate.getUiDelegate();
			BufferingIndicator.setBuffering(false);
			if ((ui != null) && me.aap.fermata.ytdl.OfflineFallback.prefs().getBooleanPref(me.aap.fermata.ytdl.OfflineFallback.ON_STALL) &&
					me.aap.fermata.ytdl.OfflineFallback.hasOffline(ui)) {
				DiagnosticLog.log(LogCat.NETWORK, "next not downloaded while offline: playing downloaded");
				PlayLog.finish("offline: downloaded played instead");
				me.aap.fermata.ui.view.TopToast.show(me.aap.fermata.R.drawable.network_weak, me.aap.fermata.R.string.offline_on_stall_toast);
				me.aap.fermata.ytdl.OfflineFallback.playDownloaded(ui, null);
				return;
			}
			if ((ui == null) && playStoredWithoutWindow()) {
				PlayLog.finish("offline: downloaded played instead");
				return;
			}
			DiagnosticLog.log(LogCat.NETWORK, "next not downloaded while offline: staying on this song", "ended=" + ended);
			// Also reached from a song's natural end: the PLAY trail is closed with the reason, not left to warn "next did not start".
			PlayLog.finish("offline: next is not downloaded");
			me.aap.fermata.util.NetworkState.toastUnavailable();
			MediaEngine e = getEngine();
			if (e != null) e.restoreVolume();
			if (ended && (e != null) && (e.getSource() != null)) waitForConnection(e, e.getSource(), i);
			carMessage(lib.getContext().getString(R.string.network_item_unavailable), false);
			return;
		}
		long pos = i.getPrefs().getPositionPref();
		// Handed to the UI before the state says "skipping": it may come to nothing, and the session
		// must not be left in that state with the old engine untouched.
		if (handOverYoutube(i, pos)) return;
		notifySkipFade(getEngine());
		PlaybackStateCompat state = getPlaybackState();
		PlaybackStateCompat.Builder b = new PlaybackStateCompat.Builder(state);
		b.setState(next ? STATE_SKIPPING_TO_NEXT : STATE_SKIPPING_TO_PREVIOUS, pos,
				state.getPlaybackSpeed());
		setPlaybackState(b.build());
		playPreparedItem(i, pos);
	}

	// The song that could not follow (no connection) the one that ended, see waitForConnection().
	@Nullable
	private PlayableItem waitingNext;
	@Nullable
	private PlayableItem waitingAfter;

	/**
	 * {@code ended} played to its end and {@code next} needs a connection there is none of: paused, instead of "playing" in
	 * silence. Play goes on with {@code next} once there is a connection, and until then plays {@code ended} again.
	 */
	private void waitForConnection(MediaEngine eng, PlayableItem ended, PlayableItem next) {
		waitingNext = next;
		waitingAfter = ended;
		// (YouTube's page is at its end, and would take this for a pause of what comes next.)
		if (eng.getId() != MediaPrefs.MEDIA_ENG_YT) eng.pause();
		setLastPlayed(ended, 0);
		setPlaybackState(createPlayingState(ended, true, currentState.getActiveQueueItemId(), 0, 1f));
	}

	/** Play was pressed: the song that waits for a connection, if there is one now. */
	@Nullable
	private PlayableItem takeWaiting(MediaEngine eng, long pos) {
		PlayableItem next = waitingNext;
		PlayableItem after = waitingAfter;
		waitingNext = waitingAfter = null;
		if ((next == null) || (after != eng.getSource()) || (pos != 0)) return null;
		return me.aap.fermata.util.NetworkState.isUnavailable(next) ? null : next;
	}

	/**
	 * "Play downloaded when the connection stalls" with only Android Auto's own media screen there: the queue's next downloaded
	 * song, or all that is downloaded. False if that is off, or there is nothing.
	 */
	private boolean playStoredWithoutWindow() {
		if (!me.aap.fermata.ytdl.OfflineFallback.prefs().getBooleanPref(me.aap.fermata.ytdl.OfflineFallback.ON_STALL)) return false;
		if (!MusicPlayer.playOfflineWithoutWindow(this)) return false;
		DiagnosticLog.log(LogCat.NETWORK, "no connection and no window: playing downloaded");
		return true;
	}

	/**
	 * A YouTube video (a Favorites/Playlist entry, not a Music tab track) that this engine can't carry
	 * on with is handed to the UI, which knows where it plays: its file when it's downloaded
	 * (fullscreen for a video), else the YouTube tab. Without this a Favorites/Playlist next or
	 * previous after (or into) a downloaded video was given to whichever engine was playing -- ExoPlayer
	 * on the watch page's address. Not for the YouTube player moving to another streamed video, which
	 * is how its own queue handling works.
	 */
	private boolean handOverYoutube(PlayableItem i, long pos) {
		if (!i.isExternal() || (i instanceof MusicTrackItem) || (YtDownloads.videoIdOf(i) == null)) {
			return false;
		}
		MediaSessionCallbackAssistant a = getAssistant();
		if (a == this) return false;
		MediaEngine eng = getEngine();
		boolean onYoutube = (eng != null) && (eng.getId() == MediaPrefs.MEDIA_ENG_YT);
		me.aap.fermata.addon.music.MusicPlayer.streamIfWatching(i, eng);
		if (onYoutube && YtOffline.isDownloadedYoutube(i) && MusicPlayer.playUpNext(this, i)) return true;
		if (onYoutube && !YtOffline.isDownloadedYoutube(i)) return false;
		DiagnosticLog.log(LogCat.TRANSPORT, "next is a YouTube video: handed to the UI", "item=" + i, "downloaded=" + YtOffline.isDownloadedYoutube(i), "fromYoutube=" + onYoutube);
		movingOn = true;
		try {
			if (!a.playExternal(i, pos)) return false;
		} finally {
			movingOn = false;
		}
		handedOverAt = SystemClock.uptimeMillis();
		if (!onYoutube && (eng != null)) watchHandOver(eng, eng.getSource(), handedOverAt);
		return true;
	}

	/**
	 * The local engine was faded out for a YouTube video whose page takes the session over once it plays. If it never does (no
	 * connection, a page that does not load), the song goes on heard, where it used to play on muted with no word about it.
	 */
	private void watchHandOver(MediaEngine eng, @Nullable PlayableItem was, long at) {
		// An item that was asked for by itself has put the session in "connecting" by now, a skip has not.
		boolean played = isPlaying() || ((getPlaybackState().getState() == STATE_CONNECTING) && playedBeforeItem);
		handOverFrom = eng;
		me.aap.utils.app.App.get().getHandler().postDelayed(() -> {
			if (handedOverAt == at) handOverFrom = null;
			if ((handedOverAt != at) || (getEngine() != eng) || (eng.getSource() != was)) return;
			DiagnosticLog.w(LogCat.TRANSPORT, "hand-over never started", "playing=" + played, "item=" + was);
			BufferingIndicator.setBuffering(false);
			eng.restoreVolume();
			if ((was != null) && (getPlaybackState().getState() == STATE_CONNECTING)) {
				eng.getPosition().and(eng.getSpeed()).main().onSuccess(h -> {
					if ((getEngine() == eng) && (eng.getSource() == was)) setPlayingState(eng, played, h.value1, h.value2);
				});
			}
			me.aap.fermata.util.NetworkState.markStalled();
			me.aap.fermata.ui.view.TopToast.show(me.aap.fermata.R.drawable.network_weak, R.string.network_start_failed);
		}, me.aap.fermata.ytdl.OfflineFallback.startMs());
	}

	@Override
	public void onRewind() {
		if (interceptTransport(KeyTester.Transport.RW)) return;
		rewindFastForward(false, 1);
	}

	@Override
	public void onFastForward() {
		if (interceptTransport(KeyTester.Transport.FF)) return;
		rewindFastForward(true, 1);
	}

	public void rewindFastForward(boolean ff, int multiply) {
		PlaybackControlPrefs pp = getPlaybackControlPrefs();
		rewindFastForward(ff, pp.getRwFfTimePref(), pp.getRwFfTimeUnitPref(), multiply);
	}

	public boolean rewindFastForward(boolean ff, int time, int timeUnit, int multiply) {
		playerTask.cancel();
		PlayableItem i;
		MediaEngine eng = getEngine();
		if ((eng == null) || ((i = eng.getSource()) == null)) return false;

		playerTask = eng.getDuration().and(eng.getPosition()).main().onSuccess(
				h -> rewindFastForward(eng, i, h.value2, h.value1, ff, time, timeUnit, multiply));
		return true;
	}

	private void rewindFastForward(MediaEngine eng, PlayableItem i, long pos, long dur, boolean ff,
																 int time, int timeUnit, int multiply) {
		if (getCurrentItem() != i) return;

		PlaybackStateCompat state = getPlaybackState();
		PlaybackStateCompat.Builder b = new PlaybackStateCompat.Builder(state);
		b.setState(ff ? STATE_FAST_FORWARDING : STATE_REWINDING, state.getPosition(),
				state.getPlaybackSpeed());
		setPlaybackState(b.build());
		long timeShift = getTimeMillis(dur, time, timeUnit) * Math.max(1, multiply);

		if (ff) {
			// A length not known yet is no reason not to go on (and it left the session "fast forwarding" for good).
			pos += timeShift;
			if (dur > 0) pos = Math.min(pos, Math.max(0, dur - 1000));
		} else {
			pos -= timeShift;
			if (pos < 0) pos = 0;
		}

		eng.setPosition(pos);
		setPlaybackState(b.setState(state.getState(), pos, state.getPlaybackSpeed()).build());
	}

	@Override
	public void onCustomAction(String action, Bundle extras) {
		switch (action) {
			case CUSTOM_ACTION_RW -> onRewind();
			case CUSTOM_ACTION_FF -> onFastForward();
			case CUSTOM_ACTION_REPEAT_ENABLE -> repeatEnableDisable(true);
			case CUSTOM_ACTION_REPEAT_DISABLE -> repeatEnableDisable(false);
			case CUSTOM_ACTION_SHUFFLE_ENABLE -> shuffleEnableDisable(true);
			case CUSTOM_ACTION_SHUFFLE_DISABLE -> shuffleEnableDisable(false);
			case CUSTOM_ACTION_FAVORITES_ADD -> favoriteAddRemove(true);
			case CUSTOM_ACTION_FAVORITES_REMOVE -> favoriteAddRemove(false);
			case CUSTOM_ACTION_PLAYLIST -> me.aap.fermata.discover.CarPlaylist.addPlaying(this, null);
			case CUSTOM_ACTION_TIMER -> nextTimer();
			case CUSTOM_ACTION_SPEED -> nextSpeed();
			case CUSTOM_ACTION_RADIO -> {
				PlayableItem i = me.aap.fermata.discover.Discover.playing(this);
				if (i != null) me.aap.fermata.discover.RadioPlayer.get().start(this, i);
			}
		}
	}

	/** The sleep timer, a step longer with each press, then off. */
	private void nextTimer() {
		int left = getPlaybackTimer();
		int min = 0;
		// Pressed again right after it was set: the next step, not the one it is about to reach.
		for (int m : TIMER_STEPS) {
			if (m * 60 > left + 30) {
				min = m;
				break;
			}
		}
		setPlaybackTimer(min * 60);
		Context ctx = lib.getContext();
		carMessage((min == 0) ? ctx.getString(R.string.car_timer_off) : ctx.getString(R.string.car_timer_set, min), false);
	}

	/** The next speed, for the song that plays. */
	private void nextSpeed() {
		MediaEngine eng = getEngine();
		// (Android's own player starts a paused song when it is given a speed.)
		if ((eng == null) || !isPlaying()) return;
		float now = getPlaybackState().getPlaybackSpeed();
		int at = 0;
		for (int i = 0; i < SPEED_STEPS.length; i++) if (Math.abs(SPEED_STEPS[i] - now) < 0.01f) at = i;
		float speed = SPEED_STEPS[(at + 1) % SPEED_STEPS.length];
		eng.setSpeed(speed);
		PlaybackStateCompat st = getPlaybackState();
		setPlaybackState(new PlaybackStateCompat.Builder(st).setState(st.getState(), getEstimatedPosition(), speed).build());
		carMessage(lib.getContext().getString(R.string.car_speed_set, String.valueOf(speed).replace(".0", "")), false);
	}

	/** The buttons of Android Auto's screen were changed in the settings, or what one shows did. */
	void refreshButtons() {
		PlaybackStateCompat st = getPlaybackState();
		PlayableItem i = getCurrentItem();
		if ((i == null) || st.getCustomActions().isEmpty() && (st.getState() != STATE_PLAYING) && (st.getState() != STATE_PAUSED)) return;
		setPlaybackState(withButtons(st, i, st.getErrorMessage()));
	}

	/** {@code st} with the buttons as they should be now; the rest, the time it was taken at too, stays. */
	private PlaybackStateCompat withButtons(PlaybackStateCompat st, PlayableItem i, @Nullable CharSequence msg) {
		PlaybackStateCompat.Builder b = new PlaybackStateCompat.Builder().setActions(st.getActions())
				.setState(st.getState(), st.getPosition(), st.getPlaybackSpeed(), st.getLastPositionUpdateTime())
				.setBufferedPosition(st.getBufferedPosition()).setActiveQueueItemId(st.getActiveQueueItemId()).setExtras(st.getExtras());
		if (msg != null) b.setErrorMessage(PlaybackStateCompat.ERROR_CODE_APP_ERROR, msg);
		addButtons(b, i);
		return b.build();
	}

	private boolean buttonDone;
	private final Runnable clearCarMessage = () -> {
		buttonDone = false;
		PlaybackStateCompat st = getPlaybackState();
		PlayableItem i = getCurrentItem();
		if ((i == null) || (st.getState() == STATE_ERROR) || st.getCustomActions().isEmpty()) return;
		setPlaybackState(withButtons(st, i, null));
	};

	/**
	 * Says something on Android Auto's own screen for a moment: a message with a state that is not an error is shown as a notice.
	 * With {@code added} the Add to playlist button is a tick meanwhile.
	 */
	public void carMessage(String msg, boolean added) {
		PlaybackStateCompat st = getPlaybackState();
		PlayableItem i = getCurrentItem();
		handler.removeCallbacks(clearCarMessage);
		if ((i == null) || ((st.getState() != STATE_PLAYING) && (st.getState() != STATE_PAUSED))) return;
		buttonDone = added;
		boolean car = (service.carBrowser != null) && service.carBrowser.isInUse();
		setPlaybackState(withButtons(st, i, car ? msg : null));
		handler.postDelayed(clearCarMessage, CAR_MESSAGE_MS);
	}

	/**
	 * What Favorites keeps of what plays: the song itself. The session's own item can be a stand-in that exists only while it plays
	 * (YouTube's "current", a Music queue entry), and was once saved as a favorite with no song behind it.
	 */
	@Nullable
	private PlayableItem favoritable() {
		PlayableItem i = me.aap.fermata.discover.Discover.playing(this);
		return (i instanceof me.aap.fermata.addon.music.MusicTrackItem t) ? t.getFavoritableItem() : i;
	}

	/** Whether what plays is a favorite. */
	boolean isPlayingFavorite() {
		PlayableItem i = favoritable();
		return (i != null) && i.isFavoriteItem();
	}

	private boolean favoriteShown;
	/** The heart follows what is added or removed in the app too. */
	private final Runnable favoritesListener = () -> me.aap.utils.app.App.get().run(() -> {
		if ((getCurrentItem() != null) && (isPlayingFavorite() != favoriteShown)) refreshButtons();
	});

	private void addButtons(PlaybackStateCompat.Builder b, PlayableItem i) {
		favoriteShown = isPlayingFavorite();
		BrowsableItemPrefs p = i.getParent().getPrefs();
		Context ctx = lib.getContext();
		for (me.aap.fermata.discover.CarButton c : me.aap.fermata.discover.CarButton.shown()) {
			switch (c) {
				case REWIND -> b.addCustomAction(customRewind);
				case FORWARD -> b.addCustomAction(customFastForward);
				case REPEAT -> b.addCustomAction(p.getRepeatPref() ? customRepeatDisable : customRepeatEnable);
				case SHUFFLE -> b.addCustomAction(p.getShufflePref() ? customShuffleDisable : customShuffleEnable);
				case FAVORITE -> b.addCustomAction(favoriteShown ? customFavoritesRemove : customFavoritesAdd);
				case PLAYLIST -> b.addCustomAction(CUSTOM_ACTION_PLAYLIST, ctx.getString(R.string.playlist_add),
						buttonDone ? me.aap.utils.R.drawable.check : R.drawable.playlist_add);
				case RADIO -> {
					if (offersRadio(i)) b.addCustomAction(customRadio);
				}
				case TIMER -> b.addCustomAction(CUSTOM_ACTION_TIMER, ctx.getString(R.string.car_button_timer),
						hasPlaybackTimer() ? R.drawable.sleep : R.drawable.timer);
				case SPEED -> b.addCustomAction(CUSTOM_ACTION_SPEED, ctx.getString(R.string.car_button_speed), R.drawable.speed);
			}
		}
	}

	private void repeatEnableDisable(boolean enable) {
		PlayableItem i = getCurrentItem();
		if (i == null) return;

		PlaybackStateCompat state = getPlaybackState();
		List<PlaybackStateCompat.CustomAction> actions = state.getCustomActions();
		i.getParent().getPrefs().setRepeatPref(enable);

		if (enable) {
			CollectionUtils.replace(actions, customRepeatEnable, customRepeatDisable);
		} else {
			CollectionUtils.replace(actions, customRepeatDisable, customRepeatEnable);
		}

		setPlaybackState(new PlaybackStateCompat.Builder(state).build());
	}

	private void shuffleEnableDisable(boolean enable) {
		PlayableItem i = getCurrentItem();
		if (i == null) return;

		PlaybackStateCompat state = getPlaybackState();
		List<PlaybackStateCompat.CustomAction> actions = state.getCustomActions();
		i.getParent().getPrefs().setShufflePref(enable);

		if (enable) {
			CollectionUtils.replace(actions, customShuffleEnable, customShuffleDisable);
		} else {
			CollectionUtils.replace(actions, customShuffleDisable, customShuffleEnable);
		}

		setPlaybackState(new PlaybackStateCompat.Builder(state).build());
	}

	public void favoriteAddRemove(boolean add) {
		PlayableItem i = getCurrentItem();
		PlayableItem song = favoritable();
		if ((i == null) || (song == null)) return;

		Favorites favorites = lib.getFavorites();
		DiagnosticLog.log(LogCat.HOST, add ? "favorite added" : "favorite removed", "id=" + song.getOrigId(), "session=" + i.getId());
		PlaybackStateCompat state = getPlaybackState();
		List<PlaybackStateCompat.CustomAction> actions = state.getCustomActions();

		if (add) CollectionUtils.replace(actions, customFavoritesAdd, customFavoritesRemove);
		else CollectionUtils.replace(actions, customFavoritesRemove, customFavoritesAdd);

		if (add) favorites.addItem(song);
		else favorites.removeItem(song);

		if (i.getParent() == favorites) {
			favorites.getQueue().main().onSuccess(q -> {
				if (i != getCurrentItem()) return;
				publishQueue(q);
				String id = i.getId();

				for (QueueItem qi : q) {
					if (id.equals(qi.getDescription().getMediaId())) {
						PlaybackStateCompat.Builder b = new PlaybackStateCompat.Builder(state);
						b.setActiveQueueItemId(qi.getQueueId()).build();
						setPlaybackState(b.build());
					}
				}
			});
		} else {
			setPlaybackState(new PlaybackStateCompat.Builder(state).build());
		}
	}

	@Override
	public void onSkipToQueueItem(long queueId) {
		PlayableItem pi = getListItem();
		if (pi == null) return;

		playerTask.cancel();
		// A song of the Music queue, whichever player is to play it.
		if ((pi.getParent() instanceof me.aap.fermata.addon.music.MusicQueue q)) {
			List<MusicTrackItem> l = q.getPlayOrder();
			if ((queueId >= 0) && (queueId < l.size())) MusicPlayer.playQueued(this, l.get((int) queueId));
			return;
		}
		playerTask = skipToQueueItem(pi, queueId);
	}

	private FutureSupplier<Void> skipToQueueItem(PlayableItem pi, long queueId) {
		return pi.getParent().getChildren().then(children -> {
			if ((queueId < 0) || (queueId >= children.size())) return completedNull();

			Item i = children.get((int) queueId);
			if (i instanceof PlayableItem) return completed((PlayableItem) i);
			else if (i instanceof BrowsableItem) return ((BrowsableItem) i).getFirstPlayable();
			else return completedNull();
		}).then(this::prepareItem).then(i -> {
			if (i == null) return completedVoid();

			PlaybackStateCompat state = getPlaybackState();
			PlaybackStateCompat.Builder b = new PlaybackStateCompat.Builder(state);
			b.setState(PlaybackStateCompat.STATE_SKIPPING_TO_QUEUE_ITEM, state.getPosition(),
					state.getPlaybackSpeed());
			setPlaybackState(b.build());
			playPreparedItem(i, 0);
			return completedVoid();
		});
	}

	@Override
	public void onSetShuffleMode(int shuffleMode) {
		shuffleEnableDisable(shuffleMode != SHUFFLE_MODE_NONE);
	}

	@Override
	public void onSetRepeatMode(int repeatMode) {
		PlayableItem i = getCurrentItem();
		if (i == null) return;

		BrowsableItemPrefs p = i.getParent().getPrefs();

		switch (repeatMode) {
			case PlaybackStateCompat.REPEAT_MODE_INVALID, REPEAT_MODE_NONE -> {
				p.setRepeatItemPref(null);
				p.setRepeatPref(false);
			}
			case REPEAT_MODE_ONE -> {
				p.setRepeatItemPref(i.getId());
				p.setRepeatPref(false);
			}
			case REPEAT_MODE_ALL, REPEAT_MODE_GROUP -> {
				p.setRepeatItemPref(null);
				p.setRepeatPref(true);
			}
		}
	}

	@Override
	public void onSetPlaybackSpeed(float speed) {
		MediaEngine eng = getEngine();
		if (eng != null) eng.setSpeed(speed);
	}

	@Override
	public void onEngineBuffering(MediaEngine engine, int percent) {
		// Mid-playback the session stays "playing"; only the UI shows the stall.
		BufferingIndicator.setBuffering(true);
		if (isPlaying()) return;
		PlaybackStateCompat state = new PlaybackStateCompat.Builder().setActions(SUPPORTED_ACTIONS)
				.setState(STATE_BUFFERING, 0, 1.0f).build();
		setPlaybackState(state);
	}

	@Override
	public void onEngineBufferingCompleted(MediaEngine engine) {
		BufferingIndicator.setBuffering(false);
	}

	@Override
	public void onEnginePrepared(MediaEngine engine) {
		playerTask.cancel();
		PlayableItem i = engine.getSource();
		if (i != null) onEnginePrepared(engine, i);
	}

	private void onEnginePrepared(MediaEngine engine, PlayableItem i) {
		long pos = lib.getLastPlayedPosition(i);

		if (pos > 0) {
			FutureSupplier<Long> dur = i.getDuration();

			if (dur.isDone()) {
				// 0: not known (a song played for the first time without its page).
				long d = dur.get(() -> 0L);
				if ((d <= 0) || (pos <= d)) engine.setPosition(pos);
			} else {
				dur.main().onSuccess(d -> {
					if ((this.engine != engine) || (engine.getSource() != i)) return;
					engine.setPosition(((d > 0) && (pos > d)) ? 0 : pos);
				});
			}
		}

		float speed = getSpeed(i);
		runWithRetry(() -> setAudiEffects(engine, i));

		if (playOnPrepared) {
			setLastPlayed(i, pos);
			start(engine, speed);
		} else {
			setPlayingState(engine, false, pos, speed);
		}
	}

	@Override
	public void onEngineStarted(MediaEngine engine) {
		PlayLog.started(engine.getClass().getSimpleName(), engine.getSource());
		me.aap.fermata.ui.transition.TransitionController.onTrackStarted(engine);
		BufferingIndicator.setBuffering(false);
		resumeItem = null;
		preloadedId = null;
		handOverFrom = null;
		unplayable = 0;
		firstUnplayable = null;
		if ((engine.getId() != MediaPrefs.MEDIA_ENG_YT) && (engine.getSource() instanceof MusicTrackItem t)) t.directWorks();
		engine.getPosition().and(engine.getSpeed()).main().onSuccess(h -> {
			// Another engine took over while the position was fetched: not this one's state to publish.
			if ((engine != getEngine()) || (engine.getSource() == null)) return;
			setPlayingState(engine, true, h.value1, h.value2);
			// A track played in its own player is otherwise only recorded when paused or stopped, so
			// closing the app (or the car dropping the connection) mid-song left the previous track as
			// the one to resume -- opened again at its very end, then swapped for the real one a moment
			// later, which is the stutter at start-up.
			PlayableItem i = engine.getSource();
			if ((engine == getEngine()) && (i != null) && i.isExternal()) setLastPlayed(i, h.value1);
		});
		learnLength(engine, engine.getSource(), 0);
	}

	/**
	 * The length a song started without. It is read once, when the song starts, and a YouTube page (or a stream just opened) may not
	 * know it by then: the car showed "0:20 / 0:00" for the whole song and had nothing to seek in. Asked for again until it is known.
	 */
	private void learnLength(MediaEngine engine, @Nullable PlayableItem i, int attempt) {
		if ((i == null) || (i instanceof StreamItem) || (attempt >= LENGTH_AGAIN_MS.length)) return;
		handler.postDelayed(() -> {
			if ((engine != getEngine()) || (engine.getSource() != i)) return;
			MediaMetadataCompat m = metadata;
			boolean out = (m != null) && (metadataItem == getCurrentItem());
			if (out && (m.getLong(METADATA_KEY_DURATION) > 0)) return;
			engine.getDuration().main().onCompletion((d, err) -> {
				if ((engine != getEngine()) || (engine.getSource() != i)) return;
				MediaMetadataCompat now = metadata;
				PlayableItem cur = getCurrentItem();
				if ((d == null) || (d <= 0) || (now == null) || (metadataItem != cur)) {
					learnLength(engine, i, attempt + 1);
					return;
				}
				if (now.getLong(METADATA_KEY_DURATION) > 0) return;
				DiagnosticLog.log(LogCat.META, "length known late", "sec=" + (d / 1000), "attempt=" + attempt, "item=" + i);
				publishMetadata(new MediaMetadataCompat.Builder(now).putLong(METADATA_KEY_DURATION, d).build(), cur);
				// The item's own too: the app's seek bar asks it, and is told by the state going out again.
				i.setDuration(d).main().onSuccess(v -> {
					if ((engine == getEngine()) && (engine.getSource() == i)) refreshButtons();
				});
			});
		}, LENGTH_AGAIN_MS[attempt]);
	}

	@Override
	public void onEngineNearEnd(MediaEngine engine, long left) {
		if ((engine != getEngine()) || !isPlaying()) return;
		PlayableItem next = nextAhead(engine);
		boolean join = canJoin(engine, engine.getSource(), next);
		// Asked again each time, so a queue, Repeat or sleep timer changed meanwhile is followed. Not begun in the last
		// moments, when the player may be done with this track already.
		if (!join) engine.setNext(null);
		else if (left > 2500) engine.setNext(next);
		// Measured now, so that it starts at its right volume whether it is joined or not.
		if ((next != null) && lib.getPrefs().getNormalizePref() && (!next.isVideo() || YtOffline.isDownloadedYoutube(next))) {
			Loudness.get().prefetch(next);
		}
		// A streamed song after one from the phone: YouTube's page gets it ready (when its setting says so).
		String id = ((next instanceof MusicTrackItem t) && !t.isDownloaded()) ? t.getVideoId() : null;
		if ((id == null) || id.equals(preloadedId)) return;
		preloadedId = id;
		me.aap.fermata.addon.music.MusicPlayer.preloadYoutube(id);
	}

	// The streamed song YouTube's page was last asked to get ready, see onEngineNearEnd().
	@Nullable
	private String preloadedId;

	/** What plays by itself after {@code engine}'s track, or null when nothing does or it can't be told without side effects. */
	@Nullable
	private PlayableItem nextAhead(MediaEngine engine) {
		PlayableItem i = engine.getSource();
		if ((i == null) || (i instanceof StreamItem) || playbackTimerWaitingForTrackEnd) return null;
		BrowsableItemPrefs p = i.getParent().getPrefs();
		if (!p.getPlayNextPref()) return null;
		// Outside the Music tab, asking a shuffled list for its next item takes it.
		if (p.getShufflePref() && !(i instanceof MusicTrackItem)) return null;
		FutureSupplier<PlayableItem> f = getNextPlayable(i);
		PlayableItem next = f.isDoneNotFailed() ? f.peek() : null;
		if (next == null) return null;
		FutureSupplier<Void> src = next.prepareSource();
		return src.isDoneNotFailed() ? next : null;
	}

	/** Why {@code next} can't follow {@code cur} in the same player without a gap; null if it can: two files heard, not watched, set up alike. */
	@Nullable
	private String whyNotJoined(MediaEngine engine, PlayableItem cur, @Nullable PlayableItem next) {
		if (!engine.supportsNext()) return "the player can't: " + engine.getClass().getSimpleName();
		if (hasCustomEngineProvider()) return "cast";
		if (next == null) return "no next song known";
		if (!isJoinable(cur)) return "not a sound file: " + cur;
		if (!isJoinable(next)) return "not a sound file: " + next;
		if (next.getParent() != cur.getParent()) return "another folder";
		boolean track = cur instanceof MusicTrackItem;
		if (track != (next instanceof MusicTrackItem)) return "another kind of item";
		if (!YtOffline.isDownloadedYoutube(next) && (getEngineManager().getAudioEngine(next) != engine.getId())) return "another player is set for it";
		if (!track && (cur.getPrefs().getBooleanPref(me.aap.fermata.addon.SubGenAddon.ENABLED) ||
				next.getPrefs().getBooleanPref(me.aap.fermata.addon.SubGenAddon.ENABLED))) return "subtitles are generated";
		if ((next != cur) && (lib.getLastPlayedPosition(next) > 0)) return "it goes on from where it was left";
		return (getSpeed(cur) == getSpeed(next)) ? null : "another speed";
	}

	// What was last said about two songs that are not joined.
	@Nullable
	private String notJoinedLogged;

	private boolean canJoin(MediaEngine engine, PlayableItem cur, @Nullable PlayableItem next) {
		if (!lib.getPrefs().getGaplessPref()) return false;
		String why = whyNotJoined(engine, cur, next);
		if (why == null) return true;
		String said = cur + "/" + next + "/" + why;
		if (!said.equals(notJoinedLogged)) {
			notJoinedLogged = said;
			DiagnosticLog.log(LogCat.ENGINE, "songs not joined", "item=" + cur, "next=" + next, "why=" + why);
		}
		return false;
	}

	private static boolean isJoinable(PlayableItem i) {
		if (i.isVideo() || i.isStream() || i.isNetResource() || i.isTimerRequired() || (i.getOffset() > 0)) return false;
		return !(i instanceof MusicTrackItem t) || ((t.getVideoId() == null) ? (t.getSource() != null) : t.isDownloaded());
	}

	@Override
	public void onEngineMovedOn(MediaEngine engine, PlayableItem from) {
		if (engine != getEngine()) return;
		PlayableItem i = engine.getSource();
		PlayLog.begin("joined", "item=" + from);
		PlayLog.step("next resolved", "next=" + i);
		playerTask.cancel();
		fallbackStage = 0;
		getEngineManager().resetFreshTried();
		if (!from.isExternal()) from.getPrefs().setPositionPref(0);
		setLastPlayed(i, 0);
		runWithRetry(() -> setAudiEffects(engine, i));
		onEngineStarted(engine);
		if (playbackTimerWaitingForTrackEnd) {
			// The sleep timer ran out in the song's very last moment.
			playbackTimerWaitingForTrackEnd = false;
			playbackTimerFinishTrack = false;
			onStop(true);
			fireBroadcastEvent(l -> l.onPlaybackTimerChanged(this));
		}
	}

	/** {@code engine} plays on, only its clock jumped: the state's position, without the metadata and cover again. */
	public void syncPosition(MediaEngine engine) {
		engine.getPosition().main().onSuccess(pos -> {
			if ((engine != getEngine()) || !isPlaying()) return;
			PlaybackStateCompat state = getPlaybackState();
			setPlaybackState(new PlaybackStateCompat.Builder(state)
					.setState(state.getState(), pos, state.getPlaybackSpeed()).build());
		});
	}

	// How many engines this play has already been handed on to after an error, see onEngineError().
	private int fallbackStage;

	// Bumped by every setPlayingState(): what an earlier one still has to publish when its metadata
	// loads (a YouTube video's, after a local file took over) is dropped.
	private volatile int metaEpoch;

	private void setPlayingState(MediaEngine engine, boolean playing, long pos, float speed) {
		PlayableItem i = engine.getSource();
		final int epoch = ++metaEpoch;
		BrowsableItemPrefs prefs = i.getParent().getPrefs();
		int shuffle = prefs.getShufflePref() ? SHUFFLE_MODE_ALL : SHUFFLE_MODE_NONE;
		int repeat;

		if (prefs.getRepeatPref()) {
			repeat = REPEAT_MODE_ALL;
		} else if (i.getId().equals(prefs.getRepeatItemPref())) {
			repeat = REPEAT_MODE_ONE;
		} else {
			repeat = REPEAT_MODE_NONE;
		}

		session.setRepeatMode(repeat);
		session.setShuffleMode(shuffle);

		PlayableItem listed = (engine == getEngine()) ? getListItem() : i;
		FutureSupplier<Long> getQid = ((listed == null) ? i : listed).getQueueId();
		syncSessionQueue();
		Holder<MediaMetadataCompat> mdHolder = new Holder<>();
		Holder<Consumer<MediaMetadataCompat>> update = new Holder<>(mdHolder::set);

		FutureSupplier<Void> load = i.getMediaData().main().then(md1 -> {
			update.get().accept(md1);

			return getQid.then(qid -> i.getMediaDescription().main().then(dsc -> {
				if ((getCurrentItem() != i) || (epoch != metaEpoch)) return completedVoid();
				MediaMetadataCompat.Builder b = new MediaMetadataCompat.Builder(md1);
				FutureSupplier<MediaMetadataCompat> md2 = buildMetadata(i, b, md1, dsc);

				if (md2.isDone()) {
					update.get().accept(md2.get(b::build));
					return completedVoid();
				} else {
					update.get().accept(b.build());
					return md2.main().then(md3 -> {
						update.get().accept(md3);
						return completedVoid();
					});
				}
			}));
		});

		MediaMetadataCompat md;

		if (load.isDone() && !load.isFailed()) {
			md = mdHolder.get();
			assertNotNull(md);
		} else {
			MediaMetadataCompat.Builder b = new MediaMetadataCompat.Builder();
			// getName() rather than getResource().getName(): identical for every item that doesn't
			// override it (Item#getName()'s default IS the resource name), but an item whose resource
			// isn't a user-facing thing -- YouTube's, whose resource is the <video> element's opaque
			// blob: source -- can now supply something readable for this placeholder, which is what
			// the notification and control panel show until the real metadata below resolves.
			b.putString(METADATA_KEY_DISPLAY_TITLE, i.getName());
			md = b.build();
			update.set(m -> engine.getPosition().main().onSuccess(position -> {
				if ((getCurrentItem() != i) || (epoch != metaEpoch)) return;
				PlaybackStateCompat s =
						createPlayingState(i, !isPlaying(), getQid.peek(0L), position, speed);
				publishMetadata(m, i);
				setPlaybackState(s);
			}));
		}

		PlaybackStateCompat s = createPlayingState(i, !playing, getQid.peek(0L), pos, speed);
		publishMetadata(md, i);
		DiagnosticLog.log(LogCat.META, "session metadata", "item=" + i, "title=" + md.getString(METADATA_KEY_DISPLAY_TITLE), "loaded=" + load.isDone());
		setPlaybackState(s);
	}

	private FutureSupplier<MediaMetadataCompat> buildMetadata(PlayableItem item,
																														MediaMetadataCompat.Builder b,
																														MediaMetadataCompat meta,
																														MediaDescriptionCompat dsc) {
		ifNotNull(dsc.getTitle(), t -> b.putString(METADATA_KEY_DISPLAY_TITLE, t.toString()));
		CharSequence sub = dsc.getSubtitle();
		// No subtitle of its own (a YouTube video): the artist/channel. Android Auto shows only the
		// display subtitle once a display title is set, never falling back to the artist itself,
		// so without this the channel shows in the phone's notification but not on the car.
		if ((sub == null) || (sub.length() == 0)) sub = meta.getString(METADATA_KEY_ARTIST);
		if ((sub == null) || (sub.length() == 0)) sub = meta.getString(METADATA_KEY_ALBUM);
		// A downloaded video played from Favorites or a playlist has neither: the channel and the length
		// it was downloaded with, so the media card names the artist and shows the time like a track's.
		String dlId = YtDownloads.videoIdOf(item);
		YtDownloads.Entry dl = (dlId == null) ? null : YtDownloads.get().getEntry(dlId);
		if (dl != null) {
			if (((sub == null) || (sub.length() == 0)) && (dl.artist != null) && !dl.artist.isEmpty()) {
				sub = MusicTrackItem.cleanArtist(dl.artist);
			}
			if ((meta.getLong(METADATA_KEY_DURATION) <= 0) && (dl.durationMs > 0)) {
				b.putLong(METADATA_KEY_DURATION, dl.durationMs);
			}
		}
		if ((sub != null) && (sub.length() > 0)) b.putString(METADATA_KEY_DISPLAY_SUBTITLE, sub.toString());
		if (meta.getBitmap(METADATA_KEY_ALBUM_ART) != null) return completed(b.build());

		String art = meta.getString(METADATA_KEY_ALBUM_ART_URI);

		if (art != null) {
			b.putString(METADATA_KEY_ALBUM_ART_URI, null);
			return lib.getBitmap(art).then(bm -> {
				DiagnosticLog.log(LogCat.META, "album art", "size=" + ((bm == null) ? null : bm.getWidth() + "x" + bm.getHeight()));
				String vid = (bm == null) ? YtDownloads.thumbnailVideoId(art) : null;
				if (vid == null) {
					b.putBitmap(METADATA_KEY_ALBUM_ART, (bm != null) ? bm : getDefaultImage());
					return completed(b.build());
				}
				// No thumbnail (no connection) for a downloaded video: its saved one, or a picture out of its file, rather
				// than the small default image the media card blows up and blurs.
				return me.aap.utils.app.App.get().getExecutor()
						.submitTask(() -> YtDownloads.get().localArt(vid)).then(fr -> {
							b.putBitmap(METADATA_KEY_ALBUM_ART, (fr != null) ? fr : getDefaultImage());
							return completed(b.build());
						});
			});
		}

		Uri uri = dsc.getIconUri();

		if (uri != null) {
			return lib.getBitmap(uri.toString()).then(bm -> {
				b.putBitmap(METADATA_KEY_ALBUM_ART, (bm != null) ? bm : getDefaultImage());
				return completed(b.build());
			});
		}

		b.putBitmap(METADATA_KEY_ALBUM_ART, getDefaultImage());
		return completed(b.build());
	}

	@Override
	public void onEngineEnded(MediaEngine engine) {
		// A closed or replaced engine reporting late must not move the session on.
		if (engine != getEngine()) {
			PlayLog.step("end ignored, not the current engine", "ended=" + engine, "current=" + getEngine());
			return;
		}
		// The page's own report already opened it; a local engine's end opens it here.
		PlayLog.begin("engine", "engine=" + engine.getClass().getSimpleName(), "item=" + engine.getSource());
		BufferingIndicator.setBuffering(false);
		playerTask.cancel();

		if (playbackTimerWaitingForTrackEnd) {
			// The sleep timer ran out mid-song and the song was allowed to finish: stop here rather
			// than moving on to the next track.
			playbackTimerWaitingForTrackEnd = false;
			playbackTimerFinishTrack = false;
			DiagnosticLog.log(LogCat.TIMER, "song ended: playback stopped", "item=" + engine.getSource());
			PlayLog.finish("sleep timer");
			PlayableItem i = engine.getSource();
			if (i != null) setLastPlayed(i, 0);
			playerTask = onStop(false);
			fireBroadcastEvent(l -> l.onPlaybackTimerChanged(this));
			return;
		}

		try {
			playerTask = engineEnded(engine);
		} catch (RuntimeException ex) {
			// Used to escape to the engine's callback with nothing said and nothing playing.
			PlayLog.warn("moving on threw", "item=" + engine.getSource(), "cause=" + describe(ex));
			Log.e(ex, "Failed to move on after the end of a track");
			endFailed(engine, engine.getSource(), ex);
		}
	}

	/** How many times in a row the move on after a song's natural end failed and was tried again. */
	private int endRetries;
	private static final int END_RETRIES_MAX = 2;
	private static final long END_RETRY_DELAY_MS = 2500;

	private FutureSupplier<?> engineEnded(MediaEngine engine) {
		PlayableItem i = engine.getSource();
		PlayLog.step("resolving next", "item=" + i, "playNext=" + playNextOf(i));

		if (i != null) {
			if (i instanceof StreamItem) {
				Log.w("Failed to play stream? Retrying ", i);
				movingOn = true;
				playItem(i, 0);
				movingOn = false;
				return playerTask;
			}

			if (i.isVideo()) i.getPrefs().setWatchedPref(true);

			if (!i.getParent().getPrefs().getPlayNextPref()) {
				PlayLog.finish("play next is off", "item=" + i);
				onStop(true);
				return completedVoid();
			}

			FutureSupplier<Void> f = getNextPlayable(i).then(this::prepareNext).then(next -> {
				PlayLog.step("next resolved", "next=" + next);
				endRetries = 0;
				if (next != null) {
					skipTo(true, next, true);
				} else {
					PlayLog.finish("no next song", "item=" + i);
					onStop(false);
					setLastPlayed(i, 0);
				}

				return completedVoid();
			});
			// Used to vanish without a trace: a next track that could not be resolved or prepared (a
			// connection that gave out in the car, a source that failed) left the song's end as the
			// last thing that happened, with nothing playing and nothing said.
			f.onFailure(err -> endFailed(engine, i, err));
			return f;
		} else {
			PlayLog.finish("engine had no item");
			onStop(false);
			return completedVoid();
		}
	}

	private static String playNextOf(@Nullable PlayableItem i) {
		try {
			return (i == null) ? "null" : String.valueOf(i.getParent().getPrefs().getPlayNextPref());
		} catch (RuntimeException ex) {
			return "unknown (" + ex + ")";
		}
	}

	/** Going on after a song's end failed: said in the diagnostic log, tried again twice, then stopped cleanly. */
	private void endFailed(MediaEngine engine, PlayableItem ended, Throwable err) {
		if (isCancellation(err)) return;
		PlayLog.warn("moving on failed", "item=" + ended, "attempt=" + endRetries, "cause=" + describe(err));
		if ((engine != getEngine()) || (endRetries >= END_RETRIES_MAX)) {
			if (engine == getEngine()) {
				endRetries = 0;
				PlayLog.finish("gave up after retries", "item=" + ended);
				onStop(false);
			}
			return;
		}
		endRetries++;
		handler.postDelayed(() -> {
			// Nothing else happened meanwhile: the same song is still the one that ended.
			if ((engine != getEngine()) || (engine.getSource() != ended)) return;
			PlayLog.step("trying again", "item=" + ended, "attempt=" + endRetries);
			playerTask.cancel();
			playerTask = engineEnded(engine);
		}, END_RETRY_DELAY_MS);
	}

	@Override
	public void onVideoSizeChanged(MediaEngine engine, int width, int height) {
		VideoView v = getVideoView();
		if (v != null) v.setSurfaceSize(engine);
		// A local file's quality is its picture size: the Quality button and tile read it again.
		me.aap.fermata.ui.view.QualityIcon.expire();
		if (v != null) {
			me.aap.fermata.ui.activity.MainActivityDelegate.get(v.getContext()).fireBroadcastEvent(
					me.aap.utils.ui.activity.ActivityListener.FRAGMENT_CONTENT_CHANGED);
		}
	}

	@Override
	public void onSubtitleStreamChanged(MediaEngine engine, @Nullable SubtitleStreamInfo info) {
		fireBroadcastEvent(l -> l.onSubtitleStreamChanged(this, info));
	}

	@Override
	public void onEngineError(MediaEngine engine, Throwable ex) {
		BufferingIndicator.setBuffering(false);
		// A closed or replaced engine reporting late: the current one is not to be swapped for it.
		if (engine != getEngine()) return;
		String msg;
		PlayableItem i = engine.getSource();

		if (TextUtils.isEmpty(ex.getLocalizedMessage())) {
			msg = lib.getContext().getResources().getString(R.string.err_failed_to_play, i);
		} else {
			msg = lib.getContext().getResources()
					.getString(R.string.err_failed_to_play_cause, i, ex.getLocalizedMessage());
		}

		Log.w(ex, msg);
		DiagnosticLog.e(LogCat.ENGINE, "engine error", "engine=" + engine.getClass().getSimpleName(), "item=" + i, "cause=" + describe(ex), "location=" + ((i == null) ? null : safeHost(i)));

		if (retryDirect(engine, i)) return;

		if (tryAnotherEngine && (engine.getSource() != null) &&
				(engine.getId() != MediaPrefs.MEDIA_ENG_YT)) {
			// The next engine carries on from where this one gave out, not from the start.
			Long failedAt = engine.getPosition().peek();
			if ((failedAt != null) && (failedAt > 1000)) setLastPlayed(i, failedAt);
			this.engine = getEngineManager().createAnotherEngine(engine, this);

			if (this.engine != null) {
				Log.i("Trying another engine: ", this.engine);
				// A downloaded file given a fresh ExoPlayer may still be given the platform player after it.
				// Only the first fallback (the fresh ExoPlayer) may be followed by one more.
				tryAnotherEngine = (fallbackStage++ == 0) && (engine.getId() == MediaPrefs.MEDIA_ENG_EXO) &&
						YtOffline.isDownloadedYoutube(i);
				if (i.isVideo() && (videoView != null)) this.engine.setVideoView(getVideoView());
				ensureAudioEffectsBeforePrepare(this.engine, i);
				this.engine.prepare(i);
				return;
			}
		}

		if (skipUnplayable(engine, i)) return;

		// No connection, and no window for YouTube's page: something downloaded if the user wants that, else the song waits,
		// paused where it was, for Play.
		if ((engine.getId() == MediaPrefs.MEDIA_ENG_YT) && (i instanceof MusicTrackItem) && (getAssistant() == this)) {
			boolean online = me.aap.fermata.util.NetworkState.isOnline();
			if (!online && playStoredWithoutWindow()) return;
			this.engine = null;
			engine.releaseAudioFocus(audioManager, audioFocusReq);
			engine.close();
			if (online && ((MusicTrackItem) i).isRefused()) {
				// Not the connection's trouble. The song that was asked for waits, not the last of those tried after it.
				PlayableItem first = (firstUnplayable != null) ? firstUnplayable : i;
				firstUnplayable = null;
				unplayable = 0;
				DiagnosticLog.w(LogCat.ENGINE, "needs the app's window", "item=" + first, "last=" + i);
				setResumeState(first, (first == i) ? askedPos : 0);
				setPlaybackState(new PlaybackStateCompat.Builder(getPlaybackState()).setErrorMessage(PlaybackStateCompat.ERROR_CODE_APP_ERROR,
						lib.getContext().getString(R.string.car_youtube_needs_app, first.getName())).build());
				return;
			}
			setResumeState(i, askedPos);
			setPlaybackState(new PlaybackStateCompat.Builder(getPlaybackState())
					.setErrorMessage(PlaybackStateCompat.ERROR_CODE_APP_ERROR, msg).build());
			// A connection that is there but lets nothing through is only found out by a try, which takes a while.
			me.aap.fermata.util.NetworkState.hintFailure();
			failedItem = i;
			handler.removeCallbacks(goOnStored);
			handler.postDelayed(goOnStored, me.aap.fermata.ytdl.OfflineFallback.stallMs());
			return;
		}

		PlaybackStateCompat state = new PlaybackStateCompat.Builder().setActions(SUPPORTED_ACTIONS)
				.setState(STATE_ERROR, 0, 1.0f)
				.setErrorMessage(PlaybackStateCompat.ERROR_CODE_UNKNOWN_ERROR, msg).build();
		setPlaybackState(state);
		onStop(true);
	}

	/** Where the item playing was asked to start: a direct stream refused before its first sound starts there again. */
	private long askedPos;
	// What could not be played without a window, and what looks some time later whether it was the connection.
	@Nullable
	private PlayableItem failedItem;
	private final Runnable goOnStored = () -> {
		PlayableItem i = failedItem;
		failedItem = null;
		if ((i == null) || (resumeItem != i) || (getEngine() != null) || (getAssistant() != this) ||
				me.aap.fermata.util.NetworkState.isOnline()) return;
		playStoredWithoutWindow();
	};

	/**
	 * A YouTube song played directly whose address was refused (they are at times, for all the addresses of one kind): the same
	 * song again from another address, where it used to be passed over for the next one.
	 */
	private boolean retryDirect(MediaEngine engine, @Nullable PlayableItem i) {
		if (!(i instanceof MusicTrackItem t) || (engine.getId() == MediaPrefs.MEDIA_ENG_YT) || !t.retryDirect()) return false;
		Long at = engine.getPosition().peek();
		long pos = ((at != null) && (at > 1000)) ? at : askedPos;
		DiagnosticLog.w(LogCat.ENGINE, "direct stream refused, another address", "item=" + i, "pos=" + (pos / 1000) + 's');
		this.engine = null;
		engine.close();
		MusicPlayer.startWithoutWindow(this, t, pos);
		return true;
	}

	// Files of the Music tab's queue that no engine could play, one after another, see skipUnplayable().
	private int unplayable;
	@Nullable
	private PlayableItem firstUnplayable;
	private static final int UNPLAYABLE_MAX = 3;

	/**
	 * A song of the Music tab's queue whose file no engine can play (damaged, gone): the music goes on with the next one, where
	 * it used to stop. Not more than a few in a row, and not for a streamed song (its trouble is the connection's), but for one
	 * that YouTube lets only its page play when there is no window for it.
	 */
	private boolean skipUnplayable(MediaEngine engine, @Nullable PlayableItem i) {
		if (!(i instanceof MusicTrackItem t) || (unplayable >= UNPLAYABLE_MAX)) return false;
		if ((engine.getId() == MediaPrefs.MEDIA_ENG_YT) &&
				(!t.isRefused() || (getAssistant() != this) || !me.aap.fermata.util.NetworkState.isOnline())) return false;
		BrowsableItemPrefs p = i.getParent().getPrefs();
		if (!p.getPlayNextPref() || i.getId().equals(p.getRepeatItemPref())) return false;
		PlayableItem next = getNextPlayable(i).peek();
		if ((next == null) || (next == i)) return false;
		if (unplayable++ == 0) firstUnplayable = i;
		DiagnosticLog.w(LogCat.ENGINE, "unplayable song skipped", "item=" + i, "next=" + next, "inARow=" + unplayable);
		me.aap.fermata.ui.view.TopToast.show(me.aap.fermata.R.drawable.next, R.string.err_failed_to_play, i.getName());
		MediaEngine cur = getEngine();
		this.engine = null;
		if (cur != null) cur.close();
		playItem(next, 0);
		return true;
	}

	/** The whole cause chain, for the diagnostic log -- the top-level message is often empty. */
	private static String describe(Throwable ex) {
		StringBuilder sb = new StringBuilder();
		for (Throwable t = ex; (t != null) && (sb.length() < 600); t = t.getCause()) {
			if (sb.length() != 0) sb.append(" <- ");
			sb.append(t.getClass().getSimpleName()).append(": ").append(t.getMessage());
			if (t.getCause() == t) break;
		}
		return sb.toString();
	}

	/** Scheme and host of the item's location only -- stream URLs carry long-lived tokens. */
	private static String safeHost(PlayableItem i) {
		try {
			Uri u = i.getLocation();
			return u.getScheme() + "://" + u.getHost();
		} catch (Throwable ex) {
			return String.valueOf(ex);
		}
	}

	@Override
	public void accept(SubGrid.Position position, Subtitles.Text text) {
		// Only the playing item's own metadata: this used to re-publish whatever was set last, which could
		// be a restored item's from long before (the media card then named a track not playing).
		if ((metadata == null) || (metadataItem != getCurrentItem()) ||
				(position != SubGrid.Position.BOTTOM_CENTER && position != SubGrid.Position.BOTTOM_LEFT))
			return;

		if (text == null) {
			if (publishedMetadata != metadata) publishMetadata(metadata);
			return;
		}

		String t1;
		String t2;
		if (text.getTranslation() != null) {
			t1 = text.getText();
			t2 = text.getTranslation();
		} else {
			var txt = text.getText().trim();
			int idx = txt.lastIndexOf(' ', txt.length() / 2);
			if (idx == -1) {
				t1 = txt;
				t2 = "";
			} else {
				t1 = txt.substring(0, idx);
				t2 = txt.substring(idx + 1);
			}
		}

		// The same text already out: nothing to publish.
		MediaMetadataCompat out = publishedMetadata;
		var t = (out == null) ? null : out.getText(METADATA_KEY_DISPLAY_TITLE);
		var s = (out == null) ? null : out.getText(METADATA_KEY_DISPLAY_SUBTITLE);
		if (t1.equals(t == null ? "" : t.toString()) && t2.equals(s == null ? "" : s.toString()))
			return;
		var b = new MediaMetadataCompat.Builder(metadata);
		b.putString(MediaMetadataCompat.METADATA_KEY_DISPLAY_TITLE, t1);
		b.putString(MediaMetadataCompat.METADATA_KEY_DISPLAY_SUBTITLE, t2);
		// Published only: the item's own metadata stays as it is, to go back to without the text.
		publishMetadata(b.build());
	}

	// What the session was last given: the notification is built from it, not read back from the
	// session's controller, which can still answer with the previous item's for a moment after a
	// set (the media card then showed the track before).
	private volatile MediaMetadataCompat publishedMetadata;

	/** Only what belongs to the item playing right now goes out: a late answer for an earlier one is dropped. */
	private void publishMetadata(MediaMetadataCompat m, PlayableItem forItem) {
		// Nothing plays yet for what was restored paused at the start.
		if ((forItem != getCurrentItem()) && (forItem != getResumeItem())) {
			DiagnosticLog.log(LogCat.META, "stale metadata dropped", "for=" + forItem, "playing=" + getCurrentItem());
			return;
		}
		metadata = m;
		metadataItem = forItem;
		publishMetadata(m);
	}

	private void publishMetadata(MediaMetadataCompat m) {
		publishedMetadata = m;
		sendMetadata();
	}

	/** With a square cover while a car's media screen is used, which puts a wide one small in the middle of its place. */
	private MediaMetadataCompat forCar(MediaMetadataCompat m) {
		CarBrowser car = service.carBrowser;
		Bitmap bm = ((car == null) || !car.isInUse()) ? null : m.getBitmap(METADATA_KEY_ALBUM_ART);
		if (bm == null) return m;
		if (squareOf != bm) {
			square = me.aap.fermata.provider.CoverArt.square(bm);
			squareOf = bm;
		}
		return (square == bm) ? m : new MediaMetadataCompat.Builder(m).putBitmap(METADATA_KEY_ALBUM_ART, square).build();
	}

	@Nullable
	private Bitmap squareOf;
	@Nullable
	private Bitmap square;

	@Nullable
	MediaMetadataCompat getPublishedMetadata() {
		return publishedMetadata;
	}

	private boolean takeFocus(MediaEngine eng, PlayableItem i) {
		service.beforePlay(i);
		if (eng.requestAudioFocus(audioManager, audioFocusReq)) return true;
		DiagnosticLog.w(LogCat.FOCUS, "audio focus refused", "item=" + i, "foreground=" + FermataMediaService.isForeground());
		service.notPlaying();
		return false;
	}

	@Override
	public void onAudioFocusChange(int focusChange) {
		Log.i("Audio focus event received: ", focusChange);
		DiagnosticLog.logAndToast(LogCat.FOCUS, "audio focus changed", "change=" + focusChange, "playing=" + isPlaying());

		switch (focusChange) {
			case AUDIOFOCUS_GAIN:
				if (playOnAudioFocus) {
					playOnAudioFocus = false;
					goOn();
				} else if (isMuted) {
					isMuted = false;
					var eng = getEngine();
					if (eng != null) eng.unmute(getContext());
				}
				break;
			case AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK:
				break;
			case AUDIOFOCUS_LOSS_TRANSIENT:
				if (!isPlaying()) return;
				var eng = getEngine();
				if ((eng != null) && eng.muteOnTransientFocusLoss()) {
					isMuted = true;
					eng.mute(getContext());
					return;
				}
			default:
				if (isPlaying()) {
					playOnAudioFocus = true;
					awaitingFocus = focusChange == AUDIOFOCUS_LOSS_TRANSIENT;
					doPause();
				}

				break;
		}
	}

	// Counts playItem() calls, so a tapped item waiting for the sound to go out is dropped when another comes.
	private int playItemGen;

	// A list goes on by itself: what is started then was not asked for by the user.
	private boolean movingOn;

	public void playItem(PlayableItem i, long pos) {
		if (!movingOn) me.aap.fermata.discover.RadioPlayer.get().dropStart("other item");
		playerTask.cancel();
		int gen = ++playItemGen;
		MediaEngine eng = getEngine();
		// Another item while a local player plays (a tapped row, a queue track): its sound goes out first, as it does
		// for Next (skipWithFade); it used to be cut off. YouTube's page fades its own switch.
		if ((eng != null) && isPlaying() && (eng.getId() != MediaPrefs.MEDIA_ENG_YT) && (eng.getSource() != i)) {
			PlayableItem was = eng.getSource();
			long asked = SystemClock.uptimeMillis();
			eng.fadeOut(() -> {
				if ((gen != playItemGen) || (getEngine() != eng)) return;
				playItemNow(i, pos);
				// The new item never took over (it failed to prepare): the old one plays on, so its sound comes back.
				me.aap.utils.app.App.get().getHandler().postDelayed(() -> {
					// Not while YouTube's page is getting ready to take over (see watchHandOver()).
					if ((getEngine() == eng) && (eng.getSource() == was) && isPlaying() && (handedOverAt < asked)) eng.restoreVolume();
				}, 3000);
			});
			return;
		}
		playItemNow(i, pos);
	}

	private void playItemNow(PlayableItem i, long pos) {
		playerTask.cancel();
		lookingUp = false;
		listAskedFor = null;
		askedPos = Math.max(0, pos);
		playedBeforeItem = isPlaying();
		setLastPlayed(i, pos);
		PlaybackStateCompat state = new PlaybackStateCompat.Builder().setActions(SUPPORTED_ACTIONS)
				.setState(STATE_CONNECTING, 0, 1.0f).build();
		setPlaybackState(state);
		playerTask = prepareItem(i).onSuccess(pi -> playPreparedItem(i, pos));
	}

	/**
	 * Swaps the item the current engine reports as playing for {@code to} -- another item for the
	 * very same underlying media (e.g. a local video and the Music tab's audio-only track wrapping
	 * it) -- without re-preparing, so the sound never stops. Only possible when the engine supports
	 * it (see {@link MediaEngine#adoptSource}); returns false otherwise, and the caller falls back
	 * to a regular {@link #playItem} at the current position.
	 */
	public boolean switchItem(PlayableItem to) {
		MediaEngine eng = getEngine();
		if ((eng == null) || (eng.getSource() == null) || !eng.adoptSource(to)) return false;

		playerTask.cancel();
		if (!to.isVideo()) eng.setVideoView(null);
		else if (videoView != null) eng.setVideoView(getVideoView());

		boolean playing = isPlaying();
		eng.getPosition().and(eng.getSpeed()).main().onSuccess(h -> {
			if ((engine == eng) && (eng.getSource() == to))
				setPlayingState(eng, playing, h.value1, h.value2);
		});
		syncSessionQueue();
		return true;
	}

	private void playPreparedItem(PlayableItem i, long pos) {
		resumeItem = null;
		fallbackStage = 0;
		getEngineManager().resetFreshTried();
		// A YouTube video that is not on the phone is the YouTube tab's to play, from wherever it is
		// asked for (a Favorites entry whose download was removed, say): no other engine can play
		// the address of its watch page.
		if (!YtOffline.isDownloadedYoutube(i) && (handOverYoutube(i, pos) || playWithoutWindow(i, pos))) return;
		MediaEngine eng = getEngine();

		if (eng != null) {
			PlayableItem current = eng.getSource();

			if ((current != null) && !current.isExternal()) {
				if (current instanceof StreamItem) {
					playPreparedItem(eng, i, pos, current, 0);
				} else {
					eng.getPosition().main()
							.onSuccess(currentPos -> playPreparedItem(eng, i, pos, current, currentPos));
				}
				return;
			}
		}

		playPreparedItem(eng, i, pos, null, -1);
	}

	private void playPreparedItem(MediaEngine eng, PlayableItem i, long pos, PlayableItem current,
																long currentPos) {
		MediaEngine prev = eng;
		engine = eng = getEngineManager().createEngine(eng, i, this);
		// The YouTube page's player keeps playing when it is closed (on purpose, its page is shared):
		// another engine taking over has to silence it, whatever it plays (a library file, a Music
		// tab song), not only a downloaded video. Left playing, the two were heard together until the
		// page's next 'playing' event took the session back.
		if ((prev != null) && (prev != eng) && (prev.getId() == MediaPrefs.MEDIA_ENG_YT) &&
				((eng == null) || (eng.getId() != MediaPrefs.MEDIA_ENG_YT))) {
			prev.yieldToLocal();
		}

		if (eng == null) {
			if (current != null) setLastPlayed(current, currentPos);
			String msg =
					lib.getContext().getResources().getString(R.string.err_unsupported_source_type, i);
			PlaybackStateCompat state = new PlaybackStateCompat.Builder().setActions(SUPPORTED_ACTIONS)
					.setState(STATE_ERROR, 0, 1.0f)
					.setErrorMessage(PlaybackStateCompat.ERROR_CODE_UNKNOWN_ERROR, msg).build();
			setPlaybackState(state);
			return;
		}

		BrowsableItem p = i.getParent();
		boolean updateQueue = false;

		if (current != null) {
			setLastPlayed(current, currentPos);
			if (current.equals(i)) {
				if (pos != -1) eng.setPosition(pos);
			} else {
				setLastPlayed(i, pos);
				if (!p.equals(current.getParent())) updateQueue = true;
			}
		} else {
			updateQueue = true;
			setLastPlayed(i, pos);
		}

		if (i.isVideo() && (videoView != null)) engine.setVideoView(getVideoView());

		playOnPrepared = true;
		tryAnotherEngine = true;

		playOnAudioFocus = awaitingFocus = false;
		if (!takeFocus(eng, i)) {
			// (A call is on.) Kept paused: left "connecting", nothing could start it any more.
			engine = null;
			eng.stop();
			eng.close();
			setResumeState(i, Math.max(0, pos));
			return;
		}

		ensureAudioEffectsBeforePrepare(eng, i);
		eng.prepare(i);

		if (updateQueue) syncSessionQueue();
	}

	// ---- The list what plays belongs to, as the session's queue (Android Auto's Queue button) ----

	/** The list the session's queue was made from. */
	@Nullable
	private BrowsableItem queueOf;
	private int queueGen;
	/** The queue as the session has it. */
	@Nullable
	List<QueueItem> sessionQueue;
	/** Songs added, moved or taken out (a radio's come in after its first one plays), their artists found. */
	private final me.aap.fermata.addon.music.MusicQueue.Listener queueListener = q -> {
		if (this.queueOf == q) queueChanged();
	};
	private boolean queueChanging;

	private void queueChanged() {
		if (queueChanging) return;
		queueChanging = true;
		handler.postDelayed(() -> {
			queueChanging = false;
			if (queueOf == null) return;
			queueOf = null;
			syncSessionQueue();
		}, 400);
	}

	/** What plays, as an entry of its list: YouTube's page plays stand-ins that are in none. */
	@Nullable
	private PlayableItem getListItem() {
		MediaEngine eng = getEngine();
		if (eng == null) return null;
		PlayableItem i = eng.getSource();
		if (eng.getId() != MediaPrefs.MEDIA_ENG_YT) return i;
		PlayableItem q = eng.getQueueItem();
		return (q == null) ? i : q;
	}

	/** Gives the session the list what plays is in, if it has another one. */
	private void syncSessionQueue() {
		PlayableItem i = getListItem();
		BrowsableItem p = (i == null) ? null : i.getParent();
		if ((p == null) || (p == queueOf)) return;
		if (queueOf instanceof me.aap.fermata.addon.music.MusicQueue q) q.removeListener(queueListener);
		if (p instanceof me.aap.fermata.addon.music.MusicQueue q) q.addListener(queueListener);
		queueOf = p;
		int gen = ++queueGen;
		p.getQueue().main().onCompletion((q, err) -> {
			if ((gen != queueGen) || (getEngine() == null)) return;
			DiagnosticLog.d(LogCat.META, "session queue", "list=" + p, "songs=" + ((q == null) ? -1 : q.size()));
			publishQueue((q == null) ? new java.util.ArrayList<>() : q);
			// Which of them plays.
			PlayableItem now = getListItem();
			if (now == null) return;
			now.getQueueId().main().onSuccess(id -> {
				PlaybackStateCompat s = getPlaybackState();
				if ((gen != queueGen) || (now != getListItem()) || (s.getActiveQueueItemId() == id)) return;
				setPlaybackState(new PlaybackStateCompat.Builder(s).setActiveQueueItemId(id).build());
			});
		});
	}

	private void dropSessionQueue() {
		if (queueOf instanceof me.aap.fermata.addon.music.MusicQueue q) q.removeListener(queueListener);
		queueOf = null;
		queueGen++;
		sessionQueue = null;
		session.setQueue(null);
	}

	/** With square covers: a car shows them in a square, whatever their shape. */
	private void publishQueue(List<QueueItem> l) {
		List<QueueItem> out = new java.util.ArrayList<>(l.size());
		for (QueueItem i : l) {
			MediaDescriptionCompat d = i.getDescription();
			Uri u = d.getIconUri();
			if (u != null) {
				d = new MediaDescriptionCompat.Builder().setMediaId(d.getMediaId()).setTitle(d.getTitle()).setSubtitle(d.getSubtitle())
						.setIconUri(me.aap.fermata.provider.CoverArt.uri(u)).build();
			}
			out.add(new QueueItem(d, i.getQueueId()));
		}
		sessionQueue = out;
		session.setQueue(out);
	}

	private PlaybackStateCompat createPlayingState(PlayableItem i, boolean pause, long qid,
																								 long position, float speed) {
		return createPlayingState(i, pause ? STATE_PAUSED : PlaybackStateCompat.STATE_PLAYING, qid,
				position, speed);
	}

	/** Whether what plays can be the start of a radio: a YouTube song (whose session item may only be a placeholder). */
	private boolean offersRadio(PlayableItem i) {
		if (!me.aap.fermata.discover.RadioPlayer.isAvailable()) return false;
		if (YtDownloads.videoIdOf(i) != null) return true;
		MediaEngine eng = getEngine();
		return (eng != null) && (eng.getId() == MediaPrefs.MEDIA_ENG_YT);
	}

	private PlaybackStateCompat createPlayingState(PlayableItem i, int state, long qid,
																								 long position, float speed) {
		PlaybackStateCompat.Builder b = new PlaybackStateCompat.Builder().setActions(SUPPORTED_ACTIONS)
				.setState(state, position, speed).setActiveQueueItemId(qid);
		addButtons(b, i);
		return b.build();
	}

	/** The current playback position, extrapolated from the session state while playing. */
	public long getEstimatedPosition() {
		PlaybackStateCompat st = currentState;
		long pos = st.getPosition();
		if ((st.getState() == STATE_PLAYING) && (st.getLastPositionUpdateTime() > 0)) {
			pos += (long) ((SystemClock.elapsedRealtime() - st.getLastPositionUpdateTime()) *
					st.getPlaybackSpeed());
		}
		return Math.max(pos, 0);
	}

	private void setPlaybackState(PlaybackStateCompat newState) {
		PlaybackStateCompat state = withSkipActions(newState);
		PlaybackStateCompat prev = currentState;
		if ((prev == null) || (prev.getState() != state.getState())) {
			DiagnosticLog.log(LogCat.STATE, "playback state", "state=" + stateName(state.getState()), "pos=" + state.getPosition(), "item=" + getCurrentItem());
		}
		currentState = state;
		int st = state.getState();
		if ((st == STATE_PLAYING) && !played) {
			played = true;
			if (carConnected && !DiscoverPrefs.is(DiscoverPrefs.CAR_LAST)) sendMetadata();
		}
		PlaybackCalm.onState(st);
		// Paused, stopped, an error...: whatever was stalled isn't anymore. Not on the way to the next
		// item (skipping, connecting): its loading circle stays until it plays.
		if ((st != STATE_PLAYING) && (st != STATE_BUFFERING) && (st != STATE_SKIPPING_TO_NEXT) &&
				(st != STATE_SKIPPING_TO_PREVIOUS) && (st != STATE_CONNECTING) &&
				(st != PlaybackStateCompat.STATE_SKIPPING_TO_QUEUE_ITEM)) {
			BufferingIndicator.setBuffering(false);
		}
		// stopped() deactivates the session; anything to play or pause makes it the one the media
		// buttons (and Android Auto's steering wheel controls) go to again.
		if ((st != STATE_NONE) && (st != STATE_STOPPED) && (st != STATE_ERROR) && !session.isActive())
			session.setActive(true);
		session.setPlaybackState(state);
		PlayableItem cur = getCurrentItem();
		service.updateNotification(st, (cur != null) ? cur : resumeItem);
		fireBroadcastEvent(l -> l.onPlaybackStateChanged(this, state));

		if (state.getState() == STATE_PLAYING) {
			MediaEngine engine = getEngine();
			if (engine == null) {
				stopTimer();
				return;
			}
			PlayableItem i = engine.getSource();
			if (i.isTimerRequired()) startTimer(i, state.getPosition(), state.getPlaybackSpeed());
		} else {
			stopTimer();
		}
	}

	@NonNull
	public PlaybackStateCompat getPlaybackState() {
		return currentState;
	}

	public boolean isPlaying() {
		return currentState.getState() == PlaybackStateCompat.STATE_PLAYING;
	}

	private float getSpeed(PlayableItem i) {
		PreferenceStore prefs = i.getPrefs();

		if (prefs.hasPref(MediaPrefs.SPEED)) {
			return prefs.getFloatPref(MediaPrefs.SPEED);
		} else {
			prefs = i.getParent().getPrefs();
			return prefs.hasPref(MediaPrefs.SPEED) ? prefs.getFloatPref(MediaPrefs.SPEED) :
					getPlaybackControlPrefs().getFloatPref(MediaPrefs.SPEED);
		}
	}

	private void start(MediaEngine engine, float speed) {
		Log.i("Start playing ", engine.getSource().getLocation(), " with ",
				engine.getClass().getSimpleName());
		engine.setSpeed(speed);
		engine.start();
	}

	/** The audio effects screen is open on the engine's effects. */
	private boolean effectsHeld;

	public void holdAudioEffects(boolean hold) {
		effectsHeld = hold;
	}

	private void setAudiEffects(MediaEngine engine, PlayableItem i) {
		PreferenceStore active = EffectsPrefs.of(i, getPlaybackControlPrefs());
		// A YouTube song in ExoPlayer has YouTube's effects: Android's own on top would be bass boost twice, with only one of them shown.
		if (!active.getBooleanPref(AE_ENABLED) ||
				(MusicPlayer.hasYoutubeEffects(engine, i) && (MusicPlayer.getYoutubeEffects() != null))) active = null;

		if (active == null) {
			// Nothing enabled anywhere in the resolution chain for this track -- release any
			// previously lazily-created platform effect objects instead of just disabling them, so
			// they aren't kept attached (and consuming resources) for the rest of the session.
			// Not under an open effects screen: its switches would do nothing from the next song on.
			if (!effectsHeld) engine.disposeAudioEffectsIfIdle();
			return;
		}

		AudioEffects ae = engine.ensureAudioEffects();
		if (ae == null) return; // unsupported device, or creation failed after retry

		Equalizer eq = ae.getEqualizer();
		Virtualizer virt = ae.getVirtualizer();
		BassBoost bass = ae.getBassBoost();
		LoudnessEnhancer le = ae.getLoudnessEnhancer();
		PresetReverb reverb = ae.getPresetReverb();

		PreferenceStore s = active;

		if (eq != null) {
			if (s.getBooleanPref(EQ_ENABLED)) {
				try {
					short num = eq.getNumberOfPresets();
					int p = s.getIntPref(EQ_PRESET);

					if ((p > 0) && (p <= num)) {
						eq.setEnabled(true);
						eq.usePreset((short) (p - 1));
					} else {
						int[] bands = null;

						if (p < 0) {
							String[] u = getPlaybackControlPrefs().getStringArrayPref(EQ_USER_PRESETS);
							if ((u.length > 0) && ((p = -p - 1) < u.length)) bands = getUserPresetBands(u[p]);
						} else {
							bands = s.getIntArrayPref(EQ_BANDS);
						}

						if (bands != null) {
							eq.setEnabled(true);

							for (short b = 0, n = eq.getNumberOfBands(); (b < bands.length) && (b < n); b++) {
								eq.setBandLevel(b, (short) bands[b]);
							}
						} else {
							eq.setEnabled(false);
						}
					}
				} catch (Exception ex) {
					Log.e(ex, "Failed to configure Equalizer");
				}
			} else {
				eq.setEnabled(false);
			}
		}

		if (virt != null) {
			if (s.getBooleanPref(VIRT_ENABLED)) {
				try {
					virt.setEnabled(true);
					virt.setStrength((short) s.getIntPref(VIRT_STRENGTH));
					virt.forceVirtualizationMode(s.getIntPref(VIRT_MODE));
				} catch (Exception ex) {
					Log.e(ex, "Failed to configure Virtualizer");
				}
			} else {
				virt.setEnabled(false);
			}
		}

		if (bass != null) {
			if (bass.getStrengthSupported() && s.getBooleanPref(BASS_ENABLED)) {
				try {
					bass.setEnabled(true);
					bass.setStrength((short) s.getIntPref(BASS_STRENGTH));
				} catch (Exception ex) {
					Log.e(ex, "Failed to configure BassBoost");
				}
			} else {
				bass.setEnabled(false);
			}
		}

		if (le != null) {
			if (s.getBooleanPref(VOL_BOOST_ENABLED)) {
				try {
					le.setEnabled(true);
					le.setTargetGain(s.getIntPref(VOL_BOOST_STRENGTH) * 10);
				} catch (Exception ex) {
					Log.e(ex, "Failed to configure LoudnessEnhancer");
				}
			} else {
				le.setEnabled(false);
			}
		}

		if (reverb != null) {
			if (s.getBooleanPref(REVERB_ENABLED)) {
				try {
					reverb.setEnabled(true);
					engine.setAuxEffectSendLevel(Math.min(1f, s.getIntPref(REVERB_STRENGTH) / 1000f));
				} catch (Exception ex) {
					Log.e(ex, "Failed to configure PresetReverb");
				}
			} else {
				reverb.setEnabled(false);
				engine.setAuxEffectSendLevel(0f);
			}
		}
	}

	/**
	 * Re-resolves and reapplies audio effects for the currently active engine/track using the same
	 * scope-resolution {@link #setAudiEffects} already uses on every prepare. Called when the Audio
	 * Effects screen closes, so a user who opened it, looked around, and left without enabling
	 * anything doesn't leave a just-created {@link AudioEffects} instance attached until the next
	 * track boundary.
	 */
	public void reconcileAudioEffects() {
		MediaEngine eng = getEngine();
		if (eng == null) return;
		PlayableItem i = eng.getSource();
		if (i == null) return;
		setAudiEffects(eng, i);
	}

	/**
	 * Resolves and applies audio effects for {@code i} before {@code engine.prepare(i)} runs, not
	 * just after (the existing {@code onEnginePrepared} path). {@link MediaPlayerEngine}'s
	 * PresetReverb aux effect can only be attached between {@code setDataSource()} and
	 * {@code prepareAsync()} -- lazily creating {@link AudioEffects} only from the post-prepare path
	 * would miss that window on the very first track of a session that already has reverb enabled
	 * via saved prefs (subsequent tracks are unaffected, since by then the instance already exists).
	 * Calling this first makes sure {@link MediaEngine#ensureAudioEffects()} has already run, so the
	 * engine's own unconditional pre-prepareAsync attach (already in place for exactly this reason)
	 * has something to attach.
	 */
	private void ensureAudioEffectsBeforePrepare(MediaEngine engine, PlayableItem i) {
		runWithRetry(() -> setAudiEffects(engine, i));
	}

	private FutureSupplier<PlayableItem> prepareItem(PlayableItem i) {
		if (i == null) return completedNull();

		// Items whose playable location has to be fetched first (see PlayableItem#prepareSource()).
		// Continues with prepareResolvedItem(), never back into prepareItem(): a source that couldn't
		// be fetched would otherwise just start fetching again, forever.
		FutureSupplier<Void> src = i.prepareSource();
		if (!src.isDone()) return src.main().then(v -> prepareResolvedItem(i));
		return prepareResolvedItem(i);
	}

	/** One that can't be played without a connection (see {@link #skipTo}) is not looked for either: that took ten seconds of silence. */
	private FutureSupplier<PlayableItem> prepareNext(PlayableItem i) {
		return me.aap.fermata.util.NetworkState.isUnavailable(i) ? completed(i) : prepareItem(i);
	}

	private FutureSupplier<PlayableItem> prepareResolvedItem(PlayableItem i) {
		// Make sure metadata is loaded
		FutureSupplier<Long> getDur = i.getDuration();

		// Make sure HTTP server is started
		if (i.isNetResource()) {
			FutureSupplier<NetServer> start = lib.getVfsManager().getNetServer();
			if (!start.isDone()) return start.and(getDur, (s, d) -> {
			}).map(v -> i).main();
		}

		if (!getDur.isDone()) return getDur.map(d -> i).timeout(5000, () -> i).main();
		return completed(i).main();
	}

	private void setLastPlayed(PlayableItem i, long position) {
		if (i.isExternal()) {
			// Not in the library's own last-played record, but resumable on the next start.
			String id = i.getResumeId();
			if (id != null) lib.getPrefs().setResumeExtPref(id, position);
			return;
		}

		if (lib.getPrefs().getResumeExtItemPref() != null) lib.getPrefs().setResumeExtPref(null, 0);

		if (position < 0) {
			var id = i.getId();
			lib.getPrefs().setLastPlayedPosPref(0);
			lib.getPrefs().setLastPlayedItemPref(id);
			i.getParent().getPrefs().setLastPlayedPosPref(0);
			i.getParent().getPrefs().setLastPlayedItemPref(id);
			return;
		}

		i.getDuration().main().onSuccess(dur -> {
			String id;
			MediaLibPrefs libPrefs = lib.getPrefs();
			BrowsableItemPrefs p;

			if (i.isStream() || (dur <= 0)) {
				id = i.getId();
				p = i.getParent().getPrefs();
				libPrefs.setLastPlayedItemPref(id);
				libPrefs.setLastPlayedPosPref(0);
				p.setLastPlayedItemPref(id);
				p.setLastPlayedPosPref(0);
				return;
			}

			if ((dur - position) <= 1000) {
				i.getNextPlayable().onCompletion((next, fail) -> {
					if (next == null) next = i;

					String nextId = next.getId();
					BrowsableItemPrefs nextPrefs = next.getParent().getPrefs();
					libPrefs.setLastPlayedItemPref(nextId);
					libPrefs.setLastPlayedPosPref(0);
					nextPrefs.setLastPlayedItemPref(nextId);
					nextPrefs.setLastPlayedPosPref(0);
					i.getPrefs().setPositionPref(0);
				});

				return;
			} else {
				id = i.getId();
				p = i.getParent().getPrefs();
			}

			if (i.isVideo()) {
				PlayableItemPrefs prefs = i.getPrefs();
				float th = prefs.getWatchedThresholdPref() / 100F;
				if (th > 0) {
					if (position > (dur * th)) prefs.setWatchedPref(true);
					else prefs.setPositionPref(position);
				}
			} else if (position == 0) {
				i.getPrefs().setPositionPref(0);
			} else {
				MediaEngine eng = getEngine();

				if ((eng != null) && (eng.getSource() == i) &&
						(eng.getCurrentSubtitles() != NO_SUBTITLES)) {
					i.getPrefs().setPositionPref(position);
				}
			}

			libPrefs.setLastPlayedItemPref(id);
			libPrefs.setLastPlayedPosPref(position);
			p.setLastPlayedItemPref(id);
			p.setLastPlayedPosPref(position);
		});
	}

	private Runnable timer;

	private void startTimer(PlayableItem i, long pos, float speed) {
		i.getDuration().main().onSuccess(dur -> {
			// Called on every PLAYING state (metadata updates too): one pending timer, not one per call.
			if (timer != null) handler.removeCallbacks(timer);
			timer = new Runnable() {
				@Override
				public void run() {
					if (timer == this) onSkipToNext();
				}
			};

			long delay = (long) ((dur - pos) / speed);
			handler.postDelayed(timer, delay);
		});
	}

	private void stopTimer() {
		if (timer != null) handler.removeCallbacks(timer);
		timer = null;
	}

	private Bitmap defaultImage;

	private Bitmap getDefaultImage() {
		if (defaultImage == null) {
			try {
				var app = FermataApplication.get();
				var d = app.getPackageManager().getApplicationIcon(app.getPackageName());
				var res = app.getResources();
				int nw = res.getDimensionPixelSize(android.R.dimen.notification_large_icon_width);
				int nh = res.getDimensionPixelSize(android.R.dimen.notification_large_icon_height);
				int iw = d.getIntrinsicWidth();
				int ih = d.getIntrinsicHeight();
				float squeeze = Math.min(nw / Math.max(1f, iw), nh / Math.max(1f, ih)) * 0.8f;
				defaultImage = UiUtils.drawBitmap(d, Color.TRANSPARENT, Color.TRANSPARENT,
						0, 0, squeeze);
			} catch (Exception ex) {
				Log.e(ex, "Failed to get application icon");
			}
		}
		return defaultImage;
	}

	boolean isDefaultImage(Bitmap icon) {
		return (icon != null) && (defaultImage != null) && (icon.sameAs(defaultImage));
	}

	public interface Listener {
		default void onPlaybackStateChanged(MediaSessionCallback cb, PlaybackStateCompat state) {}

		/** The sleep timer was set, cancelled, ran out, or finished waiting for the song's end. */
		default void onPlaybackTimerChanged(MediaSessionCallback cb) {}

		default void onSubtitleStreamChanged(MediaSessionCallback cb,
																				 @Nullable SubtitleStreamInfo info) {}
	}

	private static final class Prioritized<T> implements Comparable<Prioritized<T>> {
		final T obj;
		final int priority;
		/** Among those with the same priority. */
		final int order;

		Prioritized(T obj, int priority) {
			this(obj, priority, 0);
		}

		Prioritized(T obj, int priority, int order) {
			this.obj = obj;
			this.priority = priority;
			this.order = order;
		}

		@Override
		public int compareTo(Prioritized<T> o) {
			return (priority != o.priority) ? Integer.compare(priority, o.priority) : Integer.compare(order, o.order);
		}

		@SuppressWarnings("EqualsWhichDoesntCheckParameterClass")
		@Override
		public boolean equals(Object obj) {
			return this.obj == ((Prioritized<?>) obj).obj;
		}

		@Override
		public int hashCode() {
			return obj.hashCode();
		}
	}

	private static final long TIMER_FADE_MS = 6000;
	// The engine whose sound the sleep timer is fading out before pausing it.
	private MediaEngine timerFadeEngine;

	/**
	 * The sleep timer ran out: the sound fades out over a few seconds, then playback is paused (not
	 * stopped), so Play carries on from where it was instead of starting over.
	 */
	private void fadeOutAndPause() {
		MediaEngine eng = getEngine();
		if ((eng == null) || !isPlaying()) {
			DiagnosticLog.log(LogCat.TIMER, "stopped (nothing was playing)");
			onStop(true);
			return;
		}
		timerFadeEngine = eng;
		eng.fadeOut(TIMER_FADE_MS, () -> {
			if (timerFadeEngine != eng) return;
			timerFadeEngine = null;
			if (getEngine() == eng) {
				DiagnosticLog.log(LogCat.TIMER, "paused playback", "item=" + playingItemName());
				doPause();
			} else {
				DiagnosticLog.log(LogCat.TIMER, "fade done, but another player took over: nothing paused");
			}
		});
	}

	private PlaybackTimer playbackTimer;
	// "Let the current song finish": once the timer runs out, playback carries on to the end of the
	// track that is playing and only then stops, instead of cutting it off mid-song.
	private boolean playbackTimerFinishTrack;
	private boolean playbackTimerWaitingForTrackEnd;

	/** Seconds left until the sleep timer runs out; 0 if there's none (or it's waiting for the song's end). */
	public int getPlaybackTimer() {
		return (playbackTimer == null) ? 0 :
				Math.max((int) (playbackTimer.time - System.currentTimeMillis()) / 1000, 0);
	}

	/** Whether a sleep timer is set, counting down or waiting for the current song to end. */
	public boolean hasPlaybackTimer() {
		return (playbackTimer != null) || playbackTimerWaitingForTrackEnd;
	}

	/** The timer ran out and playback stops as soon as the current song ends. */
	public boolean isPlaybackTimerWaitingForTrackEnd() {
		return playbackTimerWaitingForTrackEnd;
	}

	/** Whether the timer (counting down or not) is set to let the current song finish first. */
	public boolean isPlaybackTimerFinishTrack() {
		return playbackTimerFinishTrack;
	}

	public void setPlaybackTimer(int time) {
		setPlaybackTimer(time, false);
	}

	/**
	 * Stops playback after {@code time} seconds ({@code 0} cancels the timer); with {@code finishTrack}
	 * the song playing at that moment is played to its end first.
	 */
	public void setPlaybackTimer(int time, boolean finishTrack) {
		playbackTimerWaitingForTrackEnd = false;
		playbackTimerFinishTrack = finishTrack && (time != 0);
		// A new or cancelled timer while the sound was going out: it comes back.
		MediaEngine fading = timerFadeEngine;
		if (fading != null) {
			timerFadeEngine = null;
			fading.abortFadeOut();
		}

		if (time == 0) {
			if (playbackTimer != null) DiagnosticLog.log(LogCat.TIMER, "cancelled", "left=" + getPlaybackTimer() + "s");
			playbackTimer = null;
		} else {
			DiagnosticLog.log(LogCat.TIMER, "set", "min=" + (time / 60.0f), "finishTrack=" + playbackTimerFinishTrack, "item=" + playingItemName());
			int delay = time * 1000;
			PlaybackTimer timer =
					this.playbackTimer = new PlaybackTimer(delay + System.currentTimeMillis());
			handler.postDelayed(timer, delay);
		}

		fireBroadcastEvent(l -> l.onPlaybackTimerChanged(this));
	}

	/** The playing item, for the TIMER lines of the Diagnostic log. */
	private String playingItemName() {
		MediaEngine eng = getEngine();
		PlayableItem i = (eng == null) ? null : eng.getSource();
		return (i == null) ? "none" : String.valueOf(i);
	}

	public void cancelPlaybackTimer() {
		setPlaybackTimer(0, false);
	}

	private final class PlaybackTimer implements Runnable {
		final long time;

		public PlaybackTimer(long time) {
			this.time = time;
		}

		@Override
		public void run() {
			if (playbackTimer != this) return;
			playbackTimer = null;

			if (playbackTimerFinishTrack && isPlaying()) {
				DiagnosticLog.log(LogCat.TIMER, "ran out: waiting for the song to end", "item=" + playingItemName());
				playbackTimerWaitingForTrackEnd = true;
			} else {
				DiagnosticLog.log(LogCat.TIMER, "ran out: fading out", "playing=" + isPlaying(), "item=" + playingItemName());
				playbackTimerFinishTrack = false;
				fadeOutAndPause();
			}

			fireBroadcastEvent(l -> l.onPlaybackTimerChanged(MediaSessionCallback.this));
		}
	}
}
