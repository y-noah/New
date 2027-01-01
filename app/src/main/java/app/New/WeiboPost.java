package app.New;

import java.net.URI;
import java.util.regex.*;
import org.jsoup.nodes.Element;
import static app.New.Models.*;

/** Only observed mobile post routes may continue a truncated search-card body. */
final class WeiboPost {
    private WeiboPost(){}
    static final String VISITOR_NOTICE="微博要求完成访客验证或登录。请打开来源页确认后重新读取。";
    static final class VisitorRequired extends java.io.IOException {}
    static String searchPeer(String url){
        if(!VideoPolicy.weiboTopic(url))return "";
        return "s.weibo.com".equals(UrlPolicy.host(url))?"https://m.weibo.cn/search":"https://s.weibo.com/weibo";
    }
    static String mobileSearch(String url){
        if(!VideoPolicy.weiboTopic(url)||!"s.weibo.com".equals(UrlPolicy.host(url)))return url;
        String query=URI.create(url).getRawQuery();
        if(query==null||!query.matches("q=[^&]+"))return url;
        // The board encodes spaces as +, while the mobile search decodes a nested query.
        return "https://m.weibo.cn/search?containerid=100103type%3D1%26q%3D"+query.substring(2).replace("+","%20");
    }
    static boolean sameSearchCookiePath(String first,String second){
        return VideoPolicy.weiboTopic(first)&&VideoPolicy.weiboTopic(second)
                &&UrlPolicy.host(first).equals(UrlPolicy.host(second))
                &&URI.create(first).getRawPath().equals(URI.create(second).getRawPath());
    }
    static boolean gateRedirect(String original,String destination){
        return VideoPolicy.weiboTopic(original)&&(visitor(destination)||signIn(destination));
    }
    static Document gateDocument(String url){
        Document result=new Document();result.url=url;result.loginRequired=true;result.notice=VISITOR_NOTICE;return result;
    }
    static boolean signIn(String url){
        if(!UrlPolicy.belongs(Source.WEIBO,url))return false;
        String host=UrlPolicy.host(url),path=URI.create(url).getPath();
        return "passport.weibo.com".equals(host)&&"/sso/v2/login".equals(path)
                ||"passport.weibo.cn".equals(host)&&"/signin/login".equals(path);
    }
    static boolean visitor(String url){
        if(!UrlPolicy.belongs(Source.WEIBO,url))return false;
        String host=UrlPolicy.host(url),path=URI.create(url).getPath();
        return "/visitor/visitor".equals(path)&&("passport.weibo.com".equals(host)||"visitor.passport.weibo.cn".equals(host));
    }
    static boolean accessGate(String url,org.jsoup.nodes.Document page){
        return UrlPolicy.belongs(Source.WEIBO,url)&&(signIn(url)||"Sina Visitor System".equals(page.title())
                &&page.selectFirst("head script[src^=/js/visitor/mini_original.js]")!=null);
    }
    static String id(String url){
        if(!UrlPolicy.https(url)||!"m.weibo.cn".equals(UrlPolicy.host(url)))return "";
        try{
            Matcher m=Pattern.compile("^/(?:status|detail)/([A-Za-z0-9]{1,32})/?$").matcher(new URI(url).getRawPath());
            return m.matches()?m.group(1):"";
        }catch(Exception ignored){return "";}
    }
    static boolean same(String a,String b){String id=id(a);return !id.isEmpty()&&id.equals(id(b));}
    /** Only the enclosing post's observed author header; never mentions or repost prose. */
    static Element author(Element root){
        if(root.closest(VideoPolicy.EXCLUDED+",.weibo-rp")!=null)return null;
        Element owner=root.closest(".card-wrap,.card");if(owner==null)return null;
        for(Element candidate:owner.select("header h3.m-text-cut,.info a.name")){
            if(candidate.closest(".card-wrap,.card")!=owner||candidate.closest(VideoPolicy.EXCLUDED+",.weibo-rp,.weibo-text,.txt")!=null)continue;
            if(!candidate.text().trim().isEmpty())return candidate;
        }
        return null;
    }
    // A desktop result can include the collapsed paragraph immediately before its full copy.
    static void preferFullText(org.jsoup.nodes.Document page){
        for(Element full:page.select(".card-wrap .txt[node-type=feed_list_content_full]")){
            full.select("a[action-type=fl_fold]").remove();
            Element preview=full.previousElementSibling();
            if(preview==null||!preview.is(".txt[node-type=feed_list_content]"))continue;
            Element copy=preview.clone();copy.select("a[action-type=fl_unfold]").remove();
            String start=copy.text().replaceFirst("(?:…+|[.]{3})$","").trim();
            String body=full.text();
            if(!start.isEmpty()&&body.length()>=start.length()&&body.startsWith(start.substring(0,Math.min(start.length(),24))))preview.remove();
        }
    }
    static boolean emoji(String url){
        return (url.contains("/emoticon/")||url.contains("/appstyle/expression/")||url.contains("/emoji/"))
                &&(UrlPolicy.domain(UrlPolicy.host(url),"sinaimg.cn")||UrlPolicy.domain(UrlPolicy.host(url),"sinajs.cn"));
    }
    // Search cards can include inline promotions without a dedicated ad wrapper.
    private static boolean promotion(Section part){
        if(!post(part))return false;
        StringBuilder words=new StringBuilder();
        for(Block block:part.blocks)if("text".equals(block.type))words.append(block.value);
        String text=words.toString();
        return text.matches("(?s).*(?:打开|下载|上)\\S{1,10}(?:APP|App|摇一摇|搜[【「“])[^。]{0,60}(?:现金红包|大奖|优惠券|元红包|赢取).*")
                ||text.contains("现金红包")&&(text.contains("摇一摇")||text.contains("点击领取"));
    }
    static Document lead(Item item,Document doc){
        if(!VideoPolicy.weiboTopic(item.url)||doc.sections.size()<2)return doc;
        String query=ArticleText.key(item.title);
        if(query.length()<3)return doc;
        Section best=doc.sections.get(0);
        int rank=0;
        for(Section part:doc.sections){
            if(!post(part))continue;
            String text=ArticleText.text(part);
            boolean complete=part.continuationUrl.isEmpty();
            if(complete&&ArticleText.key(text).length()<query.length()+10&&!substantial(part))continue;
            int relevance=ArticleText.relevance(query,text);
            if(relevance==0)continue;
            int score=2*relevance+(complete?1:0);
            if(score>rank){best=part;rank=score;}
        }
        if(best==doc.sections.get(0))return doc;
        Document ordered=AnswerStream.copy(doc);
        ordered.sections.remove(best);ordered.sections.add(0,best);
        ordered.blocks.clear();
        for(Section section:ordered.sections)ordered.blocks.addAll(section.blocks);
        return ordered;
    }
    // A topic full of excerpts needs a real opening post. Replace just that
    // section after checking the linked post ID, author and actual text prefix.
    static Document withOriginal(Document topic,String url,Document original){
        if(topic.sections.isEmpty()||original.sections.isEmpty()||original.loginRequired||original.sourceUnavailable)return null;
        Section excerpt=topic.sections.get(0),full=original.sections.get(0);
        if(!same(excerpt.continuationUrl,url)||!same(url,original.url)||!post(full)||!full.continuationUrl.isEmpty())return null;
        if(!"微博".equals(full.label)&&!"微博".equals(excerpt.label)&&!full.label.equals(excerpt.label))return null;
        String start=ArticleText.key(ArticleText.text(excerpt)),text=ArticleText.key(ArticleText.text(full));
        if(start.length()<8||!text.startsWith(start)||text.length()<=start.length()||!substantial(full))return null;
        Section merged=new Section(excerpt.id,excerpt.label,false);
        merged.blocks.addAll(full.blocks);
        Document result=AnswerStream.copy(topic);
        result.sections.set(0,merged);result.blocks.clear();
        for(Section part:result.sections)result.blocks.addAll(part.blocks);
        return result;
    }
    static void cleanTopic(Document doc){
        if(!VideoPolicy.weiboTopic(doc.url)||doc.sections.isEmpty())return;
        doc.sections.removeIf(WeiboPost::promotion);
        // Place a complete result above a search excerpt. Keep the excerpt's
        // own link and never splice one author's words into another's post.
        if(!doc.sections.isEmpty()&&!doc.sections.get(0).continuationUrl.isEmpty()){
            for(int i=1;i<doc.sections.size();i++)if(substantial(doc.sections.get(i))){
                doc.sections.add(0,doc.sections.remove(i));break;
            }
        }
        doc.blocks.clear();
        for(Section part:doc.sections){
            for(int i=0;i<part.blocks.size();i++){
                Block b=part.blocks.get(i);
                if("image".equals(b.type)&&emoji(b.value))
                    part.blocks.set(i,new Block("text","\uFFFC",java.util.List.of(new InlineImage(0,1,b.value,"表情"))));
            }
            doc.blocks.addAll(part.blocks);
        }
    }
    private static boolean post(Section part){
        return part.label.equals("微博")||part.label.startsWith("微博 · ");
    }
    private static boolean substantial(Section part){
        if(!post(part)||!part.continuationUrl.isEmpty())return false;
        int count=0;
        for(Block block:part.blocks){
            if("image".equals(block.type)&&UrlPolicy.https(block.value))return true;
            if(!"text".equals(block.type))continue;
            String text=block.value.replaceAll("#[^#\\n]+#|\\S*的微博视频|\\s+","").trim();
            if(text.endsWith("展开c")||text.endsWith("…")||text.endsWith("..."))continue;
            count+=text.codePointCount(0,text.length());
        }
        return count>=36;
    }
    // Preserve post order and the first author's words. Expand one more complete post
    // when the first card is just a caption or a link to a video.
    static void expandTopic(java.util.List<Section> posts,java.util.Set<String> expanded){
        if(posts.size()<2||!post(posts.get(0))||substantial(posts.get(0)))return;
        Section shortPost=null;
        for(int i=1;i<posts.size();i++){
            Section next=posts.get(i);
            if(substantial(next)){expanded.add(next.id);return;}
            if(shortPost==null&&post(next)&&next.continuationUrl.isEmpty()&&next.blocks.stream().anyMatch(b->
                    "text".equals(b.type)&&b.value.replaceAll("#[^#]+#","").trim().length()>=8))shortPost=next;
        }
        if(shortPost!=null)expanded.add(shortPost.id);
    }
    static boolean fulltextLabel(Element a){return a.text().trim().matches("(?:…|\\.\\.\\.)?(?:全文|展开全文)");}
    static String continuation(String page,Element root){
        if(!VideoPolicy.weiboTopic(page))return "";
        String found="";
        for(Element a:root.select("a[href]")){
            if(a.closest(VideoPolicy.EXCLUDED)!=null||!fulltextLabel(a))continue;
            String dest=UrlPolicy.normalize(page,a.attr("href"));
            if(id(dest).isEmpty())continue;
            if(!found.isEmpty()&&!same(found,dest))return "";
            found=dest;
        }
        return found;
    }
    static boolean canContinue(Source source,String current,Section part){
        return source==Source.WEIBO&&VideoPolicy.weiboTopic(current)&&!id(part.continuationUrl).isEmpty();
    }
}
