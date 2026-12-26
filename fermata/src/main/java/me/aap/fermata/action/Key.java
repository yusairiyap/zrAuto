package me.aap.fermata.action;

import static java.util.Arrays.asList;
import static java.util.Collections.unmodifiableList;

import android.view.KeyEvent;

import androidx.annotation.Nullable;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import me.aap.fermata.R;
import me.aap.fermata.ui.activity.MainActivityPrefs;
import me.aap.utils.function.BooleanSupplier;
import me.aap.utils.function.IntSupplier;
import me.aap.utils.pref.PreferenceStore;

/**
 * @author Andrey Pavlenko
 */
public enum Key {
	MEDIA_STOP(KeyEvent.KEYCODE_MEDIA_STOP, Action.STOP),
	MEDIA_PLAY(KeyEvent.KEYCODE_MEDIA_PLAY, Action.PLAY),
	MEDIA_PAUSE(KeyEvent.KEYCODE_MEDIA_PAUSE, Action.PAUSE),
	MEDIA_PLAY_PAUSE(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, Action.PLAY_PAUSE),
	MEDIA_PREVIOUS(KeyEvent.KEYCODE_MEDIA_PREVIOUS, Action.PREV),
	MEDIA_NEXT(KeyEvent.KEYCODE_MEDIA_NEXT, Action.NEXT),
	MEDIA_REWIND(KeyEvent.KEYCODE_MEDIA_REWIND, Action.RW, Action.RW, Action.RW),
	MEDIA_FAST_FORWARD(KeyEvent.KEYCODE_MEDIA_FAST_FORWARD, Action.FF, Action.FF, Action.FF),
	VOLUME_UP(KeyEvent.KEYCODE_VOLUME_UP, Action.VOLUME_UP, Action.VOLUME_UP, Action.VOLUME_UP),
	VOLUME_DOWN(KeyEvent.KEYCODE_VOLUME_DOWN, Action.VOLUME_DOWN, Action.VOLUME_DOWN,
			Action.VOLUME_DOWN),
	HEADSETHOOK(KeyEvent.KEYCODE_HEADSETHOOK, Action.PLAY_PAUSE, Action.STOP,
			Action.ACTIVATE_VOICE_CTRL),
	SEARCH(KeyEvent.KEYCODE_SEARCH, Action.ACTIVATE_VOICE_CTRL),
	BACK(KeyEvent.KEYCODE_BACK, Action.BACK_OR_EXIT),
	ESCAPE(KeyEvent.KEYCODE_ESCAPE, Action.BACK_OR_EXIT),
	DEL(KeyEvent.KEYCODE_DEL, Action.STOP),
	MENU(KeyEvent.KEYCODE_MENU, Action.MENU, Action.CP_MENU, Action.CP_MENU),
	M(KeyEvent.KEYCODE_M, Action.MENU, Action.CP_MENU, Action.CP_MENU),
	P(KeyEvent.KEYCODE_P, Action.PLAY_PAUSE),
	S(KeyEvent.KEYCODE_S, Action.STOP),
	X(KeyEvent.KEYCODE_X, Action.EXIT),
	// Sent by some head units and steering wheels (a mute button, skip/step buttons that aren't the
	// plain next/previous ones, a dedicated voice button). Saved by name, so the order here doesn't
	// matter for anyone's bindings.
	VOLUME_MUTE(KeyEvent.KEYCODE_VOLUME_MUTE, Action.VOLUME_MUTE_UNMUTE),
	MEDIA_SKIP_FORWARD(KeyEvent.KEYCODE_MEDIA_SKIP_FORWARD, Action.NEXT),
	MEDIA_SKIP_BACKWARD(KeyEvent.KEYCODE_MEDIA_SKIP_BACKWARD, Action.PREV),
	MEDIA_STEP_FORWARD(KeyEvent.KEYCODE_MEDIA_STEP_FORWARD, Action.FF, Action.FF, Action.FF),
	MEDIA_STEP_BACKWARD(KeyEvent.KEYCODE_MEDIA_STEP_BACKWARD, Action.RW, Action.RW, Action.RW),
	VOICE_ASSIST(KeyEvent.KEYCODE_VOICE_ASSIST, Action.ACTIVATE_VOICE_CTRL);

	/**
	 * Whether play/pause/next/... commands from Android Auto or a head unit (rather than key events)
	 * run the matching media key's click binding instead of the plain command. Some cars send their
	 * steering wheel buttons only this way, which otherwise leaves them out of the key bindings.
	 */
	public static final PreferenceStore.Pref<BooleanSupplier> BIND_TRANSPORT =
			PreferenceStore.Pref.b("KEY_BIND_TRANSPORT", false);
	/** Previous/next move through lists, panels and pickers instead, see {@link CarNav}. */
	public static final PreferenceStore.Pref<BooleanSupplier> CAR_MODE =
			PreferenceStore.Pref.b("KEY_CAR_MODE", false);

	private static final Map<Integer, Key> keys = new HashMap<>();

