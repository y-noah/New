package app.quietreader;

import app.quietreader.discovery.ContentCategory;
import java.net.URI;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;
import static app.quietreader.Models.*;

final class ChineseFinanceSources {
    private static final Pattern AA_ARTICLE=Pattern.compile("/tc/stocks/news/aafn-con/(NOW\\.[0-9]+)(?:/popular-news/AAFN)?/?");
    private static final Pattern AA_SHARE=Pattern.compile("/share/news/aafn/(NOW\\.[0-9]+)");
    private static final Pattern HK01_ARTICLE=Pattern.compile("/財經快訊/([0-9]+)/[^/]+");
    private static final Pattern MAINLAND=Pattern.compile("內地|内地|中國|中国|大陸|大陆|中美.{0,10}(?:貿易|贸易|關稅|关税|競賽|竞赛)|"
        +"人行|人民銀行|人民银行|內銀|内银|內房|内房|人民幣|人民币|A股|滬股|沪股|滬指|沪指|滬深|沪深|上證|上证|深證|深证|北交所|"
        +"騰訊|腾讯|阿里巴巴|比亞迪|比亚迪|寧德時代|宁德时代|貴州茅台|贵州茅台");
    private static final Pattern OPINION=Pattern.compile("^(?:(?:來稿|来稿|專欄|专栏|社論|社论|觀點|观点|財經視野|财经视野)[｜丨︱：:]|《[^》]*(?:窩輪|窝轮|牛熊證|牛熊证|港股)》)");
    private static final Pattern MARKETS=Pattern.compile("股市|A股|滬股|沪股|滬指|沪指|上證|上证|深證|深证|創業板|创业板|科創板|科创板");
    private static final Pattern HOUSING=Pattern.compile("房地[產产]|樓市|楼市|樓價|楼价|房價|房价|房貸|房贷|內房|内房");
    private static final Pattern MONEY=Pattern.compile("人行|人民銀行|人民银行|公開市場|公开市场|逆回購|逆回购|匯率|汇率|降準|降准");
    private static final Pattern COMPANIES=Pattern.compile("企業|企业|財報|财报|業績|业绩|產業|产业|芯片|晶片|比亞迪|比亚迪");
    private ChineseFinanceSources(){}

    static boolean supports(Source source){return source==Source.AASTOCKS||source==Source.HK01_FINANCE;}

    static String articleIdentity(Source source,String url){
        if(!supports(source)||!UrlPolicy.belongs(source,url))return "";
        if(source==Source.HK01_FINANCE&&!"www.hk01.com".equals(UrlPolicy.host(url)))return "";
        Matcher match=(source==Source.AASTOCKS?AA_ARTICLE:HK01_ARTICLE).matcher(URI.create(url).getPath());
        return match.matches()?match.group(1):"";
    }

    static List<Item> list(Source source,String raw)throws JSONException{
        List<Item> items=source==Source.AASTOCKS?aaList(Jsoup.parse(raw,source.endpoint)):hk01List(new JSONObject(raw));
        if(items.isEmpty())throw new IllegalStateException(source.label+"未返回可用的大陆财经热门报道");
        return items;
    }

    private static List<Item> aaList(org.jsoup.nodes.Document page){
        List<Item> items=new ArrayList<>();
        Set<String> seen=new HashSet<>();
        Element list=page.selectFirst("#aafn-search-c1");
        if(list==null||!page.title().contains("熱門新聞"))return items;
        Set<String> ranked=new HashSet<>();
        int rank=0;
        for(Element link:list.select(".newshead4 > a[href*=/aafn-con/]")){
            String title=link.text();
            if(title.isEmpty())continue;
            String url=link.absUrl("href");
            if(!ranked.add(url))continue;
            rank++;
            String id=articleIdentity(Source.AASTOCKS,url);
            if(!mainland(title)||id.isEmpty()||!seen.add(id))continue;
            String stable="https://www.aastocks.com/tc/stocks/news/aafn-con/"+id+"/";
            items.add(item(Source.AASTOCKS,title,stable,"热门新闻 #"+rank,null,rank));
        }
        return items;
    }

