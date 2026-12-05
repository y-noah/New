package app.quietreader;

import app.quietreader.discovery.CandidateOrder;
import app.quietreader.discovery.ContentCategory;
import app.quietreader.discovery.ContentLanguage;
import app.quietreader.discovery.HotCandidate;
import java.util.List;
import java.util.stream.Collectors;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import static app.quietreader.Models.*;
import static org.junit.Assert.*;

public class ChineseFinanceSourcesTest {
    private static final String AA="https://www.aastocks.com/tc/stocks/news/aafn-con/NOW.1234567/";
    private static final String HK01="https://www.hk01.com/財經快訊/1234567/內地股市";
    private static final String HK01_PROPERTY="https://www.hk01.com/財經快訊/1234568/內地樓市";

    @Test public void onlyMainlandFinanceHeadlinesEnterTheFeed() throws Exception {
        List<Item> radio=ChineseFinanceSources.list(Source.AASTOCKS,"<title>AASTOCKS - 熱門新聞</title><div id=aafn-search-c1>"
            +"<div class=newshead4><a href='"+AA.replace("1234567","1234568")+"'>日股高收約0.5%</a></div>"
            +"<div class=newshead4><a href='"+AA+"'>內地股市反覆向上</a></div></div>");
        JSONObject foreign=hkItem(HK01_PROPERTY,"日股高收約0.5%",24);
        JSONObject mainland=hkItem(HK01,"內地股市交易簡報",7);
        JSONObject commentary=hkItem(HK01_PROPERTY+"2","來稿｜內地樓市",2);
        JSONArray feed=new JSONArray().put(foreign).put(mainland).put(commentary);
        JSONObject data=new JSONObject().put("category",new JSONObject().put("categoryId",396)).put("items",feed);
        List<Item> portal=ChineseFinanceSources.list(Source.HK01_FINANCE,data.toString());
        assertEquals(1,radio.size());
        assertEquals(1,portal.size());
        assertEquals(ContentCategory.STOCKS.name(),radio.get(0).sourceTag);
        assertEquals(ContentCategory.STOCKS.name(),portal.get(0).sourceTag);
        assertEquals(2,radio.get(0).hotRank);
        assertEquals(2,portal.get(0).hotRank);
        assertEquals(2,Item.from(portal.get(0).json()).hotRank);
        HotCandidate ranked=new HotCandidate(Source.HK01_FINANCE,portal.get(0).url,portal.get(0).title,"","",false,2,null,1);
        assertEquals(Math.log(2)/Math.log(3),app.quietreader.discovery.SourceHeat.strength(ranked),0.000001);
        assertEquals("",ChineseFinanceSources.articleIdentity(Source.HK01_FINANCE,HK01.replace("hk01.com","hk01.com.example.org")));
        assertEquals("",ChineseFinanceSources.articleIdentity(Source.HK01_FINANCE,HK01.replace("財經快訊","即時國際")));
    }

    @Test public void verifiesCanonicalIdentityAndReadsOnlyTheArticle() {
        String markup="<link rel=canonical href='"+HK01+"'>"
            +"<h1 data-testid=article-title>市場交易簡報</h1><article class=cmp-article-detail>"
            +"<p>正文記錄這一天的收盤行情。</p><aside><p>其他新聞內容</p></aside></article>";
        Document free=SourceParser.article(Source.HK01_FINANCE,markup,HK01);
        assertTrue(free.hasContent());
        assertFalse(free.blocks.stream().anyMatch(block->block.value.contains("其他新聞")));
        assertTrue(SourceParser.article(Source.HK01_FINANCE,markup,HK01_PROPERTY).sourceUnavailable);
        assertTrue(SourceParser.article(Source.HK01_FINANCE,markup.replace("cmp-article-detail","other"),HK01).sourceUnavailable);
        Document aa=SourceParser.article(Source.AASTOCKS,
            "<meta property=og:url content='https://www.aastocks.com/share/news/aafn/NOW.1234567?lang=chi'>"
            +"<meta property=og:title content='市場交易簡報'><div id=spanContent>第一段報道記錄股市交易情況。<br><br>第二段補充板塊數據。</div>",AA);
        assertTrue(aa.hasContent());
    }

    private static JSONObject hkItem(String url,String title,int reactions) throws Exception {
        JSONObject article=new JSONObject().put("canonicalUrl",url).put("title",title)
            .put("mainCategoryId",396).put("isSponsored",0).put("contentType","article")
            .put("socialReactions",new JSONArray().put(new JSONObject().put("totalCount",reactions)));
        return new JSONObject().put("data",article);
    }

}
