package me.aap.fermata.media.engine;

import static android.media.AudioManager.ADJUST_MUTE;
import static android.media.AudioManager.ADJUST_UNMUTE;
import static android.media.AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
import static android.media.AudioManager.FLAG_SHOW_UI;
import static android.media.AudioManager.STREAM_MUSIC;
import static me.aap.utils.async.Completed.completed;
import static me.aap.utils.async.Completed.completedEmptyList;
import static me.aap.utils.async.Completed.completedVoid;
import static me.aap.utils.text.TextUtils.isBlank;

import android.content.Context;
import android.media.AudioManager;

import androidx.annotation.Nullable;
import androidx.media.AudioFocusRequestCompat;
import androidx.media.AudioManagerCompat;

import java.io.Closeable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.StringTokenizer;

import me.aap.fermata.media.lib.MediaLib.PlayableItem;
import me.aap.fermata.media.sub.SubGrid;
import me.aap.fermata.media.sub.Subtitles;
import me.aap.fermata.ui.view.VideoView;
import me.aap.utils.async.FutureSupplier;
import me.aap.utils.function.BiConsumer;
import me.aap.utils.function.Consumer;
import me.aap.utils.function.Supplier;
import me.aap.utils.text.TextUtils;
import me.aap.utils.ui.menu.OverlayMenu;

/**
 * @author Andrey Pavlenko
 */
public interface MediaEngine extends Closeable {
	FutureSupplier<SubGrid> NO_SUBTITLES = completed(SubGrid.EMPTY);

	int getId();

	void prepare(PlayableItem source);

	void start();

	void stop();

	void pause();

	default boolean canPause() {
		return canSeek();
	}

	default boolean canSeek() {
		PlayableItem src = getSource();
		return (src != null) && src.isSeekable();
	}

	default boolean muteOnTransientFocusLoss() {
		return !canPause();
	}

	PlayableItem getSource();

	/**
	 * The library item "Add to favorites" (e.g. the FAB action, see {@code Action.FAVORITE_ADD})
	 * should act on for whatever this engine is playing right now. Normally just {@link
	 * #getSource()}; engines whose source is a synthetic placeholder rather than a real, persistable
	 * item (YouTube's "current video" item) return the real item instead, or null if there is none.
	 */
	@Nullable
	default PlayableItem getFavoritableItem() {
		return getSource();
	}

	/**
	 * The library item (with its real Favorites/Playlist/folder parent) the current media was
	 * started from, for building a queue around it -- the Music tab's "Play as music" uses its
	 * siblings as the music queue. Normally just {@link #getSource()}; YouTube's engine returns the
	 * Favorites/Playlist/music queue entry the video was started from, or the video itself if it's
	 * just being browsed.
	 */
	@Nullable
	default PlayableItem getQueueItem() {
		return getSource();
	}

	/**
	 * While playing something from outside the list playback was started from (YouTube's Up next,
	 * say), the entry of that list playback carries on after -- so "Play as music" can build its
	 * queue around the list instead of just the one video. Null when there's no such list, or when
	 * {@link #getQueueItem()} already is its entry.
	 */
	@Nullable
	default PlayableItem getQueueContextItem() {
		return null;
	}

	/**
	 * Hands over (and forgets) whatever the engine had queued to play next on its own (YouTube's Up
	 * next) -- for "Play as music", whose queue takes those over so the Music tab shows them.
	 */
	default List<PlayableItem> takeUpNext() {
		return Collections.emptyList();
	}

	/**
	 * Makes {@code src} this engine's source without re-preparing -- for switching between two items
	 * that play the very same media (a video, and the Music tab's audio-only track wrapping it), so
	 * the sound carries on uninterrupted. An engine that can't do that returns false (the default),
	 * and the caller re-prepares {@code src} at the current position instead. Implementations should
	 * stop decoding video while {@code src} isn't a video, where they can, to save CPU/battery.
	 */
	default boolean adoptSource(PlayableItem src) {
		return false;
	}

	/**
	 * Fades the sound out, then runs {@code then} -- what a skip to the next or previous item does
	 * first, as the YouTube player's does. An engine that can't fade (or isn't playing) runs it at once.
	 */
	default void fadeOut(Runnable then) {
		then.run();
	}