	private static final List<Key> all = unmodifiableList(asList(values()));
	private static final PrefsListener listener = new PrefsListener();

	static {
		for (var k : all) keys.put(k.code, k);
		MainActivityPrefs.get().addBroadcastListener(listener);
	}

	private final int code;
	private final boolean media;
	private final PreferenceStore.Pref<IntSupplier> actionPref;
	private final PreferenceStore.Pref<IntSupplier> dblActionPref;
	private final PreferenceStore.Pref<IntSupplier> longActionPref;
	@Nullable
	private Action clickAction;
	@Nullable
	private Action dblClickAction;
	@Nullable
	private Action longClickAction;

	Key(int code, Action action) {
		this(code, action, Action.NONE, Action.NONE);
	}

	Key(int code, Action clickAction, Action dblClickAction, Action longClickAction) {
		this.code = code;
		var name = name();
		media = name.startsWith("MEDIA_") || name.startsWith("VOLUME_");
		actionPref =
				PreferenceStore.Pref.i("KEY_ACTION_" + name, clickAction.ordinal()).withInheritance(false);
		dblActionPref = PreferenceStore.Pref.i("KEY_ACTION_DBL_" + name, dblClickAction.ordinal())
				.withInheritance(false);
		longActionPref = PreferenceStore.Pref.i("KEY_ACTION_LONG_" + name, longClickAction.ordinal())
				.withInheritance(false);
	}

	@Nullable
	public static Key get(int code) {
		return keys.get(code);
	}

	public static List<Key> getAll() {
		return all;
	}

	public static PreferenceStore getPrefs() {
		return MainActivityPrefs.get();
	}

	public PreferenceStore.Pref<IntSupplier> getActionPref() {
		return actionPref;
	}

	public PreferenceStore.Pref<IntSupplier> getDblActionPref() {
		return dblActionPref;
	}

	public PreferenceStore.Pref<IntSupplier> getLongActionPref() {
		return longActionPref;
	}

	@Nullable
	public Action getClickAction() {
		if (clickAction != null) return clickAction;
		return Action.get(getPrefs().getIntPref(actionPref));
	}

	@Nullable
	public Action getDblClickAction() {
		if (dblClickAction != null) return dblClickAction;
		return Action.get(getPrefs().getIntPref(dblActionPref));
	}

	@Nullable
	public Action getLongClickAction() {
		if (longClickAction != null) return longClickAction;
		return Action.get(getPrefs().getIntPref(longActionPref));
	}

	public int getCode() {
		return code;
	}

	/** Its name as people say it: "Fast forward", "Volume up", "M key". */
	public String title() {
		return switch (this) {
			case MEDIA_PLAY_PAUSE -> "Play/pause";
			case HEADSETHOOK -> "Headset button";
			case DEL -> "Delete";
			case VOLUME_MUTE -> "Mute";
			case VOICE_ASSIST -> "Voice button";
			case M, P, S, X -> name() + " key";
			default -> {
				String n = name().startsWith("MEDIA_") ? name().substring(6) : name();
				yield n.charAt(0) + n.substring(1).toLowerCase(java.util.Locale.ROOT).replace('_', ' ');
			}
		};
	}

	@androidx.annotation.DrawableRes
	public int icon() {
		return switch (this) {
			case MEDIA_STOP -> R.drawable.stop;
			case MEDIA_PLAY -> R.drawable.play;
			case MEDIA_PAUSE -> R.drawable.pause;
			case MEDIA_PLAY_PAUSE -> R.drawable.set_play_pause;
			case MEDIA_PREVIOUS, MEDIA_SKIP_BACKWARD -> R.drawable.prev;
			case MEDIA_NEXT, MEDIA_SKIP_FORWARD -> R.drawable.next;
			case MEDIA_REWIND, MEDIA_STEP_BACKWARD -> R.drawable.rw;
			case MEDIA_FAST_FORWARD, MEDIA_STEP_FORWARD -> R.drawable.ff;
			case VOLUME_UP, VOLUME_DOWN -> R.drawable.volume_up;
			case VOLUME_MUTE -> R.drawable.volume_mute;
			case HEADSETHOOK -> R.drawable.set_headphones;
			case SEARCH -> R.drawable.search;
			case VOICE_ASSIST -> R.drawable.record_voice;
			case BACK, ESCAPE -> me.aap.utils.R.drawable.back;
			case MENU -> me.aap.utils.R.drawable.menu;
			default -> R.drawable.keyboard;
		};
	}

	public boolean isMedia() {
		return media;
	}

	public static final class PrefsListener implements PreferenceStore.Listener {

		@Override
		public void onPreferenceChanged(PreferenceStore store, List<PreferenceStore.Pref<?>> prefs) {
			for (var p : prefs) {
				if (p.getName().startsWith("KEY_ACTION_")) {
					for (var k : Key.all) {
						k.clickAction = null;
						k.dblClickAction = null;
						k.longClickAction = null;
					}
					return;
				}
			}
		}
	}
}
