package app.New;

import org.junit.Test;
import org.jsoup.Jsoup;
import java.util.*;
import static org.junit.Assert.*;
import static app.New.Models.*;

public class WeiboContinuationTest {
    @Test public void mobileRoutePreservesTheEncodedBoardQuery(){
        String base="https://s.weibo.com/weibo?q=";
        assertEquals("https://m.weibo.cn/search?containerid=100103type%3D1%26q%3DA%20B%2BC",
                WeiboPost.mobileSearch(base+"A+B%2BC"));
        for(String other:List.of(base+"x&page=2","https://s.weibo.com.evil.test/weibo?q=x",POST,SEARCH))
            assertEquals(other,WeiboPost.mobileSearch(other));
    }
    private static final String SEARCH="https://m.weibo.cn/search?containerid=synthetic";
    private static final String POST="https://m.weibo.cn/status/Ab123";
    private static String card(String text,String link){return "<div class='card-wrap'><div class='weibo-text'>"+text+link+"</div></div>";}
    private static String link(String url){return "<a href='"+url+"'>全文</a>";}
    private static Document parse(String html){return SourceParser.article(Source.WEIBO,html,SEARCH);}
    private static String authored(String author,String body){return "<div class='card-wrap'><header class='weibo-top'><h3 class='m-text-cut'>"+author+"<img class='vipicon'></h3><h4 class='m-text-cut'>2小时前 来自某客户端</h4></header><div class='weibo-og'><div class='weibo-text'>"+body+"</div></div></div>";}
    private static final String PREVIEW="<p class='txt' node-type='feed_list_content'>开场的几句话…<a action-type='fl_unfold'>展开<i>c</i></a></p>";
    private static final String FULL="<p class='txt' node-type='feed_list_content_full' style='display:none'>开场的几句话，随后还有实质内容。<a action-type='fl_fold'>收起<i>d</i></a></p>";
    @Test public void topicPrefersRelevantCompletePostWithoutMutatingCache(){
        Document doc=parse(card("上商城搜“跨年”预约看直播必得1元红包","")+card("其他演出相关的完整内容","")
                +card("剧场跨年特辑，直播前的排练花絮和幕后故事在这里。",""));
        assertEquals(2,doc.sections.size());
        Item item=new Item(Source.WEIBO,"剧场跨年特辑",SEARCH,"");
        assertTrue(WeiboPost.lead(item,doc).blocks.get(0).value.startsWith("剧场"));
        assertTrue(doc.blocks.get(0).value.startsWith("其他"));
    }
    @Test public void unrelatedFooterTagDoesNotOutrankTheActualEvent(){
        String title="乐团跨年音乐会";
        Document result=parse(card("周末车管所也可以办理相关业务，详情请查看官方发布的通知。#"+title+"#","")
                +card("昨晚交响乐团跨年音乐会的现场迎来了新一年的第一位观众，舞台演出精彩纷呈。",""));
        Item item=new Item(Source.WEIBO,title,SEARCH,"");
        assertTrue(WeiboPost.lead(item,result).blocks.get(0).value.startsWith("昨晚"));
        String key=ArticleText.key(title);
        assertTrue(ArticleText.relevance(key,"本届音乐节还有乐团跨年演出。")>ArticleText.relevance(key,"停车通知 #"+title+"#"));
        assertEquals(0,ArticleText.relevance(key,"从未提到这个主题。"));
    }
    @Test public void originalMustContinueTheSameTopicPost(){
        String prefix="今晚开幕式现场有三万名观众，开场节目";
        String copy=prefix+"采用了新的声光技术并邀请各地的演出团体合作完成，观众纷纷起立为他们鼓掌。";
        Document results=parse(card("昨天完全不相干的其他活动…",link(POST+"2"))+card(prefix+"…",link(POST)));
        Item item=new Item(Source.WEIBO,"今晚开幕式最新消息",SEARCH,"");
        Document topic=WeiboPost.lead(item,results);
        Document full=SourceParser.article(Source.WEIBO,card(copy,""),POST);
        assertEquals(POST,topic.sections.get(0).continuationUrl);
        assertNull(WeiboPost.withOriginal(topic,POST+"2",full));
        assertNull(WeiboPost.withOriginal(topic,POST,SourceParser.article(Source.WEIBO,card("其他消息"+copy,""),POST)));
        Document merged=WeiboPost.withOriginal(topic,POST,full);
        assertNotNull(merged);assertEquals(copy,merged.blocks.get(0).value);
        assertEquals("",merged.sections.get(0).continuationUrl);
        assertEquals(POST,topic.sections.get(0).continuationUrl);
        assertEquals(POST+"2",merged.sections.get(1).continuationUrl);
    }
    @Test public void searchLeadsWithFullTextAndKeepsEmojiInline(){
        String icon="https://h5.sinaimg.cn/m/emoticon/icon/emoji/star.png";
        Document doc=parse(card("打开京东APP摇一摇，赢现金红包","")
                +card("截短的帖子…",link(POST))
                +card("这是现场读者发布的完整图文消息，写了明天的比赛安排和比赛场馆，附上现场照片供大家参考。<img src='"+icon+"' alt='星星'>",""));
        assertEquals(2,doc.sections.size());
        assertEquals(POST,doc.sections.get(1).continuationUrl);
        assertEquals(icon,doc.blocks.get(0).inlineImages.get(0).url);
        assertFalse(doc.blocks.stream().anyMatch(b->b.value.contains("红包")));
    }
    @Test public void desktopSearchShowsOneCompletePostWithoutCollapsedCopy(){
        Document d=parse("<div class='card-wrap'>"+PREVIEW+FULL+"</div>");
        assertEquals(1,d.sections.size());
        assertEquals("开场的几句话，随后还有实质内容。",d.sections.get(0).blocks.get(0).value);
        assertFalse(ArticleText.incomplete(d));
    }
    @Test public void missingFullTextIsNotSatisfiedByAnotherCardOrEmptyHiddenNode(){
        Document d=parse("<div class='card-wrap'>"+PREVIEW+"<p class='txt' node-type='feed_list_content_full'></p></div><div class='card-wrap'>"+FULL+"</div>");
        assertEquals(2,d.sections.size());assertTrue(ArticleText.incomplete(d));
        assertFalse(ArticleText.incomplete(parse(card("明天将展开讨论",""))));
    }
    @Test public void unmatchedAdjacentTextIsNotDeleted(){
        Document d=parse("<div class='card-wrap'>"+PREVIEW+FULL.replace("开场的几句话","另一个人的观点")+"</div>");
        assertEquals(2,d.sections.size());
    }
    @Test public void aVideoCaptionCanBeFollowedByAnOpenCompletePost(){
        Document doc=parse(authored("第一位","当我过度节俭带来廉价人生后... #关于节俭的想法# L作者的微博视频")
                +authored("第二位","#话题#")+authored("第三位","从日常生活中的选择谈起，逐项说明家庭开销的变化。".repeat(7)+"这里是结尾")
                +authored("第四位","另一个长回答。".repeat(30)));
        Set<String> expanded=new HashSet<>();ReaderHtml.expandPrimary(doc,expanded);
        assertEquals(Set.of(doc.sections.get(0).id,doc.sections.get(2).id),expanded);
        assertTrue(ReaderHtml.render(doc,Source.WEIBO,14,false,expanded,false).contains("这里是结尾"));
    }
    @Test public void mobilePostsRetainTheirOwnHeaderAuthorsWithoutTimeOrBadges(){
        Document d=parse(authored("甲作者","第一条正文")+authored("乙作者","第二条正文"));
        assertEquals("微博 · 甲作者",d.sections.get(0).label);assertEquals("微博 · 乙作者",d.sections.get(1).label);
        assertFalse(d.blocks.stream().anyMatch(b->b.value.contains("2小时前")));assertTrue(ReaderHtml.render(d,Source.WEIBO,19).contains("微博 · 甲作者"));
    }
    @Test public void desktopPostAuthorComesFromItsInfoRatherThanAMention(){
        Document d=parse("<div class='card-wrap'><div class='info'><a class='name'>桌面作者</a></div><p class='txt'>正文提及<a class='name'>被提及的人</a></p></div>");
        assertEquals("微博 · 桌面作者",d.sections.get(0).label);
    }
    @Test public void equalTextByDifferentAuthorsKeepsSeparateCardsAndFoldIdentities(){
        Document d=parse(authored("甲作者","相同文字")+authored("乙作者","相同文字"));
        assertEquals(2,d.sections.size());assertNotEquals(d.sections.get(0).id,d.sections.get(1).id);
        assertEquals(1,parse(authored("甲作者","相同文字")+authored("甲作者","相同文字")).sections.size());
    }
    @Test public void recommendationAndNestedCardsCannotSupplyMissingAuthor(){
        Document d=parse("<div class='card-wrap'><aside class='recommend'><header><h3 class='m-text-cut'>推荐作者</h3></header></aside><div class='card'><header><h3 class='m-text-cut'>另一张卡片作者</h3></header></div><div class='weibo-text'>没有作者的正文</div></div>");
        assertEquals("微博",d.sections.get(0).label);
    }
    @Test public void quotedPostNeverInheritsRepostingAuthorsName(){
        Document d=parse("<div class='card-wrap'><header><h3 class='m-text-cut'>转发者</h3></header><div class='weibo-og'><div class='weibo-text'>转发附言</div></div><div class='weibo-rp'><div class='weibo-text'>被转发内容</div></div></div>");
        assertEquals("微博 · 转发者",d.sections.get(0).label);assertEquals("微博",d.sections.get(1).label);
    }
    @Test public void retainsObservedFulltextDestinationWithoutTurningItIntoBodyText(){
        Document d=parse(card("原帖摘要…",link(POST)));
        assertEquals(1,d.sections.size());assertEquals(POST,d.sections.get(0).continuationUrl);
        assertEquals("weibo-Ab123",d.sections.get(0).id);assertEquals("原帖摘要…",d.blocks.get(0).value);
        assertTrue(d.notice.contains("摘要"));
        assertTrue(ReaderHtml.render(d,Source.WEIBO,19).contains("继续读取原帖"));
    }
    @Test public void fulltextEntryBelongsOnlyToItsExpandedSection(){
        Document d=parse(card("第一个摘要",link(POST))+card("第二个摘要",link("https://m.weibo.cn/status/Cd456")));
        String folded=ReaderHtml.render(d,Source.WEIBO,19,true,Collections.emptySet(),false);
        assertTrue(Jsoup.parse(folded).select("a[href^='https://new.invalid/post?index=']").isEmpty());
        org.jsoup.nodes.Document open=Jsoup.parse(ReaderHtml.render(d,Source.WEIBO,19,true,Collections.singleton("weibo-Ab123"),false));
        assertEquals(1,open.select("a[href='https://new.invalid/post?index=0']").size());
        assertTrue(open.select("a[href='https://new.invalid/post?index=1']").isEmpty());
        assertFalse(open.html().contains("<script"));
    }
    @Test public void relativeEntryUsesTheActualMobileDocumentBase(){
        Document d=parse(card("原帖摘要",link("/status/Ab123")));
        assertEquals(POST,d.sections.get(0).continuationUrl);
    }
    @Test public void identicalTeasersWithDifferentPostIdsDoNotCollapseTogether(){
        Document d=parse(authored("同一作者","相同摘要"+link(POST))
                +authored("同一作者","相同摘要"+link("https://m.weibo.cn/detail/Cd456?tracking=2")));
        assertEquals(2,d.sections.size());assertNotEquals(d.sections.get(0).id,d.sections.get(1).id);
    }
    @Test public void equivalentPostLinksDeduplicateMatchingCardsAndKeepTheFirstDestination(){
        String first=POST+"?tracking=1",alias="https://m.weibo.cn/detail/Ab123?tracking=2";
        String photo="<img data-src='/same.jpg'>";
        Document d=parse(authored("同一作者","相同摘要"+photo+link(first))
                +authored("同一作者","相同摘要"+photo+link(first))
                +authored("同一作者","相同摘要"+photo+link(POST+"?tracking=3"))
                +authored("同一作者","相同摘要"+photo+link(alias)));
        assertEquals(1,d.sections.size());
        assertEquals(first,d.sections.get(0).continuationUrl);
        assertTrue(d.containsImage("https://m.weibo.cn/same.jpg"));
    }
    @Test public void equivalentPostLinksPreserveDifferencesInAuthorTextOrMedia(){
        String alias="https://m.weibo.cn/detail/Ab123?tracking=2";
        String firstImage="<img src='data:image/gif;base64,AAAA' data-src='/first.jpg'>";
        String secondImage="<img src='data:image/gif;base64,AAAA' data-src='/second.jpg'>";
        String first=authored("同一作者","共同开头，第一段。"+firstImage+link(POST));
        assertEquals(2,parse(first+authored("另一作者","共同开头，第一段。"+firstImage+link(alias))).sections.size());
        assertEquals(2,parse(first+authored("同一作者","共同开头，第二段。"+firstImage+link(alias))).sections.size());
        Document d=parse(first+authored("同一作者","共同开头，第一段。"+secondImage+link(alias)));
        assertEquals(2,d.sections.size());
        assertTrue(d.containsImage("https://m.weibo.cn/first.jpg"));
        assertTrue(d.containsImage("https://m.weibo.cn/second.jpg"));
    }
    @Test public void videosCannotGetAContinuationCard(){
        Document d=parse("<div class='card-wrap'><div class='weibo-text'>视频配文"+link(POST)
                +"</div><div class='card-video type-video'><div class='mwb-video'></div></div></div>");
        assertFalse(d.filteredVideo);assertEquals(1,d.filteredVideos);assertTrue(d.sections.isEmpty());
        assertFalse(ReaderHtml.render(d,Source.WEIBO,19).contains("继续读取原帖"));
    }
    @Test public void unrelatedExternalOrUnsafeFulltextLinksAreNotFollowed(){
        for(String url:new String[]{"https://example.com/status/Ab123","https://m.weibo.cn.evil.example/status/Ab123",
                "https://user@m.weibo.cn/status/Ab123","https://m.weibo.cn:8443/status/Ab123",
                "javascript:alert(1)","intent://status/Ab123","https://m.weibo.cn/status/Ab123/extra",
                "https://m.weibo.cn/login?next=/status/Ab123","https://m.weibo.cn/status/Ab%31"}){
            Document d=parse(card("保留摘要",link(url)));assertEquals(url,"",d.sections.get(0).continuationUrl);
        }
    }
    @Test public void recommendationOrQuotedFulltextIsNotTheCurrentPost(){
        Document d=parse(card("正常正文","<aside class='recommend'>"+link(POST)+"</aside><blockquote>"+link(POST)+"</blockquote>"));
        assertEquals("",d.sections.get(0).continuationUrl);
    }
    @Test public void ambiguousPostLinksDoNotChooseAnArbitraryArticle(){
        Document d=parse(card("正文",link(POST)+link("https://m.weibo.cn/status/Other")));
        assertEquals("",d.sections.get(0).continuationUrl);
    }
    @Test public void wordFulltextWithoutAnEntryAndUnrelatedAnchorRemainOrdinaryText(){
        Document d=parse(card("我在讨论全文阅读功能。", "<a href='"+POST+"'>另一个人的帖子</a>"));
        assertEquals("",d.sections.get(0).continuationUrl);assertTrue(d.blocks.get(0).value.contains("全文阅读"));
    }
    @Test public void onlyKnownTopicPagesCanOfferContinuation(){
        Document d=SourceParser.article(Source.WEIBO,card("单条正文",link(POST)),POST);
        assertEquals("",d.sections.get(0).continuationUrl);
        assertFalse(ReaderHtml.render(d,Source.WEIBO,19).contains("继续读取原帖"));
        Section injected=new Section("a","文字",false);injected.continuationUrl=POST;
        assertFalse(WeiboPost.canContinue(Source.ZHIHU,SEARCH,injected));
        assertFalse(WeiboPost.canContinue(Source.WEIBO,POST,injected));
    }
    @Test public void destinationChangesBreakStabilityAndSurviveMemoryCopy(){
        Document d=parse(card("原帖摘要",link(POST)));String before=DocumentFingerprint.of(d);
        d.sections.get(0).continuationUrl="https://m.weibo.cn/status/Other";
        assertNotEquals(before,DocumentFingerprint.of(d));
        assertEquals(d.sections.get(0).continuationUrl,AnswerStream.copy(d).sections.get(0).continuationUrl);
    }
    @Test public void explicitMobileAliasesCompareOnlyExactIds(){
        assertTrue(WeiboPost.same(POST,"https://m.weibo.cn/detail/Ab123?tracking=1"));
        assertFalse(WeiboPost.same(POST,"https://m.weibo.cn/detail/ab123"));
        assertFalse(WeiboPost.same(POST,"https://m.weibo.cn/detail/123"));
    }
    @Test public void mobileOriginalPhotosFollowItsTextButAvatarsRecommendationsAndQuotesDoNot(){
        String photos="<div class='weibo-media-wraps'><img src='https://example.com/photo.jpg'><img src='https://example.com/photo.jpg'><img data-src='/photo2.jpg'></div>";
        Document d=parse("<div class='card-wrap'><header><img src='https://example.com/avatar.jpg'></header><article class='weibo-main'><div class='weibo-og'>"
                +"<div class='weibo-text'>原帖配文"+link(POST)+"</div><div class='weibo-media'>"+photos+"</div>"
                +"<aside class='recommend'><div class='weibo-media-wraps'><img src='https://example.com/ad.jpg'></div></aside>"
                +"<blockquote><div class='weibo-media-wraps'><img src='https://example.com/quote.jpg'></div></blockquote>"
                +"</div></article></div>");
        assertEquals(3,d.blocks.size());assertEquals("原帖配文",d.blocks.get(0).value);
        assertEquals("https://example.com/photo.jpg",d.blocks.get(1).value);
        assertEquals("https://m.weibo.cn/photo2.jpg",d.blocks.get(2).value);
        assertEquals(3,d.sections.get(0).blocks.size());
    }
    @Test public void videoPosterCannotMasqueradeAsAnExtractedPhoto(){
        Document d=parse("<div class='card-wrap'><div class='weibo-og'><div class='weibo-text'>视频配文</div>"
                +"<div class='weibo-media-wraps'><div class='card-video type-video'><img src='https://example.com/poster.jpg'></div></div></div></div>");
        assertEquals(1,d.filteredVideos);assertTrue(d.blocks.isEmpty());
    }
    private static String photoCard(String text,String image){
        return "<div class='card-wrap'><div class='weibo-og'><div class='weibo-text'>"+text
                +"</div><div class='weibo-media-wraps'><img src='"+image+"'></div></div></div>";
    }
    @Test public void equalCaptionsWithDifferentOriginalPhotosRemainSeparateAndFoldIndependently(){
        Document d=parse(photoCard("同一话题的配文","https://example.com/first.jpg")
                +photoCard("同一话题的配文","https://example.com/second.jpg"));
        assertEquals(2,d.sections.size());assertNotEquals(d.sections.get(0).id,d.sections.get(1).id);
        assertTrue(d.containsImage("https://example.com/first.jpg"));assertTrue(d.containsImage("https://example.com/second.jpg"));
        org.jsoup.nodes.Document opened=Jsoup.parse(ReaderHtml.render(d,Source.WEIBO,19,true,Collections.singleton(d.sections.get(0).id),false));
        assertEquals(1,opened.select("#part-0 figure").size());assertTrue(opened.select("#part-1 figure").isEmpty());
    }
    @Test public void photoOnlyMobilePostsAreNotMergedBecauseTheirTextIsEmpty(){
        Document d=parse(photoCard("","https://example.com/first.jpg")+photoCard("","https://example.com/second.jpg"));
        assertEquals(2,d.sections.size());assertNotEquals(d.sections.get(0).id,d.sections.get(1).id);
    }
    @Test public void repeatedOriginalPhotoAndCaptionStillDeduplicate(){
        String post=photoCard("配文","https://example.com/first.jpg");
        assertEquals(1,parse(post+post).sections.size());
    }
}
