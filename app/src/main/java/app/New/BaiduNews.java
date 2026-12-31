package app.New;

import java.net.URI;
import java.net.URLEncoder;
import java.util.*;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;
import static app.New.Models.*;

/** Resolve a trend to one attributed report. Search snippets are never article blocks. */
final class BaiduNews {
    static final String REPORT="baidu-report";
    private BaiduNews(){}
    static final String CHINA="https://news.china.com/";
    static final String ROLLING=CHINA+"news100/";
    static final String CCTV="https://news.cctv.com/";
    // One public publisher index for the entire board. No search terms or login data are sent.
    static Map<String,String> headlines(String home,String html){
        Map<String,String> stories=new LinkedHashMap<>();
        String origin=home.equals(ROLLING)?CHINA:home;
        if(!origin.equals(CCTV)&&!origin.equals(CHINA))return stories;
        for(Element a:Jsoup.parse(html,home).select("a[href]")){
            String url=a.absUrl("href");
            if(!url.startsWith(origin)||selector(url).isEmpty())continue;
            String title=a.text().trim();
            if(!title.isEmpty()&&title.length()<=180)stories.putIfAbsent(title,url);
        }
        return stories;
    }
    static String published(Item item,Map<String,String> stories){
        if(item.source!=Source.BAIDU||!topic(item.url)||key(item.title).length()<6)return "";
        for(Map.Entry<String,String> entry:stories.entrySet())if(matches(item.title,entry.getKey()))return entry.getValue();
        return "";
    }
    static String search(String title){
        try{return "https://www.baidu.com/s?tn=news&word="+URLEncoder.encode(title,"UTF-8").replace("+","%20");}
        catch(java.io.UnsupportedEncodingException impossible){throw new AssertionError(impossible);}
    }
    static boolean topic(String url){
        return ("www.baidu.com".equals(UrlPolicy.host(url))||"m.baidu.com".equals(UrlPolicy.host(url)))
                &&"/s".equals(URI.create(url).getPath());
    }
    static boolean report(Document doc){
        return doc.sections.size()==1&&REPORT.equals(doc.sections.get(0).id);
    }
    static Document verification(Item item){
        Document doc=missing(item);doc.notice="百度资讯需要安全验证。请完成验证后点“返回阅读”，应用会重新查找完整报道。";return doc;
    }
    static Document timeout(Item item){
        Document doc=missing(item);doc.notice="读取报道超时，可重试或打开百度资讯。";return doc;
    }
    static Document missing(Item item){
        Document doc=new Document();doc.url=item.url;doc.title=item.title;doc.sourceUnavailable=true;
        doc.notice="未找到可读取的完整报道。可以打开百度资讯，查看这个话题的其他来源。";
        return doc;
    }

    // Only request recognised public article paths. Never follow a search wrapper to an arbitrary host.
    private static String selector(String url){
        if(!UrlPolicy.https(url))return "";
        URI uri=URI.create(url);String path=uri.getRawPath();
        if(path==null||path.contains("..")||path.contains("%")||uri.getFragment()!=null)return "";
        switch(UrlPolicy.host(url)){
            case "mp.weixin.qq.com":return (path.matches("/s/[A-Za-z0-9_-]{10,64}")||path.equals("/s")&&uri.getRawQuery()!=null&&uri.getRawQuery().startsWith("__biz="))?"#js_content":"";
            case "society.huanqiu.com":case "china.huanqiu.com":case "world.huanqiu.com":return path.matches("/article/[a-zA-Z0-9]+")?"article textarea.article-content":"";
            case "www.yoojia.com":return path.matches("/article/\\d+\\.html")?"[class^=highlight_highlight__]":"";
            case "news.china.com":case "ent.china.com":return path.matches("/[\\w/]+/\\d+(?:_all)?\\.html")?"#chan_newsDetail,#artiCon":"";
            case "news.southcn.com":return path.matches("/node_\\w+/\\w+\\.shtml")?"article.m-article .content":"";
            case "news.cctv.cn":case "news.cctv.com":return path.matches("/\\d{4}/\\d{2}/\\d{2}/ARTI\\w+\\.shtml")?"#content_area,.content_area":"";
            case "news.bjd.com.cn":return path.matches("/\\d{4}/\\d{2}/\\d{2}/\\d+\\.shtml")?"article .article-content":"";
            case "caifuhao.eastmoney.com":return path.matches("/news/\\d+")?".article-body .xeditor_content":"";
            case "t.cj.sina.com.cn":return path.matches("/articles/view/\\d+/\\w+")?"article.main-article-body":"";
            case "k.sina.com.cn":case "k.sina.cn":return path.matches("/article_\\d+_\\w+\\.html")?"#artibody,#article,article.main-article-body":"";
            case "baijiahao.baidu.com":return path.equals("/s")&&uri.getRawQuery()!=null&&uri.getRawQuery().matches("id=\\d{15,22}(&[\\w=-]+)*")?"#ssr-content,.article-content,.article .bjh-content":"";
            default:return "";
        }
    }

