package app.New;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;
import android.webkit.*;
import org.json.JSONTokener;
import static app.New.Models.*;

/** Loads a source using the device session. Only normalized text is passed to the UI. */
public final class DynamicReader {
    private final WebView web;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final Item item;
    private Repository.Result<Document> callback;
    private final ArticleSession session;
    private Activity owner;
    private final int sessionRetries;
    private boolean explicitReading;
    private int attemptLimit;
    private long deadlineAt;
    private final long startedAt;
    private final Runnable deadline=this::expire;
    private DynamicReader replacement;
    private boolean ended=false;
    private boolean delivering=false,ownsWeb=true;
    private boolean closed;
    private Document pendingResult;
    private ArticleFailure pendingFailure;
    private int attempts=0;
    private Document best;
    private volatile java.util.List<Item> topicChoices=java.util.Collections.emptyList();
    private volatile String topicIntro="",topicPostUrl="",topicPostSession="";
    private long topicSelectedAt;
    private String lastSnapshot="";
    private final Runnable inspectTask=this::inspect;
    private final Runnable snapshotTimeout=this::snapshotExpired;
    private boolean snapshotPending;
    private final String searchUrl;
    private final boolean weiboSearch;
    private volatile Document weiboTopic;
    private final RequestQueue reports;
    private long snapshotTicket;
    private final ReadNavigation navigation=new ReadNavigation();
    private final java.util.Set<String> upgradedUrls=new java.util.HashSet<>();
    private final java.util.concurrent.ExecutorService parser=java.util.concurrent.Executors.newSingleThreadExecutor();
    public DynamicReader(Activity activity,Item item,Repository.Result<Document> cb) {
        this(activity,item,cb,1,false);
    }
    DynamicReader(Activity activity,Item item,Repository.Result<Document> cb,boolean explicitReading){this(activity,item,cb,1,explicitReading);}
    DynamicReader(Activity activity,Item item,Repository.Result<Document> cb,boolean explicitReading,TiebaTopic.Resolved topic,String scope){
        this(activity,item,cb,1,explicitReading);
        if(topic!=null&&scope.equals(session.scopeIdentity())&&TiebaTopic.reusable(item,topic,System.currentTimeMillis())){
            topicChoices=topic.choices;topicPostUrl=item.selectedTopicPost;topicPostSession=ArticleDiskCache.session(topicPostUrl);topicSelectedAt=topic.at;
        }
    }
    private DynamicReader(Activity activity,Item item,Repository.Result<Document> cb,int sessionRetries,boolean explicitReading) {
        this(activity,item,cb,sessionRetries,explicitReading,0,0);
    }
    private DynamicReader(Activity activity,Item item,Repository.Result<Document> cb,int sessionRetries,boolean explicitReading,long inheritedDeadline,long inheritedStart) {
        this.owner=activity;this.sessionRetries=sessionRetries;this.explicitReading=explicitReading;
        // Tieba's topic -> JS-rendered post plus one initial
        // session reacquisition can exceed 22s in observed public reads. Only an
        // explicit read receives this budget; speculation keeps its original limit.
        boolean slowForeground=explicitReading&&item.source==Source.TIEBA&&TiebaTopic.isTopic(item.url);
        searchUrl=item.source==Source.BAIDU&&BaiduNews.topic(item.url)?BaiduNews.search(item):"";
        reports=searchUrl.isEmpty()?null:new RequestQueue();
        weiboSearch=item.source==Source.WEIBO&&VideoPolicy.weiboTopic(item.url);
        attemptLimit=slowForeground?28:14;
        long now=android.os.SystemClock.elapsedRealtime();
        startedAt=inheritedStart>0?inheritedStart:now;
        deadlineAt=inheritedDeadline>0?inheritedDeadline:now+(reports!=null?3200:slowForeground?40000:22000);
        this.item=item; callback=cb; session=new ArticleSession(activity,item);web=new WebView(new android.content.MutableContextWrapper(activity));
        WebSettings s=web.getSettings(); s.setJavaScriptEnabled(true); s.setDomStorageEnabled(true); s.setAllowFileAccess(false); s.setAllowContentAccess(false);
        SourceSession.configure(activity,item.source,web); s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW); s.setMediaPlaybackRequiresUserGesture(true);
        // This surface only extracts text and image URLs; the own reader loads actual pictures.
        // Do not apply this to the explicit login view, where image challenges must stay visible.
        s.setBlockNetworkImage(true);
        // A foreground fetch (including “重新读取”) needs a new source response.
        // Keep the shared cookie store and the login WebView untouched.
        if(explicitReading)s.setCacheMode(WebSettings.LOAD_NO_CACHE);
        web.setWebViewClient(new WebViewClient(){
            @Override public WebResourceResponse shouldInterceptRequest(WebView w,WebResourceRequest r){
                String path=r.getUrl().getPath();
                if(!r.isForMainFrame()&&path!=null&&path.toLowerCase(java.util.Locale.ROOT).matches(".*\\.(mp4|m4s|webm|m3u8|mp3|m4a|aac|ts)$"))
                    return new WebResourceResponse("text/plain","UTF-8",new java.io.ByteArrayInputStream(new byte[0]));
                return null;
            }
            @Override public boolean shouldOverrideUrlLoading(WebView w,WebResourceRequest r) {
                String url=r.getUrl().toString(),secure=UrlPolicy.upgradePlatformNavigation(item.source,url);
                if(r.isForMainFrame()&&!secure.isEmpty()) {
                    if(upgradedUrls.size()<4&&upgradedUrls.add(secure)){navigating(secure);w.loadUrl(secure);}
                    else fail("来源反复跳转，已停止读取；可打开来源页后重试");
                    return true;
                }
                boolean blocked=!UrlPolicy.belongs(item.source,url);
                if(r.isForMainFrame()&&!blocked)navigating(url);
                return blocked;
            }
            @Override public void onPageCommitVisible(WebView w,String url) { ready(w,url); }
            @Override public void onPageFinished(WebView w,String url) { ready(w,url); }
            @Override public void onPageStarted(WebView w,String url,android.graphics.Bitmap icon){
                if(item.source!=Source.WEIBO||ended)return;
                if(WeiboPost.signIn(url)){
                    handler.post(()->{if(!ended&&WeiboPost.signIn(web.getUrl()))weiboAccessRequired();});
                }else if(WeiboPost.visitor(url)){
                    // Give the source's guest flow time to complete normally.
                    if(!weiboVisitorPending){weiboVisitorPending=true;handler.postDelayed(weiboVisitorTimeout,6_000);}
                }else{weiboVisitorPending=false;handler.removeCallbacks(weiboVisitorTimeout);}
            }
            @Override public void onReceivedSslError(WebView w,SslErrorHandler h,android.net.http.SslError e) { h.cancel(); fail(new ArticleFailure(ArticleFailure.Kind.PERMANENT,"来源证书异常，已停止读取")); }
            @Override public void onReceivedError(WebView w,WebResourceRequest r,WebResourceError e){if(r.isForMainFrame()){
                int code=e.getErrorCode();boolean transientError=code==WebViewClient.ERROR_HOST_LOOKUP||code==WebViewClient.ERROR_CONNECT||code==WebViewClient.ERROR_TIMEOUT||code==WebViewClient.ERROR_IO;
                fail(new ArticleFailure(transientError?ArticleFailure.Kind.TRANSIENT:ArticleFailure.Kind.PERMANENT,"来源连接失败，请检查网络后重试"));
            }}
            @Override public void onReceivedHttpError(WebView w,WebResourceRequest r,WebResourceResponse response){
                if(r.isForMainFrame()&&response.getStatusCode()>=400){
                    boolean restricted=response.getStatusCode()==401||response.getStatusCode()==403;
                    if(restricted&&retrySession(true))return;
                    String retryAfter=null;if(response.getResponseHeaders()!=null)for(java.util.Map.Entry<String,String> header:response.getResponseHeaders().entrySet())if("Retry-After".equalsIgnoreCase(header.getKey()))retryAfter=header.getValue();
                    fail(ArticleFailure.http(restricted?"来源要求登录或限制了访问。请在来源页确认权限后重新读取。":"来源暂时返回错误，可稍后重试或打开来源页确认。",response.getStatusCode(),app.New.discovery.RefreshBackoff.retryAfter(retryAfter,System.currentTimeMillis())));
                }
            }
        });
        web.setDownloadListener((u,a,c,m,n)->{});
        SourceSurface.attach(activity,web);
        handler.postDelayed(deadline,Math.max(0,deadlineAt-android.os.SystemClock.elapsedRealtime()));
        // Start after construction so the owner is assigned before navigation callbacks.
        // Closing in the same UI turn cancels this pending navigation too.
        String start=weiboSearch&&!SourceSession.desktop(activity,item.source)?WeiboPost.mobileSearch(item.url)
                :reports!=null?searchUrl:item.url;
        handler.post(()->{
            if(ended)return;
            web.loadUrl(topicPostUrl.isEmpty()?start:topicPostUrl);
            scheduleInspection(weiboSearch?300:reports!=null?520:topicPostUrl.isEmpty()?1200:480);
        });
    }
    private boolean weiboVisitorPending;
    private Document confirmedWeiboGate;
    private final Runnable checkWeiboGate=this::settleConfirmedWeiboGate;
    void confirmNativePage(Document document){
        if(item.source==Source.TIEBA&&document.topic!=null&&session.owns(document)&&ArticleSession.contentCurrent(document)){
            TiebaTopic.Resolved choice=document.topic;
            Item target=TiebaTopic.target(item,choice.choices);
            if(target!=null&&target.url.equals(choice.postUrl)&&item.url.equals(choice.topicUrl)){
                topicChoices=choice.choices;topicPostUrl=choice.postUrl;
                topicSelectedAt=choice.at;topicPostSession=choice.postSession;
            }
            return;
        }
        confirmWeiboGate(document);
    }
    void confirmWeiboGate(Document document){
        if(item.source!=Source.WEIBO||!document.loginRequired||!WeiboPost.VISITOR_NOTICE.equals(document.notice)||!session.owns(document))return;
        confirmedWeiboGate=document;
        handler.removeCallbacks(checkWeiboGate);
        handler.postDelayed(checkWeiboGate,8_000);
    }
    private void settleConfirmedWeiboGate(){
        if(ended||confirmedWeiboGate==null)return;
        if(session.owns(confirmedWeiboGate))expire();
        else if(session.cookieChanged())retryChangedSession();
    }
    private final Runnable weiboVisitorTimeout=this::expireWeiboVisitor;
    private void expireWeiboVisitor(){
        weiboVisitorPending=false;
        if(!ended&&(WeiboPost.visitor(web.getUrl())||WeiboPost.signIn(web.getUrl())))weiboAccessRequired();
    }
    private void weiboAccessRequired(){if(!retryChangedSession())fail(new ArticleFailure(ArticleFailure.Kind.AUTH,WeiboPost.VISITOR_NOTICE));}
    // Probe the current document locally while search is starting. A missing
    // frame must not cost a full 1.2 s, and no probe issues a new navigation.
    private int pendingPageDelay(){
        return weiboSearch&&!weiboVisitorPending&&android.os.SystemClock.elapsedRealtime()-startedAt<2500?220:1200;
    }
    private void navigating(String url){
        navigation.begin(url);best=null;lastSnapshot="";attempts=0;
        // A renderer navigation can abandon evaluateJavascript without delivering
        // its callback. The replacement document must own a fresh inspection.
        snapshotTicket++;snapshotPending=false;handler.removeCallbacks(snapshotTimeout);handler.removeCallbacks(inspectTask);
        scheduleInspection(pendingPageDelay());
    }
    /** A user opening speculative work owns the foreground policy, without reloading it. */
    void promote(){
        if(closed)return;
        if(replacement!=null){replacement.promote();return;}
        if(ended||explicitReading||android.os.SystemClock.elapsedRealtime()>=deadlineAt)return;
        explicitReading=true;lastSnapshot="";
        if(item.source==Source.TIEBA&&TiebaTopic.isTopic(item.url)){
            attemptLimit=28;deadlineAt=startedAt+40000;
            handler.removeCallbacks(deadline);
            handler.postDelayed(deadline,Math.max(0,deadlineAt-android.os.SystemClock.elapsedRealtime()));
        }
    }
    private void ready(WebView view,String url){
        if(!ended&&navigation.ready(url,view.getUrl()))scheduleInspection(attempts==0?0:250);
    }
    private void scheduleInspection(long delay){
        if(ended||snapshotPending)return;
        handler.removeCallbacks(inspectTask);handler.postDelayed(inspectTask,delay);
    }
    private void snapshotExpired(){
        if(ended||!snapshotPending)return;
        // Retry only the local snapshot, not the page/network request. Keep the
        // original overall deadline and discard any abandoned late callback.
        snapshotTicket++;snapshotPending=false;scheduleInspection(0);
    }
    private void inspect() {
        if(ended||snapshotPending)return;
        if(web.getUrl()==null||"about:blank".equals(web.getUrl())){scheduleInspection(pendingPageDelay());return;}
        if(reports!=null&&!expectedSource(web.getUrl())){finish(BaiduNews.verification(item));return;}
        if(!expectedSource(web.getUrl())) { fail("来源跳转到登录、其他问题或不支持的页面，请重新读取"); return; }
        final long revision=navigation.revision();
        final boolean requestedExplicit=explicitReading;
        final long ticket=++snapshotTicket;snapshotPending=true;
        handler.postDelayed(snapshotTimeout,2500);
        web.evaluateJavascript(SourceSnapshot.script(item.source),raw->{
            if(ended||ticket!=snapshotTicket)return;
            handler.removeCallbacks(snapshotTimeout);
            parser.execute(()->{
            Document parsed=null;boolean wrongPage=false,documentReady=false;String documentUrl="";
            try {
                Object value=new JSONTokener(raw).nextValue();
                if(value instanceof String) {
                    org.json.JSONObject payload=new org.json.JSONObject((String)value);
                    documentUrl=payload.optString("url");documentReady=payload.optBoolean("ready",true);
                    wrongPage=!expectedSource(payload.optString("url"));
                    if(!wrongPage&&!payload.isNull("html")) {
                        String html=payload.getString("html");
                        if(html.length()<4*1024*1024){
                            if(reports!=null){
                                if(!documentReady)throw new IllegalStateException("Search still loading");
                                RequestQueue.Ticket request=reports.register();
                                try{
                                    request.limitNetwork(Math.max(0,deadlineAt-android.os.SystemClock.elapsedRealtime()));
                                    parsed=Repository.searchResults(item,html,request,Repository.DESKTOP_UA);
                                }finally{reports.release(request);}
                            }else parsed=requestedExplicit?SourceParser.readingArticle(item.source,html,payload.getString("url")):SourceParser.article(item.source,html,payload.getString("url"));
                            if(payload.optBoolean("login")&&!parsed.hasContent()){
                                parsed.loginRequired=true;parsed.notice="来源要求登录后读取";
                            }
                            if(item.source==Source.TIEBA)TiebaReplyTimes.attach(parsed,payload.optJSONObject("replyTimes"),System.currentTimeMillis());
                            // Resolve relative links against the loaded document while retaining
                            // the requested reading/cache identity already validated above.
                            if(weiboTopic!=null){
                                if(!parsed.loginRequired&&!parsed.sourceUnavailable){
                                    parsed=WeiboPost.withOriginal(weiboTopic,topicPostUrl,parsed);
                                }
                            }else if(!topicPostUrl.isEmpty()){
                                parsed.url=topicPostUrl;
                                if(parsed.title.trim().isEmpty())for(Item choice:topicChoices)if(choice.url.equals(topicPostUrl)){parsed.title=choice.title;break;}
                                parsed=TiebaTopic.attach(item.url,topicChoices,parsed,topicPostSession,topicSelectedAt);
                            }else parsed.url=item.url;
                            if(parsed!=null&&parsed.title.trim().isEmpty()&&topicPostUrl.isEmpty())parsed.title=item.title;
                        }
                    }
                }
            } catch(Exception ignored) {}
            Document doc=parsed;boolean wrongSource=wrongPage,readyDocument=documentReady;String sampledUrl=documentUrl;
            String snapshot=doc==null?"":DocumentFingerprint.of(doc);
            handler.post(()->{
                if(ended||ticket!=snapshotTicket)return;
                snapshotPending=false;
                // Some WebViews omit completion events while a subresource is stuck.
                // Only the current, ready document may satisfy a pending navigation;
                // a snapshot from the prior page cannot clear the navigation fence.
                if(!readyDocument||!sampledUrl.equals(web.getUrl())){scheduleInspection(sampledUrl.isEmpty()?pendingPageDelay():350);return;}
                if(navigation.pending())navigation.ready(sampledUrl,web.getUrl());
                if(!navigation.current(revision)){lastSnapshot="";scheduleInspection(pendingPageDelay());return;}
                attempts++;
                if(reports!=null&&doc!=null){finish(doc);return;}
                if(requestedExplicit!=explicitReading){lastSnapshot="";scheduleInspection(0);return;}
                if(wrongSource||!expectedSource(web.getUrl())) { fail("来源跳转到登录、其他问题或不支持的页面，请重新读取");return; }
                if(item.source==Source.CLS&&ArticleAccess.clsVerification(doc)){finish(doc);return;}
                if(item.source==Source.TIEBA&&TiebaTopic.isTopic(item.url)&&topicPostUrl.isEmpty()){
                    Item target=doc==null?null:TiebaTopic.target(item,doc.related);
                    if(target!=null){
                        topicIntro=StructuredSources.topicIntro(doc);topicChoices=java.util.List.copyOf(doc.related);topicSelectedAt=System.currentTimeMillis();topicPostSession=ArticleDiskCache.session(target.url);topicPostUrl=target.url;
                        attempts=0;navigating(target.url);web.loadUrl(target.url);return;
                    }
                    if(ReadNavigation.topicExhausted(attempts)){fail(doc!=null&&doc.loginRequired?"来源要求登录后才能读取该话题。":"话题当前没有可读取的图文帖子，可在来源页确认后重试。");return;}
                }
                if(weiboTopic!=null&&doc!=null&&(doc.loginRequired||doc.sourceUnavailable)){
                    if(doc.loginRequired)weiboAccessRequired();else fail("原帖暂不可用，可在来源页查看");
                    return;
                }
                if(weiboTopic!=null&&doc==null&&attempts>=6){fail("微博原帖与摘要不符或尚未加载，可重新读取");return;}
                if(doc!=null){
                    if(attempts>=5&&snapshot.equals(lastSnapshot)&&!doc.canPresent()&&retrySession(true))return;
                    if(doc.canPresent()&&(!TiebaTopic.isTopic(item.url)||doc.topic!=null)) {
                        boolean stable=snapshot.equals(lastSnapshot);
                        best=doc;
                        // A login mask may precede the asynchronous session/reply response.
                        if(ReadNavigation.settled(doc,attempts,stable)) { finish(doc); return; }
                    }
                }
                // An empty/failed snapshot breaks consecutiveness too.
                lastSnapshot=snapshot;
            if(attempts>=attemptLimit) { if(best!=null)finish(best); else fail("页面未提供可提取正文，可打开来源页确认后重试"); }
            else if(weiboSearch&&attempts<9&&!weiboVisitorPending&&(doc==null||!doc.canPresent()))scheduleInspection(180);
            else scheduleInspection(ReadNavigation.recheckDelay(doc,attempts));
            });
            });
        });
    }
    private boolean expectedSource(String url) {
        if(reports!=null)return searchUrl.equals(url);
        if(!UrlPolicy.belongs(item.source,url))return false;
        if(item.source==Source.TIEBA&&TiebaTopic.isTopic(item.url))return topicPostUrl.isEmpty()?TiebaTopic.id(url)==TiebaTopic.id(item.url):DiscussionPages.samePage(Source.TIEBA,topicPostUrl,url);
        if(DiscussionPages.supports(item.source,item.url))return DiscussionPages.samePage(item.source,item.url,url);
        if(UrlPolicy.sameForumPost(item.source,item.url,item.url))
            return UrlPolicy.sameForumPost(item.source,item.url,url);
        if(item.source==Source.WEIBO&&VideoPolicy.weiboTopic(item.url))
            return (weiboTopic==null?VideoPolicy.weiboTopic(url):WeiboPost.same(topicPostUrl,url))||WeiboPost.visitor(url)||WeiboPost.signIn(url);
        if(item.source==Source.WEIBO&&!WeiboPost.id(item.url).isEmpty())return WeiboPost.same(item.url,url);
        return !AnswerStream.sameQuestion(item,item.url)||AnswerStream.sameQuestion(item,url);
    }
    /** Validate the retained acquisition before attaching a replacement Activity. */
    boolean matches(Item current){return !closed&&current!=null&&ArticleVersion.sameRequest(current,item)&&(replacement!=null?replacement.matches(current):session.current()&&topicCurrent());}
    private String linkedSession(){
        return ArticleCookies.linkedFingerprint(item.url,topicPostUrl,CookieManager.getInstance().getCookie(topicPostUrl));
    }
    private boolean topicCurrent(){return topicPostUrl.isEmpty()||topicPostSession.equals(linkedSession());}
    /** Remove every old Activity reference while keeping one configuration-change acquisition. */
    void detach(){
        callback=null;owner=null;
        if(replacement!=null)replacement.detach();
        if(ownsWeb){
            if(web.getParent() instanceof android.view.ViewGroup)((android.view.ViewGroup)web.getParent()).removeView(web);
            if(web.getContext() instanceof android.content.MutableContextWrapper){android.content.MutableContextWrapper context=(android.content.MutableContextWrapper)web.getContext();context.setBaseContext(context.getApplicationContext());}
        }
    }
    void attach(Activity activity,Repository.Result<Document> result){
        if(closed)return;callback=result;reattach(activity);
        if(replacement!=null)replacement.attach(activity,result);else deliver();
    }
    void reattach(Activity activity){if(closed)return;owner=activity;if(replacement!=null){replacement.reattach(activity);return;}if(ownsWeb){if(web.getContext() instanceof android.content.MutableContextWrapper)((android.content.MutableContextWrapper)web.getContext()).setBaseContext(activity);SourceSurface.attach(activity,web);}}
    /** Only the successful callback may transfer a loaded question to its continuation owner. */
    WebView takeSource() {
        if(replacement!=null)return replacement.takeSource();
        boolean virtualTieba=best!=null&&TiebaReplies.supports(item.source,best)&&DiscussionPages.samePage(Source.TIEBA,best.sourceUrl(),web.getUrl());
        if(!delivering||!ownsWeb||!AnswerStream.canReuse(item,web.getUrl())&&!virtualTieba)return null;
        ownsWeb=false;
        return web;
    }
    private void stopInspecting() {
        if(ended)return;
        ended=true;handler.removeCallbacksAndMessages(null);parser.shutdownNow();if(reports!=null)reports.close();
    }
    private void expire(){
        if(ended)return;
        // A complete snapshot may already exist while a subsequent hydration/parse
        // consumes the remaining budget. Keep that actual acquisition, never extend
        // the deadline or revive a page from before navigation/account changes.
        if(best!=null&&!best.loginRequired&&!best.sourceUnavailable&&!navigation.pending()
                &&expectedSource(web.getUrl())&&session.current()&&topicCurrent()){
            finish(best);return;
        }
        if(reports!=null){finish(BaiduNews.timeout(item));return;}
        if(confirmedWeiboGate!=null&&session.owns(confirmedWeiboGate)){weiboAccessRequired();return;}
        fail(new ArticleFailure(ArticleFailure.Kind.TRANSIENT,"未能及时取得正文，可打开来源页确认后重试"));
    }
    private void finish(Document doc) {
        if(ended)return;
        // An existing Zhihu account may briefly receive a stale login/hydration
        // shell although the shared account cookie is already present. Give the
        // explicit read the same fresh navigation a manual source visit provided.
        // The replacement has no retry left and inherits this read's deadline.
        if(reports==null&&(doc.loginRequired||doc.sourceUnavailable)&&retrySession(true))return;
        if(weiboSearch&&weiboTopic==null&&doc.hasContent()&&!doc.loginRequired&&!doc.sourceUnavailable&&!doc.sections.isEmpty()){
            doc=WeiboPost.lead(item,doc);
            Section first=doc.sections.get(0);
            if(WeiboPost.canContinue(item.source,item.url,first)){
                if(!session.current()){if(!retryChangedSession())fail(ArticleFailure.session());return;}
                if(android.os.SystemClock.elapsedRealtime()>=deadlineAt){fail("未能及时取得微博原帖");return;}
                weiboTopic=doc;topicPostUrl=first.continuationUrl;topicPostSession=linkedSession();
                navigating(topicPostUrl);web.loadUrl(topicPostUrl);return;
            }
        }
        if(!session.stamp(doc)){
            // A source can set its first cookies while loading. Never relabel that old
            // DOM with the new session: release it and perform one fresh acquisition.
            if(retryChangedSession())return;
            fail(ArticleFailure.session());return;
        }
        if(reports!=null){
            String scope=session.cookieFingerprint(item.url);
            if(doc.sourceUnavailable){
                ArticleAccess.deny(item.url,scope,System.currentTimeMillis());
                if(doc.notice.contains("安全验证"))ArticleAccess.deny(Source.BAIDU.endpoint,scope,System.currentTimeMillis());
            }else{
                ArticleAccess.recovered(item.url);
                ArticleAccess.recovered(Source.BAIDU.endpoint);
            }
        }
        stopInspecting();pendingResult=doc;deliver();
    }
    private boolean retryChangedSession(){
        return retrySession(false);
    }
    private boolean retrySession(boolean staleShell){
        boolean authenticatedShell=staleShell&&explicitReading&&item.source==Source.ZHIHU&&SourceSession.authenticatedZhihu(item.url);
        if(ended||sessionRetries<=0||(!session.cookieChanged()&&topicCurrent()&&!authenticatedShell)||android.os.SystemClock.elapsedRealtime()>=deadlineAt||owner==null||owner.isFinishing()||owner.isDestroyed())return false;
        // Initial cookies can arrive on a restricted HTTP response before a DOM
        // exists. Use the same single fresh acquisition and original time budget.
        stopInspecting();if(ownsWeb){ownsWeb=false;SourceSurface.release(web);}
        replacement=new DynamicReader(owner,item,callback,sessionRetries-1,explicitReading,deadlineAt,startedAt);return true;
    }
    private void fail(String reason){fail(ArticleFailure.unknown(reason));}
    private void fail(ArticleFailure reason) {
        if(ended)return;
        stopInspecting();
        // A post-level refusal does not invalidate the public topic directory.
        pendingFailure=reason.httpStatus==403&&!topicPostUrl.isEmpty()&&!topicChoices.isEmpty()
                ?reason.withTopicPosts(topicChoices,topicIntro):reason;
        if(ownsWeb){ownsWeb=false;SourceSurface.release(web);}
        deliver();
    }
    private void deliver(){
        if(closed||callback==null||(pendingResult==null&&pendingFailure==null))return;
        Repository.Result<Document> result=callback;Document document=pendingResult;ArticleFailure reason=pendingFailure;
        callback=null;pendingResult=null;pendingFailure=null;delivering=true;
        try{if(!session.current()||!topicCurrent())result.failure(ArticleFailure.session());else if(document!=null)result.success(document);else result.failure(reason);}
        finally{delivering=false;close();}
    }
    public void close() {
        closed=true;callback=null;pendingResult=null;pendingFailure=null;owner=null;
        if(replacement!=null)replacement.close();
        stopInspecting();
        if(ownsWeb) { ownsWeb=false;SourceSurface.release(web); }
    }
}
