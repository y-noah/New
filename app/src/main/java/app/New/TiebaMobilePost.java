package app.New;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;
import java.util.regex.*;
import static app.New.Models.*;

/** Server-rendered first page. Keep desktop post IDs for the existing reply stream. */
final class TiebaMobilePost {
    private static final Pattern THREAD=Pattern.compile("\\bthread_id\\s*:\\s*['\"]([1-9][0-9]{0,19})['\"]");
    private TiebaMobilePost(){}
    static String url(String post){
        if(!post.matches("https://tieba\\.baidu\\.com/p/[1-9][0-9]{0,19}"))return "";
        return "https://tieba.baidu.com/mo/q/m?kz="+post.substring(post.lastIndexOf('/')+1);
    }
    static Document parse(String html,Item post){
        if(url(post.url).isEmpty())return null;
        org.jsoup.nodes.Document page=Jsoup.parse(html,post.url);
        Element list=page.getElementById("pblist");
        if(list==null)return null;
        boolean matched=false;
        for(Element script:page.select("script:not([src])")){
            Matcher m=THREAD.matcher(script.data());
            if(!m.find())continue;
            if(!post.url.endsWith("/"+m.group(1)))return null;
            matched=true;
        }
        if(!matched)return null;
        ReadingContent.prune(page);
        Element first=list.selectFirst("li[fn=1] .list_main");
        if(first==null||first.selectFirst(".content[lz=1]")==null)return null;
        Element heading=first.selectFirst(".post_title_embed");
        if(heading!=null)page.title(heading.text());
        list.attr("id","j_p_postlist");
        for(Element row:list.children()){
            if(!row.attr("data-tid").matches("[1-9][0-9]{0,19}"))continue;
            Element main=row.selectFirst(".list_main"),text=row.selectFirst(".list_main .content[lz]");
            if(main==null||text==null)continue;
            if(text.selectFirst("video,iframe,.video,.video_box,.expand_content")!=null)return null;
            main.addClass("l_post");
            text.addClass("d_post_content").attr("id","post_content_"+row.attr("data-tid"));
            main.select(".list_item_top_name .user_name").addClass("d_name");
            text.select("#diversBanner,.app_download").remove();
            for(Element photo:text.select(".pb_img_item[data-url]")){
                String src=photo.attr("data-url").replaceFirst("^http:","https:");
                if(photo.selectFirst("img")==null)photo.appendElement("img").attr("src",src);
            }
            for(Element child:main.select("li.list_item_floor[pid]")){
                String id=child.attr("pid");
                if(!id.matches("[1-9][0-9]{0,19}"))continue;
                child.addClass("lzl_single_post").attr("data-field","{\"spid\":\""+id+"\"}");
                child.select(".user_name").addClass("d_name");
                child.select(".floor_content").addClass("lzl_content_main");
            }
        }
        Document result=StructuredSources.article(Source.TIEBA,page,post.url);
        if(result.sections.isEmpty()||!result.sections.get(0).sourcePostId.equals(first.closest("li").attr("data-tid")))return null;
        result.virtualDiscussion=true;
        result.moreStatus="";
        result.notice=StructuredSources.TIEBA_PAGE_NOTICE;
        return result;
    }
}