	/**
	 * Fades the sound out over {@code ms}, then runs {@code then} -- the sleep timer's slow fade
	 * before it pauses. An engine that can't fade (or isn't playing) runs it at once. The sound is
	 * left down; {@link #abortFadeOut()} brings it back if {@code then} is not going to pause.
	 */
	default void fadeOut(long ms, Runnable then) {
		then.run();
	}

	/** Ends a {@link #fadeOut(long, Runnable)} still going, without running its follow-up, and restores the volume. */
	default void abortFadeOut() {
		restoreVolume();
	}

	/** Back to the normal volume after a {@link #fadeOut} whose follow-up did not replace this engine. */
	default void restoreVolume() {
	}

	/**
	 * A downloaded video's file is about to play in another engine in place of this one: stops this
	 * one and takes down whatever it left on screen. The web-hosted YouTube player, whose close() is
	 * deliberately inert, also clears its fullscreen view and loading cover.
	 */
	default void yieldToLocal() {
		pause();
	}

	/** The speaker or headphones that were played on went away, and it is paused for that. */
	default void soundOutputChanged() {
	}

	/**
	 * For an engine whose audio effects aren't the platform's (see {@link #supportsAudioEffects()})
	 * but its own -- the web-hosted YouTube player's in-page equalizer: shows its effects screen and
	 * returns true, or returns false if it has none.
	 */
	default boolean showOwnAudioEffects() {
		return false;
	}

	/**
	 * The video qualities to pick from (Auto among them), for the Quality card; null if this engine
	 * has no qualities to pick (only the YouTube player has).
	 */
	@Nullable
	default FutureSupplier<List<VideoQualityOption>> getVideoQualityOptions() {
		return null;
	}

	/** Switches to {@code q}, one of {@link #getVideoQualityOptions()}'s. */
	default void setVideoQuality(VideoQualityOption q) {
	}

	FutureSupplier<Long> getDuration();

	FutureSupplier<Long> getPosition();

	void setPosition(long position);

	FutureSupplier<Float> getSpeed();

	void setSpeed(float speed);

	void setVideoView(@Nullable VideoView view);

	float getVideoWidth();

	float getVideoHeight();

	@Override
	void close();

	@Nullable
	default AudioEffects getAudioEffects() {
		return null;
	}

	/**
	 * Whether this engine type can support {@link AudioEffects} on this device at all -- a stable
	 * capability check independent of whether an instance currently exists (see
	 * {@link #ensureAudioEffects()}). Used to decide whether to show the "Audio effects" menu item
	 * even when nothing has been created/enabled yet.
	 */
	default boolean supportsAudioEffects() {
		return false;
	}

	/**
	 * Whether this engine plays the sound stage (stereo width, differential surround, 3D position,
	 * see {@link me.aap.fermata.media.engine.stage.SoundStage}): those run inside the player's own
	 * audio pipeline, so unlike {@link #supportsAudioEffects()} they need nothing from the system.
	 */
	default boolean supportsSoundStage() {
		return false;
	}

	/**
	 * Lazily creates (and wires up) this engine's {@link AudioEffects} on first call, so a session
	 * with every effect disabled never pays for platform effect objects it doesn't use. Returns the
	 * existing instance if one was already created. By default just returns {@link #getAudioEffects()}.
	 */
	@Nullable
	default AudioEffects ensureAudioEffects() {
		return getAudioEffects();
	}

	/**
	 * Releases a previously lazily-created {@link AudioEffects} instance, if any, since nothing
	 * currently needs it (the master "Audio effects" switch is off for the active track/folder/
	 * global scope). No-op if none was created, or the engine doesn't support tearing one down.
	 */
	default void disposeAudioEffectsIfIdle() {}

	/**
	 * Sets the send level (0.0-1.0) for {@link AudioEffects#getPresetReverb()}, an auxiliary/send
	 * effect that -- unlike Equalizer/BassBoost/Virtualizer/LoudnessEnhancer -- doesn't just work
	 * once created on the audio session; the player itself must explicitly route audio to it (e.g.
	 * {@code MediaPlayer.attachAuxEffect()}/{@code setAuxEffectSendLevel()}, or Media3's
	 * {@code AuxEffectInfo} for ExoPlayer). No-op by default for engines that don't support it.
	 */
	default void setAuxEffectSendLevel(float level) {}

	default List<AudioStreamInfo> getAudioStreamInfo() {
		return Collections.emptyList();
	}

