package app.New;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.webkit.CookieManager;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.List;
import static app.New.Models.*;

public final class Repository {
    public static final String DESKTOP_UA="Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.0.0 Safari/537.36";
    public interface Result<T> { void success(T result); void failure(String reason); default void failure(String reason,int httpStatus){failure(reason);} default void failure(String reason,int httpStatus,long retryAt){failure(reason,httpStatus);} default void failure(ArticleFailure failure){failure(failure.message,failure.httpStatus,failure.retryAt);} }
    private final RequestQueue requests=new RequestQueue();
    private final Handler main=new Handler(Looper.getMainLooper());
    private final Context context;
    private final ArticleDiskCache disk;
    private static long articleEpoch;

    static synchronized long articleCacheEpoch(){return articleEpoch;}
    private static final class CachedDocument {
        final Document document;final int bytes;
        CachedDocument(Document document){this.document=document;bytes=DocumentSize.estimate(document);}
    }
    private static final android.util.LruCache<String,CachedDocument> articles=new android.util.LruCache<String,CachedDocument>(32*1024*1024){
        @Override protected int sizeOf(String key,CachedDocument entry){return entry.bytes;}
    };
    private static final android.util.LruCache<String,Long> articleTimes=new android.util.LruCache<>(512);
    private static final android.util.LruCache<String,String> articleSessions=new android.util.LruCache<>(512);
    public Document cachedArticle(Item i){return cachedArticle(i,null);}
    Document cachedArticle(Item i,ArticleSession captured){String session=captured==null?ArticleDiskCache.session(i.url):captured.cookieFingerprint(i.url);synchronized(Repository.class){
        String key=ArticleCacheKey.of(i);Long at=articleTimes.get(key);long age=at==null?-1:System.currentTimeMillis()-at;
        if(!session.equals(articleSessions.get(key))||age<0||age>ArticleDiskCache.MAX_AGE){articles.remove(key);articleTimes.remove(key);articleSessions.remove(key);return null;}CachedDocument entry=articles.get(key);if(entry==null)return null;if(!ArticleSession.contentCurrent(entry.document)||!TiebaReplyRelations.canReuse(entry.document,offline())||!HupuDiscussion.canReuse(entry.document,offline())){articles.remove(key);articleTimes.remove(key);articleSessions.remove(key);return null;}if(!ArticleVersion.selected(i,entry.document))return null;Document result=entry.document;CachedDocument whole=articles.get(i.url);if(!i.selectedTopicPost.isEmpty()&&whole!=null){Document focused=TopicBundle.focus(whole.document,i.selectedTopicPost);if(focused!=null)result=focused;}return result;
    }}
    public boolean offline(){return ReadingNetwork.offline(context);}
    public void cacheArticle(Document d){
        cacheArticle(d,articleCacheEpoch());
    }
    void pinReadTopic(Document doc){disk.pinTopic(doc);}
    boolean cacheArticle(Document d,long expectedEpoch){return cacheArticle(d,expectedEpoch,ArticleDiskCache.session(d.url));}
    private boolean cacheArticle(Document d,long expectedEpoch,String session){synchronized(Repository.class){
        if(expectedEpoch!=articleEpoch||!ArticleSession.contentCurrent(d)||!session.equals(ArticleDiskCache.session(d.url))||(d.cachedSession!=null&&(!session.equals(d.cachedSession)||!disk.namespace().equals(d.cachedNamespace))))return false;
        if(d.filteredVideo||d.loginRequired||d.sourceUnavailable||ArticleText.incomplete(d)){
            // Keep the session stamp for evidence without persisting the response.
            if((d.filteredVideo||d.loginRequired&&WeiboPost.VISITOR_NOTICE.equals(d.notice))&&d.cachedSession==null){
                d.cachedAt=System.currentTimeMillis();d.cachedSession=session;d.cachedNamespace=disk.namespace();
            }
            articles.remove(d.url);articleTimes.remove(d.url);articleSessions.remove(d.url);return true;
        }
        CachedDocument previous=articles.get(d.url);if(previous!=null&&ArticleSession.contentCurrent(previous.document))TopicBundle.merge(d,previous.document);
        // A confirmed empty result must replace earlier unclassified video prose too.
        // Preserve the excluded IDs so reopening and later continuation cannot revive it.
        if(d.hasContent()||d.unsupportedVideo||!d.related.isEmpty()||d.filteredVideos>0||!d.filteredSectionIds.isEmpty()){long at=d.cachedAt>0?d.cachedAt:System.currentTimeMillis();d.cachedAt=at;d.cachedSession=session;d.cachedNamespace=disk.namespace();rememberArticle(d,at,session);disk.enqueue(d,disk.namespace(),session,at);}
        return true;
    }}
    private static void rememberArticle(Document doc,long at,String session){
        for(String key:new java.util.LinkedHashSet<>(java.util.Arrays.asList(doc.url,ArticleCacheKey.of(doc)))){articles.put(key,new CachedDocument(doc));articleTimes.put(key,at);articleSessions.put(key,session);}
        for(Document body:doc.topicBodies.values()){String key=ArticleCacheKey.of(body);articles.put(key,new CachedDocument(body));articleTimes.put(key,body.cachedAt>0?body.cachedAt:at);articleSessions.put(key,session);}
    }
    public boolean hiddenVideo(Item item){return hiddenVideo(context,item);}
    static boolean hiddenVideo(Context context,Item item){
        if(item.source.webReading())return false;
        return item.video||VideoPolicy.url(item.source,item.url)||(!(item.source==Source.WEIBO&&VideoPolicy.weiboTopic(item.url))&&System.currentTimeMillis()-context.getSharedPreferences("video-filter",0).getLong(VideoPolicy.key(item),0)<7L*24*60*60*1000);
    }
    public List<Item> visibleItems(List<Item> items){List<Item> result=new java.util.ArrayList<>();for(Item item:items)if(!hiddenVideo(item))result.add(item);return result;}
    /** A later, session-valid text acquisition may retire an unversioned URL marker. */
    void reconcileVideo(Item item,Document doc){
        if(item.video||VideoPolicy.url(item.source,item.url)||!item.url.equals(doc.url)||!doc.hasContent()||doc.loginRequired||doc.sourceUnavailable||BodyVideoEvidence.classify(item.source,doc))return;
        // Hupu markers cover the entire thread. Reply-only pages cannot reclassify its main post.
        if(item.source==Source.HUPU&&(java.net.URI.create(item.url).getPath().matches("/\\d+-\\d+\\.html")||doc.sections.stream().noneMatch(s->s.label.equals("主帖")||s.label.startsWith("主帖 · "))))return;
        android.content.SharedPreferences prefs=context.getSharedPreferences("video-filter",0);String key=VideoPolicy.key(item);long marked=prefs.getLong(key,0);
        if(marked<=0||doc.cachedAt<marked||doc.cachedAt>System.currentTimeMillis())return;
        if(doc.cachedSession==null||!doc.cachedSession.equals(ArticleDiskCache.session(doc.url))||!disk.namespace().equals(doc.cachedNamespace))return;
        prefs.edit().remove(key).apply();
    }
    public void rememberVideo(Item item){
        // A dynamic topic may gain text posts later; never persist a card's type as its topic.
        if(item.source==Source.WEIBO&&VideoPolicy.weiboTopic(item.url))return;
        android.content.SharedPreferences prefs=context.getSharedPreferences("video-filter",0);
        android.content.SharedPreferences.Editor edit=prefs.edit().putLong(VideoPolicy.key(item),System.currentTimeMillis());
        java.util.List<java.util.Map.Entry<String,?>> entries=new java.util.ArrayList<>(prefs.getAll().entrySet());
        entries.sort(java.util.Comparator.comparingLong(e->e.getValue() instanceof Long?(Long)e.getValue():0));
        for(int n=0;n<entries.size()-255;n++)edit.remove(entries.get(n).getKey());edit.apply();
        articles.remove(item.url);articleTimes.remove(item.url);
    }
    public void invalidateArticles(){synchronized(Repository.class){articleEpoch++;articles.evictAll();articleTimes.evictAll();articleSessions.evictAll();disk.invalidate();}}
    /** A manually selected browser snapshot is already session-bound. Preserve
     * unrelated prefetches; account changes remain isolated by each URL's cookies. */
    boolean importBrowserSnapshot(Document doc){synchronized(Repository.class){
        long age=doc==null?-1:System.currentTimeMillis()-doc.cachedAt;
        if(doc==null||!doc.canPresent()||!ArticleSession.contentCurrent(doc)||doc.loginRequired||doc.sourceUnavailable||age<0||age>10*60_000
            ||!ArticleDiskCache.session(doc.url).equals(doc.cachedSession)||!disk.namespace().equals(doc.cachedNamespace))return false;
        return cacheArticle(doc,articleEpoch,doc.cachedSession);
    }}
    public void releaseArticleMemory(){synchronized(Repository.class){articles.evictAll();articleTimes.evictAll();articleSessions.evictAll();}}
    ArticleDiskCache.Retention retainBatch(java.util.Collection<String> urls){synchronized(Repository.class){
        java.util.Set<String> keep=new java.util.HashSet<>(urls);keep.addAll(disk.pinnedTopicUrls());
        for(String url:articles.snapshot().keySet())if(!keep.contains(ArticleCacheKey.root(url))){articles.remove(url);articleTimes.remove(url);articleSessions.remove(url);}
        return disk.retainBatch(keep);
    }}
    ArticleDiskCache.Retention retainItems(java.util.Collection<Item> items){synchronized(Repository.class){
        java.util.Set<String> keep=new java.util.HashSet<>();
        for(Item item:items)keep.add(item.url);
        keep.addAll(disk.pinnedTopicUrls());
        // Keep recent same-URL bodies as display fallbacks while exact-version
        // prefetch continues. Their metadata and acquisition time are unchanged.
        for(String url:articles.snapshot().keySet())if(!keep.contains(ArticleCacheKey.root(url))){articles.remove(url);articleTimes.remove(url);articleSessions.remove(url);}
        return disk.retainItems(items);
    }}
    public Repository(Context context) { this.context=context.getApplicationContext();disk=new ArticleDiskCache(this.context); }
    public void restoreArticle(Item item,java.util.function.Consumer<Document> callback){
        long epoch=articleCacheEpoch();String namespace=disk.namespace(),session=ArticleDiskCache.session(item.url);boolean offline=offline();
        requests.submit(ticket->{ArticleDiskCache.Hit hit=disk.read(item,namespace,session,offline,System.currentTimeMillis());
            main.post(()->{if(ticket.cancelled())return;Document document=null;synchronized(Repository.class){if(epoch==articleEpoch&&hit!=null&&ArticleVersion.selected(item,hit.document)&&ArticleSession.contentCurrent(hit.document)&&namespace.equals(disk.namespace())&&session.equals(ArticleDiskCache.session(item.url))){document=hit.document;document.cachedAt=hit.at;document.cachedSession=session;document.cachedNamespace=namespace;CachedDocument previous=articles.get(item.url);if(previous!=null&&ArticleSession.contentCurrent(previous.document))TopicBundle.merge(document,previous.document);rememberArticle(document,hit.at,session);}}callback.accept(document);});
        });
    }
    public void board(Source s,Result<List<Item>> cb) {
        String cookie=CookieManager.getInstance().getCookie(s.endpoint);
        String legacyCookie=s==Source.WEIBO?CookieManager.getInstance().getCookie(WeiboBoard.LEGACY):null;
        String userAgent=SourceSession.userAgent(context,s);
        requests.submit(ticket->{
            try {
                List<Item> items=s==Source.WEIBO
                        ?WeiboBoard.load(url->fetch(url,url.equals(WeiboBoard.PRIMARY)?cookie:legacyCookie,s.boardPage(),ticket,userAgent))
                        :SourceParser.list(s,fetch(s.endpoint,cookie,s.endpoint,ticket,userAgent));
                ticket.check();
                main.post(()->{if(!ticket.cancelled())cb.success(items);});
            } catch(Exception e) { main.post(()->{if(!ticket.cancelled())cb.failure(explain(e),e instanceof HttpFailure?((HttpFailure)e).status:0,e instanceof HttpFailure?((HttpFailure)e).retryAt:0);}); }
        });
    }
    private static final class Publisher {
        final String home;
        long expiry;
        java.util.Map<String,String> headlines=java.util.Collections.emptyMap();
        Publisher(String home){this.home=home;}
        synchronized String find(Item item,RequestQueue.Ticket ticket)throws Exception{
            ticket.checkNetwork();
            long now=android.os.SystemClock.elapsedRealtime();
            if(now>=expiry){
                try{
                    byte[] page=bytes(home,null,null,1024*1024,ticket,DESKTOP_UA,home::equals);
                    headlines=BaiduNews.headlines(home,BaiduNews.decode(home,page));
                    expiry=now+5*60_000;
                }catch(java.io.IOException|SecurityException failure){
                    ticket.check();
                    expiry=now+30_000;
                    throw failure;
                }
            }
            return BaiduNews.published(item,headlines);
        }
    }
    private static final Publisher[] publishers={new Publisher(BaiduNews.PHOTOS),new Publisher(BaiduNews.FINANCE),new Publisher(BaiduNews.XINHUA),new Publisher(BaiduNews.ROLLING),
            new Publisher(BaiduNews.CCTV),new Publisher(BaiduNews.SINA),new Publisher(BaiduNews.ENTERTAINMENT),new Publisher(BaiduNews.CNR)};
    private static Document publisherArticle(Item item,String url,RequestQueue.Ticket ticket,String agent)throws Exception{
        int limit=UrlPolicy.host(url).equals("mp.weixin.qq.com")?6:3;
        String html=BaiduNews.decode(url,bytes(url,null,null,limit*1024*1024,ticket,agent,url::equals));
        if(BaiduNews.chinaArticle(url)&&html.contains("chan_multipageNumN")){
            String complete=BaiduNews.completeUrl(url,org.jsoup.Jsoup.parse(html,url));
            if(complete!=null){
                if(complete.isEmpty())return null;
                html=new String(bytes(complete,null,null,3*1024*1024,ticket,agent,complete::equals),StandardCharsets.UTF_8);
                url=complete;
            }
        }
        return BaiduNews.parse(item,url,html);
    }
    private static Document baiduReport(Item item,RequestQueue.Ticket ticket,String session,boolean explicit,String publisherUrl)throws Exception{
        ticket.limitNetwork(1200);
        if(explicit&&BaiduNews.allowedPublisher(publisherUrl))try{
            Document current=publisherArticle(item,publisherUrl,ticket,DESKTOP_UA);
            if(current!=null&&!current.filteredVideo)return current;
        }catch(HttpFailure failure){
            if(failure.status==429||failure.retryAt>System.currentTimeMillis())throw failure;
        }catch(java.io.IOException|SecurityException unavailable){ticket.check();}
        for(Publisher publisher:publishers)try{
            if(publisher.home.equals(BaiduNews.PHOTOS)&&!BaiduNews.photoEvent(item))continue;
            if(publisher.home.equals(BaiduNews.FINANCE)&&!BaiduNews.bulletin(item))continue;
            String url=publisher.find(item,ticket);
            if(url.isEmpty()||url.equals(publisherUrl))continue;
            Document story=publisherArticle(item,url,ticket,DESKTOP_UA);
            if(story!=null)return story;
        }catch(java.io.IOException|SecurityException unavailable){ticket.check();}
        if(!explicit&&ArticleAccess.restricted(Source.BAIDU.endpoint,System.currentTimeMillis(),()->session))
            return BaiduNews.verification(item);
        // The board points to a search, not an article. Let the shared source
        // WebView resolve it in the user's current session and viewport.
        Document pending=new Document();pending.url=item.url;pending.title=item.title;return pending;
    }
    static Document searchResults(Item item,String page,RequestQueue.Ticket ticket,String userAgent)throws Exception{
        if(BaiduNews.challenge(page))return BaiduNews.verification(item);
        int tried=0;Document video=null;
        BaiduNews.Search results=BaiduNews.results(item,page);
        for(String url:results.articles()){
            if(++tried>3)break;
            ticket.check();
            try{
                // Publisher requests never receive the search session or the query as referrer.
                Document report=publisherArticle(item,url,ticket,BaiduNews.chinaArticle(url)?DESKTOP_UA:userAgent);
                if(report!=null&&report.filteredVideo)video=report;
                else if(report!=null)return report;
            }catch(HttpFailure error){
                if(error.status==429||error.retryAt>System.currentTimeMillis())throw error;
            }catch(java.net.SocketTimeoutException timeout){return BaiduNews.timeout(item);}
            catch(java.io.IOException|SecurityException unavailable){ticket.check();}
        }
        // Failed transport or a partial scan never proves a trend is video-only.
        if(results.video()&&results.articles().isEmpty())return BaiduNews.video(item);
        return video!=null?video:BaiduNews.missing(item);
    }
    public void article(Item item,Result<Document> cb) {
        article(item,cb,false,"");
    }
    public void articleForReading(Item item,Result<Document> cb){articleForReading(item,"",cb);}
    void articleForReading(Item item,String publisher,Result<Document> cb){article(item,cb,true,publisher);}
    private void article(Item item,Result<Document> cb,boolean explicitReading,String publisher){
        CookieManager manager=CookieManager.getInstance();
        String cookie=manager.getCookie(item.url),searchPeer=WeiboPost.searchPeer(item.url);
        String peerCookie=searchPeer.isEmpty()?null:manager.getCookie(searchPeer);
        java.util.function.Function<String,String> redirectCookies=searchPeer.isEmpty()?null:target->{
            if(WeiboPost.sameSearchCookiePath(item.url,target))return cookie;
            if(WeiboPost.sameSearchCookiePath(searchPeer,target))return peerCookie;
            return null;
        };
        // The desktop topic search returns posts in HTML. The mobile page is a script shell.
        String userAgent=item.source==Source.WEIBO&&"s.weibo.com".equals(UrlPolicy.host(item.url))&&VideoPolicy.weiboTopic(item.url)
                ?DESKTOP_UA:SourceSession.userAgent(context,item.source);
        long cacheEpoch=articleCacheEpoch();
        String cacheSession=ArticleCookies.fingerprint(item.url,cookie,peerCookie);
        requests.submit(ticket->{
            try {
                boolean topic=item.source==Source.TIEBA&&TiebaTopic.isTopic(item.url);
                java.util.function.Predicate<String> pageGuard=topic?target->TiebaTopic.id(target)==TiebaTopic.id(item.url):
                        !searchPeer.isEmpty()?VideoPolicy::weiboTopic:DiscussionPages.supports(item.source,item.url)?target->DiscussionPages.samePage(item.source,item.url,target):null;
                Document doc;
                String answers=ZhihuAnswers.firstPage(item);
                if(item.source==Source.BAIDU&&BaiduNews.topic(item.url)){
                    doc=baiduReport(item,ticket,cacheSession,explicitReading,publisher);
                    ticket.check();
                    if(doc.hasContent())ArticleAccess.recovered(item.url);
                }else if(item.source==Source.CLS&&!SourceParser.clsDetail(item.url).equals(item.url)){
                    String url=SourceParser.clsDetail(item.url);
                    // Public detail page on a different host. Do not forward the share session.
                    String html=new String(bytes(url,null,null,4*1024*1024,ticket,DESKTOP_UA,url::equals),StandardCharsets.UTF_8);
                    doc=explicitReading?SourceParser.readingArticle(item.source,html,url):SourceParser.article(item.source,html,url);
                    doc.url=item.url;
                }else if(!answers.isEmpty()){
                    // Same-question API used by AnswerStream. Scope cookies to the API path
                    // and never follow cross-question redirects or cache a shell as an answer.
                    String scoped=manager.getCookie(answers);
                    if(!SourceSession.authenticatedZhihuCookie(scoped)
                            ||!cacheSession.equals(ArticleDiskCache.session(item.url)))throw new java.io.IOException("登录状态已变化");
                    byte[] json=bytes(answers,scoped,item.url,4*1024*1024,ticket,userAgent,answers::equals);
                    doc=ZhihuAnswers.parse(item,new org.json.JSONObject(new String(json,StandardCharsets.UTF_8)));
                    if(AnswerStream.answers(doc)==0||doc.loginRequired||doc.sourceUnavailable)throw new java.io.IOException("暂无可读回答");
                }else if(explicitReading&&item.source==Source.SOLIDOT&&SolidotSource.articleUrl(item.url)){
                    String html=requests.withSlowFallback(ticket,850,
                            page->new String(bytes(item.url,cookie,item.url,4*1024*1024,page,userAgent,item.url::equals),StandardCharsets.UTF_8),
                            feed->SolidotSource.feedArticle(new String(bytes(SolidotSource.FEED,null,Source.SOLIDOT.endpoint,
                                    1024*1024,feed,userAgent,SolidotSource.FEED::equals),StandardCharsets.UTF_8),item));
                    ticket.check();
                    doc=SourceParser.readingArticle(item.source,html,item.url);
                }else try{
                    String[] responseUrl={item.url};
                    String html=new String(bytes(item.url,cookie,item.url,4*1024*1024,ticket,userAgent,pageGuard,redirectCookies,
                            searchPeer.isEmpty()?null:target->responseUrl[0]=target,false),StandardCharsets.UTF_8);
                    doc=explicitReading?SourceParser.readingArticle(item.source,html,responseUrl[0]):SourceParser.article(item.source,html,responseUrl[0]);
                    doc.url=item.url;
                }catch(WeiboPost.VisitorRequired gate){doc=WeiboPost.gateDocument(item.url);}
                if(topic){
                    List<Item> choices=List.copyOf(doc.related);Item post=TiebaTopic.target(item,choices);if(post==null)throw new java.io.IOException("话题当前没有所选的可读取帖子");
                    ticket.check();
                    long selected=System.currentTimeMillis();
                    String postSession=ArticleDiskCache.session(post.url),mobile=TiebaMobilePost.url(post.url);
                    Document thread=null;
                    if(!mobile.isEmpty())try{
                        String scoped=manager.getCookie(mobile);
                        byte[] page=bytes(mobile,scoped,item.url,4*1024*1024,ticket,userAgent,mobile::equals);
                        if(java.util.Objects.equals(scoped,manager.getCookie(mobile)))
                            thread=TiebaMobilePost.parse(new String(page,StandardCharsets.UTF_8),post);
                    }catch(HttpFailure failure){
                        if(failure.status==429||failure.retryAt>System.currentTimeMillis())throw failure;
                        if(failure.status==403){
                            ArticleFailure denied=ArticleFailure.from(failure).withTopicPosts(choices,StructuredSources.topicIntro(doc));
                            main.post(()->{
                                if(ticket.cancelled())return;
                                boolean current=cacheEpoch==articleCacheEpoch()&&cacheSession.equals(ArticleDiskCache.session(item.url));
                                cb.failure(current?denied:ArticleFailure.session());
                            });
                            return;
                        }
                    }catch(java.io.IOException unavailable){ticket.check();}
                    // Pass a validated choice to the normal browser fallback without
                    // classifying the empty shell as an acquired body.
                    if(thread==null){thread=new Document();thread.url=post.url;}
                    if(thread.title.trim().isEmpty())thread.title=post.title;
                    doc=TiebaTopic.attach(item.url,choices,thread,postSession,selected);
                    doc.cachedNamespace=disk.namespace();doc.cachedSession=cacheSession;
                }
                if(doc.title.trim().isEmpty()&&!topic)doc.title=item.title;
                if(item.source==Source.HUPU&&HupuDiscussion.accessDenied(doc)){
                    ticket.check();
                    ArticleAccess.deny(item.url,cacheSession,System.currentTimeMillis());
                }
                ArticleVersion.capture(item,doc);
                ticket.check();if((!topic||doc.hasContent())&&!cacheArticle(doc,cacheEpoch,cacheSession)){main.post(()->{if(!ticket.cancelled())cb.failure(ArticleFailure.session());});return;}Document result=doc;main.post(()->{if(!ticket.cancelled()){if(cacheEpoch==articleCacheEpoch()&&ArticleSession.contentCurrent(result)&&cacheSession.equals(ArticleDiskCache.session(item.url)))cb.success(result);else cb.failure(ArticleFailure.session());}});
            }
            catch(Exception e) { main.post(()->{if(!ticket.cancelled())cb.failure(ArticleFailure.from(e).forNativeArticle(item.source));}); }
        });
    }
    public static String explain(Exception e) {
        if(e instanceof HttpFailure&&(((HttpFailure)e).status==401||((HttpFailure)e).status==403))return "来源要求登录或限制了当前访问，请在来源页登录后重新读取";
        if(e instanceof java.net.SocketTimeoutException) return "连接超时；可重试，或在来源页登录后读取";
        if(e instanceof java.net.UnknownHostException) return "网络暂不可用，已保留缓存";
        if(e instanceof SecurityException) return "来源链接不符合安全规则";
        return "平台暂未返回可用内容；可能需要登录或更新适配";
    }
    public static String fetch(String url,String cookie,String referer) throws Exception {
        return new String(bytes(url,cookie,referer,4*1024*1024),StandardCharsets.UTF_8);
    }
    static final class HttpFailure extends java.io.IOException {
        final int status;final long retryAt;
        HttpFailure(int status){this(status,0);}
        HttpFailure(int status,long retryAt){super("HTTP "+status);this.status=status;this.retryAt=retryAt;}
    }
    static String fetch(String url,String cookie,String referer,RequestQueue.Ticket ticket,String userAgent)throws Exception{return new String(bytes(url,cookie,referer,4*1024*1024,ticket,userAgent),StandardCharsets.UTF_8);}
    public static byte[] bytes(String url,String cookie,String referer,int limit) throws Exception {
        return bytes(url,cookie,referer,limit,null);
    }
    static byte[] imageBytes(String url,String referer,java.util.function.Function<String,String> cookies)throws Exception{
        return imageBytes(url,referer,cookies,null,8*1024*1024);
    }
    static byte[] imageBytes(String url,String referer,java.util.function.Function<String,String> cookies,RequestQueue.Ticket ticket,int limit)throws Exception{
        // Keep search terms and V2EX thread URLs local when loading third-party images.
        if(referer!=null&&(BaiduNews.topic(referer)||UrlPolicy.belongs(Source.V2EX,referer)&&!UrlPolicy.belongs(Source.V2EX,url)))referer=null;
        try{
            return bytes(url,null,referer,limit,ticket,DESKTOP_UA,null,cookies,null,true);
        }catch(java.net.SocketException|java.io.EOFException transientFailure){
            // A reused connection can close between the list and the reader.
            // Keep the same request owner and budget. Never retry a denial.
            if(ticket!=null)ticket.checkNetwork();
            return bytes(url,null,referer,limit,ticket,DESKTOP_UA,null,cookies,null,true);
        }
    }
    private static byte[] bytes(String url,String cookie,String referer,int limit,RequestQueue.Ticket ticket) throws Exception {
        return bytes(url,cookie,referer,limit,ticket,DESKTOP_UA);
    }
    private static byte[] bytes(String url,String cookie,String referer,int limit,RequestQueue.Ticket ticket,String userAgent) throws Exception {
        return bytes(url,cookie,referer,limit,ticket,userAgent,null);
    }
    private static byte[] bytes(String url,String cookie,String referer,int limit,RequestQueue.Ticket ticket,String userAgent,java.util.function.Predicate<String> pageGuard) throws Exception {
        return bytes(url,cookie,referer,limit,ticket,userAgent,pageGuard,null);
    }
    private static byte[] bytes(String url,String cookie,String referer,int limit,RequestQueue.Ticket ticket,String userAgent,java.util.function.Predicate<String> pageGuard,java.util.function.Function<String,String> redirectCookies) throws Exception {
        return bytes(url,cookie,referer,limit,ticket,userAgent,pageGuard,redirectCookies,null,false);
    }
    private static byte[] bytes(String url,String cookie,String referer,int limit,RequestQueue.Ticket ticket,String userAgent,java.util.function.Predicate<String> pageGuard,java.util.function.Function<String,String> redirectCookies,java.util.function.Consumer<String> responseUrl,boolean image) throws Exception {
        String current=url;
        for(int redirect=0;redirect<5;redirect++) {
            if(ticket!=null)ticket.check();
            if(pageGuard!=null&&!pageGuard.test(current))throw new SecurityException("来源跳转到了其他帖子或页码");
            UrlPolicy.requirePublicHost(current);
            HttpURLConnection c=(HttpURLConnection)new URL(current).openConnection();
            if(!image||redirectCookies!=null)c.setUseCaches(false);
            if(WeiboBoard.endpoint(current)){c.setUseCaches(false);c.setRequestProperty("Cache-Control","no-cache");}
            c.setInstanceFollowRedirects(false); c.setConnectTimeout(5000); c.setReadTimeout(7000);
            c.setRequestProperty("User-Agent",userAgent);
            // Some hosts redirect HTML requests for the same URL to a gallery page.
            c.setRequestProperty("Accept",image?"image/webp,image/*,*/*;q=0.5":"text/html,application/json,image/*;q=0.8,*/*;q=0.5");
            if(referer!=null) c.setRequestProperty("Referer",referer);
            // Never forward a session cookie to a different host on a redirect.
            if(redirectCookies!=null){String scoped=redirectCookies.apply(current);if(scoped!=null&&!scoped.isEmpty())c.setRequestProperty("Cookie",scoped);}
            else if(cookie!=null&&UrlPolicy.host(current).equals(UrlPolicy.host(url))) c.setRequestProperty("Cookie",cookie);
            try {
                if(ticket!=null){ticket.bind(c);ticket.check();}
                int code=c.getResponseCode();
                if(ticket!=null)ticket.check();
                if(code>=300&&code<400) {
                    current=UrlPolicy.normalize(current,c.getHeaderField("Location"));
                    if(WeiboPost.gateRedirect(url,current))throw new WeiboPost.VisitorRequired();
                    continue;
                }
                if(code!=200) throw new HttpFailure(code,app.New.discovery.RefreshBackoff.retryAfter(c.getHeaderField("Retry-After"),System.currentTimeMillis()));
                if(c.getContentLengthLong()>limit) throw new java.io.IOException("Response too large");
                if(responseUrl!=null)responseUrl.accept(current);
                try(InputStream in=c.getInputStream(); ByteArrayOutputStream out=new ByteArrayOutputStream()) {
                    byte[] block=new byte[8192]; int size;
                    while((size=in.read(block))!=-1) { if(ticket!=null)ticket.checkNetwork();if(out.size()+size>limit) throw new java.io.IOException("Response too large"); out.write(block,0,size); }
                    return out.toByteArray();
                }
            } finally { if(ticket!=null)ticket.unbind(c);c.disconnect(); }
        }
        throw new java.io.IOException("Too many redirects");
    }
    public void cancelPending(){requests.cancelPending();}
    public void close() { requests.close(); }
}
