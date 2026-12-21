package me.aap.fermata.addon.web.yt;

import me.aap.fermata.addon.web.FermataJsInterface;
import me.aap.fermata.addon.web.FermataWebView;
import me.aap.utils.async.Completable;
import me.aap.utils.async.Promise;
import me.aap.utils.log.Log;

/**
 * @author Andrey Pavlenko
 */
public class YoutubeJsInterface extends FermataJsInterface {
	public static final int JS_VIDEO_FOUND = JS_LAST + 1;
	public static final int JS_VIDEO_PLAYING = JS_LAST + 2;
	public static final int JS_VIDEO_PAUSED = JS_LAST + 3;
	public static final int JS_VIDEO_ENDED = JS_LAST + 4;
	public static final int JS_VIDEO_QUALITIES = JS_LAST + 5;
	public static final int JS_AD_SHOWING = JS_LAST + 6;
	public static final int JS_AD_ENDED = JS_LAST + 7;
	public static final int JS_CONTENT_PLAYING = JS_LAST + 8;
	public static final int JS_SKIP_PREV_NEXT = JS_LAST + 9;
	/** See {@code youtube_fade.js}: the video's last seconds started fading out (data = remaining ms),
	 * or "-1" when that was undone (seeked back / paused before the end). */
	public static final int JS_VIDEO_ENDING = JS_LAST + 10;
	/** The user tapped a link/tile leading to a video (data = its id). */
	public static final int JS_USER_PICKED_VIDEO = JS_LAST + 11;
	/** The user long-pressed a link/tile leading to a video (data = "id|encoded title"). */
	public static final int JS_VIDEO_LONG_PRESS = JS_LAST + 12;
	/** The video stopped to wait for data (buffering) -- see YoutubeMediaEngine#waiting(). */
	public static final int JS_VIDEO_WAITING = JS_LAST + 13;
	/**
	 * The user picked "Play next in queue"/"Add to queue" in YouTube's own menu for a video (data =
	 * "next|id|encoded title" or "end|id|encoded title") -- see YoutubeWebView#interceptQueueMenu().
	 */
	public static final int JS_VIDEO_QUEUE = JS_LAST + 14;
	/** What the video element did in the seconds after a switch (data = a short line), for the log. */
	public static final int JS_AUDIO_TRACE = JS_LAST + 15;
	/**
	 * The page's fullscreen was refused and it waits for a tap to ask again (data = "x,y", the video's centre as fractions
	 * of the page): see YoutubeWebView#requestFullScreen().
	 */
	public static final int JS_FULLSCREEN_TAP = JS_LAST + 16;
	/** The page's fullscreen was refused, or never came: the app makes its own (data = why). */
	public static final int JS_FULLSCREEN_REFUSED = JS_LAST + 17;
	/** See {@code youtube_fill.js}: the page stretched over the screen has had no video for a while. */
	public static final int JS_FILL_LOST = JS_LAST + 18;
	private final YoutubeMediaEngine engine;
	private Promise<String> result;

	public YoutubeJsInterface(FermataWebView webView, YoutubeMediaEngine engine) {
		super(webView);
		this.engine = engine;
	}

	YoutubeMediaEngine getEngine() {
		return engine;
	}

	Promise<String> getResultPromise() {
		if (result != null) result.cancel();
		return result = new Promise<>();
	}

	protected void handleEvent(int event, String data) {
		switch (event) {
			case JS_VIDEO_FOUND:
				Log.d("Video found");
				break;
			case JS_VIDEO_PLAYING:
				Log.d("Video playing");
				engine.playing(data);
				break;
			case JS_VIDEO_PAUSED:
				Log.d("Video paused");
				engine.paused();
				break;
			case JS_VIDEO_ENDED:
				Log.d("Video ended");
				if ((data != null) && data.startsWith("stuck")) engine.stuckAtEnd(data);
				else if ((data != null) && data.startsWith("early:")) engine.endedEarly(data.substring(6));
				else engine.ended();
				break;
			case JS_VIDEO_QUALITIES:
				Log.d("Video qualities: ", data);
				setResult(data);
				break;
			case JS_AD_SHOWING:
				Log.d("Ad showing");
				engine.adShowing();
				break;
			case JS_AD_ENDED:
				Log.d("Ad ended");
				engine.adEnded();
				break;
			case JS_CONTENT_PLAYING:
				Log.d("Content playing");
				engine.contentPlaying();
				break;
			case JS_SKIP_PREV_NEXT:
				Log.d("Skip requested: ", data);
				engine.skipRequested("1".equals(data));
				break;
			case JS_VIDEO_ENDING:
				Log.d("Video ending: ", data);
				engine.videoEnding(data);
				break;
			case JS_USER_PICKED_VIDEO:
				Log.d("User picked video: ", data);
				engine.userPickedVideo(data);
				break;
			case JS_VIDEO_LONG_PRESS:
				Log.d("Video long-pressed: ", data);
				engine.videoLongPressed(data);
				break;
			case JS_VIDEO_WAITING:
				engine.waiting(data);
				break;
			case JS_AUDIO_TRACE:
				// The page's trace is free text: "start fade: 12 steps ..." becomes the message "media start fade" and the rest
				// a detail, so the same trace always has the same message.
				int colon = (data == null) ? -1 : data.indexOf(':');
				if ((colon > 0) && (colon <= 40)) {
					me.aap.fermata.util.DiagnosticLog.d(me.aap.fermata.util.LogCat.YT, "media " + data.substring(0, colon).trim(),
							"trace=" + data.substring(colon + 1).trim());
				} else {
					me.aap.fermata.util.DiagnosticLog.d(me.aap.fermata.util.LogCat.YT, "media trace", "trace=" + data);
				}
				break;
			case JS_FULLSCREEN_TAP:
				if (getWebView() instanceof YoutubeWebView w) w.tapForFullScreen(data);
				break;
			case JS_FULLSCREEN_REFUSED:
				if (getWebView() instanceof YoutubeWebView w) w.fullScreenRefused(data);
				break;
			case JS_FILL_LOST:
				if (getWebView() instanceof YoutubeWebView w) w.fillLost();
				break;
			case JS_VIDEO_QUEUE:
				Log.d("Video queued from the page's menu: ", data);
				engine.videoQueueRequested(data);
				break;
			default:
				super.handleEvent(event, data);
		}
	}

	private void setResult(String data) {
		Completable<String> r = result;
		result = null;
		if (r != null) r.complete(data);
		else Log.e("Unknown result recipient: ", data);
	}
}
