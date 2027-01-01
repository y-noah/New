package app.New;

import org.junit.Test;
import org.json.JSONObject;
import java.util.*;
import static org.junit.Assert.*;
import static app.New.Models.*;

/** Synthetic metadata/DOM contracts, not claims of every platform's current markup. */
public class VideoFilterTest {
    private static final String Z="https://www.zhihu.com/question/123";
    private static final String H="https://bbs.hupu.com/123.html";
    private static String answer(String id,String body,String extra){return "<div class='AnswerItem "+extra+"' data-zop='{\"itemId\":\""+id+"\"}'><div class='RichContent-inner'><div class='RichText'>"+body+"</div></div></div>";}
    @Test public void hupuBadgeOnlyAppliesToItsOwnHeadline()throws Exception{
        String icon="<span class='iconfont iconshipin2 bbs-sl-web-post-shipin'></span>";
        String html="<div class='post-title'><a class='p-title' href='/1.html'>一段现场画面</a> "+icon+"</div>"
                +"<div class='post-title'><a class='p-title' href='/2.html'>短视频行业分析</a></div>"
                +"<div class='post-title'><a class='p-title' href='/3.html'>文字讨论</a><span>其他</span>"+icon+"</div>";
        List<Item> list=SourceParser.list(Source.HUPU,html);
        assertEquals(2,list.size());assertTrue(list.get(0).url.endsWith("/2.html"));assertTrue(list.get(1).url.endsWith("/3.html"));
    }
    @Test public void clsVerificationRequiresUserActionAndNeverCountsAsBody(){
        String link="https://api3.cls.cn/share/article/123";
        for(String raw:new String[]{"<title>访问验证</title>","<div>请按住滑块，拖动到最右边</div>"}){
            Document gate=SourceParser.readingArticle(Source.CLS,raw,link);
            assertTrue(ArticleAccess.clsVerification(gate));assertFalse(gate.hasContent());
            assertTrue(SourceSession.nativeDocumentReady(Source.CLS,gate));
            assertFalse(ArticleReadHistory.readable(gate));
        }
        Document normal=SourceParser.article(Source.CLS,"<section class=content-box><div class=content><p>测试中提示请按住滑块，拖动到最右边</p></div></section>",link);
        assertTrue(normal.hasContent());assertFalse(ArticleAccess.clsVerification(normal));
        assertFalse(ArticleAccess.clsVerification(SourceParser.article(Source.CLS,"<title>普通网页</title>",link)));
    }
    @Test public void untypedArticleNeedsAnActualPlayerAndNoSeparateBody(){
        String base="https://api3.cls.cn/share/article/123";
        String html="<h1>新闻现场</h1><section class=content-box><div class=content>%s</div></section>";
        String player="<video src='https://example.org/clip.mp4'></video>";
        assertTrue(SourceParser.article(Source.CLS,String.format(html,player+"<p>新闻现场</p>"),base).filteredVideo);
        for(String body:new String[]{player+"<p>道路已于今晚八点恢复通车。</p>",player+"<img src='https://example.org/a.jpg'>",
                player+"<p>登录后查看</p>","<p>视频加载中</p>","<aside>"+player+"</aside>",""})
            assertFalse(SourceParser.article(Source.CLS,String.format(html,body),base).filteredVideo);
    }
    @Test public void titlesAndThumbnailsAreNotMediaTypes()throws Exception{
        assertFalse(VideoPolicy.metadata(new JSONObject("{\"title\":\"视频行业的文字讨论\",\"thumbnail\":\"x\",\"attachment\":{\"type\":\"video\"}}")));
        assertTrue(VideoPolicy.metadata(new JSONObject("{\"content_type\":\"video\"}")));
        assertTrue(VideoPolicy.metadata(new JSONObject("{\"is_video\":1}")));
        assertFalse(VideoPolicy.metadata(new JSONObject("{\"is_video\":0}")));
    }
    @Test public void videoMetadataRoundTripsAndLegacyItemsRemainReadable()throws Exception{
        Item video=new Item(Source.HUPU,"视频","https://bbs.hupu.com/1.html","",true);
        assertTrue(Item.from(video.json()).video);
        assertFalse(Item.from(new JSONObject("{\"source\":\"HUPU\",\"title\":\"旧文字帖\",\"url\":\"https://bbs.hupu.com/2.html\"}")).video);
        assertTrue(VideoPolicy.filter(Collections.singletonList(video)).isEmpty());
    }
    @Test public void filtersZhihuVideoUrlWithoutDeletingVideoDiscussion()throws Exception{
        String raw="{\"data\":[{\"target\":{\"title_area\":{\"text\":\"视频内容\"},\"link\":{\"url\":\"https://www.zhihu.com/zvideo/99\"}}},{\"target\":{\"title_area\":{\"text\":\"如何看待短视频行业\"},\"link\":{\"url\":\""+Z+"\"}}}]}";
        List<Item> list=SourceParser.list(Source.ZHIHU,raw);assertEquals(1,list.size());assertEquals(Z,list.get(0).url);
    }
    @Test public void jsonBoardsFilterKnownTypesAndAllVideoIsValidEmpty()throws Exception{
        assertTrue(SourceParser.list(Source.WEIBO,"{\"data\":{\"realtime\":[{\"word\":\"合成视频\",\"is_video\":1}]}}").isEmpty());
    }
    @Test public void hupuBoardUsesOwnRowPlayerNotOtherRow()throws Exception{
        String html="<ul><li><a class='p-title' href='/1.html'>视频卡片</a><video></video></li><li><a class='p-title' href='/2.html'>视频行业文字讨论</a></li></ul>";
        List<Item> list=SourceParser.list(Source.HUPU,html);assertEquals(1,list.size());assertTrue(list.get(0).url.endsWith("/2.html"));
    }
    @Test public void weiboFeedDropsOnlyVideoCardIncludingCaption(){
        String html="<div class='card-wrap'><p class='txt'>纯文字微博讨论</p></div><div class='card-wrap'><p class='txt'>视频配文不当正文</p><div class='WB_video'><video></video></div></div>";
        Document d=SourceParser.article(Source.WEIBO,html,"https://s.weibo.com/weibo?q=test");assertFalse(d.filteredVideo);assertEquals(1,d.sections.size());assertEquals("纯文字微博讨论",d.blocks.get(0).value);assertEquals(1,d.filteredVideos);
    }
    @Test public void recommendationsAndQuotedVideosDoNotDeleteTextPosts(){
        String html="<div class='card-wrap'><p class='txt'>文字微博</p><aside class='recommend'><video></video></aside><div class='WB_feed_expand'><video></video></div></div>";
        Document d=SourceParser.article(Source.WEIBO,html,"https://s.weibo.com/weibo?q=test");assertEquals(0,d.filteredVideos);assertTrue(d.hasContent());
    }
    @Test public void videoQuestionRetainsTextAnswersAndMore(){
        Document d=SourceParser.article(Source.ZHIHU,"<div class='QuestionRichText'><video></video></div>"+answer("text","<p>文字回答</p>","")+answer("video","<p>视频配文</p><video></video>","VideoAnswer"),Z);
        assertFalse(d.filteredVideo);assertTrue(d.unsupportedVideo);assertEquals(1,d.filteredVideos);assertEquals(1,AnswerStream.answers(d));assertEquals("text",d.sections.get(0).id);
        assertTrue(ReaderHtml.render(d,Source.ZHIHU,19).contains("data-continuation='ready'"));
    }
    @Test public void entirelyVideoAnswersStillExposeContinuation(){
        Document d=SourceParser.article(Source.ZHIHU,answer("v","<video></video>",""),Z);
        assertEquals(1,d.filteredVideos);assertFalse(d.hasContent());assertTrue(d.canPresent());assertFalse(d.filteredVideo);
        assertTrue(ReaderHtml.render(d,Source.ZHIHU,19).contains("data-continuation='ready'"));
    }
    @Test public void proseAnswerWithEmbeddedClipRemainsReadable(){
        Document d=SourceParser.article(Source.ZHIHU,answer("text","<p>分析正文第一段</p><div class='VideoCard'><video></video></div><p>分析正文第二段</p>",""),Z);
        assertEquals(0,d.filteredVideos);assertEquals(1,AnswerStream.answers(d));assertTrue(d.unsupportedVideo);
    }
    @Test public void lateVideoClassificationRemovesCachedAnswerAndDoesNotResurrect(){
        Document old=SourceParser.article(Source.ZHIHU,answer("v","<p>先到的配文</p>","")+answer("text","<p>真正文字回答</p>",""),Z);
        Document video=SourceParser.article(Source.ZHIHU,answer("v","<p>先到的配文</p><video></video>","VideoAnswer"),Z);
        Document accumulated=AnswerStream.copy(old);AnswerStream.merge(accumulated,video);assertEquals(1,AnswerStream.answers(accumulated));assertEquals("text",accumulated.sections.get(0).id);
        AnswerStream.merge(accumulated,old);assertEquals(1,AnswerStream.answers(accumulated));assertEquals(1,accumulated.filteredVideos);
    }
    @Test public void mixedMediaUsesTheSameProseRuleForPostsAndAnswers(){
        String report="记者先后走访了施工单位和附近居民，确认了工程进度以及后续的交通安排。"
                +"沿线还将增设新的公交站，方便居民出行，公交公司公布了首班车和末班车的时间。";
        for(String text:List.of(report,"现场视频","#话题#".repeat(20)+"<blockquote>"+report+"</blockquote>")){
            String player="<video></video>";
            boolean readable=text.equals(report);
            Document thread=SourceParser.article(Source.HUPU,"<div class=post-content_main-post-info__demo>"
                    +"<div class=thread-content-detail>"+text+"</div>"+player+"</div>",H);
            Document answers=SourceParser.article(Source.ZHIHU,answer("1",text+player,"VideoAnswer"),Z);
            Document posts=SourceParser.article(Source.WEIBO,"<div class=card-wrap><p class=txt>"+text+"</p>"+player+"</div>",
                    "https://s.weibo.com/weibo?q=test");
            assertEquals(readable,!thread.filteredVideo);
            assertEquals(readable,AnswerStream.answers(answers)==1);
            assertEquals(readable,posts.hasContent());
        }
    }
    @Test public void differentTopicsDoNotSharePersistedVideoIdentity(){
        assertNotEquals(VideoPolicy.key(new Item(Source.WEIBO,"a","https://s.weibo.com/weibo?q=a","")),VideoPolicy.key(new Item(Source.WEIBO,"b","https://s.weibo.com/weibo?q=b","")));
        assertEquals(VideoPolicy.key(new Item(Source.HUPU,"a",H,"")),VideoPolicy.key(new Item(Source.HUPU,"a","https://bbs.hupu.com/123-2.html","")));
    }
    @Test public void ordinaryArticlesWithVideoAttachmentsAreNotVideoFeeds(){
        Document d=SourceParser.article(Source.IFANR,"<article class='c-article-content'><p>技术文章说明</p><video></video></article>","https://www.ifanr.com/123");
        assertFalse(d.filteredVideo);assertTrue(d.hasContent());assertTrue(d.unsupportedVideo);
    }
    @Test public void nestedVideoReplyDoesNotRemoveHupuTextMain(){
        String html="<div class='post-content_main-post-info__fixture'><div class='thread-content-detail'>保留文字主帖</div><div class='reply-list-wrapper'><div class='reply-list-item'><div class='thread-content-detail'>删除视频回复</div><video></video></div></div></div>";
        Document d=SourceParser.article(Source.HUPU,html,"https://bbs.hupu.com/123.html");
        assertFalse(d.filteredVideo);assertEquals(1,d.filteredVideos);assertEquals(1,d.sections.size());assertEquals("保留文字主帖",d.blocks.get(0).value);
    }
    @Test public void questionMetadataDoesNotMistakeAttachmentForWholeQuestion()throws Exception{
        assertFalse(VideoPolicy.metadata(new JSONObject("{\"type\":\"question\",\"is_video\":1}")));
    }
}
