package app.New;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;
import java.util.*;
import static app.New.Models.*;

/** Adapters only consume observed public lists. */
final class AdditionalSources {
    static boolean supports(Source s){return s==Source.IFANR||s==Source.V2EX||s==Source.BAIDU||s==Source.TIEBA||s==Source.SSPAI;}
    static List<Item> list(Source source,String raw)throws Exception{
        if(!supports(source))throw new IllegalArgumentException("不支持此榜单来源");
        List<Item> out=new ArrayList<>();String trimmed=raw.trim();
        if(source==Source.TIEBA&&trimmed.startsWith("{"))return TiebaHotBoard.parse(trimmed);
        org.jsoup.nodes.Document doc=Jsoup.parse(raw,source.boardPage());
        if(source==Source.BAIDU){
            Set<String> special=interactiveOnly(raw);
            for(Element row:doc.select("a[data-rank-body][href],div[class*=category-wrap_]")){
                boolean current=row.hasAttr("data-rank-body");
                Element badge=row.selectFirst(current?"[data-rank-badge][data-rank]":"[class*=index_]");
                Element title=row.selectFirst(current?"[data-rank-title-text]":"[class*=c-single-text-ellipsis]");
                if(badge==null||title==null||special.contains(title.text().trim()))continue;
                String rank=current?badge.attr("data-rank"):badge.text();
                if(!rank.matches("[1-9]\\d*"))continue;
                Element a=current?row:title.closest("a[href]");
                Element heat=row.selectFirst(current?"[data-rank-count] [class*=count-num_]":"[class*=hot-index_]");
                Element intro=row.selectFirst("[data-rank-desc]");
                if(a!=null)add(out,source,title.text(),a.attr("href"),heat==null||heat.text().isEmpty()?"热搜 #"+rank:heat.text()+" 热搜指数",false,
                        intro==null?"":ArticleText.summary(title.text(),intro.text()));
            }
        }else if(source==Source.TIEBA){
            for(Element a:doc.select("a[href*=/hottopic/browse/hottopic?]")){
                String title=query(a.attr("href"),"topic_name");if(title.isEmpty())title=a.text().replaceFirst("^\\d+\\s+","");
                if(query(a.attr("href"),"topic_id").matches("[1-9]\\d*"))add(out,source,title,a.attr("href"),"热议 #"+(out.size()+1),false);
            }
        }else if(source==Source.SSPAI){
            for(Element row:doc.select("article.article__card")){
                Element a=row.selectFirst("a.article__card__link[href]");Element title=row.selectFirst(".article__card__title");
                if(a!=null&&title!=null&&ReaderLinks.readerSource(UrlPolicy.normalize(source.endpoint,a.attr("href")))==source)add(out,source,title.text(),a.attr("href"),source.category,false);
            }
        }else if(source==Source.V2EX){
            for(Element a:doc.select("#Main .cell.item .item_title a[href]"))if(ReaderLinks.readerSource(UrlPolicy.normalize(source.endpoint,a.attr("href")))==source){
                int before=out.size();add(out,source,a.text(),a.attr("href"),source.category,false);
                if(out.size()>before){Element row=a.closest(".cell.item"),node=row==null?null:row.selectFirst("a.node[href]");String tag="";
                    if(node!=null)try{java.net.URI uri=new java.net.URI(node.absUrl("href"));String path=uri.getPath();
                        if("https".equals(uri.getScheme())&&("www.v2ex.com".equals(uri.getHost())||"v2ex.com".equals(uri.getHost()))&&uri.getUserInfo()==null&&path!=null&&path.matches("/go/[a-z0-9_]+"))tag="node:"+path.substring(4);
                    }catch(Exception ignored){}
                    Item item=out.get(before);out.set(before,new Item(item.source,item.title,item.url,item.detail,item.video,item.snippet,item.publishedAt,tag));
                }
            }
        }else{
            for(Element a:doc.select(".article-info h3 a[href],a.js-title-transform[href]")){
                if(ReaderLinks.readerSource(UrlPolicy.normalize(source.endpoint,a.attr("href")))!=source)continue;
                Element row=a.closest("li,article,.article-info");
                add(out,source,Jsoup.parse(a.hasAttr("title")?a.attr("title"):a.text()).text(),a.attr("href"),source.category,VideoPolicy.row(row==null?a:row));
            }
        }
        out=VideoPolicy.filter(out);if(out.isEmpty())throw new IllegalStateException("平台暂未返回可用列表，可进入来源页登录后重试");
        return out;
    }
    // Only skip empty live/celebration cards explicitly labelled by the board.
    private static Set<String> interactiveOnly(String raw){
        Set<String> special=new HashSet<>();
        int start=raw.indexOf("<!--s-data:");
        if(start<0)return special;
        int end=raw.indexOf("-->",start);
        if(end<0)return special;
        try{
            org.json.JSONArray cards=new org.json.JSONObject(raw.substring(start+11,end)).getJSONObject("data").getJSONArray("cards");
            for(int i=0;i<cards.length();i++){
                org.json.JSONObject card=cards.getJSONObject(i);
                if(!"rankList".equals(card.optString("component")))continue;
                org.json.JSONArray rows=card.getJSONArray("content");
                for(int n=0;n<rows.length();n++){
                    org.json.JSONObject row=rows.getJSONObject(n);
                    String label=row.optString("labelTagName");
                    if(("直播中".equals(label)||"庆祝".equals(label))&&row.has("desc")&&row.optString("desc").isBlank())
                        special.add(row.optString("word").trim());
                }
            }
        }catch(org.json.JSONException ignored){ /* The DOM is still a usable list. */ }
        return special;
    }
    private static String query(String url,String key){try{String q=new java.net.URI(url).getRawQuery();if(q!=null)for(String p:q.split("&")){String[] kv=p.split("=",2);if(kv.length==2&&kv[0].equals(key))return java.net.URLDecoder.decode(kv[1],"UTF-8");}}catch(Exception ignored){}return "";}
    private static void add(List<Item> out,Source source,String title,String raw,String detail,boolean video){
        add(out,source,title,raw,detail,video,"");
    }
    private static void add(List<Item> out,Source source,String title,String raw,String detail,boolean video,String snippet){
        String url=UrlPolicy.normalize(source.boardPage(),raw);String clean=title.trim();
        if(out.size()>=150||clean.isEmpty()||!UrlPolicy.belongs(source,url)||out.stream().anyMatch(i->i.url.equals(url)))return;
        out.add(new Item(source,clean,url,detail,video,snippet,null));
    }
}