	@Nullable
	default AudioStreamInfo getCurrentAudioStreamInfo() {
		return null;
	}

	default void setCurrentAudioStream(@Nullable AudioStreamInfo i) {}

	default boolean isAudioDelaySupported() {
		return false;
	}

	default int getAudioDelay() {
		return 0;
	}

	default void setAudioDelay(int milliseconds) {}

	default boolean isSubtitlesSupported() {
		return false;
	}

	default FutureSupplier<List<SubtitleStreamInfo>> getSubtitleStreamInfo() {
		return completedEmptyList();
	}

	@Nullable
	default SubtitleStreamInfo getCurrentSubtitleStreamInfo() {
		return null;
	}

	default void setCurrentSubtitleStream(@Nullable SubtitleStreamInfo i) {}

	default FutureSupplier<Void> selectSubtitleStream() {
		var src = getSource();
		if (src == null) return completedVoid();
		var prefs = src.getPrefs();

		if (prefs.getSubEnabledPref()) {
			int delay = prefs.getSubDelayPref();
			if (delay != 0) setSubtitleDelay(delay);
			return selectMediaStream(prefs::getSubIdPref, prefs::getSubLangPref, prefs::getSubKeyPref,
					this::getSubtitleStreamInfo, si -> {
						if (getSource() == src) setCurrentSubtitleStream(si);
					});
		}

		return completedVoid();
	}

	default FutureSupplier<SubGrid> getCurrentSubtitles() {
		return NO_SUBTITLES;
	}


	default void addSubtitleConsumer(BiConsumer<SubGrid.Position, Subtitles.Text> consumer) {}

	default void removeSubtitleConsumer(BiConsumer<SubGrid.Position, Subtitles.Text> consumer) {}

	default int getSubtitleDelay() {
		return 0;
	}

	default void setSubtitleDelay(int milliseconds) {}

	static <I extends MediaStreamInfo> FutureSupplier<Void> selectMediaStream(
			Supplier<Long> idSupplier, Supplier<String> langSupplier, Supplier<String> keySupplier,
			Supplier<FutureSupplier<List<I>>> streamSupplier, Consumer<I> streamConsumer) {
		Long id = idSupplier.get();

		if ((id == null || id == -1) && isBlank(langSupplier.get()) && isBlank(keySupplier.get())) {
			return completedVoid();
		}

		return streamSupplier.get().main().map(streams -> {
			if (streams.isEmpty()) return null;

			if (id != null && id != -1) {
				for (I i : streams) {
					if (id == i.getId()) {
						streamConsumer.accept(i);
						return null;
					}
				}
			}

			String langPattern = langSupplier.get().trim();
			boolean hasMatching = false;

			if (!langPattern.isEmpty()) {
				List<I> filtered = null;

				for (var st = new StringTokenizer(langPattern, ","); st.hasMoreTokens(); ) {
					String l = st.nextToken().trim();
					if (l.isEmpty()) continue;
					for (I i : streams) {
						for (var lang : new String[]{i.getIsoLanguage(), i.getLanguage()}) {
							if (lang == null) continue;
							if (lang.equalsIgnoreCase(l) ||
									(l.startsWith("+") && lang.endsWith(" + " + l.substring(1).trim())) ||
									(l.endsWith("+") &&
											lang.startsWith(l.substring(0, l.length() - 1).trim() + " + "))) {
								hasMatching = true;
								if (filtered == null) filtered = new ArrayList<>(streams.size());
								if (!filtered.contains(i)) filtered.add(i);
							}
						}
					}
				}

				if (filtered != null) streams = filtered;
			}

			String key = keySupplier.get().trim();

			if (!key.isEmpty()) {
				for (var st = new StringTokenizer(key, ","); st.hasMoreTokens(); ) {
					String k = st.nextToken().trim();

					if (!k.isEmpty()) {
						k = k.toLowerCase();

						for (I i : streams) {
							String dsc = i.getDescription();
							if ((dsc != null) && TextUtils.containsWord(dsc.toLowerCase(), k)) {
								streamConsumer.accept(i);
								return null;
							}
						}
					}
				}
			}

			if (hasMatching) streamConsumer.accept(streams.get(0));
			return null;
		});
	}

	default boolean isVideoModeRequired() {
		PlayableItem src = getSource();
		return (src != null) && src.isVideo();
	}

