package app.New;

import java.util.concurrent.*;
import org.junit.Test;
import static app.New.Models.*;
import static org.junit.Assert.*;

public class SourceRecoveryTest {
    @Test public void postRefusalKeepsTheTopicListWithoutRetryingTheBrowser(){
        Item post=new Item(Source.TIEBA,"帖子","https://tieba.baidu.com/p/12345","");
        Document topic=SourceParser.readingArticle(Source.TIEBA,
                "<div class='topic-wrapper'><div class='topic-desc'>平台提供的话题介绍</div></div>",
                "https://tieba.baidu.com/hottopic/browse/hottopic?topic_id=123");
        ArticleFailure failure=ArticleFailure.http("访问受限",403,0).withTopicPosts(java.util.List.of(post),StructuredSources.topicIntro(topic));
        assertEquals("平台提供的话题介绍",failure.topicIntro);
        assertFalse(failure.mayFallbackFromNative(Source.TIEBA));
        assertFalse(failure.retryable());
        assertEquals(post,failure.topicPosts.get(0));
    }
    @Test public void tiebaTopicsKeepNativeFirstReadAfterSourceVisits(){
        Item topic=new Item(Source.TIEBA,"热议","https://tieba.baidu.com/hottopic/browse/hottopic?topic_id=123","热议");
        assertTrue(TiebaTopic.isTopic(topic.url));
        assertFalse(SourceSession.usesWeb(null,topic));
        assertFalse(SourceSession.webOnly(null,topic));
        assertTrue(SourceSession.requiresWeb(Source.TIEBA,true));
    }

    private static final String PAPER="https://www.thepaper.cn/newsDetail_forward_123";
    private static final String CLIP="https://cloudvideo.thepaper.cn/video/clip.mp4";
    private static final Item STORY=new Item(Source.SOLIDOT,"测试标题","https://www.solidot.org/story?sid=234","");

    @Test public void verifiedPaperVideoOpensOnlyOnExplicitRead(){
        String html="<script id='__NEXT_DATA__'>{\"props\":{\"pageProps\":{\"contId\":123,\"detailData\":{\"contentDetail\":{"
                +"\"contId\":123,\"contType\":9,\"name\":\"测试视频\",\"content\":\"<video src='"+CLIP+"'></video><p>随附文字</p>\"}}}}}</script>";
        Document d=SourceParser.readingArticle(Source.THEPAPER,html,PAPER);
        assertTrue(d.videoTopic&&d.unsupportedVideo&&d.hasContent());
        assertEquals(CLIP,d.videoUrl);
        assertTrue(SourceSession.nativeDocumentReady(Source.THEPAPER,d));
        assertTrue(SourceParser.article(Source.THEPAPER,html,PAPER).filteredVideo);
        assertTrue(SourceParser.readingArticle(Source.THEPAPER,html,PAPER+"4").sourceUnavailable);
        assertTrue(SourceParser.readingArticle(Source.THEPAPER,html.replace("video src","div src"),PAPER).sourceUnavailable);
        assertTrue(SourceParser.readingArticle(Source.THEPAPER,html.replace("\"contType\":9","\"contType\":9,\"paywalled\":true"),PAPER).sourceUnavailable);
        assertFalse(ReaderMedia.allowed(PAPER,CLIP.replace("thepaper.cn","example.com")));
    }

    @Test public void feedMustMatchExactArticle(){
        String xml="<rss><channel><item><title><![CDATA[测试标题]]></title><link><![CDATA["+STORY.url
                +"]]></link><description><![CDATA[这是一篇来自官方订阅源的完整正文。<p></p>]]></description></item></channel></rss>";
        String html=SolidotSource.feedArticle(xml,STORY);
        assertNotNull(html);
        assertTrue(SourceParser.readingArticle(STORY.source,html,STORY.url).hasContent());
        assertNull(SolidotSource.feedArticle(xml.replace("234","235"),STORY));
        assertNull(SolidotSource.feedArticle(xml.replace("测试标题","别的标题"),STORY));
        assertNull(SolidotSource.feedArticle(xml.replace("正文。","正文…"),STORY));
    }

    @Test public void slowPageOnlyYieldsToARealMatch()throws Exception{
        try(RequestQueue queue=new RequestQueue()){
            RequestQueue.Ticket owner=queue.register();
            assertEquals("fast",queue.withSlowFallback(owner,1000,t->"fast",t->{throw new AssertionError();}));
            CountDownLatch release=new CountDownLatch(1);
            assertEquals("original",queue.withSlowFallback(owner,1,t->{release.await();return "original";},t->{release.countDown();return null;}));
            assertEquals("feed",queue.withSlowFallback(owner,1,t->{Thread.sleep(5000);return "slow";},t->"feed"));
        }
    }

    @Test public void hupuDenialDoesNotFollowAccountChangesOrSuccessfulRetries(){
        String url="https://bbs.hupu.com/12345678.html";
        Document doc=HupuDiscussion.article(org.jsoup.Jsoup.parse("<script id='__NEXT_DATA__'>"
            +"{\"query\":{\"tid\":\"12345678\"},\"props\":{\"pageProps\":{\"detailErrorInfo\":{\"code\":4046}}}}</script>"),url);
        assertTrue(HupuDiscussion.accessDenied(doc));
        ArticleAccess.deny(url,"first",100);
        assertTrue(ArticleAccess.restricted(url,200,()->"first"));
        assertFalse(ArticleAccess.restricted(url,200,()->"second"));
        assertFalse(ArticleAccess.restricted(url,100+900000,()->"first"));
        ArticleAccess.recovered(url);
        assertFalse(ArticleAccess.restricted(url,400,()->"first"));
    }
}
