package app.New;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Bundle;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import android.webkit.*;
import java.io.ByteArrayInputStream;
import org.json.JSONArray;
import java.util.*;
import static app.New.Models.*;

public final class MainActivity extends Activity {
    private int INK=0xff30323a, MUTED=0xff696c76, GREEN=0xff247bc1, BG=0xfffafafa, CARD=0xfff1f2f4;
    private boolean dark,loadingMore=false,morePaused=false,primaryPending=false,wasStopped=false;
    private ArticlePreloader preloader;
    private ReaderPrefetch readerPrefetch;
    private TopicPreparation topicAhead;
    private int topicMediaReady=TopicBundle.PAGE;
    private boolean topicMoreRequested,topicAppending;
    private final ReadingEngagement engagement=new ReadingEngagement();
    private app.New.discovery.HotCandidate discoveryCandidate;
    private Item previousTopicPost;
    private boolean readingResumed;
    private String readPresentedPage="";
    private boolean retriedReader;
    private long readerStartedAt;
    private long readerCacheEpoch;
    private ReadingHistory readingHistory;
    private boolean forceSourceRead;
    private boolean videoFallbackRequested;
    private VideoPreview videoPreview;
    private volatile ReaderVideoRequests inlineVideoRequests;
    private java.util.function.BiFunction<String,VideoAttachment,ReaderVideoRequests> videoRequestFactory=ReaderVideoRequests::new;
    private android.app.Dialog inlineFullscreen;
    private WebChromeClient.CustomViewCallback inlineFullscreenCallback;
    private Runnable inlineVideoMonitor,inlineFullscreenBack;
    private Set<String> returningAnswers;
    private final android.os.Handler preloadHandler=new android.os.Handler(android.os.Looper.getMainLooper());
    private AnswerStream answers;
    private DiscussionStream discussions;
    private TiebaReplies tiebaReplies;
    private boolean discussionInterrupted;
    private final Map<WebView,Integer> readerScripts=new IdentityHashMap<>();
    private final Set<String> expanded=new HashSet<>();
    private int pendingAnchor=-1,openPosition=-1;
    private long suppressAutoUntil=0;
    private WebView continuationGestureWeb;
    private int continuationGestureY,continuationGestureRevision;
    private float continuationTouchY;
    private Runnable deferredContinuation;
    private volatile String readerHtml="",readerPageUrl="";
    private int readerRevision=0;
    private String streamAnchor="";
    private long topicDomRevision;
    private String pendingTopicPost="";
    private int streamAnchorOffset=0;
    private ReadingViewport sampledViewport,pendingViewport;
    private String sampledViewportPage="";
    private int sampledViewportY,pendingViewportFallback;
    private boolean viewportRestoreRunning;
    private final Runnable sampleViewport=this::captureViewport;
    private static final class ReadingMark {Set<String> expanded;int position;org.json.JSONObject viewport;}
    private org.json.JSONObject historicalViewport;
    private static final android.util.LruCache<String,ReadingMark> marks=new android.util.LruCache<>(40);
    private static final ReaderImages images=ReaderImages.shared;
    private Repository repo;
    private PendingArticle pendingArticle;
    private ReaderImageOwner imageOwner;
    private LinearLayout root, content;
    private FrameLayout readerSurface;
    private View readerLoadingSurface;
    private ReaderToolbar readerToolbar;
    private ScrollView scroll;
    private int generation=0, font=ReaderStyle.DEFAULT_BODY_SIZE;
    private boolean openMeasured;
    private long readerCreatedAt,bodyReadyAt,htmlReadyAt,commitAt,reloadStartedAt;
    private String openBodyOrigin="source";
    private Item current;
    private Document reading;
    private final Deque<Item> history=new ArrayDeque<>();
    private WebView readerWeb;
    private TextView readerStatus;
    private ImagePreview imagePreview;
    private android.app.Dialog readerActions;
    private DynamicReader dynamic;
    private static final class ReadingState {
        boolean retriedReader;long readerStartedAt,readerCacheEpoch;
        Item current; Document document; List<Item> history; int position; Set<String> expanded;ReadingViewport viewport;org.json.JSONObject historicalViewport;PendingArticle pending;DynamicReader pendingDynamic;ArticlePreloader promoted;ReaderImageOwner images;boolean primaryPending;int openingPosition=-1;
    }
    @Override public void onCreate(Bundle state) {
        readerCreatedAt=android.os.SystemClock.elapsedRealtime();
        Theme.apply(this);super.onCreate(state);images.attach(this); repo=new Repository(this);readingHistory=new ReadingHistory(this);dark=Theme.dark(this);
        try{String candidate=getIntent().getStringExtra("discovery_candidate");if(candidate!=null)discoveryCandidate=app.New.discovery.HotCandidate.fromJson(new org.json.JSONObject(candidate));}catch(Exception ignored){}
        BackNavigation.install(this,this::systemBack);
        if(dark){INK=0xffcdcfd5;MUTED=0xff9b9da7;GREEN=0xff77b8eb;BG=0xff121316;CARD=0xff1b1d22;}
        BG=Theme.background(this);INK=Theme.ink(this);GREEN=Theme.accent(this);
        preloader=new ArticlePreloader(this,()->{},null,3,()->{},true);
        readerPrefetch=new ReaderPrefetch(this,ReaderPrefetchPlan.decode(getIntent().getStringExtra("reader_prefetch_plan")),()->preloader,
            ()->readingResumed&&!loadingMore&&reading!=null&&reading.topic==null&&reading.hasContent()&&!reading.loginRequired&&!reading.sourceUnavailable&&inlineVideoRequests==null&&videoPreview==null&&!continuationDue());
        readerPrefetch.observeTopic(this::topicPrepared);
        topicAhead=new TopicPreparation(this,()->{},this::topicWindowPrepared);
        font=getPreferences(0).getInt("font",ReaderStyle.DEFAULT_BODY_SIZE);
        if(state==null){
            try{String payload=getIntent().getStringExtra("discovery_item");if(payload!=null){Item item=Item.from(new org.json.JSONObject(payload));if(UrlPolicy.belongs(item.source,item.url))current=item;}}catch(Exception ignored){}
        }
        if(state!=null) {
            try{String fallback=state.getString("previousTopicPost");if(fallback!=null)previousTopicPost=Item.from(new org.json.JSONObject(fallback));}catch(Exception ignored){}
            try {
                history.addAll(Models.fromJson(new JSONArray(state.getString("history","[]"))));
                String item=state.getString("current");
                if(item!=null)current=Item.from(new org.json.JSONObject(item));
            } catch(Exception ignored) {}
        }
        String handoff=getIntent().getStringExtra("article_handoff");getIntent().removeExtra("article_handoff");
        ArticlePreloader adopted=ArticleHandoff.claim(handoff,current,this,()->{});
        if(adopted!=null){preloader.close();preloader=adopted;}
        ReadingState retained=(ReadingState)getLastNonConfigurationInstance();
        if(current!=null)readerPrefetch.opening(current);
        if(retained!=null){
            historicalViewport=retained.historicalViewport;
            readerStartedAt=retained.readerStartedAt;readerCacheEpoch=retained.readerCacheEpoch;retriedReader=retained.retriedReader;
        }
        if(retained!=null&&retained.pending!=null&&!retained.pending.matches(retained.current)){retained.pending.close();retained.pending=null;}
        if(retained!=null&&retained.pendingDynamic!=null&&!retained.pendingDynamic.matches(retained.current)){retained.pendingDynamic.close();retained.pendingDynamic=null;}
        if(retained!=null&&retained.promoted!=null&&!retained.promoted.canRetainForeground(retained.current)){retained.promoted.close();retained.promoted=null;}
        if(retained!=null&&retained.images!=null){if(retained.document!=null&&retainedReadingCurrent(retained)&&retained.images.matches(retained.current))imageOwner=retained.images;else retained.images.close();retained.images=null;}
        if(retained!=null&&retained.current!=null&&retained.document!=null&&retainedReadingCurrent(retained)) {
            if(retained.expanded!=null)expanded.addAll(retained.expanded);
            current=retained.current;history.clear();history.addAll(retained.history);
            pendingViewport=retained.viewport;pendingViewportFallback=retained.position;
            frame();scroller();render(retained.document);
            if(pendingViewport==null)restorePosition(retained.position);
        } else if(retained!=null&&retained.pending!=null&&retained.current!=null){
            current=retained.current;history.clear();history.addAll(retained.history);
            expanded.addAll(retained.expanded);primaryPending=retained.primaryPending;openPosition=retained.openingPosition;videoFallbackRequested=true;
            showLoading();
            pendingArticle=retained.pending;bindPendingArticle(pendingArticle,current,generation);
        } else if(retained!=null&&retained.pendingDynamic!=null&&retained.current!=null){
            current=retained.current;history.clear();history.addAll(retained.history);
            expanded.addAll(retained.expanded);primaryPending=retained.primaryPending;openPosition=retained.openingPosition;videoFallbackRequested=true;
            showLoading();
            dynamic=retained.pendingDynamic;dynamic.attach(this,dynamicResult(current,generation));
        } else if(retained!=null&&retained.promoted!=null&&retained.current!=null){
            current=retained.current;history.clear();history.addAll(retained.history);
            expanded.addAll(retained.expanded);primaryPending=retained.primaryPending;openPosition=retained.openingPosition;
            showLoading();
            preloader.close();preloader=retained.promoted;preloader.resumeForeground(this,current,promotedResult(current,generation),()->{});
        } else if(current!=null) open(current,false);
        else finish();
    }
    private void restorePosition(int position) {
        suppressAutoUntil=System.currentTimeMillis()+1000;
        if(readerWeb!=null){WebView target=readerWeb;target.postDelayed(()->{if(readerWeb==target)restoreWebPosition(target,position);},400);}
        else if(scroll!=null)scroll.post(()->scroll.scrollTo(0,position));
    }
    private boolean retainedReadingCurrent(ReadingState state){
        Document doc=state.document;
        return ArticleSession.contentCurrent(doc)&&doc.cachedSession!=null&&doc.cachedSession.equals(ArticleDiskCache.session(doc.url))
            &&new ArticleDiskCache(this).namespace().equals(doc.cachedNamespace)&&usableBody(state.current,doc);
    }
    private void restoreWebPosition(WebView web,int position){
        web.scrollTo(0,ReadingPosition.clamp(position,web.getContentHeight(),web.getScale(),web.getHeight()));
    }
    @Override public Object onRetainNonConfigurationInstance() {
        ReadingState state=new ReadingState();state.current=current;state.document=reading;
        state.historicalViewport=historicalViewport;
        state.readerStartedAt=readerStartedAt;state.readerCacheEpoch=readerCacheEpoch;state.retriedReader=retriedReader;
        state.expanded=new HashSet<>(expanded);state.history=new ArrayList<>(history);state.position=readerWeb!=null?readerWeb.getScrollY():openPosition>=0?openPosition:scroll==null?0:scroll.getScrollY();state.primaryPending=primaryPending;state.openingPosition=openPosition;
        if(pendingArticle!=null){pendingArticle.detach();state.pending=pendingArticle;pendingArticle=null;}
        if(reading==null&&dynamic!=null){dynamic.detach();state.pendingDynamic=dynamic;dynamic=null;}
        if(reading==null&&preloader!=null&&preloader.canRetainForeground(current)){preloader.detachForeground();state.promoted=preloader;preloader=null;}
        if(reading!=null&&imageOwner!=null){state.images=imageOwner;imageOwner=null;}
        if(state.position>dp(2)&&sampledViewport!=null&&sampledViewportPage.equals(readerPageUrl)&&Math.abs(state.position-sampledViewportY)<=dp(2))state.viewport=sampledViewport;
        return state;
    }
    private int dp(float n) { return (int)(n*getResources().getDisplayMetrics().density+0.5f); }
    private TextView text(String value,int size,int color) {
        TextView v=new ActionTextView(this); v.setText(value); v.setTextSize(size); v.setTextColor(color); v.setIncludeFontPadding(false); return v;
    }
    private GradientDrawable shape(int color,int radius) { GradientDrawable d=new GradientDrawable(); d.setColor(color); d.setCornerRadius(dp(radius)); return d; }
    private LinearLayout column() { LinearLayout l=new LinearLayout(this); l.setOrientation(LinearLayout.VERTICAL); return l; }
    private void space(LinearLayout parent,int height) { parent.addView(new View(this),new LinearLayout.LayoutParams(1,dp(height))); }
    private TextView button(String label,Runnable action) {
        TextView t=text(label,14,GREEN); t.setGravity(Gravity.CENTER); t.setPadding(dp(10),dp(10),dp(10),dp(10)); t.setMinHeight(dp(48)); t.setBackground(shape(CARD,6)); t.setOnClickListener(v->action.run()); t.setContentDescription(label); t.setFocusable(true); return t;
    }
    private ImageButton icon(int resource,String description,Runnable action) {
        ImageButton v=new ImageButton(this);v.setImageResource(resource);v.setColorFilter(MUTED);
        android.util.TypedValue ripple=new android.util.TypedValue();getTheme().resolveAttribute(android.R.attr.selectableItemBackgroundBorderless,ripple,true);
        v.setBackgroundResource(ripple.resourceId);v.setPadding(dp(12),dp(12),dp(12),dp(12));
        v.setContentDescription(description);v.setOnClickListener(w->action.run());return v;
    }
    private void options() {
        if(current==null||readerActions!=null&&readerActions.isShowing())return;
        ReaderActions menu=new ReaderActions(this)
            .add("重新读取",()->{forceSourceRead=true;open(current,false);})
            .add("来源 / 登录",()->login(current));
        if(reading!=null&&ReaderHtml.sections(reading).size()>1)menu.add("回答 / 楼层目录",this::sectionMenu);
        if(reading!=null&&reading.topic!=null){menu.add("话题内容目录",this::topicMenu);menu.add("话题来源页",()->login(current,true));}
        readerActions=menu.show();
    }
    private void topicMenu(){
        if(reading==null||reading.topic==null)return;
        ReaderActions choices=new ReaderActions(this);String selected=reading.sourceUrl();
        int shown=0;for(int n=0;n<reading.topic.choices.size();n++){int index=n;Item post=reading.topic.choices.get(n);if(post.video)continue;if(shown++>=TopicReaderHtml.visible(expanded))break;choices.add(post.title,()->topicSelect(index));}
        readerActions=choices.show();
    }
    private void dismissReaderActions(){if(readerActions!=null){readerActions.dismiss();readerActions=null;}}
    static String originalLink(Item item,Document document){
        if(item==null)return "";
        String selected=document!=null&&document.url.equals(item.url)?document.sourceUrl():item.selectedTopicPost;
        if(UrlPolicy.https(selected)&&UrlPolicy.belongs(item.source,selected))return selected;
        return UrlPolicy.https(item.url)&&UrlPolicy.belongs(item.source,item.url)?item.url:"";
    }
    private void shareOriginal(){
        String link=originalLink(current,reading);if(link.isEmpty())return;
        Intent send=new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,link);
        try{startActivity(Intent.createChooser(send,"分享原文链接"));}
        catch(android.content.ActivityNotFoundException unavailable){Toast.makeText(this,"暂无可用的分享应用",Toast.LENGTH_SHORT).show();}
    }
    private void frame() {
        dismissReaderActions();closeVideo();
        if(imageOwner!=null&&!imageOwner.matches(current)){imageOwner.close();imageOwner=null;}
        cancelPendingArticle();
        repo.cancelPending();streamAnchor="";
        if(readerWeb!=null) { SourceSurface.release(readerWeb);readerWeb=null; }
        if(dynamic!=null) { dynamic.close(); dynamic=null; }
        readerLoadingSurface=null;readerStatus=null;root=column(); root.setBackgroundColor(BG); root.setFitsSystemWindows(true);root.setClipToPadding(false);
        root.setPadding(dp(18),0,dp(18),0); setContentView(root);
        if(preloader!=null)preloader.reattach();
        root.setOnApplyWindowInsetsListener((v,insets)-> { root.setPadding(dp(18)+insets.getSystemWindowInsetLeft(),insets.getSystemWindowInsetTop(),dp(18)+insets.getSystemWindowInsetRight(),insets.getSystemWindowInsetBottom()); return insets; });
        readerSurface=new FrameLayout(this);root.addView(readerSurface,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout bar=new LinearLayout(this);bar.setBackgroundColor(BG);bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.addView(new android.widget.Space(this),new LinearLayout.LayoutParams(0,1,1));
        ImageButton share=icon(R.drawable.ic_share_outline,"分享原文链接",this::shareOriginal);share.setScaleType(ImageView.ScaleType.FIT_CENTER);share.setPadding(dp(17),dp(17),dp(17),dp(17));
        bar.addView(share,new LinearLayout.LayoutParams(dp(48),dp(48)));
        ImageButton more=icon(R.drawable.ic_more_horiz,"更多选项",this::options);
        bar.addView(more,new LinearLayout.LayoutParams(dp(48),dp(48)));
        readerSurface.addView(bar,new FrameLayout.LayoutParams(-1,dp(48),Gravity.TOP));readerToolbar=new ReaderToolbar(bar);
        root.setFocusableInTouchMode(true);root.requestFocus();
    }
    private void scroller() {
        scroll=new ScrollView(this); scroll.setFillViewport(true); scroll.setClipToPadding(false); scroll.setVerticalScrollBarEnabled(false);
        content=column(); content.setPadding(0,dp(48),0,dp(26)); scroll.addView(content); readerSurface.addView(scroll,0,new FrameLayout.LayoutParams(-1,-1));
        scroll.setOnScrollChangeListener((v,x,y,ox,oy)->readerToolbar.scroll(y,oy));
    }
    private void status(String title,String message) {
        String state=title+"\n"+message;
        if(state.equals(content.getTag()))return;
        content.setTag(state);
        ReaderLoadStatus.draw(content,current,title,message,INK,MUTED,GREEN);
        if(title.startsWith("正在")){
            int request=generation;
            LinearLayout pane=content;
            preloadHandler.postDelayed(()->{
                if(request!=generation||reading!=null||content!=pane||!state.equals(pane.getTag())||isFinishing()||isDestroyed())return;
                pane.addView(button("打开原文",()->login(current)));
            },ReaderLoadStatus.remaining(readerStartedAt,android.os.SystemClock.elapsedRealtime()));
        }else if(reading==null&&previousTopicPost!=null){
            Item fallback=previousTopicPost;
            content.addView(button("返回原帖",()->{previousTopicPost=null;open(fallback,false);}));
        }
    }
    private void showLoading(){
        frame();scroller();status("正在整理内容…","");
    }
    private void showSummary(Item item,String intro){
        String summary=ArticleText.summary(item.title,intro);
        if(summary.isEmpty())summary=ReaderLoadStatus.summary(item);
        if(summary.isEmpty())return;
        content.addView(text("来源摘要",12,MUTED));
        content.addView(text(summary,14,INK));
        space(content,14);
    }
    private void sourceIssue(Item item,String reason){
        status(item.title,reason);
        boolean baidu=item.source==Source.BAIDU;
        String label=baidu?(reason.contains("验证")?"去百度资讯验证":"打开百度资讯"):"打开财联社原文";
        content.addView(button(label,()->{if(baidu)login(item,BaiduNews.search(item));else login(item);}));
        content.addView(button("重试",()->{forceSourceRead=true;open(item,false);}));
    }
    private void showFailure(Item item,ArticleFailure error,boolean web){
        if(!error.topicPosts.isEmpty()&&TiebaTopic.isTopic(item.url)){
            status(item.title,"当前帖子访问受限，可以选择其他帖子或打开话题来源页。");
            showSummary(item,error.topicIntro);
            content.addView(button("打开话题来源页",()->login(item,true)));
            content.addView(button("重试当前帖子",()->open(item,false)));
            for(Item post:error.topicPosts){
                if(post.video||!post.url.equals(TiebaTopic.postUrl(item.url,post.url)))continue;
                content.addView(button(post.title,()->open(post,true)));
                String preview=ReaderLoadStatus.summary(post);
                if(!preview.isEmpty())content.addView(text(preview,14,MUTED));
            }
            return;
        }
        if(web)ArticleAccess.failure(item,error);
        boolean offline=error.kind==ArticleFailure.Kind.OFFLINE;
        Document cached=offline||error.kind==ArticleFailure.Kind.TRANSIENT?repo.cachedArticle(item):null;
        boolean available=cached!=null&&cached.hasContent()&&usableBody(item,cached);
        if(!available&&!offline&&(item.source==Source.BAIDU&&BaiduNews.topic(item.url)||item.source==Source.CLS)){
            sourceIssue(item,ReaderLoadStatus.reason(error));return;
        }
        if(offline)status("当前没有网络",available?"可先阅读上次保存的正文。":"此篇正文尚未缓存在本机。连接网络后可重试。");
        else status(web?"需要来源页面协助":"暂时没读到正文",ReaderLoadStatus.reason(error));
        // Passing through open again rechecks the current account, namespace and freshness.
        if(available)content.addView(button("继续阅读缓存",()->open(item,false)));
        if(!offline||!available)content.addView(button("重试",()->{forceSourceRead=available;open(item,false);}));
        if(!offline)content.addView(button(web?"登录 / 加载后读取":"来源 / 登录",()->login(item)));
    }
    private void open(Item item,boolean push) {
        long openedAt=android.os.SystemClock.elapsedRealtime();
        String publisher=forceSourceRead?BaiduNews.publisherUrl(item,reading):"";
        if(topicAhead!=null)topicAhead.pause();topicMediaReady=TopicBundle.PAGE;topicMoreRequested=false;topicAppending=false;
        if(!item.selectedTopicPost.equals(pendingTopicPost))pendingTopicPost="";
        boolean changedTopicPost=current!=null&&current.url.equals(item.url)&&!item.selectedTopicPost.isEmpty()&&(reading!=null?!item.selectedTopicPost.equals(reading.sourceUrl()):!item.selectedTopicPost.equals(current.selectedTopicPost));
        if(current==null||!current.url.equals(item.url)||previousTopicPost!=null&&!previousTopicPost.url.equals(item.url))previousTopicPost=null;
        else if(changedTopicPost&&reading!=null&&reading.topic!=null){Document previous=reading;for(Item choice:previous.topic.choices)if(choice.url.equals(previous.sourceUrl())){previousTopicPost=TiebaTopic.select(current,previous.topic,choice);break;}}
        if(current==null||!current.url.equals(item.url))returningAnswers=null;
        if(imageOwner!=null){imageOwner.close();imageOwner=null;}
        recordConsumed();engagement.reset(android.os.SystemClock.elapsedRealtime());rememberReading();openPosition=-1;pendingAnchor=-1;
        sampledViewport=null;pendingViewport=null;historicalViewport=null;sampledViewportPage="";viewportRestoreRunning=false;preloadHandler.removeCallbacks(sampleViewport);
        closeAnswers();expanded.clear();
        if(!UrlPolicy.belongs(item.source,item.url)) { toast("来源地址不受支持"); return; }

        if(push&&current!=null) history.push(current);
        readerPrefetch.opening(item);current=item; reading=null;openBodyOrigin="source";videoFallbackRequested=false; generation++; final int request=generation;
        retriedReader=false;readerStartedAt=android.os.SystemClock.elapsedRealtime();readerCacheEpoch=Repository.articleCacheEpoch();
        boolean bypassCache=forceSourceRead;forceSourceRead=false;
        reloadStartedAt=bypassCache?openedAt:0;
        if(bypassCache)openMeasured=false;
        String preparedToken=getIntent().getStringExtra("prepared_topic");getIntent().removeExtra("prepared_topic");
        Document prepared=bypassCache?null:PreparedTopicHandoff.take(preparedToken,item,this);
        if(prepared!=null){openBodyOrigin="prepared_topic";primaryPending=true;preloader.finishWindow();renderCached(openingBody(item,prepared));return;}
        ReadingMark mark=changedTopicPost?null:marks.get(item.url);if(mark!=null){expanded.addAll(mark.expanded);openPosition=mark.position;}
        ReadingHistory.Snapshot saved=readingHistory.load(item.url,!bypassCache);
        Document resumed=null;
        org.json.JSONObject stored=saved==null?null:saved.state;
        if(stored!=null&&!item.selectedTopicPost.isEmpty()&&!item.selectedTopicPost.equals(stored.optString("bodySource"))){stored=null;mark=null;expanded.clear();openPosition=-1;}
        if(stored!=null){
            try{
                if(mark==null){mark=new ReadingMark();mark.expanded=new HashSet<>();JSONArray values=stored.getJSONArray("expanded");for(int n=0;n<values.length();n++)mark.expanded.add(values.getString(n));mark.position=stored.optInt("position");mark.viewport=stored.optJSONObject("viewport");expanded.addAll(mark.expanded);openPosition=mark.position;}
                if(saved.body!=null){Document snapshot=saved.body;if(UrlPolicy.sameThread(item.source,item.url,snapshot.url)||item.url.equals(snapshot.url))resumed=snapshot;}
            }catch(Exception ignored){}
        }
        historicalViewport=mark==null?null:mark.viewport;
        // A refresh can reorder or replace the entire first screen of answers.
        // Restore deeper positions, but do not leave the top as a list of previews.
        primaryPending=mark==null||mark.position<=dp(2);
        Document cached=bypassCache?null:ArticleVersion.preferredCached(resumed,repo.cachedArticle(item),doc->usableBody(item,doc));
        if(cached!=null&&cached.topic!=null)preloader.finishWindow();
        else if(bypassCache||cached!=null||repo.hiddenVideo(item))preloader.pause();
        boolean promoted=!bypassCache&&cached==null&&!repo.hiddenVideo(item)&&preloader.promote(item,promotedResult(item,request));
        if(cached!=null){
            openBodyOrigin=cached==resumed?"history":"memory";
            Document start=openingBody(item,cached);
            if(cached==resumed)render(start);else renderCached(start);
            return;
        }
        showLoading();
        if(promoted)return;
        if(bypassCache)loadArticleAfterCache(item,request,publisher);
        else repo.restoreArticle(item,storedDoc->{if(request!=generation)return;if(storedDoc!=null&&usableBody(item,storedDoc)){openBodyOrigin="disk";renderCached(openingBody(item,storedDoc));}else loadArticleAfterCache(item,request);});
    }
    private Document openingBody(Item item,Document cached){
        // A child may have finished preloading last. At the top of the topic, that
        // must not leave the first post folded. Preserve an actual reading position.
        if(openPosition>dp(2))return cached;
        Document start=initialCachedBody(item,cached);
        if(start.topic!=null&&item.selectedTopicPost.isEmpty())expanded.remove(TopicReaderHtml.collapsedKey(start));
        return start;
    }
    static Document initialCachedBody(Item item,Document cached){
        return item.selectedTopicPost.isEmpty()&&TopicPreparation.supports(item)&&cached.topic!=null
                ?TopicBundle.firstPost(cached):cached;
    }
    private boolean usableBody(Item item,Document doc){return doc.canPresent()&&!doc.sourceUnavailable&&!ArticleText.incomplete(doc)&&ArticleVersion.selected(item,doc)&&ArticleSession.contentCurrent(doc)&&(discoveryCandidate==null||ArticleVersion.readableCached(item,doc,System.currentTimeMillis(),repo.offline()));}
    private boolean retryReader(ArticleFailure failure,long waited){
        if(!readingResumed||isFinishing()||isDestroyed()||readerCacheEpoch!=Repository.articleCacheEpoch()
                ||!failure.retryForeground(waited,System.currentTimeMillis(),retriedReader))return false;
        retriedReader=true;
        return true;
    }
    private Repository.Result<Document> promotedResult(Item item,int request){return new Repository.Result<Document>(){
        public void success(Document doc){if(request==generation){openBodyOrigin="in_flight";renderSource(item,doc,!doc.filteredVideo&&(doc.hasContent()||doc.unsupportedVideo||doc.filteredVideos>0)?preloader.takeSource():null,false);}}
        public void failure(String why){if(request==generation)showFailure(item,ArticleFailure.unknown(why),false);}
        public void failure(ArticleFailure failure){
            if(request!=generation)return;
            // Give a nearly expired prefetch a fresh attempt when it fails soon
            // after a tap. A slow foreground failure already used that opportunity.
            if(retryReader(failure,preloader.foregroundWaitMillis()))loadArticleAfterCache(item,request);
            else showFailure(item,failure,false);
        }
    };}
    private void loadArticleAfterCache(Item item,int request){loadArticleAfterCache(item,request,"");}
    private void loadArticleAfterCache(Item item,int request,String publisher){
        openBodyOrigin="source";
        if(repo.offline()){showFailure(item,new ArticleFailure(ArticleFailure.Kind.OFFLINE,""),false);return;}
        videoFallbackRequested=true;
        if(SourceSession.webOnly(this,item)){dynamic(item,request);return;}
        cancelPendingArticle();PendingArticle pending=new PendingArticle(this,item);pendingArticle=pending;bindPendingArticle(pending,item,request);pending.start(publisher);
    }
    private void bindPendingArticle(PendingArticle pending,Item item,int request){
        pending.attach(new Repository.Result<Document>(){
            public void success(Document doc){
                if(pendingArticle!=pending||request!=generation)return;pendingArticle=null;
                if(doc.title.trim().isEmpty())doc.title=item.title;
                if(SourceSession.nativeDocumentReady(item.source,doc))renderCached(doc);
                else{dynamic(item,request);dynamic.confirmNativePage(doc);}
            }
            public void failure(String reason){if(pendingArticle!=pending||request!=generation)return;pendingArticle=null;dynamic(item,request);}
            public void failure(ArticleFailure failure){
                if(pendingArticle!=pending||request!=generation)return;pendingArticle=null;
                if(failure.mayFallbackFromNative(item.source))dynamic(item,request);
                else showFailure(item,failure,false);
            }
        });
    }
    private void cancelPendingArticle(){if(pendingArticle!=null){pendingArticle.close();pendingArticle=null;}}
    private void dynamic(Item item,int request) {
        dynamic=new DynamicReader(this,item,dynamicResult(item,request),true);
    }
    private Repository.Result<Document> dynamicResult(Item item,int request){
        return new Repository.Result<Document>() {
            public void success(Document doc) {
                if(request!=generation)return;
                WebView source=!doc.filteredVideo&&(doc.hasContent()||doc.unsupportedVideo||doc.filteredVideos>0)&&dynamic!=null?dynamic.takeSource():null;
                renderSource(item,doc,source);
            }
            public void failure(ArticleFailure failure){
                if(request!=generation)return;
                if(retryReader(failure,android.os.SystemClock.elapsedRealtime()-readerStartedAt)){
                    android.util.Log.d("NewReaderOpen","foreground retry source="+item.source.name()+" kind="+failure.kind);
                    closeDynamic();
                    loadArticleAfterCache(item,request);
                    return;
                }
                closeDynamic();
                showFailure(item,failure,true);
            }
            public void failure(String reason){failure(ArticleFailure.unknown(reason));}
            private void closeDynamic(){if(dynamic!=null){dynamic.close();dynamic=null;}}
        };
    }
    private void renderSource(Item item,Document doc,WebView source){renderSource(item,doc,source,true);}
    private void renderSource(Item item,Document doc,WebView source,boolean updateCache){
        try {
            // Promoted prefetches are already saved; fresh dynamic acquisitions still need saving.
            // Rendering replaces the native root; attach the continuation afterward.
            render(doc,updateCache);
            if(source!=null&&reading==doc){if(TiebaReplies.supports(item.source,doc))tiebaReplies=new TiebaReplies(this,item,source);else answers=new AnswerStream(this,item,source);source=null;}
        }finally{if(source!=null)SourceSurface.release(source);}
    }
    private void render(Document doc) {
        render(doc,true);
    }
    /** Repository has already checked this memory/disk hit and installed it in memory. */
    private void renderCached(Document doc){render(doc,false);}
    private void render(Document snapshot,boolean updateCache) {
        Document doc=current.source==Source.WEIBO&&openPosition<=dp(2)
                ?WeiboPost.lead(current,snapshot):snapshot;
        if(doc.hasContent()&&!doc.sourceUnavailable&&!doc.loginRequired)ArticleAccess.recovered(doc.url);
        if(current.source==Source.CLS){
            if("source".equals(openBodyOrigin)||ArticleAccess.clsVerification(doc))ArticleAccess.observeCls(current,doc);
            if(ArticleAccess.clsVerification(doc)){sourceIssue(current,doc.notice);return;}
        }
        if(current.source==Source.BAIDU&&doc.sourceUnavailable&&BaiduNews.topic(current.url)){
            sourceIssue(current,doc.notice);return;
        }
        bodyReadyAt=android.os.SystemClock.elapsedRealtime();
        if(historicalViewport!=null){ReadingViewport restored=SavedReadingViewport.restore(doc,historicalViewport);historicalViewport=null;if(restored!=null&&openPosition>dp(2)){pendingViewport=restored;pendingViewportFallback=openPosition;openPosition=-1;}}
        if(BodyVideoEvidence.classify(current.source,doc)){
            repo.rememberVideo(current);
            if(discoveryCandidate!=null&&history.isEmpty()&&getIntent().getBooleanExtra("direct_reader",false)){
                ReadingLanguageRecorder.record(this,getIntent().getStringExtra("test_database"),discoveryCandidate,doc);
                android.util.Log.i("NewReaderOpen","filtered_video source="+current.source.name());
                toast("已跳过纯视频");finish();return;
            }
        }
        if(doc.filteredVideo){
            if(!videoFallbackRequested&&!repo.offline()){loadArticleAfterCache(current,generation);return;}
            Document fallback=AnswerStream.copy(doc);fallback.filteredVideo=false;fallback.videoTopic=true;fallback.unsupportedVideo=true;
            fallback.notice="这是视频主题，默认推荐会过滤。当前未取得可整理的说明或封面，可在来源页查看。";render(fallback);return;
        }
        if(primaryPending){ReaderHtml.expandPrimary(doc,expanded);primaryPending=false;}
        morePaused=!doc.moreStatus.isEmpty()&&!doc.moreStatus.equals("loaded");
        if(returningAnswers!=null&&doc.hasContent()){
            Set<String> previous=returningAnswers;returningAnswers=null;
            long added=AnswerStream.answerIds(doc).stream().filter(id->!previous.contains(id)).count();
            toast(current.source==Source.ZHIHU?(added>0?"已重新读取，新增 "+added+" 条回答":"已重新读取，暂无新增回答"):"已重新读取来源内容");
        }
        repo.pinReadTopic(doc);
        if(updateCache)repo.cacheArticle(doc);
        if(doc.topic==null)readerPrefetch.topic(current,doc);
        repo.reconcileVideo(current,doc);
        ReadingLanguageRecorder.record(this,getIntent().getStringExtra("test_database"),discoveryCandidate,doc);
        // A question's video description is not an answer. Keep the answer reader and
        // continuation entry even when its first snapshot contains no textual blocks.
        if(doc.hasContent()||doc.unsupportedVideo||(doc.filteredVideos>0&&AnswerStream.sameQuestion(current,doc.url))) {
            if(imageOwner==null||!imageOwner.matches(current,doc)){if(imageOwner!=null)imageOwner.close();imageOwner=new ReaderImageOwner(this,current,images,doc);}
            final ReaderImageOwner imageRequests=imageOwner;
            // Keep the existing loading surface until Chromium has drawn the body.
            // Removing it when the data arrives exposes an empty compositor frame.
            View loading=reading==null&&scroll!=null&&scroll.getParent()==readerSurface?scroll:null;
            if(loading!=null)((android.view.ViewGroup)loading.getParent()).removeView(loading);
            frame();readerLoadingSurface=loading; reading=doc;prepareTopicAhead();
            if(doc.topic!=null&&doc.sourceUrl().equals(pendingTopicPost)){
                for(int n=0;n<doc.topic.choices.size();n++)if(doc.topic.choices.get(n).url.equals(pendingTopicPost)){streamAnchor="reading-topic-"+n;streamAnchorOffset=0;break;}
                pendingTopicPost="";openPosition=-1;
            }
            readerStatus=text("",12,MUTED);readerStatus.setPadding(0,0,0,dp(8));readerStatus.setVisibility(View.GONE);readerStatus.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);root.addView(readerStatus);
            readerWeb=ReaderStartup.take(this);readerWeb.setScrollBarStyle(View.SCROLLBARS_INSIDE_OVERLAY); Theme.configureWeb(readerWeb,false);
            if(loading!=null)readerWeb.setAlpha(0f);
            // Chromium disables native image lazy loading when scripting is off.
            // This surface loads only our escaped document; its CSP forbids all page scripts.
            readerWeb.getSettings().setJavaScriptEnabled(true);
            // Blink snapshots this policy when the document is created. Media sources
            // are still attached only by our explicit native play action; source HTML
            // cannot supply scripts, autoplay attributes, or media URLs to this page.
            readerWeb.getSettings().setMediaPlaybackRequiresUserGesture(false);
            // Older WebView compositors can leave black tiles over text after zoom/repaint.
            if(android.os.Build.VERSION.SDK_INT<=27)readerWeb.setLayerType(View.LAYER_TYPE_SOFTWARE,null);
            readerWeb.getSettings().setCacheMode(WebSettings.LOAD_NO_CACHE);
            readerWeb.getSettings().setAllowFileAccess(false); readerWeb.getSettings().setAllowContentAccess(false); readerWeb.getSettings().setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
            readerWeb.setWebChromeClient(new WebChromeClient(){
                @Override public void onShowCustomView(View view,CustomViewCallback callback){
                    if(inlineVideoRequests==null||inlineFullscreen!=null){callback.onCustomViewHidden();return;}
                    inlineFullscreenCallback=callback;
                    inlineFullscreen=new android.app.Dialog(MainActivity.this,android.R.style.Theme_Black_NoTitleBar_Fullscreen){@Override public void onBackPressed(){hideInlineFullscreen();}};
                    inlineFullscreen.setContentView(view);inlineFullscreen.setOnDismissListener(ignored->hideInlineFullscreen());inlineFullscreen.show();inlineFullscreen.getWindow().setLayout(-1,-1);
                    if(android.os.Build.VERSION.SDK_INT>=33)inlineFullscreenBack=FullscreenBack.register(inlineFullscreen,MainActivity.this::hideInlineFullscreen);
                }
                @Override public void onHideCustomView(){hideInlineFullscreen();}
            });
            readerWeb.setWebViewClient(new WebViewClient(){
                @Override public boolean shouldOverrideUrlLoading(WebView view,WebResourceRequest req) {
                    // Embedded navigation and callbacks from replaced reader views cannot run app actions.
                    if(view!=readerWeb||!req.isForMainFrame())return true;
                    String dest=req.getUrl().toString();
                    if(dest.startsWith(ReaderHtml.ACTION+"toggle?index=")){
                        try {toggleSection(Integer.parseInt(android.net.Uri.parse(dest).getQueryParameter("index")));}catch(Exception ignored){}
                    } else if(dest.startsWith(ReaderHtml.ACTION+"topic?index=")){
                        try{topicPost(Integer.parseInt(android.net.Uri.parse(dest).getQueryParameter("index")));}catch(Exception ignored){}
                    } else if(dest.equals(ReaderHtml.ACTION+"topic-next")){
                        topicMoreRequested=true;appendTopicBatch();
                    } else if(dest.startsWith(ReaderHtml.ACTION+"topic-comments?index=")){
                        try{int index=Integer.parseInt(android.net.Uri.parse(dest).getQueryParameter("index"));Document body=TopicBundle.find(reading,reading.topic.choices.get(index).url);if(body!=null)topicToggle(TopicReaderHtml.commentsKey(body),index);}catch(Exception ignored){}
                    } else if(dest.startsWith(ReaderHtml.ACTION+"topic-more?index=")){
                        try{topicMore(Integer.parseInt(android.net.Uri.parse(dest).getQueryParameter("index")));}catch(Exception ignored){}
                    } else if(dest.startsWith(ReaderHtml.ACTION+"jump?index=")){
                        try{jumpTo(Integer.parseInt(android.net.Uri.parse(dest).getQueryParameter("index")));}catch(Exception ignored){}
                    } else if(dest.startsWith(ReaderHtml.ACTION+"post?index=")){
                        try {int n=Integer.parseInt(android.net.Uri.parse(dest).getQueryParameter("index"));List<Section> parts=ReaderHtml.sections(reading);
                            if(n>=0&&n<parts.size()&&WeiboPost.canContinue(current.source,reading.url,parts.get(n)))
                                open(new Item(Source.WEIBO,"微博原帖",parts.get(n).continuationUrl,"来源全文入口"),true);
                        }catch(Exception ignored){}
                    } else if(dest.equals(ReaderHtml.ACTION+"more"))loadMore();
                    else if(dest.equals(ReaderHtml.ACTION+"play"))playVideo();
                    else if(dest.startsWith(ReaderHtml.ACTION+"play?index=")){try{android.net.Uri uri=android.net.Uri.parse(dest);int index=Integer.parseInt(uri.getQueryParameter("index"));String anchor=uri.getQueryParameter("anchor");if(anchor==null)playVideo(index);else playInlineVideo(index,anchor);}catch(RuntimeException ignored){}}
                    else if(dest.equals(ReaderHtml.ACTION+"login"))login(current);
                    else if(dest.equals(readerPageUrl))return false;
                    else if(dest.equals(doc.url)){
                        if(req.hasGesture()&&!req.isRedirect())login(current);
                    }
                    else if(dest.equals(doc.nextUrl)&&UrlPolicy.sameThread(current.source,doc.url,dest))open(new Item(current.source,doc.title,dest,"下一页"),true);
                    else if(reading!=null&&reading.containsImage(dest))zoom(dest,TopicBundle.imageReferer(reading,dest));
                    else if(req.hasGesture()&&!req.isRedirect()&&ReaderLinks.allowed(dest))openContentLink(dest);
                    return true;
                }
                @Override public void onPageCommitVisible(WebView web,String url){
                    if(web!=readerWeb||!url.equals(readerPageUrl))return;int revision=readerRevision;
                    commitAt=android.os.SystemClock.elapsedRealtime();
                    restoreViewport(web,revision);
                    web.postVisualStateCallback(revision,new WebView.VisualStateCallback(){@Override public void onComplete(long id){
                        if(web!=readerWeb||revision!=readerRevision||!url.equals(readerPageUrl))return;
                        revealReader(web);
                        measureOpen(web);
                        settleReaderImages(web,null);scheduleViewportSample();
                        // Text can already be read while an image keeps the page loading.
                        // Image-only documents still wait for normal page completion.
                        if(reading!=null&&ReaderHtml.sections(reading).stream().flatMap(part->part.blocks.stream()).anyMatch(block->block.type.equals("text")&&!block.value.trim().isEmpty()))readerReady(web,url);
                    }});
                }
                @Override public void onPageFinished(WebView web,String url){if(web!=readerWeb||!url.equals(readerPageUrl))return;int paintRevision=readerRevision;web.postVisualStateCallback(paintRevision,new WebView.VisualStateCallback(){@Override public void onComplete(long id){if(web==readerWeb&&paintRevision==readerRevision&&url.equals(readerPageUrl))revealReader(web);}});settleReaderImages(web,null);readerReady(web,url);scheduleViewportSample();int autoRevision=readerRevision;web.postDelayed(()->{if(autoRevision==readerRevision)maybeLoadMore(web,false);},1600);if(pendingViewport!=null){restoreViewport(web,readerRevision);return;}if(!streamAnchor.isEmpty()){int offset=streamAnchorOffset;String anchor=streamAnchor;streamAnchor="";int revision=readerRevision;web.postVisualStateCallback(revision,new WebView.VisualStateCallback(){@Override public void onComplete(long id){restoreReadingAnchor(web,anchor,offset,revision);}});}else if(openPosition>=0){int pos=openPosition;openPosition=-1;restorePosition(pos);}}
                @Override public void onReceivedError(WebView web,WebResourceRequest request,WebResourceError error){if(!request.isForMainFrame())settleReaderImages(web,request.getUrl().toString());}
                @Override public void onReceivedHttpError(WebView web,WebResourceRequest request,WebResourceResponse response){if(!request.isForMainFrame())settleReaderImages(web,request.getUrl().toString());}
                @Override public WebResourceResponse shouldInterceptRequest(WebView view,WebResourceRequest req) {
                    String url=req.getUrl().toString();
                    if(req.isForMainFrame()&&url.split("#",2)[0].equals(readerPageUrl.split("#",2)[0]))return new WebResourceResponse("text/html","UTF-8",200,"OK",java.util.Collections.singletonMap("Cache-Control","no-store"),new ByteArrayInputStream(readerHtml.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
                    ReaderVideoRequests media=inlineVideoRequests;
                    if(!req.isForMainFrame()&&media!=null&&media.owns(url))try{return media.response(url,req.getRequestHeaders());}catch(Exception error){return new WebResourceResponse("text/plain","utf-8",404,"Unavailable",java.util.Collections.emptyMap(),new ByteArrayInputStream(new byte[0]));}
                    Document active=reading;if(active==null||!active.containsImage(url))return new WebResourceResponse("text/plain","utf-8",new ByteArrayInputStream(new byte[0]));
                    try { return imageResponse(imageRequests,url,TopicBundle.imageReferer(active,url)); }
                    catch(Exception e) { return new WebResourceResponse("text/plain","utf-8",404,"Unavailable",java.util.Collections.emptyMap(),new ByteArrayInputStream(new byte[0])); }
                }
            });
            readerSurface.addView(readerWeb,0,new FrameLayout.LayoutParams(-1,-1));
            if(loading!=null)readerSurface.addView(loading,1,new FrameLayout.LayoutParams(-1,-1));
            readerWeb.setOnLongClickListener(v->{WebView.HitTestResult hit=readerWeb.getHitTestResult();String url=hit==null?null:hit.getExtra();if(url==null||!ReaderLinks.allowed(url)||reading.containsImage(url)||url.startsWith(ReaderHtml.ACTION))return false;
                new AlertDialog.Builder(this).setTitle("链接地址").setMessage(url).setNegativeButton("取消",null).setNeutralButton("复制链接",(d,n)->{((android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(android.content.ClipData.newPlainText("链接",url));toast("已复制链接");}).setPositiveButton("打开",(d,n)->openContentLink(url)).show();return true;});
            reloadReader(doc);
            readerWeb.setOnScrollChangeListener((v,x,y,ox,oy)->{
                readerToolbar.scroll(y,oy);
                if(y!=oy)scheduleViewportSample();
                if(y!=oy)readerPrefetch.settled();
                if(y!=oy&&System.currentTimeMillis()>suppressAutoUntil)engagement.scroll(android.os.SystemClock.elapsedRealtime());
                if(y>oy){maybeLoadMore(readerWeb,true);if(topicNearEnd())appendTopicBatch();}});
            return;
        }
        reading=doc; content.removeAllViews(); scroll.scrollTo(0,0);
        TextView title=text(doc.title,26,INK); title.setTypeface(null,Typeface.BOLD); title.setLineSpacing(dp(5),1); content.addView(title); space(content,14);
        if(!doc.byline.isEmpty()){content.addView(text(doc.byline,12,MUTED));space(content,12);}
        if(!doc.notice.trim().isEmpty()) { TextView warning=text(doc.notice,13,dark?0xffe2c995:0xff856234); warning.setPadding(dp(14),dp(12),dp(14),dp(12)); warning.setBackground(shape(dark?0xff342e22:0xfff5eddf,12)); content.addView(warning); space(content,16); }
        if(!doc.hasContent()&&!doc.related.isEmpty()) {
            content.addView(text("选择一篇内容继续阅读",15,MUTED)); space(content,16);
            for(Item item:repo.visibleItems(doc.related)) relatedLink(item);
        }
        if(doc.sourceUnavailable)content.addView(button("重试",()->open(current,false)));
        if(doc.filteredVideos>0&&!doc.hasContent()&&doc.related.isEmpty())content.addView(button("返回图文列表",this::goBack));
        if(doc.sourceUnavailable||doc.filteredVideos==0||doc.hasContent()||!doc.related.isEmpty())content.addView(button("来源页 / 登录后重新读取",()->login(current)));
    }
    private void measureOpen(WebView web){
        boolean reloaded=reloadStartedAt!=0;
        long started=reloaded?reloadStartedAt:getIntent().getLongExtra("reader_open_started",0);
        if(openMeasured||started<=0)return;
        openMeasured=true;
        int request=generation;
        web.postOnAnimation(()->{
            if(request!=generation||web!=readerWeb||reading==null)return;
            long elapsed=android.os.SystemClock.elapsedRealtime()-started;
            android.util.Log.i("NewReaderOpen","visible ms="+elapsed+" whole="+TopicBundle.complete(reading)
                    +" source="+current.source.name()+" body="+openBodyOrigin+" created="+(reloaded?0:readerCreatedAt-started)
                    +" data="+(bodyReadyAt-started)+" readable="+ArticleReadHistory.displayed(current,reading)
                    +" html="+(htmlReadyAt-started)+" commit="+(commitAt-started)
                    +" video="+reading.videoTopic+" blocked="+(reading.loginRequired||reading.sourceUnavailable)+" reload="+reloaded);
        });
    }
    private void revealReader(WebView web){
        if(web!=readerWeb)return;
        web.setAlpha(1f);
        if(readerLoadingSurface!=null){readerSurface.removeView(readerLoadingSurface);readerLoadingSurface=null;}
    }
    private void readerReady(WebView web,String url){
        if(web!=readerWeb||!url.equals(readerPageUrl))return;
        boolean bodyVisible=TopicReaderHtml.bodyVisible(reading,expanded);
        engagement.ready(bodyVisible&&ArticleReadHistory.readable(reading),android.os.SystemClock.elapsedRealtime());
        if(bodyVisible&&ArticleReadHistory.readable(reading)){int revision=readerRevision;web.postVisualStateCallback(revision,new WebView.VisualStateCallback(){@Override public void onComplete(long id){if(web==readerWeb&&revision==readerRevision&&url.equals(readerPageUrl)){readPresentedPage=url;recordReadFact();}}});}
        readerPrefetch.ready();
    }
    private static WebResourceResponse imageResponse(ReaderImageOwner owner,String url,String referer)throws Exception {
        byte[] data=owner.load(url,referer);
        return imageResponse(data);
    }
    private static WebResourceResponse imageResponse(byte[] data)throws Exception {
        String mime=ImageType.detect(data);
        if(mime==null)throw new java.io.IOException("Not a supported image");
        return new WebResourceResponse(mime,null,new ByteArrayInputStream(data));
    }
    private void openContentLink(String url){
        String target=ReaderLinks.readerTarget(url);
        Source source=target.isEmpty()?null:ReaderLinks.readerSource(target);if(source!=null){
            open(new Item(source,"链接内容",target,"正文链接"),true);return;
        }
        try {startActivity(Intent.createChooser(new Intent(Intent.ACTION_VIEW,android.net.Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE),"打开链接"));}
        catch(android.content.ActivityNotFoundException e){toast("没有可打开此链接的浏览器");}
    }
    private void closeVideo(){
        if(inlineVideoMonitor!=null){preloadHandler.removeCallbacks(inlineVideoMonitor);inlineVideoMonitor=null;}
        hideInlineFullscreen();
        if(videoPreview!=null){videoPreview.dismiss();videoPreview=null;}
        ReaderVideoRequests requests=inlineVideoRequests;inlineVideoRequests=null;if(requests!=null)requests.close();
        if(requests!=null&&readerWeb!=null){readerScript(readerWeb,"(()=>{for(const v of document.querySelectorAll('.inline-media video')){v.pause();v.removeAttribute('src');v.controls=false;v.style.display='none';v.load();const f=v.closest('.inline-media'),a=f.querySelector('.media-play'),p=f.querySelector('.media-cover');f.querySelector('.media-stage').style.cssText='';if(p)p.style.display='block';a.style.cssText='';a.textContent='▶ 播放视频'}})()",ignored->{});}
    }
    private void hideInlineFullscreen(){
        Runnable unregister=inlineFullscreenBack;inlineFullscreenBack=null;if(unregister!=null)unregister.run();
        android.app.Dialog dialog=inlineFullscreen;inlineFullscreen=null;
        WebChromeClient.CustomViewCallback callback=inlineFullscreenCallback;inlineFullscreenCallback=null;
        if(dialog!=null)dialog.dismiss();if(callback!=null)callback.onCustomViewHidden();
    }
    @androidx.annotation.RequiresApi(33)
    private static final class FullscreenBack {
        static Runnable register(android.app.Dialog dialog,Runnable action){android.window.OnBackInvokedCallback callback=action::run;dialog.getOnBackInvokedDispatcher().registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_OVERLAY,callback);return ()->dialog.getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(callback);}
    }
    private void playInlineVideo(int index,String anchor){
        if(readerWeb==null||reading==null||current==null||!readingResumed||!anchor.matches("reading-[A-Za-z0-9_-]+-[0-9]+"))return;
        List<VideoAttachment> videos=ReaderMedia.attachments(reading);if(index<0||index>=videos.size())return;
        VideoAttachment video=videos.get(index);if(!ReaderMedia.allowed(reading.url,video.url))return;
        boolean present=false;for(Section section:ReaderHtml.sections(reading))for(int n=0;n<section.blocks.size();n++){
            Block b=section.blocks.get(n);if(b.type.equals("video")&&b.value.equals(ReaderMedia.key(video))&&ReaderHtml.anchorId(section.id,n).equals(anchor))present=true;
        }
        if(!present)return;
        readerPrefetch.defer();closeVideo();inlineVideoRequests=videoRequestFactory.apply(reading.url,video);
        String route=inlineVideoRequests.route();readerWeb.getSettings().setMediaPlaybackRequiresUserGesture(false);
        readerScript(readerWeb,"(()=>{const f=document.getElementById("+org.json.JSONObject.quote(anchor)+");const v=f&&f.querySelector('video');if(!v)return false;f.querySelector('.media-stage').style.cssText='';const p=f.querySelector('.media-cover');if(p)p.style.display='none';v.style.display='block';v.controls=true;f.querySelector('.media-play').style.display='none';f.querySelector('.media-status').textContent='';f.dataset.playResult='pending';v.src="+org.json.JSONObject.quote(route)+";v.load();v.play().then(()=>f.dataset.playResult='playing',error=>f.dataset.playResult=error.name);return true})()",ignored->{});
        ReaderVideoRequests owner=inlineVideoRequests;WebView web=readerWeb;long began=android.os.SystemClock.elapsedRealtime();boolean[] prepared={false};
        inlineVideoMonitor=new Runnable(){public void run(){
            if(inlineVideoRequests!=owner||readerWeb!=web||!readingResumed)return;
            readerScript(web,"(()=>{const f=document.getElementById("+org.json.JSONObject.quote(anchor)+");const v=f&&f.querySelector('video');return !v?'missing':v.error||(f.dataset.playResult&&!['pending','playing'].includes(f.dataset.playResult))?'error':v.ended?'ended':v.readyState>=2?'ready':'waiting'})()",result->{
                if(inlineVideoRequests!=owner||readerWeb!=web)return;
                if("\"ready\"".equals(result))prepared[0]=true;
                if("\"error\"".equals(result)||(!prepared[0]&&android.os.SystemClock.elapsedRealtime()-began>=20000)){
                    closeVideo();readerScript(web,"(()=>{const f=document.getElementById("+org.json.JSONObject.quote(anchor)+");if(!f)return;f.querySelector('video').style.display='none';f.querySelector('.media-stage').style.cssText='aspect-ratio:auto;background:transparent';const p=f.querySelector('.media-cover');if(p)p.style.display='none';const a=f.querySelector('.media-play');a.style.cssText='position:static;background:transparent;color:var(--green);justify-content:flex-start;font-size:13px';a.textContent='重试视频';f.querySelector('.media-status').textContent='视频暂时无法播放，可重试或在来源页查看。'})()",ignored->{});return;
                }
                if("\"ended\"".equals(result)||"\"missing\"".equals(result)){closeVideo();return;}
                preloadHandler.postDelayed(this,1000);
            });
        }};preloadHandler.postDelayed(inlineVideoMonitor,1000);
    }
    private void playVideo(){
        playVideo(0);
    }
    private void playVideo(int index){
        if(reading==null||current==null)return;
        List<VideoAttachment> attachments=ReaderMedia.attachments(reading);if(index<0||index>=attachments.size())return;
        VideoAttachment selected=attachments.get(index);if(!ReaderMedia.allowed(reading.url,selected.url))return;
        readerPrefetch.defer();closeVideo();rememberReading();Document media=AnswerStream.copy(reading);media.videoUrl=selected.url;media.videoPoster=selected.poster;Item item=current;
        videoPreview=new VideoPreview(this,media,dark,()->login(item));videoPreview.show();
    }
    private void zoom(String url,String referer) {
        if(imagePreview!=null)imagePreview.dismiss();
        // Keep list/reader thumbnails light; request the observed larger rendition only on tap.
        String previewUrl=current==null?url:WeiboImage.preview(current.source,url);
        Document imageDoc=reading;if(reading!=null)for(Document body:reading.topicBodies.values())if(body.containsImage(url)){imageDoc=body;break;}
        List<String> gallery=new ArrayList<>();
        if(imageDoc!=null)for(Block block:imageDoc.blocks)if(block.type.equals("image")&&UrlPolicy.https(block.value)){
            String large=current==null?block.value:WeiboImage.preview(current.source,block.value);if(!gallery.contains(large))gallery.add(large);
        }
        if(!gallery.contains(previewUrl))gallery.add(previewUrl);
        ReaderImageOwner galleryOwner=new ReaderImageOwner(this,current,images,imageDoc);
        imagePreview=new ImagePreview(this,gallery,gallery.indexOf(previewUrl),dark,u->imageResponse(galleryOwner,u,referer),u->images.remove(u),galleryOwner::close,()->{galleryOwner.resume();ReaderImages.Scope page=galleryOwner.snapshot();return u->imageResponse(page.load(u,referer));});imagePreview.show();
    }
    private void relatedLink(Item item) {
        TextView link=button(item.title,()->open(item,true));
        link.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        link.setTextColor(INK);link.setLineSpacing(dp(3),1);
        LinearLayout.LayoutParams size=new LinearLayout.LayoutParams(-1,-2);size.bottomMargin=dp(8);
        content.addView(link,size);
    }
    private void login(Item item) {login(item,false);}
    private void login(Item item,boolean topicPage) {
        if(item==null)return;
        String target=topicPage?item.url:originalLink(item,reading);
        if(target.isEmpty())target=item.url;
        login(item,item.source==Source.CLS?SourceParser.clsDetail(target):target);
    }
    private void login(Item item,String target) {
        // A pre-login read must not finish late and restore an anonymous snapshot.
        generation++;preloader.pause();cancelPendingArticle();repo.cancelPending();closeAnswers();
        if(imageOwner!=null)imageOwner.close();
        if(dynamic!=null){dynamic.close();dynamic=null;}
        LoginActivity.pendingDocument=null;
        Intent i=new Intent(this,LoginActivity.class); i.putExtra("source",item.source.name()); i.putExtra("url",target);i.putExtra("reader_item",item.json().toString());startActivityForResult(i,100);
    }
    @Override protected void onActivityResult(int request,int result,Intent data) {
        super.onActivityResult(request,result,data);
        if(request==101){readerPrefetch.invalidate();getIntent().removeExtra("reader_prefetch_plan");recreate();return;}
        Document imported=null;Source importedSource=null;
        if(request==100&&result==RESULT_OK&&data!=null&&LoginActivity.pendingDocument!=null){
            try{Source source=Source.valueOf(data.getStringExtra("source"));Document doc=LoginActivity.pendingDocument;if(UrlPolicy.belongs(source,doc.url)){imported=doc;importedSource=source;}}catch(Exception ignored){}
        }
        if(request==100){
            wasStopped=false; // The result owns this refresh; onResume must not start a duplicate.
            returningAnswers=current==null?null:reading==null?new HashSet<>():AnswerStream.answerIds(reading);
            forceSourceRead=current!=null;
            CookieManager.getInstance().flush();preloader.pause();if(!repo.importBrowserSnapshot(imported))imported=null;closeAnswers();
            // Re-resolve the original topic with the new account; a separately
            // extracted post must not replace the original recommendation identity.
            if(current!=null&&TiebaTopic.isTopic(current.url))imported=null;
            LoginActivity.pendingDocument=null;
        }
        if(request==100&&imported!=null) {
            Document doc=imported;
            Source source=importedSource;
            rememberReading();expanded.clear();openPosition=-1;pendingAnchor=-1;
            engagement.reset(android.os.SystemClock.elapsedRealtime());
            if(current==null||current.source!=source||!ArticleVersion.matches(current,doc))current=new Item(source,doc.title,doc.url,"");
            readerPrefetch.opening(current);
            forceSourceRead=false;
            generation++;primaryPending=true; frame(); scroller(); render(doc);
        } else if(request==100){
            LoginActivity.pendingDocument=null;
            // Back/close returns RESULT_CANCELED even after a successful website login.
            // Always re-read with the shared WebView session, without assuming login succeeded.
            if(current!=null)open(current,false);
            else finish();
        }
    }
    private void toast(String text) { Toast.makeText(this,text,Toast.LENGTH_SHORT).show(); }
    private void goBack() { if(!history.isEmpty())open(history.pop(),false);else{rememberReading();finish();} }
    private void systemBack(){goBack();}
    @Override public void onBackPressed(){systemBack();}
    @Override protected void onSaveInstanceState(Bundle out) {
        if(previousTopicPost!=null)out.putString("previousTopicPost",previousTopicPost.json().toString());
        if(current!=null)out.putString("current",current.json().toString());
        out.putString("history",Models.toJson(new ArrayList<>(history)).toString());
        super.onSaveInstanceState(out);
    }
    private void toggleSection(int index){
        if(reading==null||readerWeb==null)return;
        List<Section> parts=ReaderHtml.sections(reading);if(index<0||index>=parts.size())return;
        String id=parts.get(index).id;if(!expanded.add(id))expanded.remove(id);
        cancelDeferredContinuation();interruptViewportRestore();closeVideo();
        suppressAutoUntil=System.currentTimeMillis()+1500;sampledViewport=null;sampledViewportPage="";
        String next=renderedReaderHtml(reading);
        String fragment=org.jsoup.Jsoup.parse(next).getElementById("part-"+index).outerHtml();
        WebView web=readerWeb;int revision=readerRevision;
        // Replace only this section: other answers, decoded images and the page's
        // navigation identity stay in place. Folding reveals the next preview.
        readerScript(web,"(()=>{const id='part-"+index+"',old=document.getElementById(id),template=document.createElement('template');template.innerHTML="+org.json.JSONObject.quote(fragment)+";const fresh=template.content.firstElementChild;if(!old||!fresh)return false;const top=old.getBoundingClientRect().top;old.replaceWith(fresh);scrollBy(0,fresh.getBoundingClientRect().top-Math.max(60,top));return true})()",result->{
            if(web!=readerWeb||revision!=readerRevision)return;
            if(!"true".equals(result)){pendingAnchor=index;reloadReader(reading);return;}
            readerHtml=next;settleReaderImages(web,null);scheduleViewportSample();rememberReading();
        });
    }
    private Item topicRoot(){return new Item(current.source,current.title,current.url,current.detail,current.video,current.snippet,current.publishedAt,current.sourceTag);}
    private void prepareTopicAhead(){
        if(topicAhead==null||reading==null||reading.topic==null||current==null)return;
        topicAhead.window(Math.min(TopicBundle.total(reading),TopicReaderHtml.visible(expanded)+TopicBundle.PAGE));
        topicAhead.plan(List.of(topicRoot()));if(readingResumed)topicAhead.resume();
    }
    private void topicWindowPrepared(Item item,Document doc){
        if(reading==null||reading.topic==null||current==null||!current.url.equals(item.url)||!ArticleSession.contentCurrent(doc))return;
        TopicBundle.merge(reading,doc);topicMediaReady=topicAhead.mediaCount(item);
        if(topicMoreRequested||topicNearEnd())appendTopicBatch();
    }
    private boolean topicNearEnd(){return readerWeb!=null&&readerWeb.getScrollY()>dp(24)&&readerWeb.getContentHeight()*readerWeb.getScale()-readerWeb.getScrollY()-readerWeb.getHeight()<readerWeb.getHeight()*1.25f;}
    private void appendTopicBatch(){
        if(topicAppending||readerWeb==null||reading==null||reading.topic==null)return;
        int shown=TopicReaderHtml.visible(expanded),next=Math.min(TopicBundle.total(reading),shown+TopicBundle.PAGE);
        if(next<=shown)return;
        if(topicMediaReady<next||!TopicBundle.prepared(reading,next)){topicMoreRequested=true;prepareTopicAhead();return;}
        topicAppending=true;topicMoreRequested=false;TopicReaderHtml.visible(expanded,next);
        String html=renderedReaderHtml(reading);org.jsoup.nodes.Element answers=org.jsoup.Jsoup.parse(html).selectFirst(".topic-answers");
        if(answers==null){topicAppending=false;return;}
        String fragment=answers.html();WebView web=readerWeb;int revision=readerRevision;
        long started=android.os.SystemClock.elapsedRealtime();
        readerScript(web,"(()=>{const list=document.querySelector('.topic-answers');if(!list)return false;const t=document.createElement('template');t.innerHTML="+org.json.JSONObject.quote(fragment)+";const old=list.querySelector('.topic-batch-more');if(old)old.remove();for(const card of [...t.content.children])if(!card.id||!document.getElementById(card.id))list.appendChild(card);return true})()",result->{
            topicAppending=false;if(web!=readerWeb||revision!=readerRevision)return;
            if("true".equals(result)){readerHtml=html;settleReaderImages(web,null);scheduleViewportSample();rememberReading();
                web.postVisualStateCallback(++topicDomRevision,new WebView.VisualStateCallback(){@Override public void onComplete(long id){android.util.Log.i("NewReaderBatch","visible ms="+(android.os.SystemClock.elapsedRealtime()-started)+" count="+next);}});
                prepareTopicAhead();
            }
        });
    }
    private void topicPost(int index){
        if(current==null||reading==null||reading.topic==null||index<0||index>=reading.topic.choices.size())return;
        Item post=reading.topic.choices.get(index);if(post.video)return;
        Document body=TopicBundle.find(reading,post.url);
        if(body!=null)topicToggle(post.url.equals(reading.sourceUrl())?TopicReaderHtml.collapsedKey(body):TopicReaderHtml.openKey(post.url),index);
        else{expanded.add(TopicReaderHtml.openKey(post.url));readerPrefetch.prioritize(TiebaTopic.select(current,reading.topic,post));}
    }
    private void topicSelect(int index){
        if(reading==null||reading.topic==null||index<0||index>=reading.topic.choices.size())return;
        String post=reading.topic.choices.get(index).url;Document body=TopicBundle.find(reading,post);
        if(body==null){pendingTopicPost=post;topicPost(index);return;}
        if(!TopicReaderHtml.postOpen(reading,body,expanded))topicPost(index);
        WebView web=readerWeb;readerScript(web,"(()=>{const card=document.getElementById('reading-topic-"+index+"');if(card)scrollBy(0,card.getBoundingClientRect().top-60);return true})()",value->{});
    }
    private void topicToggle(String key,int index){
        if(readerWeb==null||reading==null)return;
        long started=android.os.SystemClock.elapsedRealtime();
        if(!expanded.add(key))expanded.remove(key);
        cancelDeferredContinuation();interruptViewportRestore();closeVideo();
        suppressAutoUntil=System.currentTimeMillis()+1500;sampledViewport=null;sampledViewportPage="";
        String id="reading-topic-"+index,next=renderedReaderHtml(reading);org.jsoup.nodes.Element card=org.jsoup.Jsoup.parse(next).getElementById(id);
        if(card==null){reloadReader(reading);return;}
        WebView web=readerWeb;int revision=readerRevision;long mutation=++topicDomRevision;Document body=TopicBundle.find(reading,reading.topic.choices.get(index).url);boolean collapsing=!key.startsWith("topic-comments:")&&!TopicReaderHtml.postOpen(reading,body,expanded);
        readerScript(web,"(()=>{const old=document.getElementById("+org.json.JSONObject.quote(id)+"),template=document.createElement('template');template.innerHTML="+org.json.JSONObject.quote(card.outerHtml())+";const fresh=template.content.firstElementChild;if(!old||!fresh)return false;const top=old.getBoundingClientRect().top;old.replaceWith(fresh);if("+collapsing+")scrollBy(0,fresh.getBoundingClientRect().top-Math.max(60,top));return true})()",result->{
            if(web!=readerWeb||revision!=readerRevision||mutation!=topicDomRevision)return;
            if(!"true".equals(result)){streamAnchor=id;openPosition=-1;reloadReader(reading);return;}
            readerHtml=next;settleReaderImages(web,null);scheduleViewportSample();rememberReading();
            web.postVisualStateCallback(mutation,new WebView.VisualStateCallback(){@Override public void onComplete(long ignored){if(web==readerWeb&&mutation==topicDomRevision)android.util.Log.i("NewReaderExpand","visible ms="+(android.os.SystemClock.elapsedRealtime()-started)+" index="+index);}});
        });
    }
    private void topicPrepared(Document doc){
        if(reading==null||readerWeb==null||reading.topic==null||!reading.url.equals(doc.url)||!ArticleSession.contentCurrent(doc))return;
        boolean untouched=current.selectedTopicPost.isEmpty()&&readerWeb.getScrollY()<=dp(2)
                &&continuationGestureRevision!=readerRevision&&pendingTopicPost.isEmpty();
        String previous=untouched?TopicBundle.firstAvailable(reading):"";
        if(!TopicBundle.merge(reading,doc))return;
        if(untouched){
            String first=TopicBundle.firstAvailable(reading);
            if(!first.equals(previous)&&!first.equals(reading.sourceUrl()))expanded.add(TopicReaderHtml.openKey(first));
        }
        repo.cacheArticle(reading);
        int readyAnchor=-1;for(int n=0;n<reading.topic.choices.size();n++)if(reading.topic.choices.get(n).url.equals(pendingTopicPost)&&TopicBundle.find(reading,pendingTopicPost)!=null){readyAnchor=n;pendingTopicPost="";break;}
        String next=renderedReaderHtml(reading);WebView web=readerWeb;int revision=readerRevision;long mutation=++topicDomRevision;
        readerScript(web,"(()=>{if(!"+ReaderDomPatch.script(next)+")return false;const target=document.getElementById('reading-topic-"+readyAnchor+"');if(target)scrollBy(0,target.getBoundingClientRect().top-60);return true})()",value->{if(web==readerWeb&&revision==readerRevision&&mutation==topicDomRevision){if(!"true".equals(value)){reloadReader(reading);return;}readerHtml=next;settleReaderImages(web,null);rememberReading();}});
    }
    private void topicMore(int index){
        if(reading==null||reading.topic==null||index<0||index>=reading.topic.choices.size())return;
        Item choice=reading.topic.choices.get(index);Document focused=TopicBundle.focus(reading,choice.url);if(focused==null)return;
        if(focused!=reading){if(TopicReaderHtml.bodyVisible(reading,expanded))expanded.add(TopicReaderHtml.openKey(reading.sourceUrl()));closeAnswers();current=TiebaTopic.select(current,reading.topic,choice);expanded.remove(TopicReaderHtml.collapsedKey(focused));expanded.add(TopicReaderHtml.commentsKey(focused));streamAnchor="reading-topic-"+index;renderCached(focused);}
        loadMore();
    }
    private void sectionMenu(){
        List<Section> parts=ReaderHtml.sections(reading);String[] labels=new String[parts.size()];
        for(int n=0;n<parts.size();n++){Section part=parts.get(n);String preview="";for(Block block:part.blocks)if(block.type.equals("text")){preview=block.value.replace('\n',' ');break;}labels[n]=(n+1)+" · "+part.label+"  "+preview.substring(0,Math.min(32,preview.length()));}
        new AlertDialog.Builder(this).setTitle("跳转到回答 / 楼层").setItems(labels,(d,n)->jumpTo(n)).show();
    }
    private void jumpTo(int index){if(reading==null)return;List<Section> parts=ReaderHtml.sections(reading);if(index<0||index>=parts.size())return;expanded.add(parts.get(index).id);if(reading.topic!=null){expanded.remove(TopicReaderHtml.collapsedKey(reading));if(ReaderHtml.discussion(parts.get(index)))expanded.add(TopicReaderHtml.commentsKey(reading));}streamAnchor="";openPosition=-1;pendingAnchor=index;reloadReader(reading);}
    private void reloadReader(Document doc){
        cancelDeferredContinuation();
        readerPrefetch.rendering();
        closeVideo();
        suppressAutoUntil=System.currentTimeMillis()+1500;
        sampledViewport=null;sampledViewportPage="";viewportRestoreRunning=false;preloadHandler.removeCallbacks(sampleViewport);
        if(readerWeb!=null){readerWeb.getSettings().setTextZoom(100);readerHtml=renderedReaderHtml(doc);readerPageUrl=ReaderHtml.ACTION+"?render="+System.nanoTime()+"-"+(++readerRevision)+(!streamAnchor.isEmpty()?"#"+streamAnchor:pendingAnchor>=0?"#part-"+pendingAnchor:"");pendingAnchor=-1;htmlReadyAt=android.os.SystemClock.elapsedRealtime();readerWeb.loadUrl(readerPageUrl);}
    }
    private void patchReader(Document doc){
        WebView web=readerWeb;if(web==null){reloadReader(doc);return;}
        cancelDeferredContinuation();readerPrefetch.rendering();closeVideo();
        int revision=readerRevision;String next=renderedReaderHtml(doc);
        readerScript(web,ReaderDomPatch.script(next),result->{
            if(web!=readerWeb||revision!=readerRevision)return;
            if(!"true".equals(result)){reloadReader(doc);return;}
            readerHtml=next;settleReaderImages(web,null);readerReady(web,readerPageUrl);scheduleViewportSample();
            if(!streamAnchor.isEmpty()){
                String anchor=streamAnchor;int offset=streamAnchorOffset;streamAnchor="";
                web.postVisualStateCallback(revision,new WebView.VisualStateCallback(){@Override public void onComplete(long id){restoreReadingAnchor(web,anchor,offset,revision);}});
            }else if(openPosition>=0){int position=openPosition;openPosition=-1;restorePosition(position);}
        });
    }
    private String renderedReaderHtml(Document doc){return TopicReaderHtml.decorate(current,doc,ReaderHtml.render(doc,current.source,font,dark,expanded,loadingMore,font,Theme.style(this),doc.topic!=null),expanded).replace("<main>","<main style=\"padding-top:60px\">");}
    private void settleReaderImages(WebView web,String failedUrl){
        if(web!=readerWeb||reading==null||wasStopped||isFinishing()||isDestroyed()||failedUrl!=null&&!reading.containsImage(failedUrl))return;
        String page=readerPageUrl;int revision=readerRevision;
        readerScript(web,ReaderImageState.settle(page,failedUrl),value->{if(web==readerWeb&&revision==readerRevision&&page.equals(readerPageUrl)&&!wasStopped&&!"0".equals(value)&&!"null".equals(value))scheduleViewportSample();});
    }
    /** Fixed native expressions on our escaped CSP-protected document; no remote scripts or bridge. */
    private void readerScript(WebView web,String script,java.util.function.Consumer<String> callback){
        readerScripts.put(web,readerScripts.getOrDefault(web,0)+1);web.getSettings().setJavaScriptEnabled(true);
        java.util.concurrent.atomic.AtomicBoolean completed=new java.util.concurrent.atomic.AtomicBoolean();
        java.util.function.Consumer<String> finish=value->{
            if(!completed.compareAndSet(false,true))return;
            int remaining=readerScripts.getOrDefault(web,1)-1;
            if(remaining<=0){readerScripts.remove(web);if(web==readerWeb)web.getSettings().setJavaScriptEnabled(true);}else readerScripts.put(web,remaining);
            callback.accept(value);
        };
        web.evaluateJavascript(script,finish::accept);preloadHandler.postDelayed(()->finish.accept("null"),500);
    }
    private void scheduleViewportSample(){preloadHandler.removeCallbacks(sampleViewport);if(!wasStopped)preloadHandler.postDelayed(sampleViewport,150);}
    private void reloadInterruptedImages(){
        WebView web=readerWeb;if(web==null||reading==null)return;
        int request=generation,revision=readerRevision,position=web.getScrollY();String page=readerPageUrl;
        readerScript(web,"(()=>{for(const a of document.querySelectorAll('[data-reading-anchor]')){const r=a.getBoundingClientRect();if(r.height>0&&r.bottom>0&&r.top<innerHeight)return {id:a.id,fraction:Math.min(1,Math.max(0,-r.top/r.height)),gap:Math.max(0,r.top)}}return null})()",value->{
            if(web!=readerWeb||request!=generation||revision!=readerRevision||!page.equals(readerPageUrl)||wasStopped)return;
            pendingViewport=position>dp(2)?ReadingViewport.parse(value):null;pendingViewportFallback=position;streamAnchor="";openPosition=pendingViewport==null?position:-1;
            reloadReader(reading);
        });
    }
    private void captureViewport(){
        WebView web=readerWeb;if(web==null||pendingViewport!=null||wasStopped||!readerPageUrl.equals(web.getUrl())||!readerPageUrl.startsWith(ReaderHtml.ACTION+"?render="))return;
        int revision=readerRevision;String page=readerPageUrl;
        // One debounced geometry read after scrolling stops, never text capture or polling.
        readerScript(web,"(()=>{for(const a of document.querySelectorAll('[data-reading-anchor]')){const r=a.getBoundingClientRect();if(r.height>0&&r.bottom>0&&r.top<innerHeight)return {id:a.id,fraction:Math.min(1,Math.max(0,-r.top/r.height)),gap:Math.max(0,r.top),scroll:scrollY}}return null})()",value->{
            if(web!=readerWeb||revision!=readerRevision||!page.equals(readerPageUrl)||wasStopped)return;
            ReadingViewport anchor=ReadingViewport.parse(value);if(anchor==null)return;
            try{double sampledY=new org.json.JSONObject(value).getDouble("scroll")*web.getScale();if(Math.abs(sampledY-web.getScrollY())>dp(2))return;}catch(Exception invalid){return;}
            sampledViewport=anchor;sampledViewportPage=page;sampledViewportY=web.getScrollY();
        });
    }
    private void restoreViewport(WebView web,int revision){
        ReadingViewport anchor=pendingViewport;if(anchor==null||viewportRestoreRunning||web!=readerWeb||revision!=readerRevision)return;
        viewportRestoreRunning=true;int fallback=pendingViewportFallback;
        suppressAutoUntil=System.currentTimeMillis()+1500;
        web.postVisualStateCallback(revision,new WebView.VisualStateCallback(){@Override public void onComplete(long id){
            if(web!=readerWeb||revision!=readerRevision)return;
            readerScript(web,"(()=>{const a=document.getElementById("+org.json.JSONObject.quote(anchor.id)+");if(!a)return null;let r=a.getBoundingClientRect();return {top:r.top,height:r.height}})()",value->{
                if(web!=readerWeb||revision!=readerRevision||pendingViewport!=anchor)return;
                int target=fallback;try{org.json.JSONObject rect=new org.json.JSONObject(value);target=anchor.destination(web.getScrollY(),rect.getDouble("top"),rect.getDouble("height"),web.getScale(),fallback);}catch(Exception invalid){}
                pendingViewport=null;viewportRestoreRunning=false;restoreWebPosition(web,target);scheduleViewportSample();
            });
        }});
    }
    private void showContinuationLoading(){
        WebView web=readerWeb;if(web==null||!readerPageUrl.equals(web.getUrl()))return;
        String label=current!=null&&current.source==Source.ZHIHU?"正在加载下一批回答…":"正在加载后续回复…";
        // Update this one action in place. Reloading a spinner document first can
        // race a fast source response and discard the original paragraph anchor.
        readerScript(web,"(()=>{const a=document.getElementById('reader-continuation');if(a){a.textContent="+org.json.JSONObject.quote(label)+";a.setAttribute('role','status');a.dataset.continuation='loading';a.removeAttribute('aria-hidden');a.querySelectorAll('a').forEach(link=>link.removeAttribute('href'))}})()",ignored->{});
    }
    private void restoreReadingAnchor(WebView web,String anchor,int offset,int revision){
        if(web!=readerWeb||revision!=readerRevision||!anchor.matches("reading-[A-Za-z0-9_-]+"))return;
        // A fragment near the bottom can be clamped before reaching the top.
        // Measure its actual location, rather than assuming it is already at y=0.
        java.util.concurrent.atomic.AtomicBoolean applied=new java.util.concurrent.atomic.AtomicBoolean();
        java.util.function.Consumer<String> finish=value->{
            if(!applied.compareAndSet(false,true)||web!=readerWeb||revision!=readerRevision)return;
            try{Object top=new org.json.JSONTokener(value).nextValue();if(top instanceof Number)restoreWebPosition(web,web.getScrollY()+Math.round(((Number)top).floatValue()*web.getScale())+offset);}catch(Exception ignored){}
        };
        readerScript(web,"(()=>{const a=document.getElementById("+org.json.JSONObject.quote(anchor)+");return a?a.getBoundingClientRect().top:null})()",finish);
    }
    private void appendAtReadingPosition(Document doc,int request,Set<String> previousAnswerIds){
        appendContentAtReadingPosition(doc,request,!AnswerStream.hasNewAnswers(doc,previousAnswerIds)||!doc.moreStatus.equals("loaded"));
    }
    private void appendContentAtReadingPosition(Document doc,int request,boolean paused){
        if(request!=generation)return;
        Runnable commit=()->{
            loadingMore=false;morePaused=paused;reading=doc;repo.cacheArticle(doc);
            ReadingLanguageRecorder.record(this,getIntent().getStringExtra("test_database"),discoveryCandidate,doc);
            patchReader(doc);
        };
        atReadingPosition(commit,()->{int pos=readerWeb==null?0:readerWeb.getScrollY();streamAnchor="";commit.run();restorePosition(pos);});
    }
    private void atReadingPosition(Runnable apply,Runnable stale){
        WebView web=readerWeb;if(web==null)return;
        int request=generation,revision=readerRevision,pos=web.getScrollY();String page=readerPageUrl;
        // At the page top, preserve the title rather than the first body paragraph.
        if(pos<=dp(2)){
            streamAnchor="";pendingViewport=null;viewportRestoreRunning=false;
            openPosition=0;apply.run();return;
        }
        java.util.concurrent.atomic.AtomicBoolean applied=new java.util.concurrent.atomic.AtomicBoolean();
        java.util.function.Consumer<String> finish=value->{
            if(!applied.compareAndSet(false,true)||web!=readerWeb)return;
            if(request!=generation)return;
            if(revision!=readerRevision){stale.run();return;}
            streamAnchor="";
            try{org.json.JSONObject anchor=new org.json.JSONObject(value);String id=anchor.getString("id");if(id.matches("reading-[A-Za-z0-9_-]+")){streamAnchor=id;streamAnchorOffset=Math.round((float)-anchor.getDouble("top")*web.getScale());}}catch(Exception ignored){}
            boolean anchored=!streamAnchor.isEmpty();apply.run();if(!anchored)restorePosition(pos);
        };
        if(!page.equals(web.getUrl())||!page.startsWith(ReaderHtml.ACTION+"?render=")){finish.accept("");return;}
        // evaluateJavascript needs this switch; CSP default-src 'none' still forbids document scripts.
        // The fixed expression reads positions only, and scripting is switched off before any reload.
        readerScript(web,"(function(){var a=document.querySelectorAll('[data-reading-anchor]');for(var i=0;i<a.length;i++){var r=a[i].getBoundingClientRect();if(r.bottom>0&&r.top<innerHeight)return {id:a[i].id,top:r.top};}return null;})()",finish);
    }
    private void rememberReading(){if(current!=null&&reading!=null&&readerWeb!=null&&reading.hasContent()){ReadingMark mark=new ReadingMark();mark.expanded=new HashSet<>(expanded);mark.position=readerWeb.getScrollY();if(mark.position>dp(2)&&sampledViewport!=null&&sampledViewportPage.equals(readerPageUrl)&&Math.abs(mark.position-sampledViewportY)<=dp(2))mark.viewport=SavedReadingViewport.capture(reading,sampledViewport);marks.put(current.url,mark);readingHistory.save(current.url,reading,expanded,mark.position,mark.viewport);}}
    private void closeAnswers(){if(answers!=null){answers.close();answers=null;}if(discussions!=null){discussions.close();discussions=null;}if(tiebaReplies!=null){tiebaReplies.close();tiebaReplies=null;}discussionInterrupted=false;loadingMore=false;morePaused=false;}
    private boolean continuationDue(){return readerWeb!=null&&current!=null&&reading!=null&&!morePaused&&ReaderContinuation.automatic(current.source,reading)&&readerWeb.getHeight()>0&&readerWeb.getContentHeight()*readerWeb.getScale()-readerWeb.getScrollY()-readerWeb.getHeight()<readerWeb.getHeight()*.75f;}
    private void cancelDeferredContinuation(){if(deferredContinuation!=null){preloadHandler.removeCallbacks(deferredContinuation);deferredContinuation=null;}}
    /** Preserve one real forward gesture swallowed by the bounded restoration guard. */
    private void finishContinuationGesture(android.view.MotionEvent event){
        WebView web=continuationGestureWeb;continuationGestureWeb=null;
        long delay=suppressAutoUntil-System.currentTimeMillis();
        if(web==null||web!=readerWeb||continuationGestureRevision!=readerRevision||continuationTouchY-event.getRawY()<=android.view.ViewConfiguration.get(this).getScaledTouchSlop()||web.getScrollY()<=continuationGestureY||delay<0||delay>1500)return;
        int revision=readerRevision,request=generation;
        cancelDeferredContinuation();
        deferredContinuation=()->{deferredContinuation=null;if(web==readerWeb&&revision==readerRevision&&request==generation&&readingResumed&&hasWindowFocus())maybeLoadMore(web,true);};
        preloadHandler.postDelayed(deferredContinuation,delay+30);
    }
    private void maybeLoadMore(WebView web,boolean scrolled){
        if(!TopicReaderHtml.commentsVisible(reading,expanded))return;
        if(web==null||web!=readerWeb||current==null||reading==null||!readingVisible()||loadingMore||morePaused||pendingViewport!=null||viewportRestoreRunning||System.currentTimeMillis()<=suppressAutoUntil||web.getHeight()<=0||!ReaderContinuation.automatic(current.source,reading))return;
        float height=web.getContentHeight()*web.getScale();
        if(scrolled?height-web.getScrollY()-web.getHeight()<web.getHeight()*.75f:height<=web.getHeight()+dp(32)&&web.getScrollY()<=dp(2))loadMore();
    }
    private boolean readingVisible(){return readingResumed&&hasWindowFocus()&&!wasStopped&&!isFinishing()&&!isDestroyed();}
    private void loadMore(){
        if(!TopicReaderHtml.commentsVisible(reading,expanded))return;
        if(!readingVisible()||loadingMore||reading==null||current==null)return;
        if(TiebaReplies.supports(current.source,reading)){
            if(Set.of("limit","end","login").contains(reading.moreStatus))return;
            if(repo.offline()){continuationFailure("当前没有网络，已读回复保留，联网后可重试。");return;}
            readerPrefetch.defer();loadingMore=true;int request=generation;Document before=reading;showContinuationLoading();
            if(tiebaReplies==null)tiebaReplies=new TiebaReplies(this,current,null);
            tiebaReplies.more(before,new Repository.Result<>(){
                public void success(Document doc){if(request!=generation)return;appendContentAtReadingPosition(doc,request,!doc.moreStatus.equals("loaded"));}
                public void failure(String why){if(request!=generation)return;continuationFailure(why);}
            });return;
        }
        if(DiscussionPages.usesStream(current.source,reading)){
            if(!DiscussionPages.next(current.source,reading)||reading.moreStatus.equals("limit"))return;
            if(repo.offline()){continuationFailure("当前没有网络，已读回复保留，联网后可重试。");return;}
            readerPrefetch.defer();loadingMore=true;int request=generation;Document before=reading;
            showContinuationLoading();
            if(discussions==null)discussions=new DiscussionStream(this,current);
            discussions.more(before,new Repository.Result<>(){
                public void success(Document doc){if(request!=generation)return;appendContentAtReadingPosition(doc,request,!doc.moreStatus.equals("loaded"));}
                public void failure(String why){if(request!=generation)return;continuationFailure("回复加载失败，已读内容保留。"+why);}
            });return;
        }
        if(current.source!=Source.ZHIHU||reading.moreStatus.equals("limit"))return;
        if(repo.offline()){continuationFailure("当前没有网络，联网后可在这里重试。");return;}
        readerPrefetch.defer();loadingMore=true;int request=generation;Document before=reading;Set<String> previousAnswerIds=AnswerStream.answerIds(before);
        showContinuationLoading();
        if(answers==null)answers=new AnswerStream(this,current);
        answers.more(before,new Repository.Result<Document>(){
            public void success(Document doc){if(request!=generation)return;appendAtReadingPosition(doc,request,previousAnswerIds);}
            public void failure(String why){if(request!=generation)return;continuationFailure("续读失败，已读回答保留。"+why);}
        });
    }
    private void continuationFailure(String reason){
        if(reading==null)return;loadingMore=false;morePaused=true;reading.moreStatus="error";reading.notice=reason;
        atReadingPosition(()->patchReader(reading),()->{});
    }
    private void recordReadFact(){
        if(!readingVisible()||readerWeb==null||!TopicReaderHtml.bodyVisible(reading,expanded)||!readPresentedPage.equals(readerPageUrl)||!ArticleReadHistory.displayed(current,reading)||!ArticleSession.contentCurrent(reading))return;
        ArticleReadHistory history=new ArticleReadHistory(this,ArticleReadHistory.database(this,getIntent().getStringExtra("test_database")));
        if(!history.seen(current.source,current.url))history.mark(current.source,current.url,System.currentTimeMillis());
    }
    private void recordConsumed(){if(discoveryCandidate!=null&&current!=null&&reading!=null&&ArticleSession.contentCurrent(reading)&&current.url.equals(discoveryCandidate.originalUrl)&&ArticleVersion.matches(discoveryCandidate.readerItem(),reading)&&engagement.take(android.os.SystemClock.elapsedRealtime()))ReadingConsumption.record(this,getIntent().getStringExtra("test_database"),discoveryCandidate,reading);}
    private void interruptViewportRestore(){if(pendingViewport!=null){pendingViewport=null;viewportRestoreRunning=false;scheduleViewportSample();}}
    // A back key release can arrive after opening the previous article. Only a new
    // navigation gesture should cancel that article's pending position restoration.
    @Override public boolean dispatchTouchEvent(android.view.MotionEvent event){int action=event.getActionMasked();if(action==android.view.MotionEvent.ACTION_DOWN){cancelDeferredContinuation();interruptViewportRestore();continuationGestureWeb=readerWeb;continuationTouchY=event.getRawY();continuationGestureY=readerWeb==null?0:readerWeb.getScrollY();continuationGestureRevision=readerRevision;if(readerPrefetch!=null)readerPrefetch.defer();}boolean handled=super.dispatchTouchEvent(event);if(action==android.view.MotionEvent.ACTION_UP)finishContinuationGesture(event);else if(action==android.view.MotionEvent.ACTION_CANCEL)continuationGestureWeb=null;if(readerPrefetch!=null){if(action==android.view.MotionEvent.ACTION_UP)readerPrefetch.action();else if(action==android.view.MotionEvent.ACTION_CANCEL)readerPrefetch.settled();}return handled;}
    @Override public boolean dispatchKeyEvent(android.view.KeyEvent event){if(event.getAction()==android.view.KeyEvent.ACTION_DOWN&&event.getKeyCode()!=android.view.KeyEvent.KEYCODE_BACK)interruptViewportRestore();return super.dispatchKeyEvent(event);}
    @Override public boolean dispatchGenericMotionEvent(android.view.MotionEvent event){if(event.getActionMasked()==android.view.MotionEvent.ACTION_SCROLL){interruptViewportRestore();if(readerPrefetch!=null){readerPrefetch.defer();readerPrefetch.action();}}return super.dispatchGenericMotionEvent(event);}
    @Override public void onUserInteraction(){super.onUserInteraction();engagement.touch(android.os.SystemClock.elapsedRealtime());}
    @Override public void onWindowFocusChanged(boolean focused){super.onWindowFocusChanged(focused);if(focused)recordReadFact();engagement.visible(readingResumed&&focused,android.os.SystemClock.elapsedRealtime());if(readerPrefetch!=null){if(focused)readerPrefetch.settled();else readerPrefetch.defer();}}
    @Override protected void onPause(){cancelDeferredContinuation();continuationGestureWeb=null;if(readerPrefetch!=null)readerPrefetch.pause();if(topicAhead!=null)topicAhead.pause();closeVideo();readingResumed=false;engagement.visible(false,android.os.SystemClock.elapsedRealtime());recordConsumed();rememberReading();super.onPause();}
    @Override protected void onStop(){
        dismissReaderActions();wasStopped=true;
        if(answers!=null){discussionInterrupted=answers.busy();answers.close();answers=null;if(discussionInterrupted)loadingMore=false;}
        if(tiebaReplies!=null){discussionInterrupted=tiebaReplies.busy();tiebaReplies.close();tiebaReplies=null;if(discussionInterrupted)loadingMore=false;}
        if(!isChangingConfigurations()&&imageOwner!=null)imageOwner.close();
        repo.cancelPending();
        if(pendingArticle!=null){if(isChangingConfigurations())pendingArticle.detach();else cancelPendingArticle();}
        if(reading==null&&dynamic!=null){if(isChangingConfigurations())dynamic.detach();else{dynamic.close();dynamic=null;}}
        // The reader snapshot/position survives; a hidden large-image WebView need not.
        if(imagePreview!=null){imagePreview.dismiss();imagePreview=null;}
        preloadHandler.removeCallbacks(sampleViewport);if(preloader!=null){if(isChangingConfigurations()&&reading==null&&preloader.canRetainForeground(current))preloader.detachForeground();else preloader.pause();}if(discussions!=null){discussionInterrupted=discussions.busy();discussions.close();discussions=null;if(discussionInterrupted)loadingMore=false;}super.onStop();
    }
    @Override public void onTrimMemory(int level){super.onTrimMemory(level);PrefetchPolicy.memoryPressure(level);if(level>=TRIM_MEMORY_RUNNING_LOW){if(readerPrefetch!=null)readerPrefetch.trim();images.evictAll();if(repo!=null)repo.releaseArticleMemory();if(preloader!=null)preloader.trim();}}
    @Override protected void onResume(){super.onResume();readingResumed=true;if(topicAhead!=null){topicAhead.resume();prepareTopicAhead();}if(readerPrefetch!=null)readerPrefetch.resume();engagement.visible(hasWindowFocus(),android.os.SystemClock.elapsedRealtime());boolean resume=wasStopped;wasStopped=false;if(discussionInterrupted){discussionInterrupted=false;continuationFailure("加载已暂停，已读回复保留，可重试继续。");}if(current!=null&&resume&&reading==null&&dynamic==null)open(current,false);else if(resume&&reading!=null&&imageOwner!=null&&imageOwner.paused()){if(!imageOwner.matches(current)){open(current,false);return;}boolean interrupted=imageOwner.takeInterrupted();imageOwner.resume();if(interrupted&&readerWeb!=null)reloadInterruptedImages();}}
    @Override protected void onDestroy() { generation++;if(topicAhead!=null)topicAhead.close();if(readerPrefetch!=null)readerPrefetch.close();if(imageOwner!=null){imageOwner.close();imageOwner=null;}cancelPendingArticle();preloadHandler.removeCallbacksAndMessages(null);if(preloader!=null)preloader.close();closeAnswers(); if(imagePreview!=null)imagePreview.dismiss();if(dynamic!=null)dynamic.close();if(readerWeb!=null){SourceSurface.release(readerWeb);readerWeb=null;}repo.close(); super.onDestroy(); }
}
