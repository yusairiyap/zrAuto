package me.aap.fermata.media.service;

public final class TestAccess {
	private TestAccess() {
	}

	public static MediaSessionCallback callback(FermataMediaService s) {
		return s.callback;
	}
}
