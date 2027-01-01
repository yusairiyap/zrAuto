package me.aap.fermata.spotify;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.List;

import me.aap.fermata.spotify.SpotifyImportModel.Video;

/** Reading YouTube Music's stations and shelves, and a channel's feed, in the shapes they come in (made up, not recorded). */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, manifest = Config.NONE, application = android.app.Application.class)
public class YoutubeMusicTest {
	private static JSONObject json(String s) throws Exception {
		return new JSONObject(s.replace('\'', '"'));
	}

	@Test
	public void station() throws Exception {
		YoutubeMusic.Station s = YoutubeMusic.stationIn(json("{'contents':{'playlistPanelRenderer':{'contents':[" +
				"{'playlistPanelVideoRenderer':{'videoId':'a','title':{'runs':[{'text':'One'}]},'lengthText':{'runs':[{'text':'3:05'}]}," +
				"'longBylineText':{'runs':[{'text':'Singer'},{'text':' • '},{'text':'1M views'}]}}}," +
				"{'playlistPanelVideoWrapperRenderer':{'primaryRenderer':{'playlistPanelVideoRenderer':{'videoId':'b','title':{'runs':[{'text':'Two'}]}}}," +
				"'counterpart':[{'counterpartRenderer':{'playlistPanelVideoRenderer':{'videoId':'b','title':{'runs':[{'text':'Two'}]}}}}]}}" +
				"],'continuations':[{'nextRadioContinuationData':{'continuation':'TOKEN'}}]}}}"));
		assertEquals(2, s.videos.size());
		assertEquals("One", s.videos.get(0).title);
		assertEquals("Singer", s.videos.get(0).channel);
		assertEquals(185_000, s.videos.get(0).durationMs);
		assertNull(s.videos.get(1).channel);
		assertEquals("TOKEN", s.more);
		assertNull(YoutubeMusic.stationIn(json("{}")).more);
	}

	@Test
	public void shelf() throws Exception {
		JSONObject page = json("{'c':[{'musicCarouselShelfRenderer':{'header':{'h':{'title':{'runs':[{'text':'Moods'}]}}},'contents':[]}}," +
				"{'musicCarouselShelfRenderer':{'header':{'h':{'title':{'runs':[{'text':'Trending'}]}}},'contents':[" +
				"{'musicResponsiveListItemRenderer':{'playlistItemData':{'videoId':'a'},'flexColumns':[" +
				"{'musicResponsiveListItemFlexColumnRenderer':{'text':{'runs':[{'text':'Hit'}]}}}," +
				"{'musicResponsiveListItemFlexColumnRenderer':{'text':{'runs':[{'text':'Star'},{'text':' • '},{'text':'9M views'}]}}}]}}," +
				"{'musicTwoRowItemRenderer':{'title':{'runs':[{'text':'Clip'}]},'subtitle':{'runs':[{'text':'Band'}]}," +
				"'navigationEndpoint':{'watchEndpoint':{'videoId':'b'}}}}]}}]}");
		List<Video> l = YoutubeMusic.shelfIn(page, "Trending");
		assertEquals(2, l.size());
		assertEquals("Star", l.get(0).channel);
		assertEquals("b", l.get(1).videoId);
		assertTrue(YoutubeMusic.shelfIn(page, "Nothing").isEmpty());
	}

	@Test
	public void feed() {
		List<YoutubeChannel.Release> l = YoutubeChannel.releasesIn("<feed><title>Uploads</title><published>2020-01-01T00:00:00+00:00</published>" +
				"<entry><yt:videoId>a</yt:videoId><title>This &amp; That</title><author><name>Band</name></author>" +
				"<published>1970-01-02T00:00:00+00:00</published></entry><entry><yt:videoId>b</yt:videoId><title>No date</title></entry></feed>");
		assertEquals(1, l.size());
		assertEquals("This & That", l.get(0).video.title);
		assertEquals("Band", l.get(0).video.channel);
		assertEquals(24 * 3600_000L, l.get(0).published);
	}
}
