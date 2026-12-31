package app.New;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Supplier;
import static app.New.Models.*;

/** Short-lived, per-login exclusions from automatic recommendations only. */
final class ArticleAccess {
    private static final Map<String,ArticleAccess> denied=new HashMap<>();
    private final String session;
    private final long until;
    private ArticleAccess(String session,long now){this.session=session;until=now+15*60_000L;}

    static final String CLS_VERIFICATION="财联社需要访问验证。请完成验证后点“返回阅读”，应用会重新读取本条新闻。";
    static boolean clsVerification(Document doc){
        return doc!=null&&doc.sourceUnavailable&&CLS_VERIFICATION.equals(doc.notice);
    }
    static void observeCls(Item item,Document doc){
        if(item.source!=Source.CLS)return;
        if(clsVerification(doc)){
            long now=System.currentTimeMillis();
            deny(item.url,ArticleDiskCache.session(item.url),now);
            deny(Source.CLS.endpoint,ArticleDiskCache.session(Source.CLS.endpoint),now);
        }else if(doc.hasContent()&&!doc.loginRequired&&!doc.sourceUnavailable){
            recovered(Source.CLS.endpoint);recovered(item.url);
        }
    }
    static boolean clsPaused(){
        return restricted(Source.CLS.endpoint,System.currentTimeMillis(),()->ArticleDiskCache.session(Source.CLS.endpoint));
    }

    static synchronized void deny(String url,String session,long now){
        denied.values().removeIf(d->d.until<=now);
        denied.put(url,new ArticleAccess(session,now));
    }
    static void failure(Item item,ArticleFailure failure){
        if(failure.httpStatus==403&&failure.topicPosts.isEmpty())
            deny(item.url,ArticleDiskCache.session(item.url),System.currentTimeMillis());
    }
    static synchronized void recovered(String url){denied.remove(url);}
    static boolean restricted(String url,long now,Supplier<String> session){
        ArticleAccess entry;
        synchronized(ArticleAccess.class){entry=denied.get(url);}
        return entry!=null&&entry.until>now&&entry.session.equals(session.get());
    }
}
