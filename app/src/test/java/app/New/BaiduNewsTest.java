package app.New;

import java.util.*;
import org.jsoup.Jsoup;
import org.junit.Test;
import static app.New.Models.*;
import static org.junit.Assert.*;

public class BaiduNewsTest {
    static final String TOPIC="明年续保交强险 保单可能多一笔钱";
    static final Item ITEM=new Item(Source.BAIDU,TOPIC,"https://www.baidu.com/s?wd=test&sa=fyb_news","",false,"车船税将调整。",null);
    static final String STORY="https://www.yoojia.com/article/123456789.html";
    static final String TITLE="明年续保交强险，保单可能多一笔钱！部分车辆政策调整";
    static String search(String title,String target){
        return "<title>百度资讯搜索_"+TOPIC+"</title><div id=content_left><div tpl=news-normal mu='"+target+"'>"
                +"<h3><a href='"+target+"'>"+title+"</a></h3><div class=c-abstract>仅为检索摘要</div></div></div>";
    }
    static String page(String text){
        return "<h1>"+TITLE+"</h1><div class='highlight_highlight__aa23'>"+text
                +"<aside><p>推荐文章</p></aside></div><p>页脚广告</p>";
    }
    @Test public void publisherIndexAndArticleMustBothMatch(){
        String url=BaiduNews.CCTV+"2026/12/22/ARTIabc123.shtml";
        String index="<a href='"+url+"'>"+TITLE+"</a><a href='https://news.cctv.com.example.org/page'>"+TOPIC+"</a>";
        Map<String,String> links=BaiduNews.headlines(BaiduNews.CCTV,index);
        assertEquals(1,links.size());assertEquals(url,BaiduNews.published(ITEM,links));
        StringBuilder story=new StringBuilder("<p>图文解读这次调整的具体内容和详细变化。</p>".repeat(4));
        for(int i=0;i<8;i++)story.append("<p><img src='//p1.img.cctvpic.com/photoworkspace/contentimg/2026/12/22/").append(i).append(".jpg'></p>");
        String html="<h1>"+TITLE+"</h1><script>var contentdate = '"+story.toString().replace("'","\"")+"';</script><div id=content_area></div>";
        Document doc=BaiduNews.parse(ITEM,url,html);
        assertNotNull(doc);assertEquals(8,doc.blocks.stream().filter(b->b.type.equals("image")).count());
        assertNull(BaiduNews.parse(ITEM,url,html.replace(TITLE,"另一个事件")));
        assertNull(BaiduNews.parse(ITEM,url,html.replace("var contentdate","other_data")));
        assertNull(BaiduNews.parse(ITEM,url,html.replace("cctvpic.com","example.org")));
    }
    @Test public void splitStoryRequiresThePublishersOwnCompleteArticle(){
        String base=BaiduNews.CHINA+"socialgd/10001/20261226/101";
        String first=base+".html",full=base+"_all.html";
        assertEquals(first,BaiduNews.published(ITEM,BaiduNews.headlines(BaiduNews.ROLLING,"<a href='"+first+"'>"+TITLE+"</a>")));
        String article="<h1>站点名称</h1><h1 id=chan_newsTitle>"+TITLE+"</h1><div id=chan_newsDetail>"
                +"<p>这是一篇测试报道，列出此次政策变化、适用范围和执行时间，以及其他细节。</p>".repeat(6)+"</div>";
        String paged=article+"<div id=chan_multipageNumN><a href='101_all.html#page_2'>全文</a></div>";
        assertEquals(full,BaiduNews.completeUrl(first,Jsoup.parse(paged,first)));
        assertEquals("",BaiduNews.completeUrl(first,Jsoup.parse(paged.replace("101_all","102_all"),first)));
        assertNull(BaiduNews.parse(ITEM,first,paged));
        assertNotNull(BaiduNews.parse(ITEM,full,article));
    }
    @Test public void resolvesOnlyMatchingPublisherAddresses(){
        assertEquals(List.of(STORY),BaiduNews.candidates(ITEM,search(TITLE,STORY)));
        assertTrue(BaiduNews.candidates(ITEM,search("其他保单",STORY)).isEmpty());
        assertTrue(BaiduNews.candidates(ITEM,search(TITLE,STORY).replace("百度资讯搜索_"+TOPIC,"百度资讯搜索_另一条").trim()).isEmpty());
        assertTrue(BaiduNews.candidates(ITEM,search(TITLE,STORY).replace("href='"+STORY,"href='"+STORY+"0")).isEmpty());
        for(String url:List.of("https://127.0.0.1/article/123.html","https://www.yoojia.com.example.org/article/123.html",
                "https://www.yoojia.com/redirect", "https://www.yoojia.com:123/article/123.html"))
            assertTrue(BaiduNews.candidates(ITEM,search(TITLE,url)).isEmpty());
        assertFalse(BaiduNews.matches("今天发布的通知是真的","今天发布的通知不是真的"));
        assertTrue(BaiduNews.matches(TOPIC,"车主注意，明年续保交强险，保单上可能多一笔钱"));
    }
    @Test public void reportRendersWithAttributionAndSurvivesCacheRoundTrip()throws Exception{
        String text="<p>这段测试文字说明续保政策和适用时间，文章正文分别介绍处理方式和实际情况。</p>".repeat(5)
                +"<p>这里是报道最后一段，不能只保留开头。</p>";
        Document d=BaiduNews.parse(ITEM,STORY,page(text));
        assertNotNull(d);ArticleVersion.capture(ITEM,d);d.cachedAt=100;
        Document restored=ReadingHistory.restore(new org.json.JSONObject().put("bodyAt",d.cachedAt).put("document",ReadingHistory.encode(d)));
        assertEquals(ITEM.url,restored.url);
        assertTrue(ArticleVersion.matches(ITEM,restored));
        assertTrue(ArticleReadHistory.displayed(ITEM,restored));
        assertTrue(ArticleVersion.readableCached(ITEM,restored,101,false));
        org.jsoup.nodes.Document html=Jsoup.parse(ReaderHtml.render(restored,ITEM.source,14));
        assertEquals(STORY,html.selectFirst(".part a[href]").attr("href"));
        assertTrue(html.text().contains("最后一段"));assertFalse(html.text().contains("推荐文章"));
        assertFalse(html.text().contains("页脚广告"));assertFalse(html.text().contains(ITEM.snippet));
        assertTrue(ArticleText.preview(TOPIC,restored).startsWith("这段测试文字"));
    }
    @Test public void rejectsPreviewChallengeAndWrongArticle(){
        String paragraphs="<p>这条正文是一个测试样本，必须核实文章标题。</p>".repeat(12);
        assertNull(BaiduNews.parse(ITEM,STORY,page("<p>只有导读</p>")));
        assertNull(BaiduNews.parse(ITEM,STORY,"<title>百度安全验证</title>"));
        assertNull(BaiduNews.parse(ITEM,STORY,page(paragraphs+"<p>登录后查看全文</p>")));
        assertNull(BaiduNews.parse(ITEM,STORY,page(paragraphs).replace(TITLE,"相似但并非同一事件")));
        assertNull(BaiduNews.parse(ITEM,STORY,page("<p>车船税将调整。</p>")));
    }
    @Test public void staleBoardAndSearchSummariesAreNotReadsEvenOffline()throws Exception{
        for(String id:List.of("search-intro","search-summary")){
            Document d=new Document();d.title=TOPIC;d.url=ITEM.url;d.cachedAt=100;
            Section s=new Section(id,"来源摘要",false);s.blocks.add(new Block("text",ITEM.snippet));
            d.sections.add(s);d.blocks.addAll(s.blocks);ArticleVersion.capture(ITEM,d);
            Document decoded=ReadingHistory.restore(new org.json.JSONObject().put("bodyAt",d.cachedAt).put("document",ReadingHistory.encode(d)));
            assertTrue(decoded.sourceUnavailable);
            assertFalse(ArticleReadHistory.displayed(ITEM,decoded));
            assertFalse(ArticleVersion.readableCached(ITEM,decoded,101,true));
            assertFalse(ArticleVersion.readableCached(ITEM,decoded,101,false));
        }
        Document missing=BaiduNews.missing(ITEM);
        assertFalse(missing.hasContent());assertFalse(ArticleReadHistory.displayed(ITEM,missing));
        assertTrue(missing.notice.contains("完整报道"));
    }
    @Test public void incompleteSourcesMustContinueLoading(){
        Document doc=new Document();doc.title="测试主题";doc.url="https://www.zhihu.com/question/123";
        Section prompt=new Section("q","问题补充",false);prompt.blocks.add(new Block("text","问题描述"));doc.sections.add(prompt);
        assertFalse(SourceSession.nativeDocumentReady(Source.ZHIHU,doc));
        assertFalse(ArticleReadHistory.readable(doc));
        assertTrue(ReaderHtml.render(doc,Source.ZHIHU,14).contains("尚未加载回答"));
        Section answer=new Section("answer","回答",true);answer.blocks.add(new Block("text","可以。"));doc.sections.add(answer);
        assertTrue(ArticleReadHistory.readable(doc));
        doc.sections.clear();Section lead=new Section("a","正文",false);lead.blocks.add(new Block("text","导读：开头部分"));doc.sections.add(lead);
        assertFalse(ArticleReadHistory.readable(doc));assertFalse(SourceSession.nativeDocumentReady(Source.INFOQ,doc));
        lead.blocks.add(new Block("text","第二段是新闻内容。"));assertTrue(ArticleReadHistory.readable(doc));
    }
    @Test public void accessAndDeadlineFailuresAreNeverBodies()throws Exception{
        for(Document doc:List.of(BaiduNews.verification(ITEM),BaiduNews.timeout(ITEM))){
            assertTrue(doc.sourceUnavailable);
            assertFalse(ArticleReadHistory.readable(doc));
            assertTrue(SourceSession.nativeDocumentReady(Source.BAIDU,doc));
        }
        try(RequestQueue queue=new RequestQueue()){
            RequestQueue.Ticket ticket=queue.register();
            ticket.limitNetwork(0);
            assertThrows(java.net.SocketTimeoutException.class,ticket::checkNetwork);
            ticket.check();
        }
    }
    @Test public void opensFirstWeiboPostBeyondCollapsedPreview(){
        Document doc=new Document();doc.url="https://s.weibo.com/weibo?q=test";
        for(String id:List.of("a","b")){
            Section section=new Section(id,"微博 · 测试",false);
            section.blocks.add(new Block("text","这段微博很长。".repeat(40)+"结尾"+id));doc.sections.add(section);
        }
        Set<String> expanded=new HashSet<>();ReaderHtml.expandPrimary(doc,expanded);
        String html=ReaderHtml.render(doc,Source.WEIBO,14,false,expanded,false);
        assertTrue(html.contains("结尾a"));assertFalse(html.contains("结尾b"));
    }
}