    private static List<Item> hk01List(JSONObject feed)throws JSONException{
        List<Item> items=new ArrayList<>();
        if(feed.getJSONObject("category").optInt("categoryId")!=396)return items;
        JSONArray rows=feed.getJSONArray("items");
        List<JSONObject> articles=new ArrayList<>();
        Set<String> seen=new HashSet<>();
        for(int i=0;i<rows.length();i++){
            JSONObject article=rows.getJSONObject(i).optJSONObject("data");
            if(article==null||article.optInt("mainCategoryId")!=396||article.optInt("isSponsored",1)!=0
                ||!"article".equals(article.optString("contentType"))||reactions(article)<=0)continue;
            String id=articleIdentity(Source.HK01_FINANCE,hk01Url(article));
            if(!id.isEmpty()&&seen.add(id))articles.add(article);
        }
        articles.sort(Comparator.comparingLong(ChineseFinanceSources::reactions).reversed());
        long previous=-1;int rank=0;
        for(int index=0;index<articles.size();index++){
            JSONObject article=articles.get(index);
            long count=reactions(article);
            if(count!=previous){rank=index+1;previous=count;}
            String title=article.optString("title");
            if(!mainland(title))continue;
            String url=URI.create(hk01Url(article)).toASCIIString();
            long seconds=article.optLong("publishTime");
            items.add(item(Source.HK01_FINANCE,title,url,"栏目互动 #"+rank,seconds>0?seconds*1000:null,rank));
        }
        return items;
    }

    private static String hk01Url(JSONObject article){
        return UrlPolicy.normalize(Source.HK01_FINANCE.login,article.optString("canonicalUrl"));
    }

    private static long reactions(JSONObject article){
        long count=0;
        JSONArray reactions=article.optJSONArray("socialReactions");
        if(reactions!=null)for(int i=0;i<reactions.length();i++){
            JSONObject reaction=reactions.optJSONObject(i);
            if(reaction!=null)count+=Math.max(0,reaction.optInt("totalCount"));
        }
        return count;
    }

    private static boolean mainland(String title){
        return MAINLAND.matcher(title).find()&&!OPINION.matcher(title).find();
    }

    private static Item item(Source source,String title,String url,String heat,Long published,int rank){
        ContentCategory category=category(title);
        return new Item(source,title,url,heat,false,"",published,category.name(),"",rank);
    }

    private static ContentCategory category(String title){
        if(HOUSING.matcher(title).find())return ContentCategory.REAL_ESTATE;
        if(MARKETS.matcher(title).find())return ContentCategory.STOCKS;
        if(MONEY.matcher(title).find())return ContentCategory.MONETARY_POLICY;
        if(COMPANIES.matcher(title).find())return ContentCategory.BUSINESS;
        return ContentCategory.CHINA_ECONOMY;
    }

    static Document article(Source source,org.jsoup.nodes.Document page,String url){
        Document result=new Document();
        result.url=url;
        String requested=articleIdentity(source,url);
        boolean aa=source==Source.AASTOCKS;
        Element canonical=page.selectFirst(aa?"meta[property=og:url]":"link[rel=canonical][href]");
        if(requested.isEmpty()||canonical==null)return unavailable(result,source);
        String official;
        if(aa){
            String share=canonical.attr("content");
            if(!UrlPolicy.belongs(source,share))return unavailable(result,source);
            Matcher identity=AA_SHARE.matcher(URI.create(share).getPath());
            official=identity.matches()?identity.group(1):"";
        }else official=articleIdentity(source,canonical.absUrl("href"));
        if(!requested.equals(official))return unavailable(result,source);

        Element heading=page.selectFirst(aa?"meta[property=og:title]":"h1[data-testid=article-title]");
        Element body=page.selectFirst(aa?"#spanContent":"article.cmp-article-detail");
        if(heading==null||body==null||body.text().isEmpty())return unavailable(result,source);
        result.title=aa?heading.attr("content"):heading.text();
        result.byline=source.label;
        Element region=body.clone();
        region.select("aside,nav,script,style,iframe,.related,.relatedArticles,.advertisement,.aafn-related-news").remove();
        if(!aa&&region.select("p").stream().noneMatch(paragraph->!paragraph.text().isEmpty()))
            return unavailable(result,source);
        SourceParser.appendRegion(result,region,"finance-article","正文",false,url);
        return result.hasContent()?result:unavailable(result,source);
    }

    private static Document unavailable(Document result,Source source){
        result.sourceUnavailable=true;
        result.notice="尚未取得"+source.label+"的正文，可在来源页检查访问状态";
        return result;
    }
}