	default boolean setSurfaceSize(VideoView view) {
		return false;
	}

	default boolean requestAudioFocus(@Nullable AudioManager audioManager,
																		@Nullable AudioFocusRequestCompat audioFocusReq) {
		return (audioManager == null) || (audioFocusReq == null) ||
				(AudioManagerCompat.requestAudioFocus(audioManager, audioFocusReq) ==
						AUDIOFOCUS_REQUEST_GRANTED);
	}

	default void releaseAudioFocus(@Nullable AudioManager audioManager,
																 @Nullable AudioFocusRequestCompat audioFocusReq) {
		if ((audioManager != null) && (audioFocusReq != null))
			AudioManagerCompat.abandonAudioFocusRequest(audioManager, audioFocusReq);
	}

	default boolean hasVideoMenu() {
		return false;
	}

	/**
	 * Called when building the "Video" category submenu of the fullscreen video control panel's
	 * "..." menu (see {@code ControlPanelView.MenuHandler.buildVideoMenu}), for engine-contributed
	 * video-related items (e.g. YouTube's own Video quality/Video scaling entries).
	 */
	default void contributeToMenu(OverlayMenu.Builder b) {}

	/**
	 * Called when building the "Playback" category submenu (see {@code
	 * ControlPanelView.MenuHandler.buildPlaybackItems}), for engine-contributed items that belong
	 * there (e.g. YouTube's own Repeat/Shuffle, which -- unlike the app's own Repeat/Shuffle
	 * entries -- apply even though {@link PlayableItem#isExternal()} is true for every YouTube
	 * item).
	 */
	default void contributeToPlaybackMenu(OverlayMenu.Builder b) {}

	/** Like {@link #contributeToPlaybackMenu}, but for items that belong below Speed/Timer. */
	default void contributeToPlaybackMenuEnd(OverlayMenu.Builder b) {}

	/**
	 * Called when building the "Audio" category submenu (see {@code
	 * ControlPanelView.MenuHandler.buildAudioCategory}) -- for engine-contributed items that also
	 * navigate to a different screen (e.g. YouTube's own Equalizer entry), added last so they sort
	 * below the in-place Mute/Effects toggles above.
	 */
	default void contributeToMenuEnd(OverlayMenu.Builder b) {}

	default boolean adjustVolume(int direction) {
		return false;
	}

	default void mute(Context ctx) {
		var amgr = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
		if (amgr != null) amgr.adjustStreamVolume(STREAM_MUSIC, ADJUST_MUTE, FLAG_SHOW_UI);
	}

	default void unmute(Context ctx) {
		var amgr = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
		if (amgr != null) amgr.adjustStreamVolume(STREAM_MUSIC, ADJUST_UNMUTE, FLAG_SHOW_UI);
	}

	/** See {@link Listener#onEngineNearEnd}. */
	long NEAR_END_MS = 45_000L;

	/** Whether the engine can play one track right after another without a gap, see {@link #setNext}. */
	default boolean supportsNext() {
		return false;
	}

	/**
	 * The track to go on with, with no gap, when the one playing ends (null: none, it ends as usual). Only a hint: what is
	 * really playing is said by {@link Listener#onEngineMovedOn}, or {@link Listener#onEngineEnded} when it was not used.
	 */
	default void setNext(@Nullable PlayableItem next) {
	}

	interface Listener {
		Listener DUMMY = new Listener() {};

		default void onEnginePrepared(MediaEngine engine) {}

		default void onEngineStarted(MediaEngine engine) {}

		default void onEngineEnded(MediaEngine engine) {}

		/** {@code engine}'s track has {@code left} ms to go: said about once a second over its last {@link #NEAR_END_MS}. */
		default void onEngineNearEnd(MediaEngine engine, long left) {}

		/** {@code engine} went from {@code from} straight on to the track {@link #setNext} gave it, without a gap. */
		default void onEngineMovedOn(MediaEngine engine, PlayableItem from) {}

		default void onEngineBuffering(MediaEngine engine, int percent) {}

		default void onEngineBufferingCompleted(MediaEngine engine) {}

		default void onEngineError(MediaEngine engine, Throwable ex) {}

		default void onVideoSizeChanged(MediaEngine engine, int width, int height) {}

		default void onSubtitleStreamChanged(MediaEngine engine, @Nullable SubtitleStreamInfo info) {}
	}
}
