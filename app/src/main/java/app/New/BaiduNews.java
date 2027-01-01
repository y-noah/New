package app.New;

import java.net.URI;
import java.net.URLEncoder;
import java.util.*;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;
import static app.New.Models.*;
import static app.New.ArticleText.key;

/** Resolve a trend to one attributed report. Search snippets are never article blocks. */
final class BaiduNews {
    static final String REPORT="baidu-report-v3";
    private BaiduNews(){}
    static final String CHINA="https://news.china.com/";
    static final String ROLLING=CHINA+"news100/";
    static final String CNR="https://www.cnr.cn/newscenter/native/gd/";
    static final String CCTV="https://news.cctv.com/";
    static final String XINHUA="https://www.news.cn/";
    static final String PHOTOS=XINHUA+"photo/index.htm";
    static final String SINA="https://news.sina.com.cn/";
    static final String FINANCE="https://finance.sina.com.cn/";
    static final String ENTERTAINMENT="https://ent.china.com/";
    static boolean chinaArticle(String url){
        return url.startsWith(CHINA)||url.startsWith(ENTERTAINMENT)||url.startsWith("https://military.china.com/");
    }
    // Shared public indexes. No search terms or login data are sent.
    static Map<String,String> headlines(String home,String html){
        Map<String,String> stories=new LinkedHashMap<>();
        String origin=home.equals(ROLLING)?CHINA:home.equals(PHOTOS)?XINHUA:home;
        if(!Set.of(CCTV,CNR,CHINA,XINHUA,SINA,FINANCE,ENTERTAINMENT).contains(origin))return stories;
        for(Element a:Jsoup.parse(html,home).select("a[href]")){
            String url=a.absUrl("href");
            if(!(url.startsWith(origin)||home.equals(ROLLING)&&chinaArticle(url))||selector(url).isEmpty())continue;
            // CNR wraps the headline, lead and timestamp in the same link.
            Element headline=home.equals(CNR)?a.selectFirst("strong"):a;
            if(headline==null)continue;
            String title=headline.text().trim();
            if(!title.isEmpty()&&title.length()<=180)stories.putIfAbsent(title,url);
        }
        return stories;
    }
    // Some events have a full photo essay under the headline for the wider
    // occasion. The index only suggests it. Require the event in its captions.
    private record PhotoEvent(String date,String day,String place,String action,String subject){
        static PhotoEvent of(Item item){
            if((item.title.contains("中国")||item.title.contains("全国"))&&
                    item.snippet.matches("(?s).*(晨光|朝阳|日出|迎着光|曙光|第一缕阳光).*")){
                var year=java.util.regex.Pattern.compile("(20\\d\\d)年?(?:第一天|第1天|元旦|1月1日)").matcher(item.title);
                if(year.find())return new PhotoEvent(year.group(1)+"0101",year.group(1)+"年1月1日","","","");
            }
            var event=java.util.regex.Pattern.compile("(?:^|\\s)([一-龥]{2,12})([一-龥]{2})\\d+[一-龥]([一-龥]{2,8})$").matcher(item.title);
            if(!event.find()||!item.snippet.contains(event.group(1)))return null;
            var date=java.util.regex.Pattern.compile("(20\\d\\d)年(\\d{1,2})月(\\d{1,2})日").matcher(item.snippet);
            if(!date.find())return null;
            String id=String.format(Locale.ROOT,"%s%02d%02d",date.group(1),Integer.parseInt(date.group(2)),Integer.parseInt(date.group(3)));
            return new PhotoEvent(id,date.group(),event.group(1),event.group(2),event.group(3));
        }
        boolean possible(String title,String url){
            if(!url.startsWith(XINHUA+"photo/"+date+"/"))return false;
            if(!place.isEmpty())return title.contains(place);
            return title.contains(date.substring(0,4))&&title.matches(".*(?:晨光|朝阳|日出|曙光|第一缕阳光).*");
        }
        boolean confirmed(Element root,String url){
            Set<String> captions=new HashSet<>(),images=new HashSet<>();
            for(Element image:root.select("p > img[src]")){
                String src=image.attr("src");
                String name=date+"[a-f0-9]{32}\\.(?:jpg|png|jpeg)";
                if(!src.matches(newsId(url)+"_"+name)&&!(src.matches("[a-zA-Z0-9]{16}\\.jpg")
                        &&image.attr("data-name").matches(name)&&image.attr("data-material-id").matches("\\d{14}")))continue;
                Element caption=image.parent().nextElementSibling();
                if(caption!=null&&caption.text().contains(day)){
                    captions.add(caption.text());images.add(src);
                }
            }
            return images.size()>=3&&captions.size()>=3&&root.text().contains("新华社")&&
                    (place.isEmpty()||captions.stream().anyMatch(c->c.contains(place)&&c.contains(action+subject)));
        }
    }
    static boolean photoEvent(Item item){return PhotoEvent.of(item)!=null;}
    static String published(Item item,Map<String,String> stories){
        if(item.source!=Source.BAIDU||!topic(item.url)||key(item.title).length()<6)return "";
        for(Map.Entry<String,String> entry:stories.entrySet())if(matches(item.title,entry.getKey()))return entry.getValue();
        PhotoEvent event=PhotoEvent.of(item);
        if(event!=null)for(Map.Entry<String,String> entry:stories.entrySet())if(event.possible(entry.getKey(),entry.getValue()))return entry.getValue();
        for(Map.Entry<String,String> entry:stories.entrySet())if(quotedReport(item,entry.getKey())||namedEvent(item,entry.getKey(),null))return entry.getValue();
        return "";
    }
    // A trend can quote part of a speech. Require the speaker and named report in
    // the board description, then verify the actual quotation against the full text.
    private static boolean quotedReport(Item item,String heading){
        String title=key(heading),intro=key(item.snippet);
        if(title.length()<12||intro.length()<36)return false;
        int start=intro.indexOf(title.substring(0,6));
        int end=intro.indexOf(title.substring(title.length()-8));
        return start>=0&&end>start&&end-start<=48;
    }
    private static boolean containsQuotation(Item item,String article){
        String topic=key(item.title),intro=key(item.snippet);
        if(topic.length()<8)return false;
        for(int i=0;i+22<=intro.length();i++){
            String quote=intro.substring(i,i+22);
            if(quote.contains(topic.substring(topic.length()-8))&&article.contains(quote))return true;
        }
        return false;
    }
    // Recurring policy headlines reuse a search URL for different announcements.
    // Look for dates and monetary amounts in the reporting, not just in its title.
    private static final java.util.regex.Pattern DATE=java.util.regex.Pattern.compile("(?<!\\d)\\d{1,2}月\\d{1,2}日");
    private static final java.util.regex.Pattern AMOUNT=java.util.regex.Pattern.compile("(?<![\\d.])\\d+(?:\\.\\d+)?[万亿]?元");
    private static Set<String> values(java.util.regex.Pattern pattern,String text){
        Set<String> values=new LinkedHashSet<>();
        java.util.regex.Matcher m=pattern.matcher(text);
        while(m.find())values.add(m.group());
        return values;
    }
    private record Bulletin(Set<String> dates,Set<String> amounts){
        static Bulletin of(Item item){
            if(item.snippet.isEmpty()||!item.snippet.contains("元")||
                    !(item.snippet.contains("通知")||item.snippet.contains("施行")||item.snippet.contains("实施")))return null;
            Set<String> dates=values(DATE,item.snippet),amounts=values(AMOUNT,item.snippet);
            return dates.isEmpty()||amounts.isEmpty()?null:new Bulletin(dates,amounts);
        }
        boolean related(String topic,String title){
            if(topic.length()<5||!title.contains(topic.substring(0,2)))return false;
            for(int i=2;i+3<=topic.length();i++)if(title.contains(topic.substring(i,i+3)))return true;
            return false;
        }
        boolean matches(String text){
            String clean=text.replaceAll("[,，\\s]","");
            return !Collections.disjoint(amounts,values(AMOUNT,clean))&&!Collections.disjoint(dates,values(DATE,clean));
        }
    }
    static boolean bulletin(Item item){return Bulletin.of(item)!=null;}
    // A short recurring headline ("new feature", e.g.) is weak evidence.
    // Look for two independent details from the board in the article itself.
    private static boolean needsDetails(Item item){
        return item.snippet.length()>=48&&key(item.title).length()<=7;
    }
    private static boolean sameDetails(Item item,String body){
        return ArticleText.commonPhrases(item.snippet,body,key(item.title))>=2;
    }
    static boolean currentReport(Item item,Document doc){
        Bulletin bulletin=Bulletin.of(item);
        if(bulletin==null&&!needsDetails(item))return true;
        StringBuilder text=new StringBuilder();
        for(Block block:doc.blocks)if(block.type.equals("text")&&!(block==doc.blocks.get(0)&&!block.inlineLinks.isEmpty()))
            text.append(block.value).append('\n');
        return (bulletin==null||bulletin.matches(text.toString()))
                &&(!needsDetails(item)||sameDetails(item,key(text.toString())));
    }
    static String search(Item item){
        Bulletin bulletin=Bulletin.of(item);
        String title=item.title+(bulletin==null?"":" "+bulletin.amounts.iterator().next());
        try{return "https://www.baidu.com/s?tn=news&word="+URLEncoder.encode(title,"UTF-8").replace("+","%20");}
        catch(java.io.UnsupportedEncodingException impossible){throw new AssertionError(impossible);}
    }
    static boolean topic(String url){
        return ("www.baidu.com".equals(UrlPolicy.host(url))||"m.baidu.com".equals(UrlPolicy.host(url)))
                &&"/s".equals(URI.create(url).getPath());
    }
    static boolean report(Document doc){
        return doc.sections.size()==1&&REPORT.equals(doc.sections.get(0).id)
                &&doc.blocks.stream().noneMatch(b->b.type.equals("image")&&placeholder(b.value));
    }
    static boolean allowedPublisher(String url){return !url.isEmpty()&&!selector(url).isEmpty();}
    // The search ranking can change between opening a story and reloading it.
    // Only carry the validated publisher address into the new network request.
    static String publisherUrl(Item item,Document current){
        if(item.source!=Source.BAIDU||!topic(item.url)||current==null||!item.url.equals(current.url)
                ||!report(current)||current.blocks.isEmpty())return "";
        Block first=current.blocks.get(0);
        if(!first.type.equals("text")||first.inlineLinks.size()!=1)return "";
        InlineLink credit=first.inlineLinks.get(0);
        if(credit.start!=0||credit.end!=first.value.length()||!allowedPublisher(credit.url))return "";
        return credit.url;
    }
    static boolean challenge(String page){
        return page.contains("百度安全验证")&&!page.contains("百度资讯搜索_");
    }
    static Document verification(Item item){
        Document doc=missing(item);doc.notice="百度资讯需要安全验证。请完成验证后，在资讯结果页点“读取当前页”查找完整报道。";return doc;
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
            case "www.cnr.cn":return path.matches("/newscenter/(?:[\\w-]+/)*(\\d{8})/t\\1_\\d+\\.shtml")?".article-main .article-content":"";
            case "www.news.cn":return uri.getRawQuery()==null&&path.matches("/(?:[\\w-]+/)*\\d{8}/[a-f0-9]{32}/c\\.html")
                    ?"#detail[data=datasource:"+newsId(url)+"] > #detailContent":"";
            case "finance.sina.com.cn":case "news.sina.com.cn":return uri.getRawQuery()==null&&path.matches("/(?:[\\w-]+/)*\\d{4}-\\d\\d-\\d\\d/doc-[a-z0-9]+\\.shtml")?(url.startsWith(FINANCE)?"#artibody.article":"#article.article"):"";
            case "mp.weixin.qq.com":return (path.matches("/s/[A-Za-z0-9_-]{10,64}")||path.equals("/s")&&uri.getRawQuery()!=null&&uri.getRawQuery().startsWith("__biz="))?"#js_content":"";
            case "hqtime.huanqiu.com":return uri.getRawQuery()==null&&path.matches("/article/[a-zA-Z0-9]+")?".mod-content .content_con > article":"";
            case "mil.huanqiu.com":case "society.huanqiu.com":case "china.huanqiu.com":case "world.huanqiu.com":return path.matches("/article/[a-zA-Z0-9]+")?"article textarea.article-content":"";
            case "www.yoojia.com":return path.matches("/article/\\d+\\.html")?"[class^=highlight_highlight__]":"";
            case "news.china.com":case "ent.china.com":case "military.china.com":return path.matches("/[\\w/]+/\\d+(?:_all)?\\.html")?"#chan_newsDetail,#artiCon":"";
            case "news.southcn.com":return path.matches("/node_\\w+/\\w+\\.shtml")?"article.m-article .content":"";
            case "news.cctv.cn":case "news.cctv.com":return path.matches("/\\d{4}/\\d{2}/\\d{2}/ARTI\\w+\\.shtml")?"#content_area,.content_area":"";
            case "news.bjd.com.cn":return path.matches("/\\d{4}/\\d{2}/\\d{2}/\\d+\\.shtml")?"article .article-content":"";
            case "caifuhao.eastmoney.com":return path.matches("/news/\\d+")?".article-body .xeditor_content":"";
            case "news.qq.com":return uri.getRawQuery()==null&&path.matches("/rain/a/[A-Z0-9]{12,24}")?"#article-content .rich_media_content":"";
            case "www.163.com":return uri.getRawQuery()==null&&path.matches("/dy/article/[A-Z0-9]{12,24}\\.html")?".post_body":"";
            case "www.sohu.com":case "m.sohu.com":case "roll.sohu.com":
                return uri.getRawQuery()==null&&path.matches("/a/\\d+_\\d+")?"article#mp-editor,article section#articleContent":"";
            case "cj.sina.cn":return path.matches("/articles/view/\\d+/\\w+")?"#artibody,article.main-article-body":"";
            case "t.cj.sina.com.cn":return path.matches("/articles/view/\\d+/\\w+")?"article.main-article-body":"";
            case "k.sina.com.cn":case "k.sina.cn":return path.matches("/article_\\d+_\\w+\\.html")?"#artibody,#article,article.main-article-body":"";
            case "baijiahao.baidu.com":return path.equals("/s")&&uri.getRawQuery()!=null&&uri.getRawQuery().matches("id=\\d{15,22}(&[\\w=-]+)*")?"#ssr-content [data-testid=article],.article-content,.article .bjh-content":"";
            default:return "";
        }
    }

    private static String newsId(String url){
        String[] parts=url.split("/");
        return parts[parts.length-3]+parts[parts.length-2];
    }
    // Require the event wording, allowing punctuation, a short insertion or a publisher suffix.
    static boolean matches(String topic,String title){
        String a=key(topic),b=key(title);
        if(a.length()<5)return a.length()>=2&&a.equals(b);
        if(b.contains(a))return true;
        if(a.endsWith("来了")&&a.length()>=7&&b.contains(a.substring(0,a.length()-2)))return true;
        if(a.endsWith("来了")&&a.length()>=8&&b.startsWith(a.substring(a.length()-4))&&b.contains(a.substring(0,a.length()-4)))return true;
        if(a.length()>=8&&b.length()>=a.length()&&expandedTitle(a,b))return true;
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
    // Headlines sometimes spell out an abbreviated event and add a location.
    // Keep a long subject and the conclusion intact, including numbers and negation.
    private static boolean expandedTitle(String topic,String heading){
        int start=heading.indexOf(topic.substring(0,3));
        if(start<0)return false;
        for(int left=3;left<=topic.length()-3;left++){
            if(!heading.startsWith(topic.substring(0,left),start))break;
            for(int right=topic.length()-2;right>=left+1;right--){
                int end=heading.indexOf(topic.substring(right),start+left);
                if(end<0||end-start-right>12)continue;
                String gap=heading.substring(start+left,end);
                String middle=topic.substring(left,right);
                int at=gap.indexOf(middle);
                if(at>=0&&safeGap(gap.substring(0,at))&&safeGap(gap.substring(at+middle.length())))return true;
                if(middle.endsWith("完全")&&middle.length()>=5&&gap.contains(middle.substring(0,middle.length()-2))&&safeGap(gap))return true;
            }
        }
        return false;
    }
    // A headline may name a work performed at the event instead of repeating
    // an opinion from the trend. Verify the person, event and work independently.
    private static boolean namedEvent(Item item,String heading,String body){
        String topic=key(item.title),title=key(heading);
        if(topic.length()<8||!safeGap(topic)||!title.contains(topic.substring(0,3)))return false;
        java.util.regex.Matcher name=java.util.regex.Pattern.compile("《([^《》]{2,28})》").matcher(item.snippet);
        while(name.find()){
            String work=key(name.group(1));
            if(work.length()<2)continue;
            if(body==null){
                if(title.contains(work)||title.contains(topic.substring(3,7)))return true;
                continue;
            }
            String person=topic.substring(0,3);
            if(!body.contains(work)||!body.contains(person))continue;
            if(work.length()>=3&&body.contains(topic.substring(3,7)))return true;
            // For short titles require independent context, e.g. the named event,
            // in both the board description and the report. Ignore names and dates.
            if(!title.contains(work))continue;
            // Short event names must occur in the result heading as well as in the story.
            String context=key(item.snippet.replace(person," ").replace(work," "));
            for(int i=0;i+4<=context.length();i++){
                String event=context.substring(i,i+4);
                if(event.matches("[一-龥]{4}")&&title.contains(event)&&body.contains(event))return true;
            }
            for(String phrase:item.snippet.replace(person," ").replace(work," ").split("[^一-龥]+")){
                for(int i=0;i+5<=phrase.length();i++)if(body.contains(phrase.substring(i,i+5)))return true;
            }
        }
        return false;
    }
    // A trend may use an audience reaction as its title. Only consider coverage
    // with multiple independent details from the description, then verify the
    // named work and those details in the report itself.
    private static boolean eventCoverage(Item item,String heading,String body){
        if(item.snippet.length()<40||heading.length()<10)return false;
        java.util.regex.Matcher works=java.util.regex.Pattern.compile("《([^《》]{3,28})》").matcher(item.snippet);
        if(!works.find()||body!=null&&!body.contains(key(works.group(1))))return false;
        Set<String> details=new HashSet<>();boolean subject=false;
        for(int i=0;i+2<=heading.length();i++){
            String pair=heading.substring(i,i+2);
            if(!pair.matches("[一-龥]{2}")||!item.snippet.contains(pair)||body!=null&&!body.contains(pair))continue;
            if(item.title.contains(pair))subject=true;
            details.add(pair);i++;
        }
        return subject&&details.size()>=4;
    }
    // Search sometimes quotes a trend in the story instead of the headline.
    // The heading is only a lead. Check the quotation and separate details
    // in extracted paragraphs, never in a search summary or recommendation.
    private static boolean contextual(Item item,String heading,String body){
        String topic=key(item.title),title=key(heading),intro=key(item.snippet);
        if(topic.length()<8||intro.length()<16||title.length()<6)return false;
        for(int i=0;i+4<=topic.length();i++){
            String part=topic.substring(i,i+4);
            if(!part.matches("[一-龥]{4}")||!title.contains(part))continue;
            if(body==null)return true;
            if(body.contains(topic)){
                String rest=body.replace(topic," ");
                for(String phrase:item.snippet.split("[^一-龥]+")){
                    for(int j=0;j+4<=phrase.length();j++){
                        String detail=phrase.substring(j,j+4);
                        if(!topic.contains(detail)&&rest.contains(detail))return true;
                    }
                }
            }
            break;
        }
        if(!safeGap(title.replaceAll("\\d",""))||!safeGap(topic.replaceAll("\\d","")))return false;
        java.util.regex.Matcher measures=java.util.regex.Pattern.compile("(?<![\\d.])\\d{2,}(?:岁|公里|万元|亿元|公斤|千米|吨|小时|米|天|人)").matcher(item.title);
        while(measures.find()){
            String fact=measures.group();
            java.util.regex.Pattern exact=java.util.regex.Pattern.compile("(?<![\\d.])"+fact);
            if(!exact.matcher(heading).find()||!exact.matcher(item.snippet).find()||body!=null&&!exact.matcher(body).find())continue;
            Set<String> details=new HashSet<>();boolean subject=false,extra=false;
            for(String phrase:item.snippet.split("[^一-龥]+")){
                for(int i=0;i+2<=phrase.length();i++){
                    String pair=phrase.substring(i,i+2);
                    if(body!=null&&!body.contains(pair)||pair.matches("一位|现场|目前|近日|已经|多位|记者|当天|当地"))continue;
                    if(title.contains(pair)&&topic.contains(pair))subject=true;
                    if(!topic.contains(pair))extra=true;
                    if(details.add(pair))i++;
                }
            }
            if(subject&&(body==null||extra&&details.size()>=4))return true;
        }
        return false;
    }
    private static boolean safeGap(String extra){
        return extra.codePoints().noneMatch(c->Character.isDigit(c)||"不未无没非否假".indexOf(c)>=0);
    }
    static Document video(Item item){
        Document video=new Document();video.title=item.title;video.url=item.url;
        video.videoTopic=true;video.filteredVideo=true;video.filteredVideos=1;
        return video;
    }
    // A publisher may omit the date prefix. Preserve the whole event including
    // its numbers, and require the year in the original before accepting it.
    private static boolean datedEvent(Item item,String heading,String text){
        String[] parts=item.title.split("[\\s：，]+",2);
        if(parts.length!=2||!parts[0].matches("新年第一天|元旦当天|今天|今日|昨日|\\d+月\\d+日")
                ||key(parts[1]).length()<8||!key(heading).contains(key(parts[1])))return false;
        java.util.regex.Matcher year=java.util.regex.Pattern.compile("20\\d\\d年").matcher(item.snippet);
        return year.find()&&(text==null||text.contains(year.group()));
    }
    record Search(List<String> articles,boolean video){}
    static List<String> candidates(Item item,String page){return results(item,page).articles();}
    static Search results(Item item,String page){
        Search empty=new Search(List.of(),false);
        if(item.source!=Source.BAIDU||!topic(item.url))return empty;
        org.jsoup.nodes.Document d=Jsoup.parse(page);
        if(!d.title().contains("百度资讯搜索")||!key(d.title()).contains(key(item.title)))return empty;
        boolean video=false;
        boolean dated=datedEvent(item,item.title,null);
        Bulletin bulletin=Bulletin.of(item);
        Set<String> urls=new LinkedHashSet<>(),related=new LinkedHashSet<>(),possible=new LinkedHashSet<>();
        for(Element row:d.select("#content_left .news-normal[mu],#content_left [tpl=news-normal][mu]")){
            if(row.closest("aside,nav,[data-tuiguang],.ec-tuiguang,.advertisement")!=null)continue;
            Element link=row.selectFirst("h3 a[href]");if(link==null)continue;
            String url=UrlPolicy.normalize("https://www.baidu.com/",link.attr("href"));
            if(!url.equals(UrlPolicy.normalize("https://www.baidu.com/",row.attr("mu"))))continue;
            if(UrlPolicy.https(url)&&"video.sina.cn".equals(UrlPolicy.host(url))
                    &&row.text().contains("新浪视频")&&datedEvent(item,link.text(),row.text()))video=true;
            if(selector(url).isEmpty())continue;
            if(dated){
                if(!datedEvent(item,link.text(),null))continue;
                if(row.text().matches("(?s).*20\\d\\d年.*")&&!datedEvent(item,link.text(),row.text()))continue;
                if("k.sina.com.cn".equals(UrlPolicy.host(url))&&row.text().contains("视频加载失败"))continue;
            }
            if(bulletin!=null){
                if(matches(item.title,link.text())||bulletin.related(key(item.title),key(link.text()))){
                    if(bulletin.matches(row.text()))urls.add(url);
                    else related.add(url);
                }
            }else if(matches(item.title,link.text()))urls.add(url);
            else if(namedEvent(item,link.text(),null)||eventCoverage(item,link.text(),null)||datedEvent(item,link.text(),null))related.add(url);
            else if(contextual(item,link.text(),null)){
                if(key(row.text()).contains(key(item.title)))related.add(url);
                else possible.add(url);
            }
        }
        List<String> result=new ArrayList<>(urls);
        result.sort(Comparator.comparingInt(u->{
            switch(UrlPolicy.host(u)){
                case "baijiahao.baidu.com":return 2;
                case "mp.weixin.qq.com":return 1;
                default:return 0;
            }
        }));
        possible.removeAll(related);possible.removeAll(urls);related.removeAll(urls);
        result.addAll(related);result.addAll(possible);
        return new Search(result,video);
    }
    static String completeUrl(String url,org.jsoup.nodes.Document page){
        if(!chinaArticle(url)||selector(url).isEmpty()||url.endsWith("_all.html"))return null;
        Element pager=page.selectFirst("#chan_multipageNumN");
        if(pager==null)return null;
        String expected=url.substring(0,url.length()-5)+"_all.html";
        for(Element a:pager.select("a[href]"))if("全文".equals(a.text().trim())&&expected.equals(a.absUrl("href").split("#",2)[0]))return expected;
        return ""; // Never accept page one of a split report as a full article.
    }
    private static boolean publisherPhotos(org.jsoup.nodes.Document page,Element root,String url){
        boolean originalOnly=false;
        for(Element img:root.select("img")){
            // Some publishers use opaque lazy-load IDs. Resolving one relative
            // to /a/ produces a bogus article URL, never an image.
            String address=SourceParser.imageSource(img,url);
            if(!address.isEmpty()&&!placeholder(address))continue;
            img.remove();originalOnly=true;
        }
        if(!originalOnly||root.selectFirst("img")!=null)return originalOnly;
        Element meta=page.selectFirst("head meta[property=og:image][content]");
        if(meta!=null){
            String cover=UrlPolicy.normalize(url,meta.attr("content"));
            if(cover.matches("https://q\\d+\\.itc\\.cn/(?:[\\w,]+/+)?images\\d+/\\d{8}/[a-fA-F0-9]{32}\\.(?:jpeg|jpg|png|webp)"))
                root.prependElement("p").appendElement("img").attr("src",cover).attr("alt","报道封面");
        }
        return true;
    }
    private static boolean placeholder(String url){
        return UrlPolicy.domain(UrlPolicy.host(url),"sohu.com")&&URI.create(url).getPath().startsWith("/a/");
    }
    static String decode(String url,byte[] body){
        if("www.cnr.cn".equals(UrlPolicy.host(url))){
            String head=new String(body,0,Math.min(2048,body.length),java.nio.charset.StandardCharsets.ISO_8859_1);
            if(head.matches("(?is).*<meta\\s[^>]*charset\\s*=\\s*['\"]?gb(?:2312|k|18030)\\b.*"))
                return new String(body,java.nio.charset.Charset.forName("GB18030"));
        }
        return new String(body,java.nio.charset.StandardCharsets.UTF_8);
    }
    static Document parse(Item item,String url,String html){
        String css=selector(url);if(css.isEmpty()||item.source!=Source.BAIDU||!topic(item.url))return null;
        org.jsoup.nodes.Document page=Jsoup.parse(html,url);
        boolean xinhua=url.startsWith(XINHUA);
        String headingCss=xinhua?"h1 .title":UrlPolicy.domain(UrlPolicy.host(url),"sina.com.cn")?"h1.main-title":
                chinaArticle(url)?"h1#chan_newsTitle":"h1";
        Element root=page.selectFirst(css),heading=page.selectFirst(headingCss);
        if(completeUrl(url,page)!=null)return null;
        String host=UrlPolicy.host(url);
        // A Baijiahao title can start with a column label followed by a pipe.
        String title=heading!=null?heading.text():host.equals("baijiahao.baidu.com")?page.title():page.title().split("[_|]",2)[0];
        Bulletin bulletin=Bulletin.of(item);
        boolean direct=matches(item.title,title)||bulletin!=null&&bulletin.related(key(item.title),key(title));
        boolean named=!direct&&(namedEvent(item,title,null)||eventCoverage(item,title,null)||contextual(item,title,null)||datedEvent(item,title,null));
        PhotoEvent event=xinhua?PhotoEvent.of(item):null;
        boolean photoCoverage=event!=null&&event.possible(title,url);
        if(root==null||!direct&&!named&&!photoCoverage&&!quotedReport(item,title)||root.closest("aside,nav,.recommend")!=null)return null;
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
        root.select("script,style,aside,nav,form,footer,header,h1,.advertisement,.recommend,.related,.share,.editor,.copyright,.comment,.ad,.show_author,[data-testid=report-btn]").remove();
        if(url.startsWith(FINANCE))root.select(".appendQr_wrap,.article-bottom,.blk-comment,.vip-class,.article-editor,.article-bottom-tg").remove();
        if(photoCoverage){
            if(!event.confirmed(root,url))return null;
            for(Element marker:root.select("b"))if("pagebreak".equals(marker.text()))marker.remove();
        }
        if(host.equals("www.163.com"))root.select(".creative_statement,.post_statement").remove();
        if(UrlPolicy.domain(host,"sohu.com"))root.select("#articleFoldBtn,#backsohucom,.article-hide").remove();
        if(host.equals("news.qq.com")){
            for(Element part:root.select("section"))if(part.selectFirst("section section,p")==null&&!part.text().isBlank())part.tagName("p");
        }
        if("mp.weixin.qq.com".equals(host))root.select("img").remove();
        if("baijiahao.baidu.com".equals(UrlPolicy.host(url))){
            for(Element span:root.select("div > span:only-child")){
                if(span.parent().parent()==root&&!span.hasAttr("data-testid"))span.tagName("p");
            }
        }
        for(Element image:root.select("img[data-src]"))if(UrlPolicy.https(image.attr("data-src")))image.attr("src",image.attr("data-src"));
        boolean originalPhotos=UrlPolicy.domain(host,"sohu.com")&&publisherPhotos(page,root,url);
        String body=root.text().trim();
        // Only a matched original with an actual player and no independent
        // story can mark a trend as video. Never infer it from a search failure.
        if(direct&&host.equals("baijiahao.baidu.com")&&root.selectFirst("video")!=null&&root.selectFirst("img")==null){
            Element copy=root.clone();
            for(Element label:copy.select("p,span,div")){
                String text=label.text().trim();
                if(text.length()<=36&&text.matches("(?:来源[：:]|值班编辑|责任编辑|编辑[：:]).+"))label.remove();
            }
            String summary=key(item.snippet),caption=key(copy.text());
            int common=0;
            while(common<Math.min(summary.length(),caption.length())&&summary.charAt(common)==caption.charAt(common))common++;
            if(common>=24&&caption.length()-common<60)return video(item);
        }
        boolean illustrated=cctv&&root.select("p img[src]").stream().map(image->SourceParser.imageSource(image,url))
                .filter(src->src.matches("https://p[0-9]+\\.img\\.cctvpic\\.com/photoworkspace/contentimg/[0-9/]+\\.(?:jpg|png|jpeg)")).distinct().limit(3).count()==3;
        long pressPhotos=chinaArticle(url)&&direct?root.select("p.pcenter img[src][alt]").stream()
                .filter(img->key(img.attr("alt")).equals(key(title))||key(img.attr("alt")).equals(key(item.title)))
                .map(img->img.attr("src"))
                .filter(src->src.matches("https://img\\d+\\.utuku\\.imgcdc\\.com/\\d+x\\d+/news/\\d{8}/[a-f0-9-]{36}\\.jpg"))
                .map(src->src.substring(src.lastIndexOf('/')+1)).distinct().limit(2).count():0;
        boolean photoStory=pressPhotos==2;
        boolean illustratedReport=pressPhotos==1&&root.select("p").stream().filter(p->p.text().length()>=35).count()>=2;
        boolean gallery=xinhua&&direct&&body.isEmpty()&&root.select("p img[src]").stream()
                .map(image->image.attr("src")).filter(src->src.matches(newsId(url)+"_\\d{8}[a-f0-9]{32}\\.(?:jpg|png|jpeg)"))
                .distinct().limit(3).count()==3;
        if(!gallery&&body.length()<(illustrated?60:photoStory?90:illustratedReport?130:160)||root.select("p").size()<2||body.endsWith("…")||body.endsWith("...")
                ||body.matches("(?s).*(登录后查看全文|打开.{0,6}查看全文|展开阅读全文|付费后阅读|订阅后可读).*"))return null;
        Document doc=new Document();doc.url=item.url;doc.title=item.title;
        if(!SourceParser.appendRegion(doc,root,REPORT,"正文",false,url)||!doc.hasContent())return null;
        StringBuilder text=new StringBuilder();
        for(Block block:doc.blocks)if(block.type.equals("text"))text.append(block.value);
        if(bulletin!=null&&!bulletin.matches(text.toString()))return null;
        String article=key(text.toString()),intro=key(item.snippet);
        if(!gallery&&needsDetails(item)&&!sameDetails(item,article))return null;
        if(illustratedReport&&doc.blocks.stream().noneMatch(b->b.type.equals("image")))return null;
        if(photoCoverage&&doc.blocks.stream().filter(b->b.type.equals("image")).count()<3)return null;
        if(!photoCoverage&&!direct&&!(named&&(namedEvent(item,title,article)||eventCoverage(item,title,article)||contextual(item,title,article)||datedEvent(item,title,article)))&&!containsQuotation(item,article))return null;
        if(gallery){
            if(doc.blocks.stream().filter(b->b.type.equals("image")).count()<3)return null;
        }else if(illustrated){
            if(article.length()<40||doc.blocks.stream().filter(b->b.type.equals("image")).count()<3)return null;
        }else if(photoStory){
            if(article.length()<80||intro.contains(article)||doc.blocks.stream().filter(b->b.type.equals("image")).count()<2)return null;
        }else if(article.length()<120||intro.contains(article)||(!intro.isEmpty()&&article.startsWith(intro)&&article.length()-intro.length()<40))return null;
        String credit=(originalPhotos?"原文及配图":"相关报道")+" · "+host+" · "+title;
        Block attribution=new Block("text",credit,List.of(),List.of(new InlineLink(0,credit.length(),url)));
        doc.blocks.add(0,attribution);doc.sections.get(0).blocks.add(0,attribution);
        return doc;
    }
}
