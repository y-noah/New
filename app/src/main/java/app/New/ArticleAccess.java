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