    private static String key(String s){
        return s.replaceAll("[^\\p{L}\\p{N}]","").toLowerCase(Locale.ROOT);
    }
    // Require the event wording, allowing punctuation, a short insertion or a publisher suffix.
    static boolean matches(String topic,String title){
        String a=key(topic),b=key(title);
        if(a.length()<5)return a.length()>=2&&a.equals(b);
        if(b.contains(a))return true;
        if(a.endsWith("了")&&a.length()>=7)a=a.substring(0,a.length()-1);
        if(a.length()<6)return false;
        for(int cut=2;cut<=a.length()-3;cut++){
            String left=a.substring(0,cut),right=a.substring(cut);
            int start=b.indexOf(left);if(start<0)continue;
            int end=b.indexOf(right,start+cut);
            if(end>=0&&end-start-cut<=3&&safeGap(b.substring(start+cut,end)))return true;
            if(a.length()>=12&&safeGap(a.substring(cut,cut+1))){
                int next=b.indexOf(a.substring(cut+1),start+cut);
                if(next>=0&&next-start-cut<=2&&safeGap(b.substring(start+cut,next)))return true;
            }
        }
        return false;
    }
    private static boolean safeGap(String extra){
        return extra.codePoints().noneMatch(c->Character.isDigit(c)||"不未无没非否假".indexOf(c)>=0);
    }
    static List<String> candidates(Item item,String page){
        if(item.source!=Source.BAIDU||!topic(item.url))return List.of();
        org.jsoup.nodes.Document d=Jsoup.parse(page);
        if(!d.title().contains("百度资讯搜索")||!key(d.title()).contains(key(item.title)))return List.of();
        Set<String> urls=new LinkedHashSet<>();
        for(Element row:d.select("#content_left .news-normal[mu],#content_left [tpl=news-normal][mu]")){
            if(row.closest("aside,nav,[data-tuiguang],.ec-tuiguang,.advertisement")!=null)continue;
            Element link=row.selectFirst("h3 a[href]");if(link==null||!matches(item.title,link.text()))continue;
            String url=UrlPolicy.normalize("https://www.baidu.com/",link.attr("href"));
            if(!url.equals(UrlPolicy.normalize("https://www.baidu.com/",row.attr("mu")))||selector(url).isEmpty())continue;
            urls.add(url);
        }
        List<String> result=new ArrayList<>(urls);
        result.sort(Comparator.comparingInt(u->{
            switch(UrlPolicy.host(u)){
                case "baijiahao.baidu.com":return 2;
                case "mp.weixin.qq.com":return 1;
                default:return 0;
            }
        }));
        return result;
    }
    static String completeUrl(String url,org.jsoup.nodes.Document page){
        if(!url.startsWith(CHINA)||selector(url).isEmpty()||url.endsWith("_all.html"))return null;
        Element pager=page.selectFirst("#chan_multipageNumN");
        if(pager==null)return null;
        String expected=url.substring(0,url.length()-5)+"_all.html";
        for(Element a:pager.select("a[href]"))if("全文".equals(a.text().trim())&&expected.equals(a.absUrl("href").split("#",2)[0]))return expected;
        return ""; // Never accept page one of a split report as a full article.
    }
    static Document parse(Item item,String url,String html){
        String css=selector(url);if(css.isEmpty()||item.source!=Source.BAIDU||!topic(item.url))return null;
        org.jsoup.nodes.Document page=Jsoup.parse(html,url);
        Element root=page.selectFirst(css),heading=page.selectFirst(url.startsWith(CHINA)?"h1#chan_newsTitle":"h1");
        if(completeUrl(url,page)!=null)return null;
        String title=heading==null?page.title().split("[_|]",2)[0]:heading.text();
        if(root==null||!matches(item.title,title)||root.closest("aside,nav,.recommend")!=null)return null;
        boolean cctv=url.startsWith(CCTV)||url.startsWith("https://news.cctv.cn/");
        if(cctv&&root.selectFirst("p")==null){
            Element data=root.previousElementSibling();
            if(data==null||!data.normalName().equals("script"))return null;
            // Read only the article's literal HTML. Never run publisher scripts.
            java.util.regex.Matcher literal=java.util.regex.Pattern.compile("(?s)^\\s*var\\s+contentdate\\s*=\\s*'((?:[^'\\\\]++|\\\\.)*)'\\s*;?\\s*$").matcher(data.data());
            if(!literal.matches())return null;
            root=Jsoup.parseBodyFragment(literal.group(1).replace("\\'","'").replace("\\/","/"),url).body();
        }
        if(root.normalName().equals("textarea")){
            if(!url.endsWith("/"+page.select("textarea.article-aid").text()))return null;
            root=Jsoup.parseBodyFragment(root.wholeText(),url).body();
        }
        root.select("script,style,aside,nav,form,footer,header,h1,.advertisement,.recommend,.related,.share,.editor,.copyright,.comment,.ad").remove();
        for(Element image:root.select("img[data-src]"))if(UrlPolicy.https(image.attr("data-src")))image.attr("src",image.attr("data-src"));
        String body=root.text().trim();
        boolean illustrated=cctv&&root.select("p img[src]").stream().map(image->SourceParser.imageSource(image,url))
                .filter(src->src.matches("https://p[0-9]+\\.img\\.cctvpic\\.com/photoworkspace/contentimg/[0-9/]+\\.(?:jpg|png|jpeg)")).distinct().limit(3).count()==3;
        if(body.length()<(illustrated?60:160)||root.select("p").size()<2||body.endsWith("…")||body.endsWith("...")
                ||body.matches("(?s).*(登录后查看全文|打开.{0,6}查看全文|展开阅读全文|付费后阅读|订阅后可读).*"))return null;
        Document doc=new Document();doc.url=item.url;doc.title=item.title;
        if(!SourceParser.appendRegion(doc,root,REPORT,"正文",false,url)||!doc.hasContent())return null;
        StringBuilder text=new StringBuilder();
        for(Block block:doc.blocks)if(block.type.equals("text"))text.append(block.value);
        String article=key(text.toString()),intro=key(item.snippet);
        if(illustrated){
            if(article.length()<40||doc.blocks.stream().filter(b->b.type.equals("image")).count()<3)return null;
        }else if(article.length()<120||intro.contains(article)||(!intro.isEmpty()&&article.startsWith(intro)&&article.length()-intro.length()<40))return null;
        String credit="相关报道 · "+UrlPolicy.host(url)+" · "+title;
        Block attribution=new Block("text",credit,List.of(),List.of(new InlineLink(0,credit.length(),url)));
        doc.blocks.add(0,attribution);doc.sections.get(0).blocks.add(0,attribution);
        return doc;
    }
}
