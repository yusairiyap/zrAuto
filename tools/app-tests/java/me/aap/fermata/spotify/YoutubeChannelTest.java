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

/** Reading a channel out of answers written in the shapes YouTube's are known to have (not recorded from it). */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, manifest = Config.NONE, application = android.app.Application.class)
public class YoutubeChannelTest {
	private static JSONObject json(String s) throws Exception {
		return new JSONObject(s.replace('\'', '"'));
	}

	@Test
	public void ownerOfAVideo() throws Exception {
		YoutubeChannel c = YoutubeChannel.ownerOf(json("{'contents':{'r':[{'x':1},{'videoSecondaryInfoRenderer':{'owner':{'videoOwnerRenderer':" +
				"{'title':{'runs':[{'text':'Madeon','navigationEndpoint':{'browseEndpoint':{'browseId':'UCabc'}}}]}}}}}]}}"));
		assertEquals("UCabc", c.id);
		assertEquals("Madeon", c.name);
		assertEquals("https://m.youtube.com/channel/UCabc", c.url);
	}

	@Test
	public void noOwnerInTheAnswer() throws Exception {
		assertNull(YoutubeChannel.ownerOf(json("{'contents':{}}")));
		assertNull(YoutubeChannel.ownerOf(json("{'videoOwnerRenderer':{'title':{'runs':[{'text':'A'}]}}}")));
	}

	@Test
	public void oembedOnlyKnowsThePage() throws Exception {
		YoutubeChannel c = YoutubeChannel.fromOembed(json("{'author_name':'Madeon','author_url':'https://www.youtube.com/@madeon'}"));
		assertNull(c.id);
		assertEquals("https://m.youtube.com/@madeon", c.url);
		assertTrue(c.videos(10).isEmpty());
		assertNull(YoutubeChannel.fromOembed(json("{'author_name':'X','author_url':'https://example.com/x'}")));
	}

	@Test
	public void videosOldAndNew() throws Exception {
		List<Video> l = YoutubeChannel.videosIn(json("{'contents':[" +
				"{'richItemRenderer':{'content':{'videoRenderer':{'videoId':'aaaaaaaaaaa','title':{'runs':[{'text':'Old'}]},'lengthText':{'simpleText':'3:05'}}}}}," +
				"{'lockupViewModel':{'contentId':'bbbbbbbbbbb','contentType':'LOCKUP_CONTENT_TYPE_VIDEO'," +
				"'contentImage':{'thumbnailViewModel':{'overlays':[{'o':{'badges':[{'thumbnailBadgeViewModel':{'text':'1:02:03'}}]}}]}}," +
				"'metadata':{'lockupMetadataViewModel':{'title':{'content':'New'}}}}}," +
				"{'lockupViewModel':{'contentId':'PLx','contentType':'LOCKUP_CONTENT_TYPE_PLAYLIST','metadata':{'lockupMetadataViewModel':{'title':{'content':'List'}}}}}," +
				"{'videoRenderer':{'videoId':'aaaaaaaaaaa','title':{'runs':[{'text':'Old'}]}}}]}"), "Madeon", 10);
		assertEquals(2, l.size());
		assertEquals("Old", l.get(0).title);
		assertEquals(185_000, l.get(0).durationMs);
		assertEquals("bbbbbbbbbbb", l.get(1).videoId);
		assertEquals(3_723_000, l.get(1).durationMs);
		assertEquals("Madeon", l.get(1).channel);
	}
}
