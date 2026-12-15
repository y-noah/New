package app.New;
import org.junit.Test;
import java.util.*;
import static app.New.Models.*;
import static org.junit.Assert.*;
public class ExpandedSourcesTest {
    @Test public void baiduSkipsPinnedAndKeepsRealHeat()throws Exception{
        String html="<div class='category-wrap_x'><span class='index_x'>置顶</span><a href='https://www.baidu.com/s?wd=top'><span class='c-single-text-ellipsis'>置顶</span></a></div><div class='category-wrap_x'><span class='index_x'>1</span><a href='https://www.baidu.com/s?wd=one'><span class='c-single-text-ellipsis'>真实热搜</span></a><span class='hot-index_x'>10000</span></div>";
        List<Item> rows=SourceParser.list(Source.BAIDU,html);assertEquals(1,rows.size());assertEquals("真实热搜",rows.get(0).title);assertTrue(rows.get(0).detail.contains("10000"));
    }
    @Test public void baiduRankBodyKeepsOnlyNumberedTitlesAndNumericHeat()throws Exception{
        String html="<a data-rank-body='1' href='https://www.baidu.com/s?wd=top'><span data-rank-title-text>置顶</span></a>"
            +"<a data-rank-body='1' href='https://www.baidu.com/s?wd=one&amp;sa=fyb_news'>"
            +"<span data-rank-badge='1' data-rank='1'>1</span><span data-rank-title-text='1'>今日头条</span><span>热</span>"
            +"<span data-rank-desc>简介</span><div data-rank-count='1'><div class='count-num_x'>780.85万</div><div>热搜指数</div></div></a>"
            +"<a data-rank-body href='https://evil.test/s?wd=fake'><span data-rank-badge data-rank='2'>2</span><span data-rank-title-text>假冒</span></a>"
            +"<a data-rank-body href='https://www.baidu.com/s?wd=three'><span data-rank-badge data-rank='3'></span><span data-rank-title-text>第三条新闻</span></a>";
        List<Item> rows=SourceParser.list(Source.BAIDU,html);
        assertEquals(2,rows.size());assertEquals("今日头条",rows.get(0).title);
        assertEquals("780.85万 热搜指数",rows.get(0).detail);assertEquals("热搜 #3",rows.get(1).detail);
        assertEquals("https://www.baidu.com/s?wd=one&sa=fyb_news",rows.get(0).url);
    }
    @Test public void tiebaTopicIsNotMistakenForOnePost()throws Exception{
        List<Item> rows=SourceParser.list(Source.TIEBA,"<a href='/hottopic/browse/hottopic?topic_id=12&topic_name=%E7%83%AD%E8%AE%AE'>4 热议</a><a href='/f?kw=abc'>吧</a>");assertEquals(1,rows.size());assertEquals("热议",rows.get(0).title);assertTrue(rows.get(0).url.contains("topic_id=12"));assertTrue(rows.get(0).source.webReading());
    }
    @Test public void sspaiUsesArticleCardsNotNavigation()throws Exception{
        List<Item> rows=SourceParser.list(Source.SSPAI,"<a href='/post/1'>导航</a><article class='article__card'><a class='article__card__link' href='/post/2'><p class='article__card__title'>正文标题</p><p>作者与摘要</p></a></article>");assertEquals(1,rows.size());assertEquals("正文标题",rows.get(0).title);
    }
    @Test public void v2exHotPageAndReaderKeepRepliesAndPagination()throws Exception{
        List<Item> rows=SourceParser.list(Source.V2EX,"<div id=Main><div class='cell item'><span class=item_title><a href='/t/42'>讨论</a></span></div></div>");assertEquals("https://www.v2ex.com/t/42",rows.get(0).url);
        Document doc=SourceParser.article(Source.V2EX,"<h1>讨论</h1><div class='topic_content'>主帖</div><div class='reply_content'>回复</div><aside>推荐</aside><a rel='next' href='/t/42?p=2'>下一页</a>",rows.get(0).url);
        assertEquals(2,doc.sections.size());assertEquals("https://www.v2ex.com/t/42?p=2",doc.nextUrl);assertFalse(ReaderHtml.render(doc,Source.V2EX,19).contains("推荐"));
    }
    @Test public void newPlatformAllowlistRejectsLookalikesAndAppSchemes(){
        for(Source s:Source.values()){
            assertTrue(s.name(),UrlPolicy.loginAllowed(s,s.login));assertFalse(UrlPolicy.belongs(s,"https://"+UrlPolicy.host(s.endpoint)+".evil.test/"));assertFalse(UrlPolicy.belongs(s,"intent://example"));
        }
        assertTrue(UrlPolicy.loginAllowed(Source.TIEBA,"https://passport.baidu.com/v2/"));assertFalse(UrlPolicy.belongs(Source.BAIDU,"https://tieba.baidu.com/p/1"));
    }
    @Test public void wrongHostCannotBecomeAPlatformRow()throws Exception{
        try{SourceParser.list(Source.SSPAI,"<article class='article__card'><a class='article__card__link' href='https://evil.test/post/2'><p class='article__card__title'>假冒</p></a></article>");fail();}catch(IllegalStateException expected){}
    }

    @Test public void v2exUsesOnlySelectedHotPageMainListInOrder()throws Exception{
        assertEquals("https://www.v2ex.com/?tab=hot",Source.V2EX.endpoint);
        String html="<div id='Rightbar'><div class='cell item'><span class='item_title'><a href='/t/999'>侧栏</a></span></div></div><div id='Main'><div class='cell item'><span class='item_title'><a href='/t/12'>最热第一项</a></span></div><div class='cell item'><span class='item_title'><a href='/t/8'>最热第二项</a></span></div></div>";
        List<Item> rows=SourceParser.list(Source.V2EX,html);
        assertEquals(2,rows.size());assertTrue(rows.get(0).url.endsWith("/t/12"));assertTrue(rows.get(1).url.endsWith("/t/8"));
    }
}
