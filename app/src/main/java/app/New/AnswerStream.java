package app.New;

import android.app.Activity;
import android.os.*;
import android.webkit.*;
import org.json.JSONTokener;
import java.util.*;
import java.util.concurrent.*;
import static app.New.Models.*;

/** A retained source page loads real subsequent answers by scrolling, without exporting cookies. */
final class AnswerStream {
    static final int MAX_ANSWERS=600;
    private static final String LIMIT_NOTICE="当前已保留较多回答，为控制内存暂缓继续追加；已读内容保留，可在来源页继续阅读。";
    private final WebView web;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ExecutorService parser=Executors.newSingleThreadExecutor();
    private final Item item;
    private boolean closed=false,busy=false,started=false;
    private int attempts;
    private int batch,apiPages;
    private boolean apiTried;
    private boolean apiRestricted;
    private String nextApi="";
    private Set<String> previousAnswerIds=Collections.emptySet();
    private String lastSnapshot="";
    private String stopReason="";
    private String stopStatus="";
    private Document accumulated;
    private Repository.Result<Document> callback;
    AnswerStream(Activity activity,Item item){this(activity,item,null);}
    AnswerStream(Activity activity,Item item,WebView loadedSource){
        this.item=item;web=loadedSource==null?new WebView(activity):loadedSource;started=loadedSource!=null;
        // A retained page must keep the UA/session with which it was loaded.
        if(loadedSource==null)SourceSession.configure(activity,item.source,web);
        WebSettings s=web.getSettings();s.setJavaScriptEnabled(true);s.setDomStorageEnabled(true);s.setAllowFileAccess(false);s.setAllowContentAccess(false);s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);s.setMediaPlaybackRequiresUserGesture(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(web,false);
        web.setWebViewClient(new WebViewClient(){@Override public boolean shouldOverrideUrlLoading(WebView w,WebResourceRequest r){return !UrlPolicy.belongs(Source.ZHIHU,r.getUrl().toString());}@Override public void onPageFinished(WebView w,String u){if(busy&&attempts==0)inspect();}@Override public void onReceivedSslError(WebView w,SslErrorHandler h,android.net.http.SslError e){h.cancel();stopStatus="unavailable";stopReason="来源证书异常，已停止续读，已读回答保留。";finish();}});
        web.setDownloadListener((u,a,c,m,n)->{});SourceSurface.attach(activity,web);
    }
    static boolean canReuse(Item item,String loadedUrl) {
        if(!sameQuestion(item,loadedUrl))return false;
        try {
            String requested=java.net.URI.create(item.url).getPath();
            String loaded=java.net.URI.create(loadedUrl).getPath();
            // A single-answer permalink needs a fresh question page to expose the other answers.
            return requested!=null&&requested.matches("/question/\\d+/?")&&loaded!=null
                    &&requested.replaceAll("/$","").equals(loaded.replaceAll("/$",""));
        } catch(Exception invalid) { return false; }
    }
    static boolean sameQuestion(Item item,String loadedUrl) {
        if(item.source!=Source.ZHIHU||!UrlPolicy.belongs(Source.ZHIHU,item.url)||!UrlPolicy.belongs(Source.ZHIHU,loadedUrl))return false;
        try {
            java.util.regex.Pattern pattern=java.util.regex.Pattern.compile("/question/(\\d+)(?:/answer/\\d+)?/?");
            java.util.regex.Matcher requested=pattern.matcher(java.net.URI.create(item.url).getPath());
            java.util.regex.Matcher loaded=pattern.matcher(java.net.URI.create(loadedUrl).getPath());
            return requested.matches()&&loaded.matches()&&requested.group(1).equals(loaded.group(1));
        } catch(Exception invalid) { return false; }
    }
    void more(Document previous,Repository.Result<Document> cb){
        if(!closed&&!busy&&("limit".equals(previous.moreStatus)||answers(previous)+(long)previous.filteredSectionIds.size()>=MAX_ANSWERS)){Document bounded=copy(previous);bounded.moreStatus="limit";bounded.notice=LIMIT_NOTICE;cb.success(bounded);close();return;}
        if(closed||busy)return;busy=true;batch++;apiPages=0;apiTried=false;apiRestricted=false;callback=cb;attempts=0;stopReason="";stopStatus="";lastSnapshot="";accumulated=copy(previous);previousAnswerIds=answerIds(previous);
        main.postDelayed(this::finish,20000);
        if(!started){started=true;String url=item.url.replaceAll("(/question/\\d+).*","$1");main.post(()->{if(!closed&&busy)web.loadUrl(url);});}else inspect();
    }
    private void inspect(){
        if(closed||!busy)return;attempts++;final int run=batch;
        if(!sameQuestion(item,web.getUrl())){leftQuestion();return;}
        web.evaluateJavascript(SourceSnapshot.script(Source.ZHIHU),raw->{
            if(closed||!busy||run!=batch)return;
            parser.execute(()->{
                Document parsed=null;boolean auth=false,wrongPage=false,expanding=false;
                try{Object value=new JSONTokener(raw).nextValue();if(value instanceof String&&((String)value).length()<4*1024*1024){org.json.JSONObject payload=new org.json.JSONObject((String)value);wrongPage=!sameQuestion(item,payload.optString("url"));auth=payload.optBoolean("login");expanding=payload.optBoolean("expanding");if(!wrongPage&&!payload.isNull("html"))parsed=SourceParser.article(Source.ZHIHU,payload.optString("html"),item.url);}}catch(Exception ignored){}
                Document result=parsed;String snapshot=result==null?"":DocumentFingerprint.of(result);boolean needsLogin=auth,wrongSource=wrongPage,waiting=expanding;main.post(()->{
                    if(closed||!busy||run!=batch)return;
                    if(wrongSource||!sameQuestion(item,web.getUrl())){leftQuestion();return;}
                    if(result!=null&&(!mergeWithinBudget(accumulated,result)||"limit".equals(accumulated.moreStatus))){stopStatus="limit";stopReason=LIMIT_NOTICE;finish();return;}
                    if(needsLogin){stopStatus="login";stopReason="知乎要求登录才能继续。请在来源页登录后重新读取，已读回答已保留。";finish();return;}
                    if(waiting){lastSnapshot="";main.postDelayed(this::inspect,1100);return;}
                    // Make even one new answer available once its extracted content settles.
                    // Two equal counts alone cannot distinguish a preview from a growing answer.
                    boolean settled=result!=null&&result.hasContent()&&snapshot.equals(lastSnapshot);
                    lastSnapshot=snapshot;
                    if((hasNewAnswers(accumulated,previousAnswerIds)&&settled)||attempts>=12){finish();return;}
                    if(attempts>=3&&!apiTried){apiTried=true;requestApi(run);return;}
                    web.evaluateJavascript("(()=>{const more=document.querySelector('.Question-mainColumn .ViewAll');if(more&&/查看剩余|查看全部/.test(more.innerText)){more.click();return 'more'}const b=[...document.querySelectorAll('button.ContentItem-more')].find(e=>/阅读全文|展开/.test(e.innerText));if(b)b.click();window.scrollTo(0,document.documentElement.scrollHeight);return 'scroll'})()",null);
                    main.postDelayed(this::inspect,1100);
                });
            });
        });
    }
    private void requestApi(int run){
        if(closed||!busy||run!=batch)return;
        String url=nextApi.isEmpty()?ZhihuAnswers.first(item):nextApi;
        if(url.isEmpty()||!sameQuestion(item,web.getUrl())){leftQuestion();return;}
        apiPages++;
        // Keep credentials inside the source WebView. Never export cookies or execute remote HTML.
        String script="(function(){if(window.__qrAnswerRequest)window.__qrAnswerRequest.abort();var x=new XMLHttpRequest();window.__qrAnswerRequest=x;window.__qrAnswerPage=null;x.open('GET',"+org.json.JSONObject.quote(url)+",true);x.timeout=6500;x.onload=function(){if(window.__qrAnswerRequest===x)window.__qrAnswerPage={status:x.status,body:x.responseText.length<4194304?x.responseText:''};};x.onerror=x.ontimeout=function(){if(window.__qrAnswerRequest===x)window.__qrAnswerPage={status:0,body:''};};x.send();})()";
        web.evaluateJavascript(script,ignored->{if(!closed&&busy&&run==batch)main.postDelayed(()->pollApi(run,0),250);});
    }
    private void pollApi(int run,int polls){
        if(closed||!busy||run!=batch)return;
        if(!sameQuestion(item,web.getUrl())){leftQuestion();return;}
        web.evaluateJavascript("JSON.stringify({url:location.href,page:window.__qrAnswerPage||null})",raw->{
            if(closed||!busy||run!=batch)return;
            try{
                Object decoded=new JSONTokener(raw).nextValue();org.json.JSONObject envelope=new org.json.JSONObject((String)decoded);
                if(!sameQuestion(item,envelope.optString("url"))){leftQuestion();return;}
                org.json.JSONObject payload=envelope.optJSONObject("page");
                if(payload==null&&polls<28){main.postDelayed(()->pollApi(run,polls+1),250);return;}
                if(payload==null||payload.optInt("status")!=200){
                    // An unsigned fallback API can be rejected even in a logged-in page.
                    // Let the site's own UI continue loading instead of declaring logout.
                    if(payload!=null&&(payload.optInt("status")==401||payload.optInt("status")==403))apiRestricted=true;
                    inspect();return;
                }
                String body=payload.optString("body");
                parser.execute(()->{
                    Document page=null;String next="";boolean end=false,valid=false;
                    try{org.json.JSONObject data=new org.json.JSONObject(body);page=ZhihuAnswers.parse(item,data);org.json.JSONObject paging=data.optJSONObject("paging");if(paging!=null){end=paging.optBoolean("is_end");next=ZhihuAnswers.next(item,paging.optString("next"));}valid=true;}catch(Exception ignored){}
                    Document result=page;String cursor=next;boolean ended=end,okay=valid;
                    main.post(()->{
                        if(closed||!busy||run!=batch)return;
                        if(!sameQuestion(item,web.getUrl())){leftQuestion();return;}
                        if(!okay){inspect();return;}
                        if(!mergeWithinBudget(accumulated,result)||"limit".equals(accumulated.moreStatus)){stopStatus="limit";stopReason=LIMIT_NOTICE;finish();return;}
                        boolean advanced=!cursor.isEmpty()&&!cursor.equals(nextApi);if(advanced)nextApi=cursor;
                        if(ended){stopStatus="end";stopReason="来源已返回本次可见回答的末页，共保留 "+answers(accumulated)+" 条。登录状态或来源内容变化后可重试。";finish();}
                        else if(hasNewAnswers(accumulated,previousAnswerIds))finish();
                        else if(advanced&&apiPages<3)requestApi(run);
                        else inspect();
                    });
                });
            }catch(Exception invalid){inspect();}
        });
    }
    private void leftQuestion(){stopStatus="unavailable";stopReason="来源页面已离开当前问题，已读回答保留。请重新读取后继续。";finish();}
    private void finish(){
        if(closed||!busy)return;busy=false;main.removeCallbacksAndMessages(null);
        if(stopReason.isEmpty()&&apiRestricted&&!hasNewAnswers(accumulated,previousAnswerIds)){
            stopStatus="restricted";stopReason="来源本轮未提供更多回答，已读回答保留。这不表示登录已失效，可稍后重试或打开来源页继续阅读。";
        }
        accumulated.moreStatus=stopReason.isEmpty()?"loaded":stopStatus;int count=answers(accumulated);
        accumulated.notice=!stopReason.isEmpty()?stopReason:!hasNewAnswers(accumulated,previousAnswerIds)?"本次没有新增回答。已保留 "+count+" 条回答，请点「加载下一批回答」重试；未取得新内容不等于已读完全部回答。":"已加载 "+count+" 条回答。可继续下滑或点「加载下一批回答」；未取得新内容不等于已读完全部回答。";
        if(accumulated.unsupportedVideo)accumulated.notice+=" 原文包含视频；New 仅整理文字和图片，视频可在来源页观看。";
        if(accumulated.filteredVideos>0)accumulated.notice+=" "+VideoPolicy.filteredNotice(accumulated.filteredVideos);
        callback.success(accumulated);
        if("limit".equals(stopStatus))close();
    }
    static int answers(Document d){int n=0;for(Section s:d.sections)if(s.answer)n++;return n;}
    static Set<String> answerIds(Document d){Set<String> ids=new HashSet<>();for(Section s:d.sections)if(s.answer&&!d.filteredSectionIds.contains(s.id))ids.add(s.id);return ids;}
    /** Removal of a newly classified video can offset additions; net size is not progress. */
    static boolean hasNewAnswers(Document d,Set<String> previous){for(String id:answerIds(d))if(!previous.contains(id))return true;return false;}
    static boolean mergeWithinBudget(Document into,Document from){
        Document proposed=copy(into);merge(proposed,from);
        if(answers(proposed)+(long)proposed.filteredSectionIds.size()>MAX_ANSWERS||DocumentSize.estimate(proposed)>ArticleDiskCache.MAX_ENTRY||!DocumentSize.serializationFits(proposed,ArticleDiskCache.MAX_ENTRY)){
            into.moreStatus="limit";into.notice=LIMIT_NOTICE;return false;
        }
        into.sections.clear();into.sections.addAll(proposed.sections);into.blocks.clear();into.blocks.addAll(proposed.blocks);
        into.videos.clear();into.videos.addAll(proposed.videos);into.videoUrl=proposed.videoUrl;into.videoPoster=proposed.videoPoster;
        into.unsupportedVideo=proposed.unsupportedVideo;into.videoTopic=proposed.videoTopic;into.filteredVideos=proposed.filteredVideos;into.filteredSectionIds.clear();into.filteredSectionIds.addAll(proposed.filteredSectionIds);
        if(answers(into)+(long)into.filteredSectionIds.size()>=MAX_ANSWERS){into.moreStatus="limit";into.notice=LIMIT_NOTICE;}return true;
    }
    static Document copy(Document d){Document n=new Document();n.title=d.title;n.byline=d.byline;n.url=d.url;n.topic=d.topic;n.topicBodies.putAll(d.topicBodies);n.notice=d.notice;n.nextUrl=d.nextUrl;n.moreStatus=d.moreStatus;n.videoPoster=d.videoPoster;n.videoUrl=d.videoUrl;n.videos.addAll(d.videos);n.videoTopic=d.videoTopic;n.metadataHash=d.metadataHash;n.discussionPage=d.discussionPage;n.virtualDiscussion=d.virtualDiscussion;n.tiebaReplyRevision=d.tiebaReplyRevision;n.hupuBodyRevision=d.hupuBodyRevision;n.cachedAt=d.cachedAt;n.cachedSession=d.cachedSession;n.cachedNamespace=d.cachedNamespace;n.unsupportedVideo=d.unsupportedVideo;n.filteredVideo=d.filteredVideo;n.loginRequired=d.loginRequired;n.sourceUnavailable=d.sourceUnavailable;n.filteredVideos=d.filteredVideos;n.filteredSectionIds.addAll(d.filteredSectionIds);n.blocks.addAll(d.blocks);n.sections.addAll(d.sections);n.related.addAll(d.related);return n;}
    static void merge(Document into,Document from){
        String question=ZhihuAnswers.questionId(into.url);boolean sameQuestion=!question.isEmpty()&&question.equals(ZhihuAnswers.questionId(from.url));
        if(into.videos.isEmpty()&&(!into.videoUrl.isEmpty()||!into.videoPoster.isEmpty())&&!from.videos.isEmpty())ReaderMedia.add(into,into.videoUrl,into.videoPoster);
        for(VideoAttachment video:from.videos)ReaderMedia.add(into,video.url,video.poster);
        if(from.videos.isEmpty()&&(!from.videoUrl.isEmpty()||!from.videoPoster.isEmpty())&&!into.videos.isEmpty())ReaderMedia.add(into,from.videoUrl,from.videoPoster);
        if(into.videoPoster.isEmpty())into.videoPoster=from.videoPoster;
        if(into.videoUrl.isEmpty())into.videoUrl=from.videoUrl;
        into.unsupportedVideo|=from.unsupportedVideo;into.videoTopic|=from.videoTopic;
        into.filteredSectionIds.addAll(from.filteredSectionIds);
        into.filteredVideos=Math.max(Math.max(into.filteredVideos,from.filteredVideos),into.filteredSectionIds.size());
        into.sections.removeIf(s->into.filteredSectionIds.contains(s.id));
        for(Section s:from.sections){
            if(into.filteredSectionIds.contains(s.id))continue;
            if(sameQuestion&&!s.answer&&s.label.equals("问题补充")&&s.id.equals("zhihu-question-"+question)){
                int first=-1;Section best=s;
                for(int i=0;i<into.sections.size();i++){Section old=into.sections.get(i);if(old.answer||!old.label.equals("问题补充"))continue;if(first<0)first=i;if(length(old)>length(best))best=old;}
                if(first>=0){Section anchor=into.sections.get(first),updated=new Section(anchor.id,best.label,false);updated.blocks.addAll(best.blocks);updated.continuationUrl=best.continuationUrl;updated.sourcePostId=best.sourcePostId;into.sections.set(first,updated);for(int i=into.sections.size()-1;i>first;i--)if(!into.sections.get(i).answer&&into.sections.get(i).label.equals("问题补充"))into.sections.remove(i);continue;}
            }
            int existing=-1;for(int i=0;i<into.sections.size();i++)if(into.sections.get(i).id.equals(s.id)){existing=i;break;}if(existing<0)into.sections.add(s);else if(length(s)>length(into.sections.get(existing)))into.sections.set(existing,s);
        }
        into.blocks.clear();for(Section s:into.sections)into.blocks.addAll(s.blocks);
    }
    private static int length(Section s){int n=0;for(Block b:s.blocks)n+=b.value.length();return n;}
    boolean busy(){return busy;}
    void close(){if(closed)return;closed=true;busy=false;main.removeCallbacksAndMessages(null);parser.shutdownNow();SourceSurface.release(web);}
}
