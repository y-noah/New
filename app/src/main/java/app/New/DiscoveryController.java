package app.New;

import android.app.Activity;
import android.os.*;
import app.New.discovery.*;
import org.json.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import static app.New.Models.*;

/** Owns foreground collection and frozen feeds. */
final class DiscoveryController implements AutoCloseable {
    interface Listener {
        default void nativeShellReady(){}
        default void previewReady(){}
        default void videoRemoved(Source source){}
        void feed(List<FeedStore.Row> rows,int position,int offset,boolean newest);
        void sources(Map<Source,JSONObject> states);
        void state(boolean loading,boolean updateAvailable);
        void error(String message);
        default void refreshWork(boolean running){}
        default void exhausted(boolean value){}
        default void prepareTopics(List<FeedStore.Row> candidates){}
        default boolean preparesTopics(){return false;}
        default void newPresentation(){}
        /** Completes in the same frame as the accepted home list is drawn. */
        default void beforeFeedDraw(Runnable complete){complete.run();}
        default int feedCapacity(List<FeedStore.Row> candidates){return FeedBatch.SIZE;}
    }
    private final Activity activity;
    private final Listener listener;
    private final ExecutorService storage=Executors.newSingleThreadExecutor();
    private volatile long searchRequest;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final FeedStore store;
    private final HotSourceCollector collector;
    private final DiscoveryWarmup preloader;
    private final ImagePreloader imagePreloader;
    private int viewport;
    private int visibleCount=1;
    private boolean viewportMoved;
    private final PrefetchWindow cacheWindow=new PrefetchWindow();
    private final FeedReserve reserve=new FeedReserve();
    private int recommendationPages=RecommendationWindow.DEFAULT_PAGES;
    private final FeedReadiness readiness=new FeedReadiness();
    private final Set<String> verifying=new HashSet<>();
    private List<Item> deferredPublication;
    private Snapshot admission;
    private boolean admissionAnchor,admissionCommitting,refreshAdmission,refreshAdmissionRecovered;
    private long refreshAdmissionStarted,refreshRequestedAt;
    private int refreshAdmissionGoal;
    private static final long REFRESH_FILL_MS=300,REFRESH_RECOVER_MS=650,REFRESH_LIMIT_MS=2_400;
    private final Runnable refreshAdmissionTick=this::tryAdmission;
    private final Runnable refreshAdmissionTimeout=this::expireRefreshAdmissionIfDue;
    private static final long FIRST_SCREEN_FILL_MS=400,FIRST_SCREEN_WAIT_MS=2_400;
    private long firstScreenAdmissionStarted=-1;
    private final Runnable firstScreenTimeout=this::tryAdmission;

    private long admissionEpoch;
    private Runnable afterAdmission=()->{};
    private boolean cacheOffline(){return ReadingNetwork.offline(activity);}
    private long cacheAge(){return ArticleDiskCache.MAX_AGE;}
    private String bodyScope(HotCandidate candidate){return new ArticleSession(activity,candidate.readerItem()).scopeIdentity();}
    private List<FeedStore.Row> availableBodies(List<FeedStore.Row> ranked){
        List<FeedStore.Row> result=new ArrayList<>();long now=System.currentTimeMillis();
        for(FeedStore.Row row:ranked)if(!readiness.hasFailure(row.candidate,now)||!readiness.failed(row.candidate,bodyScope(row.candidate),now))result.add(row);
        return result;
    }
    private List<FeedStore.Row> admissionPool(){
        if(admission==null)return Collections.emptyList();
        List<FeedStore.Row> result=new ArrayList<>();
        for(FeedStore.Row row:availableBodies(SourceFilter.apply(admission.rows,admission.info.optString("filter")))){
            result.add(row);
            if(!refreshAdmission&&result.size()==Math.min(windowSize(),FeedReserve.CAPACITY))break;
        }
        return result;
    }
    private void bodyFailed(Item item){
        HotCandidate candidate=preparedCandidate(item);if(candidate==null)return;
        readiness.failed(FeedReadiness.key(candidate),bodyScope(candidate),System.currentTimeMillis());
        main.post(()->ArticleSessionSnapshot.run(()->{if(!closed){if(admission==null){reserve.stage(availableBodies(allRows),sourceFilter);stageNextPage();}cacheAcceptedBatch(false);tryAdmission();}}));
    }
    String bodyPreview(HotCandidate candidate){
        return readiness.preview(candidate,this::bodyScope,System.currentTimeMillis(),cacheAge());
    }
    private static String preview(HotCandidate candidate,Document doc){
        return ArticleVersion.matches(candidate.readerItem(),doc)&&ArticleReadHistory.readable(doc)
                ?ArticleText.preview(candidate.title,doc):"";
    }
    private static final class CachedProof {
        final HotCandidate candidate;final String scope,preview;final long at;
        CachedProof(HotCandidate candidate,String scope,ArticleDiskCache.Hit hit){
            this.candidate=candidate;this.scope=scope;at=hit.at;preview=preview(candidate,hit.document);
        }
    }
    /** Local cache restore is allowed before speculative/network resource policy. */
    private void restoreAdmission(){
        if(admission==null||ReaderStartup.pending())return;
        ArticleSessionSnapshot.run(this::restoreAdmissionSnapshot);
    }
    private void restoreAdmissionSnapshot(){
        long request=admissionEpoch;boolean offline=cacheOffline();
        ArticleDiskCache disk=new ArticleDiskCache(activity);String namespace=disk.namespace();
        List<FeedStore.Row> pool=admissionPool();
        boolean firstScreen=firstScreenAdmissionStarted>=0;
        List<FeedStore.Row> target=refreshAdmission||firstScreen?pool
                :readiness.targets(pool,this::bodyScope,System.currentTimeMillis());
        int goal=refreshAdmission?refreshAdmissionGoal:Math.min(FeedBatch.SIZE,target.size());
        long deadline=refreshAdmission?refreshDeadlineStart()+REFRESH_LIMIT_MS:Long.MAX_VALUE;
        long observedAt=System.currentTimeMillis(),maxAge=cacheAge();
        Map<String,String> sessions=new HashMap<>();
        List<FeedStore.Row> unknown=new ArrayList<>();
        for(FeedStore.Row row:target){
            HotCandidate candidate=row.candidate;
            String session=ArticleDiskCache.session(candidate.originalUrl);
            if(readiness.ready(candidate,namespace+"\n"+session,observedAt,maxAge))goal--;
            else{unknown.add(row);sessions.put(candidate.id,session);}
        }
        int proofGoal=Math.max(0,goal);
        work(()->{
            List<CachedProof> found=new ArrayList<>();
            for(FeedStore.Row row:unknown){
                if(found.size()>=proofGoal||SystemClock.elapsedRealtime()>=deadline)break;
                HotCandidate candidate=row.candidate;
                String session=sessions.get(candidate.id);
                long now=System.currentTimeMillis();
                ArticleDiskCache.Hit hit=disk.read(candidate.originalUrl,namespace,session,offline,now);
                if(hit!=null&&TopicBundle.initialReady(hit.document)&&ArticleText.hasOpeningPost(candidate.readerItem(),hit.document)
                        &&ArticleVersion.readableCached(candidate.readerItem(),hit.document,now,offline))
                    found.add(new CachedProof(candidate,namespace+"\n"+session,hit));
            }
            return found;
        },found->{
            if(request!=admissionEpoch||admission==null||expireRefreshAdmissionIfDue())return;
            for(CachedProof proof:found)if(proof.scope.equals(bodyScope(proof.candidate)))readiness.persisted(FeedReadiness.key(proof.candidate),proof.scope,proof.at,proof.preview);
            tryAdmission();if(admission!=null&&!admissionCommitting)cacheAcceptedBatch(true);
        });
    }
    private long refreshDeadlineStart(){return refreshRequestedAt>0?refreshRequestedAt:refreshAdmissionStarted;}
    private boolean expireRefreshAdmissionIfDue(){
        if(!explicitRefreshRunning||refreshDeadlineStart()==0
                ||SystemClock.elapsedRealtime()-refreshDeadlineStart()<REFRESH_LIMIT_MS)return false;
        return keepCurrentPage();
    }
    private boolean keepCurrentPage(){
        android.util.Log.d("NewFeedRefresh","kept current page rows="+rows.size()+" waitMs="
                +(SystemClock.elapsedRealtime()-refreshDeadlineStart()));
        cancelExplicitRefresh();
        state();
        listener.error("暂无足够可读的新内容，已保留当前页");
        if(autoRefresh&&foreground&&feedPage&&!loading
                &&SystemClock.elapsedRealtime()-lastPoolRefresh>=45_000&&!cacheOffline())refresh();
        return true;
    }
    private void finishRefreshAdmission(){
        refreshAdmission=false;
        main.removeCallbacks(refreshAdmissionTick);
        main.removeCallbacks(refreshAdmissionTimeout);
    }
    private void finishFirstScreenAdmission(){
        firstScreenAdmissionStarted=-1;
        main.removeCallbacks(firstScreenTimeout);
    }
    private List<FeedStore.Row> preparedPage(List<FeedStore.Row> pool,long now,int limit){
        List<FeedStore.Row> prepared=new ArrayList<>();
        for(FeedStore.Row row:pool){
            HotCandidate candidate=row.candidate;
            if(readiness.hasReady(candidate,now,cacheAge())
                    &&readiness.ready(candidate,bodyScope(candidate),now,cacheAge())){
                prepared.add(row);
                if(prepared.size()==limit)break;
            }
        }
        return prepared;
    }
    private boolean canReadOnDemand(HotCandidate candidate,long now){
        Source source=candidate.source;
        if(!UrlPolicy.belongs(source,candidate.originalUrl)
                ||readiness.hasFailure(candidate,now)&&readiness.failed(candidate,bodyScope(candidate),now))return false;
        if(source==Source.HUPU||source==Source.V2EX)return false;
        if(source==Source.ZHIHU)return SourceSession.authenticatedZhihu(candidate.originalUrl);
        if(source==Source.WEIBO)return SourceSession.authenticatedWeibo(candidate.originalUrl);
        return source!=Source.BAIDU&&source!=Source.TIEBA&&!SourceSession.usesWeb(activity,candidate.readerItem());
    }
    private void fillOnDemand(List<FeedStore.Row> target,List<FeedStore.Row> pool,int goal,
            long now,Set<String> onDemand){
        if(target.size()>=goal||cacheOffline())return;
        Set<String> selected=new HashSet<>();
        for(FeedStore.Row row:target)selected.add(row.eventId);
        for(FeedStore.Row row:pool){
            if(selected.add(row.eventId)&&canReadOnDemand(row.candidate,now)){
                target.add(row);
                onDemand.add(row.eventId);
                if(target.size()==goal)break;
            }
        }
    }
    private void tryAdmission(){
        if(expireRefreshAdmissionIfDue()||admission==null||admissionCommitting||closed||!foreground||!feedPage||ReaderStartup.pending())return;
        ArticleSessionSnapshot.run(this::tryAdmissionSnapshot);
    }
    private void tryAdmissionSnapshot(){
        List<FeedStore.Row> pool=admissionPool();
        List<FeedStore.Row> target;
        Set<String> onDemand=new HashSet<>();
        if(refreshAdmission){
            long now=System.currentTimeMillis(),elapsed=SystemClock.elapsedRealtime()-refreshDeadlineStart();
            boolean readyPrefix=admission.preordered&&pool.size()>=refreshAdmissionGoal
                    &&readiness.complete(pool.subList(0,refreshAdmissionGoal),this::bodyScope,now,cacheAge());
            target=readyPrefix?new ArrayList<>(pool.subList(0,refreshAdmissionGoal)):preparedPage(pool,now,pool.size());
            if(!readyPrefix&&(admission.preordered||elapsed>=REFRESH_FILL_MS||target.size()>=refreshAdmissionGoal)){
                fillOnDemand(target,pool,pool.size(),now,onDemand);
                if("all".equals(sourceFilter)&&!newest){
                    Set<FeedStore.Row> eligible=new HashSet<>(target);
                    target.clear();
                    for(FeedStore.Row row:pool)if(eligible.contains(row))target.add(row);
                }
            }
            if(target.size()<refreshAdmissionGoal||target.isEmpty()){
                main.removeCallbacks(refreshAdmissionTick);
                if(!refreshAdmissionRecovered){
                    if(pool.isEmpty()||pool.size()<refreshAdmissionGoal||elapsed>=REFRESH_RECOVER_MS)recoverRefreshSupply();
                    else{
                        long nextTick=elapsed<REFRESH_FILL_MS?REFRESH_FILL_MS:REFRESH_RECOVER_MS;
                        main.postDelayed(refreshAdmissionTick,Math.max(1,nextTick-elapsed));
                    }
                }
                return;
            }
        }else if(firstScreenAdmissionStarted>=0){
            long now=System.currentTimeMillis(),elapsed=SystemClock.elapsedRealtime()-firstScreenAdmissionStarted;
            target=preparedPage(pool,now,FeedBatch.SIZE);
            int desired=Math.min(FeedBatch.SIZE,pool.size());
            if(elapsed>=FIRST_SCREEN_FILL_MS)fillOnDemand(target,pool,desired,now,onDemand);
            boolean timedOut=elapsed>=FIRST_SCREEN_WAIT_MS;
            if(target.isEmpty()&&(pool.isEmpty()||timedOut)){
                finishFirstScreenAdmission();
                admission=null;admissionEpoch++;afterAdmission=()->{};
                state();listener.feed(Collections.emptyList(),0,0,newest);
                listener.error("暂未准备好可读正文，请刷新后重试");return;
            }
            if(target.isEmpty()||!timedOut&&target.size()<Math.min(FeedBatch.SIZE,pool.size()))return;
        }else{
            target=readiness.targets(pool,this::bodyScope,System.currentTimeMillis());
            if(!readiness.complete(target,this::bodyScope,System.currentTimeMillis(),cacheAge()))return;
        }
        if(expireRefreshAdmissionIfDue())return;
        Snapshot pendingAdmission=admission;long request=admissionEpoch;boolean offline=cacheOffline();admissionCommitting=true;
        ArticleDiskCache disk=new ArticleDiskCache(activity);String namespace=disk.namespace();Map<String,String> sessions=new HashMap<>();
        for(FeedStore.Row row:target)if(!onDemand.contains(row.eventId))
            sessions.put(row.candidate.id,ArticleDiskCache.session(row.candidate.originalUrl));
        List<FeedStore.Row> chosen=new ArrayList<>(),proofTarget=new ArrayList<>();
        List<HotCandidate> missing=new ArrayList<>();
        boolean explicit=refreshAdmission;
        int goal=explicit?refreshAdmissionGoal:target.size();
        String mode=pendingAdmission.info.optString("mode"),filter=pendingAdmission.info.optString("filter");
        long deadline=explicit?refreshDeadlineStart()+REFRESH_LIMIT_MS:Long.MAX_VALUE;
        long queued=SystemClock.elapsedRealtime();
        work(()->{
            if(SystemClock.elapsedRealtime()>=deadline)return new Snapshot();
            boolean balanced=explicit&&"all".equals(filter)&&!"newest".equals(mode);
            List<FeedStore.Row> ordered=balanced&&!(pendingAdmission.preordered&&pendingAdmission.rows.size()>=target.size()&&target.equals(pendingAdmission.rows.subList(0,target.size())))
                    ?store.orderAdmissionPage(target,filter,mode,System.currentTimeMillis()):target;
            if(balanced&&!onDemand.isEmpty()){
                Set<String> ready=new HashSet<>();
                for(FeedStore.Row row:ordered)if(!onDemand.contains(row.eventId))ready.add(row.eventId);
                ordered=FeedReserve.preferReadyWithinSources(ordered,ready);
            }
            chosen.addAll(FeedBatch.first(ordered,goal));
            long checking=SystemClock.elapsedRealtime();
            for(FeedStore.Row row:chosen){
                if(onDemand.contains(row.eventId))continue;
                if(SystemClock.elapsedRealtime()>=deadline)return new Snapshot();
                proofTarget.add(row);
                HotCandidate candidate=row.candidate;
                if(!disk.verified(candidate.readerItem(),namespace,sessions.get(candidate.id),offline,System.currentTimeMillis())){
                    missing.add(candidate);
                }
            }
            if(!missing.isEmpty()||SystemClock.elapsedRealtime()>=deadline)return new Snapshot();
            long committing=SystemClock.elapsedRealtime();
            long id=store.admitPrepared(mode,filter,pendingAdmission.rows,chosen,System.currentTimeMillis());
            if(id<=0)return new Snapshot();
            if(!explicit)return read(id);
            // Keep the same verified objects instead of decoding the entire SQLite snapshot again.
            Snapshot result=new Snapshot();
            result.id=id;result.info=store.snapshotInfo(id);result.pages=store.recommendationPages();
            result.rows=store.unread(FeedStore.admissionOrder(pendingAdmission.rows,chosen));
            result.future=SourceFilter.apply(store.unpresented(result.rows,System.currentTimeMillis()),filter);
            result.remaining=result.future.size();
            android.util.Log.d("NewFeedRefresh","plan="+(queued-(deadline-REFRESH_LIMIT_MS))+" queue="+(checking-queued)
                    +" proof="+(committing-checking)+" db="+(SystemClock.elapsedRealtime()-committing));
            return result;
        },accepted->{
            if(request!=admissionEpoch||expireRefreshAdmissionIfDue())return;
            admissionCommitting=false;if(!foreground||!feedPage)return;
            if(!missing.isEmpty()){
                for(HotCandidate candidate:missing)readiness.forget(candidate,namespace+"\n"+sessions.get(candidate.id));
                viewport(viewport);if(refreshAdmission||firstScreenAdmissionStarted>=0)tryAdmission();return;
            }
            if(accepted.info==null){admission=null;afterAdmission=()->{};finishFirstScreenAdmission();cancelExplicitRefresh();prepare(rows.isEmpty());return;}
            // Cookies and freshness can change while storage commits. Recheck at publication.
            long now=System.currentTimeMillis();
            if(!proofTarget.isEmpty()&&!readiness.complete(proofTarget,this::bodyScope,now,cacheAge())
                    ||chosen.stream().anyMatch(row->onDemand.contains(row.eventId)
                            &&(cacheOffline()||!canReadOnDemand(row.candidate,now)))){
                tryAdmission();return;
            }
            List<FeedStore.Row> unread=latestUnread(accepted.rows);
            if(refreshAdmission){
                Set<String> prepared=new HashSet<>();
                for(FeedStore.Row row:chosen)prepared.add(FeedReadiness.key(row.candidate));
                List<FeedStore.Row> eligible=SourceFilter.apply(unread,sourceFilter);
                if(eligible.stream().filter(row->prepared.contains(FeedReadiness.key(row.candidate))).count()<refreshAdmissionGoal){
                    admission=accepted;
                    restoreAdmission();cacheAcceptedBatch(true);
                    return;
                }
            }
            if(expireRefreshAdmissionIfDue())return;
            boolean anchor=admissionAnchor;Runnable drawn=afterAdmission;admission=null;afterAdmission=()->{};
            finishRefreshAdmission();finishFirstScreenAdmission();
            if(explicitRefreshRunning){this.anchor="";position=0;offset=0;listener.newPresentation();}

            for(FeedStore.Row row:chosen)accepted.admittedKeys.add(FeedReadiness.key(row.candidate));
            publish(accepted,anchor,unread);
            if(explicitRefreshRunning)android.util.Log.d("NewFeedRefresh",
                    "page rows="+rows.size()+" cached="+proofTarget.size()+" waitMs="+(SystemClock.elapsedRealtime()-refreshDeadlineStart())
                            +" planned="+pendingAdmission.preordered+" platforms="+rows.stream().map(row->row.candidate.source.name()).distinct().toList());
            listener.beforeFeedDraw(drawn);
            if(bodySupplyQueued){cancelBodySupply();queueBodySupply();}
        });
    }
    private void recoverRefreshSupply(){
        Snapshot next=admission;
        long request=explicitRefreshEpoch,epoch=admissionEpoch;
        String filter=SourceFilter.source(next.info.optString("filter"));
        String mode=next.info.optString("mode");
        long sourceVersion=next.info.optLong("sourceVersion");
        int limit=windowSize();
        List<FeedStore.Row> staged=new ArrayList<>(next.rows);
        if(reserveSourceVersion==sourceVersion)staged.addAll(reserve.plan(filter));
        if(visibleSourceVersion==sourceVersion&&visibleMode.equals(mode))staged.addAll(allRows);
        Set<String> showing=new HashSet<>();
        for(FeedStore.Row row:rows)for(HotCandidate member:row.entries)showing.add(member.id);
        refreshAdmissionRecovered=true;
        admissionCommitting=true;
        work(()->{
            staged.addAll(store.recentRefreshRows(filter,mode,limit));
            // An exhausted recommendation window can have too few usable rows
            // even when freshly collected sources still have unread candidates.
            if(store.version("sources")==sourceVersion){
                List<FeedStore.Row> fresh=CandidateOrder.arrange(store.candidates(RecommendationWindow.POOL_SIZE,0),"newest".equals(mode));
                staged.addAll("newest".equals(mode)?fresh:FeedSourceBalance.spread(fresh));
            }
            List<FeedStore.Row> merged=new ArrayList<>();
            Set<String> used=new HashSet<>(showing),events=new HashSet<>();
            for(FeedStore.Row row:SourceFilter.apply(store.unread(staged),filter)){
                if(events.contains(row.eventId)||row.entries.stream().anyMatch(member->used.contains(member.id)))continue;
                merged.add(row);
                events.add(row.eventId);
                for(HotCandidate member:row.entries)used.add(member.id);
                if(merged.size()==limit)break;
            }
            return merged;
        },merged->{
            if(request!=explicitRefreshEpoch||epoch!=admissionEpoch||admission!=next||expireRefreshAdmissionIfDue())return;
            admissionCommitting=false;
            if(merged.size()<refreshAdmissionGoal&&!loading){keepCurrentPage();return;}
            next.rows=merged;next.preordered=false;
            android.util.Log.d("NewFeedRefresh","local fallback rows="+merged.size()+" need="+refreshAdmissionGoal);
            tryAdmission();
            if(admission==next&&!admissionCommitting)restoreAdmission();
        },()->request==explicitRefreshEpoch&&epoch==admissionEpoch);
    }
    private long reserveSourceVersion=-1,reserveRequest,lastPoolRefresh=SystemClock.elapsedRealtime();
    private final Runnable poolUpdate=this::updatePoolIfDue;
    private void armPoolUpdate(){
        main.removeCallbacks(poolUpdate);
        if(autoRefresh&&!closed&&foreground&&feedPage)main.postDelayed(poolUpdate,Math.max(1000,FeedReserve.UPDATE_MS-(SystemClock.elapsedRealtime()-lastPoolRefresh)));
    }
    private void updatePoolIfDue(){
        if(closed||!foreground||!feedPage||!autoRefresh)return;
        if(SystemClock.elapsedRealtime()-lastPoolRefresh<FeedReserve.UPDATE_MS){armPoolUpdate();return;}
        if(!ready||loading||interacting||explicitRefreshRunning||ReaderStartup.pending()||!PrefetchPolicy.restriction(activity).isEmpty()){main.postDelayed(poolUpdate,5000);return;}
        prefetchBudget.reserve(SystemClock.elapsedRealtime(),warmupLimit());watchCachePolicy();armPrefetchExpiry();refresh();
    }
    private void stageReserve(long id){
        long request=++reserveRequest;int generation=feedGeneration;
        work(()->read(id),next->{
            if(request!=reserveRequest||generation!=feedGeneration||closed||!foreground||next.info==null)return;
            if(!SourceFilter.source(sourceFilter).equals(SourceFilter.source(next.info.optString("filter"))))return;
            if(reserveSourceVersion!=next.info.optLong("sourceVersion"))reserve.clear();
            reserveSourceVersion=next.info.optLong("sourceVersion");
            reserve.stage(availableBodies(next.future),sourceFilter);if(next.remaining>0)exhausted(false);else if(pending==id){pending=0;state();}stageNextPage();cacheAcceptedBatch(false);
        });
    }
    private boolean feedPage=true;
    private boolean clearingBodies,bodySupplyQueued;
    private final Runnable preparedSupply=this::flushBodySupply;
    private long prefetchEpoch,spaceCheckedAt;
    private String cacheBatchKey="";
    private boolean cachePublicationChanged;
    private DataStorageBudget.FreeSpace storageSpace;
    private final ActionPrefetchBudget prefetchBudget=new ActionPrefetchBudget();
    private PrefetchPolicy.Watch cachePolicy;
    private void watchCachePolicy(){
        if(cachePolicy!=null)return;
        cachePolicy=new PrefetchPolicy.Watch(activity,reason->{main.removeCallbacks(expirePrefetch);expireCache();});cachePolicy.start();
    }
    private void stopCachePolicy(){if(cachePolicy!=null){cachePolicy.close();cachePolicy=null;}}
    private final Runnable expirePrefetch=this::expireCache;
    private void expireCache(){prefetchBudget.clear();stopCachePolicy();pausePreload();
        if(admission!=null){admission=null;admissionEpoch++;admissionCommitting=false;afterAdmission=()->{};cancelExplicitRefresh();state();listener.error(this.rows.isEmpty()?"正文尚未准备好，请稍后刷新":"下一轮尚未准备好，当前内容保留");}
        }
    private boolean prefetchScheduled;
    private final Runnable prefetch=()->{prefetchScheduled=false;prefetchWindow();};
    private void schedulePrefetchTick(long delay){
        if(!prefetchScheduled)prefetchScheduled=main.postDelayed(prefetch,delay);
    }
    private void cancelPrefetchTick(){
        main.removeCallbacks(prefetch);
        prefetchScheduled=false;
    }
    private final boolean autoRefresh;
    private boolean closed,foreground,ready,autoStarted,loading,newest;
    private long snapshot,pending;
    private long visibleSourceVersion;
    private volatile int feedGeneration;
    private volatile long progressEpoch;
    private long explicitRefreshEpoch;
    private boolean explicitRefreshRunning,recommendationExhausted;
    private boolean interacting;
    // Coalesce fast sources without waiting for the slowest source. Existing
    // visible cards still change only through the explicit pending-update path.
    private final Runnable partialSupply=()->{if(!closed&&foreground)prepare(false);};
    private String anchor="";
    private int position,offset;
    private List<FeedStore.Row> rows=Collections.emptyList();
    private List<FeedStore.Row> allRows=Collections.emptyList();
    private volatile String sourceFilter="all";
    private String visibleMode="cold";
    private Map<Source,JSONObject> states=new EnumMap<>(Source.class);
    // Prepared while the current page is being read. Never activate or mark it shown here.
    private Snapshot staged;
    private List<FeedStore.Row> stagedFrom;
    private long stageTicket;
    private void stageNextPage(){
        staged=null;
        long ticket=++stageTicket;
        List<FeedStore.Row> plan=reserve.future();
        if(!foreground||!autoRefresh||recommendationPages<2||newest||!"all".equals(sourceFilter))return;
        long version=reserveSourceVersion;
        long base=pending>0?pending:snapshot;
        Set<String> visible=new HashSet<>();
        for(FeedStore.Row row:rows)for(HotCandidate member:row.entries)visible.add(member.id);
        work(()->{
            JSONObject info=store.snapshotInfo(base);
            if(info==null||!"all".equals(info.optString("filter"))||"newest".equals(info.optString("mode")))return null;
            long now=System.currentTimeMillis();
            long current=store.version("sources");
            List<FeedStore.Row> remaining=version==current&&info.optLong("sourceVersion")==current
                    ?store.unpresented(plan,now):Collections.emptyList();
            if(remaining.size()<FeedBatch.SIZE){
                List<FeedStore.Row> ranked=CandidateOrder.arrange(store.candidates(RecommendationWindow.POOL_SIZE,0),false);
                remaining=store.planRefill(ranked,visible,now);
                if(remaining.size()<FeedBatch.SIZE)return null;
            }
            Snapshot prepared=new Snapshot();
            prepared.id=base;prepared.info=info.put("sourceVersion",current);
            prepared.rows=store.orderAdmissionPage(remaining,"all",info.optString("mode"),now);
            // Encode immutable rows on the storage worker while the current page is visible.
            for(FeedStore.Row row:prepared.rows)row.encoded();
            prepared.preordered=true;
            return prepared;
        },prepared->{
            if(ticket==stageTicket&&plan==reserve.future()&&(!explicitRefreshRunning||admission==null)){
                staged=prepared;stagedFrom=plan;
                if(prepared!=null&&foreground&&feedPage&&!explicitRefreshRunning)cacheAcceptedBatch(false);
            }
        },()->false);
    }
    private static final class Snapshot {
        boolean preordered;
        boolean replayed;
        long id;int pages=RecommendationWindow.DEFAULT_PAGES;JSONObject info;List<FeedStore.Row> rows,future;int remaining;
        final Set<String> admittedKeys=new HashSet<>();
    }
    DiscoveryController(Activity activity,Listener listener,boolean autoRefresh){
        this(activity,listener,autoRefresh,null);
    }
    DiscoveryController(Activity activity,Listener listener,boolean autoRefresh,HotSourceCollector.Transport transport){
        this(activity,listener,autoRefresh,transport,null);
    }
    DiscoveryController(Activity activity,Listener listener,boolean autoRefresh,HotSourceCollector.Transport transport,String restoredSource){
        this(activity,listener,autoRefresh,transport,restoredSource,false);
    }
    DiscoveryController(Activity activity,Listener listener,boolean autoRefresh,HotSourceCollector.Transport transport,String restoredSource,boolean freshOpen){
        this.activity=activity;this.listener=listener;this.autoRefresh=autoRefresh;
        if(restoredSource!=null)sourceFilter=SourceFilter.source(restoredSource);
        imagePreloader=new ImagePreloader(activity,()->canPrefetch()&&storageSpace!=null&&storageSpace.allowsPrefetch());
        preloader=new DiscoveryWarmup(activity,this::bodyPrepared,this::bodyFailed,this::bodiesIdle);
        String database=activity.getIntent().getStringExtra("test_database");
        boolean diagnostic=(activity.getApplicationInfo().flags&android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE)!=0&&database!=null&&database.matches("test-ui-[a-z0-9-]+\\.db");
        store=diagnostic?new FeedStore(activity,database):new FeedStore(activity);
        HotSourceCollector.Listener collectionListener=new HotSourceCollector.Listener(){
            public void onSourceChanged(Source source){readSources();viewport(viewport);}
            public void onBrowserStarting(Source source){pausePreload();}
            public void onSnapshotCommitted(Source source){main.removeCallbacks(partialSupply);main.postDelayed(partialSupply,250);}
            public void onFinished(){main.removeCallbacks(partialSupply);loading=false;state();finishCollectedSupply();viewport(viewport);if(!autoStarted&&autoRefresh)readSources();}
            public void onStorageFailure(){listener.error("本机存储暂不可用，已显示的内容保留");}
        };
        collector=transport==null?new HotSourceCollector(activity,store,storage,collectionListener):new HotSourceCollector(store,storage,collectionListener,transport);
        work(()->{
            store.ensureCandidatePolicy();
            store.recoverInterruptedRefreshes();
            long id=store.activeSnapshot();JSONObject previous=id==0?null:store.snapshotInfo(id);
            // A configuration change may precede the asynchronous filter commit.
            // Restore the user's selected source before rebuilding the snapshot.
            if(previous!=null&&restoredSource==null)sourceFilter=SourceFilter.source(previous.optString("filter"));
            if(previous==null||!sourceFilter.equals(previous.optString("filter"))||previous.optLong("sourceVersion")!=store.version("sources")){
                id=build(previous!=null&&"newest".equals(previous.optString("mode")));
                if(id>0&&previous!=null)store.anchor(id,previous.optString("anchor"),previous.optInt("offset"));
            }
            if(autoRefresh&&freshOpen&&previous!=null){
                Snapshot old=read(previous.optLong("id"));store.recordPresentation(FeedBatch.first(SourceFilter.apply(old.rows,sourceFilter)),System.currentTimeMillis());
                long next=store.presentationSnapshot(id,sourceFilter,Collections.emptyList(),System.currentTimeMillis());
                // Advance on launch only when the next page is complete. Do not
                // trade a usable cached page for a short tail of the old rotation.
                if(next>0&&SourceFilter.apply(read(next).rows,sourceFilter).size()>=FeedBatch.SIZE)id=next;
                else if(id>0&&SourceFilter.apply(read(id).rows,sourceFilter).size()<FeedBatch.SIZE){
                    Snapshot filled=completeNextPage(next>0?next:id,sourceFilter,"newest".equals(previous.optString("mode")));
                    if(filled.id>0)id=filled.id;
                }
            }
            return read(id);
        },loaded->{ready=true;accept(loaded,false);readSources();maybeStart();});
        if(!diagnostic)storage.execute(this::removeRetiredFiles);
    }
    /** Search the entire enabled active pool, including read and not-yet-presented rows.
     * No unread(), home batch, current source filter, or collection here. */
    void searchPool(String query,Consumer<HotPoolSearch.Result> then,Runnable failure){
        if(closed)return;long request=++searchRequest;
        storage.execute(()->{
            if(request!=searchRequest)return;
            try{
                List<FeedStore.Row> pool=HotPoolSearch.pool(store.candidates(5000,0));
                if(request!=searchRequest)return;
                HotPoolSearch.Result result=HotPoolSearch.search(pool,query);
                main.post(()->{if(!closed&&request==searchRequest)then.accept(result);});
            }catch(Exception unavailable){main.post(()->{if(!closed&&request==searchRequest)failure.run();});}
        });
    }
    void cancelSearch(){searchRequest++;}
    private <T>void work(Callable<T> operation,Consumer<T> then){
        work(operation,then,()->true);
    }
    private <T>void work(Callable<T> operation,Consumer<T> then,java.util.function.BooleanSupplier failureCurrent){
        if(closed)return;
        int generation=feedGeneration;long refreshRequest=explicitRefreshEpoch;
        storage.execute(()->{try{T result=operation.call();main.post(()->{if(!closed)ArticleSessionSnapshot.run(()->then.accept(result));});}
            // Success callbacks retain their existing operation-specific guards.
            // A late failure must likewise belong to the current action before
            // it can cancel the current refresh.
            catch(Exception ex){main.post(()->{if(!closed&&generation==feedGeneration&&refreshRequest==explicitRefreshEpoch&&failureCurrent.getAsBoolean()){loading=false;cancelExplicitRefresh();state();listener.error("本机内容暂时无法更新，请稍后重试");}});}});
    }
    private void removeRetiredFiles(){
        activity.deleteDatabase("recommendation-trials.db");
        removeRetiredDirectory(new java.io.File(activity.getFilesDir(),"local-models"));
        removeRetiredDirectory(new java.io.File(activity.getCacheDir(),"trial-exports"));
    }
    private static void removeRetiredDirectory(java.io.File directory){
        if(!directory.isDirectory())return;
        try(java.util.stream.Stream<java.nio.file.Path> files=java.nio.file.Files.walk(directory.toPath())){
            for(java.nio.file.Path path:files.sorted(Comparator.reverseOrder()).collect(java.util.stream.Collectors.toList()))
                java.nio.file.Files.deleteIfExists(path);
        }catch(java.io.IOException|java.io.UncheckedIOException failure){
            android.util.Log.w("NewStorage","Retired files could not be removed");
        }
    }
    private boolean hiddenVideo(FeedStore.Row row){
        return Repository.hiddenVideo(activity,row.candidate.readerItem());
    }
    private Snapshot read(long id)throws Exception{
        Snapshot result=new Snapshot();result.pages=store.recommendationPages();
        result.id=id;result.info=store.snapshotInfo(id);result.rows=new ArrayList<>();
        if(result.info!=null)for(int start=0;start<result.info.getInt("count");start+=200)result.rows.addAll(store.readSnapshot(id,200,start));
        // A saved ranking can predate the reader identifying a video.
        result.rows.removeIf(this::hiddenVideo);
        result.rows=store.unread(result.rows);result.future=SourceFilter.apply(store.unpresented(result.rows,System.currentTimeMillis()),result.info==null?"all":result.info.optString("filter"));result.remaining=result.future.size();
        return result;
    }
    private long build(boolean latest)throws Exception{
        long now=System.currentTimeMillis(),source=store.version("sources");
        List<HotCandidate> candidates=store.candidates(RecommendationWindow.POOL_SIZE,0);
        candidates.removeIf(c->Repository.hiddenVideo(activity,c.readerItem()));
        List<FeedStore.Row> ordered=store.unread(CandidateOrder.arrange(candidates,latest));
        ordered=store.selectRecommendations(ordered,now);
        if(!latest)ordered=FeedSourceBalance.spread(ordered);
        return store.commitRanking(source,now,latest?"newest":"cold",sourceFilter,ordered);
    }
    private void accept(Snapshot next,boolean keepAnchor){accept(next,keepAnchor,()->{});}
    private void accept(Snapshot next,boolean keepAnchor,Runnable drawn){
        if(explicitRefreshRunning){
            if(expireRefreshAdmissionIfDue())return;
            admission=null;admissionEpoch++;admissionCommitting=false;afterAdmission=()->{};
            if(autoRefresh&&next.info!=null){

                admission=next;admissionAnchor=false;afterAdmission=drawn;refreshAdmission=true;
                if(refreshAdmissionStarted==0){
                    refreshAdmissionStarted=SystemClock.elapsedRealtime();
                    refreshAdmissionGoal=Math.min(FeedBatch.SIZE,Math.max(rows.size(),
                            SourceFilter.apply(next.rows,next.info.optString("filter")).size()));
                }
                tryAdmission();
                if(admission!=null&&!admissionCommitting)restoreAdmission();
                return;
            }
            if(refreshAdmissionGoal>0&&next.info!=null
                    &&SourceFilter.apply(latestUnread(next.rows),next.info.optString("filter")).size()<refreshAdmissionGoal){
                cancelExplicitRefresh();state();listener.error("下一批内容不足，已保留当前内容");return;
            }
            if(expireRefreshAdmissionIfDue())return;
            finishRefreshAdmission();
            anchor="";position=0;offset=0;listener.newPresentation();publish(next,false);listener.beforeFeedDraw(drawn);return;
        }
        if(!autoRefresh||next.info==null||next.rows.isEmpty()
                ||SourceFilter.apply(next.rows,SourceFilter.source(next.info.optString("filter"))).isEmpty()){
            publish(next,keepAnchor);listener.beforeFeedDraw(drawn);return;
        }
        boolean starting=rows.isEmpty()&&firstScreenAdmissionStarted<0;
        admission=next;admissionAnchor=keepAnchor;afterAdmission=drawn;admissionEpoch++;admissionCommitting=false;
        if(starting){
            firstScreenAdmissionStarted=SystemClock.elapsedRealtime();
            main.postDelayed(firstScreenTimeout,FIRST_SCREEN_FILL_MS);
            main.postDelayed(firstScreenTimeout,FIRST_SCREEN_WAIT_MS);
        }
        state();
        // Draw the native shell first so deferred WebView setup can start.
        if(starting){exhausted(false);listener.nativeShellReady();}
        tryAdmission();if(admission!=null&&!admissionCommitting)restoreAdmission();
    }
    private List<FeedStore.Row> latestUnread(List<FeedStore.Row> candidates){
        return new ArticleReadHistory(activity,ArticleReadHistory.database(activity,
                activity.getIntent().getStringExtra("test_database"))).unread(candidates);
    }
    private void publish(Snapshot next,boolean keepAnchor){
        if(next.info!=null)publish(next,keepAnchor,latestUnread(next.rows));
    }
    private void publish(Snapshot next,boolean keepAnchor,List<FeedStore.Row> unread){
        configureWindow(next.pages);
        snapshot=next.id;allRows=unread;
        sourceFilter=SourceFilter.source(next.info.optString("filter"));
        List<FeedStore.Row> eligible=SourceFilter.apply(allRows,sourceFilter);
        // Only the page selected by admission may be displayed from this snapshot.
        if(!next.admittedKeys.isEmpty())eligible.removeIf(row->!next.admittedKeys.contains(FeedReadiness.key(row.candidate)));
        eligible.removeIf(this::hiddenVideo);
        rows=FeedBatch.first(eligible,listener.feedCapacity(eligible));
        visibleMode=next.info.optString("mode");newest="newest".equals(visibleMode);visibleSourceVersion=next.info.optLong("sourceVersion");
        List<Item> publishedItems=new ArrayList<>();for(FeedStore.Row row:rows)publishedItems.add(row.candidate.readerItem());
        if(ReaderStartup.pending())deferredPublication=publishedItems;
        else ArticleSessionSnapshot.run(()->new ArticleDiskCache(activity).publishItems(publishedItems));
        cachePublicationChanged=true;
        if(keepAnchor){int found=-1;for(int n=0;n<rows.size();n++)if(EventGroups.matches(rows.get(n),anchor)){found=n;break;}position=found<0?Math.min(position,Math.max(0,rows.size()-1)):found;}
        else{position=0;String savedAnchor=next.info.optString("anchor");for(int n=0;n<rows.size();n++)if(EventGroups.matches(rows.get(n),savedAnchor)){position=n;break;}offset=next.info.optInt("offset");}
        pending=0;long accepted=snapshot;boolean balanced="all".equals(sourceFilter)&&!newest;List<FeedStore.Row> delivered=new ArrayList<>(rows);work(()->{store.activateSnapshot(accepted);store.recordPresentation(delivered,System.currentTimeMillis(),balanced);return null;},ignored->{});
        listener.feed(Collections.unmodifiableList(rows),position,offset,newest);exhausted(next.remaining<=rows.size());state();
        viewport(position);
        if(reserveSourceVersion!=visibleSourceVersion)reserve.clear();reserve.accepted(rows);reserveSourceVersion=visibleSourceVersion;reserve.stage(availableBodies(next.future),sourceFilter);stageNextPage();
        if(explicitRefreshRunning)main.postDelayed(()->{if(snapshot==accepted&&feedPage&&foreground&&!closed)cacheAcceptedBatch(true);},50);
        else cacheAcceptedBatch(false);
    }
    private void finishCollectedSupply(){
        int generation=feedGeneration;
        work(()->{
            Snapshot latest=new Snapshot();latest.id=store.latestSnapshot();latest.info=store.snapshotInfo(latest.id);
            long source=store.version("sources");
            if(latest.info!=null&&latest.info.optLong("sourceVersion")!=source)latest.info=null;
            return latest;
        },latest->{
            if(generation!=feedGeneration||!foreground||loading)return;
            if(latest.info==null||!sourceFilter.equals(SourceFilter.source(latest.info.optString("filter")))||newest!="newest".equals(latest.info.optString("mode"))){
                // The first source may have opened admission before the other boards finished.
                // Keep its body proofs, but rebuild against the now-complete candidate set.
                if(firstScreenAdmissionStarted>=0&&rows.isEmpty()){
                    admission=null;admissionEpoch++;admissionCommitting=false;afterAdmission=()->{};
                }
                prepare(false);return;
            }
            // An earlier partial batch may already represent every committed
            // source. Reuse it; a final failure is not a new content update.
            if(latest.id!=snapshot){pending=latest.id;stageReserve(pending);if(rows.isEmpty())applyPending(false);else{state();viewport(viewport);}}

        });
    }
    private void prepare(boolean apply){
        if(apply&&admission!=null){finishFirstScreenAdmission();admission=null;admissionEpoch++;admissionCommitting=false;afterAdmission=()->{};}
        if(!apply&&admission!=null){bodySupplyQueued=true;return;}
        if(!apply&&explicitRefreshRunning){main.removeCallbacks(partialSupply);main.postDelayed(partialSupply,250);return;}
        cancelBodySupply();boolean latest=newest;int generation=++feedGeneration;pending=0;
        work(()->{long id=build(latest);return id>0?read(id):new Snapshot();},next->{
            if(next.info==null||generation!=feedGeneration)return;
            if(apply){
                Set<String> allowed=new HashSet<>();for(FeedStore.Row row:next.rows)allowed.add(row.candidate.id);
                List<FeedStore.Row> retained=new ArrayList<>();for(FeedStore.Row row:rows)if(allowed.contains(row.candidate.id))retained.add(row);
                List<FeedStore.Row> future=new ArrayList<>();for(FeedStore.Row row:allRows)if(allowed.contains(row.candidate.id))future.add(row);allRows=future;
                if(!rows.equals(retained)){rows=retained;position=Math.min(position,Math.max(0,rows.size()-1));listener.feed(Collections.unmodifiableList(rows),position,offset,newest);}
            }
            pending=next.id;stageReserve(pending);if(apply||rows.isEmpty())applyPending(apply);else{state();viewport(viewport);}
        });
    }
    private List<FeedStore.Row> refreshPlan(String filter){
        List<FeedStore.Row> plan=reserve.plan(filter);
        if(plan.size()<2||"all".equals(filter)&&!newest)return plan;
        Set<String> cached=new HashSet<>();
        long now=System.currentTimeMillis();
        ArticleSessionSnapshot.run(()->{
            for(FeedStore.Row row:plan){
                HotCandidate candidate=row.candidate;
                if(readiness.hasReady(candidate,now,cacheAge())
                        &&readiness.ready(candidate,bodyScope(candidate),now,cacheAge()))cached.add(row.eventId);
            }
        });
        return FeedReserve.preferReadyWithinSources(plan,cached);
    }
    private Snapshot completeNextPage(long id,String filter,boolean latest)throws Exception{
        if(id<=0)return new Snapshot();
        Snapshot next=read(id);
        int remaining=SourceFilter.apply(next.rows,filter).size();
        if(remaining>=FeedBatch.SIZE)return next;
        long rebuilt=build(latest);
        if(rebuilt<=0)return next;
        FeedStore.RefreshFallback fallback=store.advanceOrRecycle(rebuilt,filter,System.currentTimeMillis());
        if(fallback.snapshot<=0)return next;
        Snapshot filled=read(fallback.snapshot);
        if(SourceFilter.apply(filled.rows,filter).size()<=remaining)return next;
        filled.replayed=fallback.replayed;
        return filled;
    }
    /** Rotate immediately, giving prepared bodies priority within the planned rotation. */
    void refreshRecommendations(){
        if(closed||!foreground||!ready||!feedPage||explicitRefreshRunning)return;
        if(rows.isEmpty()){
            if(admission==null)refresh();
            else{cacheAction();tryAdmission();if(admission!=null&&!admissionCommitting)restoreAdmission();}
            return;
        }
        if(!autoRefresh&&recommendationExhausted&&pending<=0){
            recycleRecommendations();
            return;
        }
        if(admission!=null){admission=null;admissionEpoch++;admissionCommitting=false;afterAdmission=()->{};}
        cacheAction();explicitRefreshing(true);long request=++explicitRefreshEpoch;
        int generation=feedGeneration;long capturedPending=pending,id=pending>0?pending:snapshot;
        boolean collect=!loading&&SystemClock.elapsedRealtime()-lastPoolRefresh>=FeedReserve.UPDATE_MS;String filter=sourceFilter;boolean latest=newest;
        Snapshot prepared=staged;
        staged=null;
        if(prepared!=null&&stagedFrom==reserve.future()&&!latest&&"all".equals(filter)
                &&latestUnread(prepared.rows).size()==prepared.rows.size()){
            // The snapshot is only a plan. Use the same disk, login and candidate checks
            // as the ordinary path, and fall back if collection changed since planning.
            work(()->store.version("sources"),version->{
                if(request!=explicitRefreshEpoch)return;
                if(generation!=feedGeneration||!foreground||!feedPage){explicitRefreshing(false);return;}
                if(version!=prepared.info.optLong("sourceVersion")){
                    refreshPresentation(request,generation,capturedPending,id,collect,filter,latest,0);
                    return;
                }
                long newer=pending!=capturedPending?pending:0;
                accept(prepared,false,()->finishRotation(request,newer,prepared.id,collect));
            });
            return;
        }
        List<FeedStore.Row> planned=refreshPlan(filter);
        if(autoRefresh&&!planned.isEmpty()){
            work(()->{
                long next=store.presentationSnapshot(id,filter,planned,System.currentTimeMillis());
                if(next<0){long rebuilt=build(latest);if(rebuilt>0)next=store.presentationSnapshot(rebuilt,filter,planned,System.currentTimeMillis());}
                return read(next);
            },next->{
                if(request!=explicitRefreshEpoch)return;
                if(generation!=feedGeneration||!foreground||!feedPage){explicitRefreshing(false);return;}
                if(next.info==null){explicitRefreshing(false);listener.error("本次更新暂未完成，已保留当前内容");return;}
                long newer=pending!=capturedPending?pending:0;
                accept(next,false,()->finishRotation(request,newer,next.id,collect));
            });
        }else refreshPresentation(request,generation,capturedPending,id,collect,filter,latest,0);
    }
    private void finishRotation(long request,long newer,long id,boolean collect){
        if(request!=explicitRefreshEpoch)return;
        if(newer>0&&newer!=id){pending=newer;state();}
        explicitRefreshing(false);
        if(collect&&foreground&&feedPage)refresh();
    }
    private void refreshPresentation(long request,int generation,long capturedPending,long id,boolean collect,String filter,boolean latest,int attempt){
        ArticleProgressBinding.CacheContext context=new ArticleProgressBinding.CacheContext(activity);
        long progressGeneration=progressEpoch;
        // Most refreshes have no verified body revision. Scan bounded scalar metadata
        // from the requested snapshot, not the old visible one, before CookieManager.
        work(()->{
            ArticleProgressPreparation prepared=new ArticleProgressPreparation();prepared.snapshot=id;
            if(progressGeneration!=progressEpoch||!context.current())return prepared;
            // A return-from-reader rebuild may already be queued ahead of this
            // click. Adopt its committed snapshot before scanning/refreshing,
            // instead of computing the old pool then repeating the whole action.
            long latestId=store.latestSnapshot();JSONObject info=latestId>id?store.snapshotInfo(latestId):null;
            if(info!=null&&filter.equals(info.optString("filter"))&&latest=="newest".equals(info.optString("mode"))
                    &&info.optLong("sourceVersion")==store.version("sources"))prepared.snapshot=latestId;
            try{return ArticleProgressPreparation.read(store,prepared.snapshot,System.currentTimeMillis());}catch(Exception unavailable){return prepared;}
        },prepared->{
            if(request!=explicitRefreshEpoch)return;
            if(generation!=feedGeneration||!foreground||!feedPage){explicitRefreshing(false);return;}
            if(progressGeneration!=progressEpoch||!context.current()){explicitRefreshing(false);listener.error("本次更新暂未完成，已保留当前内容");return;}
            Map<String,ArticleProgressBinding.Scope> scopes=new HashMap<>();
            for(HotCandidate member:prepared.candidates.values()){ArticleProgressBinding.Scope scope=ArticleProgressBinding.scope(activity,member);if(scope!=null)scopes.put(member.id,scope);}
            refreshWithProgress(request,generation,Math.max(capturedPending,prepared.snapshot),prepared.snapshot,collect,filter,latest,attempt,context,progressGeneration,scopes,prepared.followups);
        });
    }
    private void refreshWithProgress(long request,int generation,long capturedPending,long id,boolean collect,String filter,boolean latest,int attempt,ArticleProgressBinding.CacheContext context,long progressGeneration,Map<String,ArticleProgressBinding.Scope> progressScopes,List<ArticleFollowupEvidence.Proof> followups){
        List<FeedStore.Row> preferred=refreshPlan(filter);long plannedSourceVersion=reserveSourceVersion;
        work(()->{
            try{
                if(progressGeneration!=progressEpoch||!context.current())return new Snapshot();
                ArticleProgressHistory history=new ArticleProgressHistory(store.getWritableDatabase());
                try{history.maintain(System.currentTimeMillis());}catch(RuntimeException ignored){/* Optional cleanup is bounded to this action. */}
                FeedStore.ProgressLookup lookup=(row,recent,now)->{if(progressGeneration!=progressEpoch)return 0;long proof=0,cutoff=Math.max(recent.shownAt,recent.readAt);for(HotCandidate member:row.entries){ArticleProgressBinding.Scope scope=progressScopes.get(member.id);if(scope!=null&&scope.current()){long value=history.progress(member.id,scope.key,cutoff,now);if(scope.current()&&progressGeneration==progressEpoch)proof=Math.max(proof,value);}}
                    for(ArticleFollowupEvidence.Proof followup:followups)proof=Math.max(proof,followup.current(store.getWritableDatabase(),row,progressScopes,cutoff));
                    return progressGeneration==progressEpoch?proof:0;};
                long refreshed=store.refreshSnapshot(id,filter,System.currentTimeMillis(),lookup);
                if(refreshed<0){long rebuilt=build(latest);if(rebuilt>0)refreshed=store.refreshSnapshot(rebuilt,filter,System.currentTimeMillis(),lookup);}
                if(refreshed>0&&!preferred.isEmpty()){
                    JSONObject info=store.snapshotInfo(refreshed);
                    if(info!=null&&info.optLong("sourceVersion")==plannedSourceVersion){long promoted=store.promoteReserve(refreshed,filter,preferred,System.currentTimeMillis());if(promoted>0)refreshed=promoted;}
                }
                return autoRefresh?read(refreshed):completeNextPage(refreshed,filter,latest);
            }catch(Exception failure){return new Snapshot();}
        },next->{
            if(request!=explicitRefreshEpoch)return;
            if(generation!=feedGeneration||!foreground||!feedPage){explicitRefreshing(false);return;}
            // A result superseding the clicked identity is read under the same
            // action, with a bounded retry rather than an unbounded callback loop.
            if(pending>capturedPending&&attempt<2){refreshPresentation(request,generation,pending,pending,collect,filter,latest,attempt+1);return;}
            if(next.info==null||progressGeneration!=progressEpoch||!context.current()||progressScopes.values().stream().anyMatch(scope->!scope.current())){explicitRefreshing(false);listener.error("本次更新暂未完成，已保留当前内容");return;}
            if(!autoRefresh&&SourceFilter.apply(next.rows,filter).isEmpty()){finishExhaustedRefresh();return;}
            // A newer pending computation belongs to a later explicit action.
            long newer=pending>capturedPending?pending:0;
            try{next.info.put("anchor","").put("offset",0);}catch(JSONException impossible){throw new IllegalStateException(impossible);}
            // Only a validated publication starts another exposure cycle.
            // Queued, coalesced or cancelled requests leave the visible cycle intact.
            accept(next,false,()->{
                if(request!=explicitRefreshEpoch)return;
                if(newer>0&&newer!=next.id){pending=newer;state();}
                explicitRefreshing(false);
                if(collect&&foreground&&feedPage)refresh();
            });
        });
    }
    private void finishExhaustedRefresh(){
        explicitRefreshing(false);exhausted(true);listener.error("暂无可读的新内容");
    }
    private void recycleRecommendations(){
        cacheAction();explicitRefreshing(true);long request=++explicitRefreshEpoch;int generation=feedGeneration;String filter=sourceFilter;boolean latest=newest;
        boolean collect=!loading&&SystemClock.elapsedRealtime()-lastPoolRefresh>=FeedReserve.UPDATE_MS;
        work(()->{
            long rebuilt=build(latest);
            if(rebuilt<=0)return new Snapshot();
            FeedStore.RefreshFallback fallback=store.advanceOrRecycle(rebuilt,filter,System.currentTimeMillis());
            if(fallback.snapshot<=0)return new Snapshot();
            Snapshot next=read(fallback.snapshot);
            next.replayed=fallback.replayed;
            return next;
        },next->{
            if(request!=explicitRefreshEpoch)return;
            if(generation!=feedGeneration||!foreground||!feedPage){explicitRefreshing(false);return;}
            if(next.info==null){explicitRefreshing(false);listener.error("本次更新暂未完成，已保留当前内容");return;}
            accept(next,false,()->{if(request!=explicitRefreshEpoch)return;explicitRefreshing(false);if(next.replayed)listener.error("已轮换未读内容");if(collect&&foreground&&feedPage)refresh();});
        });
    }
    private void exhausted(boolean value){recommendationExhausted=value;listener.exhausted(value);}
    private void explicitRefreshing(boolean running){
        if(explicitRefreshRunning==running)return;
        explicitRefreshRunning=running;
        if(running){
            refreshAdmissionRecovered=false;refreshAdmissionStarted=0;refreshAdmissionGoal=0;
            refreshRequestedAt=SystemClock.elapsedRealtime();
            if(autoRefresh)main.postDelayed(refreshAdmissionTimeout,REFRESH_LIMIT_MS);
        }else{
            android.util.Log.i("NewFeedRefresh","finished ms="+(SystemClock.elapsedRealtime()-refreshRequestedAt));
            refreshRequestedAt=0;main.removeCallbacks(refreshAdmissionTimeout);
        }
        listener.refreshWork(running);
    }
    private void cancelExplicitRefresh(){
        explicitRefreshEpoch++;
        finishRefreshAdmission();
        if(explicitRefreshRunning&&admission!=null){admission=null;admissionEpoch++;admissionCommitting=false;afterAdmission=()->{};}
        explicitRefreshing(false);
    }
    void applyPending(boolean keepAnchor){
        long id=pending;int generation=feedGeneration;if(id<=0)return;
        work(()->{
            Snapshot next=read(id);
            long source=store.version("sources");
            // Commit-time validation alone is insufficient: source
            // collection may advance while the user keeps browsing the old list.
            if(next.info!=null&&next.info.optLong("sourceVersion")!=source)next.info=null;
            return next;
        },value->{
            if(generation!=feedGeneration)return;
            // A newer result can arrive while this clicked result is being
            // read. Consume the current pending identity instead of letting
            // the old accept (or stale-version rebuild) discard that result.
            if(pending!=id){if(pending>0)applyPending(keepAnchor);return;}
            if(value.info==null){pending=0;prepare(false);state();return;}
            accept(value,keepAnchor);
        });
    }
    String sourceFilter(){return SourceFilter.source(sourceFilter);}
    int recommendationPages(){return recommendationPages;}
    void setRecommendationPages(int pages){
        RecommendationWindow.sizeForPages(pages);
        cancelExplicitRefresh();finishFirstScreenAdmission();pausePreload();
        admission=null;admissionEpoch++;admissionCommitting=false;afterAdmission=()->{};
        reserveRequest++;feedGeneration++;pending=0;
        work(()->store.setRecommendationPages(pages),changed->{
            if(!changed)return;
            configureWindow(pages);
            prepare(true);
            listener.error("已设置为 "+pages+" 页，共 "+windowSize()+" 条");
        });
    }
    private void configureWindow(int pages){
        if(pages==recommendationPages)return;
        recommendationPages=pages;
        reserve.configurePages(pages);
    }
    private int windowSize(){return RecommendationWindow.sizeForPages(recommendationPages);}
    private int warmupLimit(){return Math.min(FeedReserve.CAPACITY,
            Math.max(windowSize(),admission==null?FeedBatch.SIZE:2*FeedBatch.SIZE));}
    void start(){
        if(foreground)return;
        // Returning from an article updates read styling, not membership or order.
        // The next explicit refresh applies the durable unread filter.
        foreground=true;interacting=false;cacheAction();tryAdmission();armPoolUpdate();maybeStart();viewport(viewport);cacheAcceptedBatch(false);
        if(ready){readSources();work(()->store.version("sources"),version->{
            if(foreground&&!explicitRefreshRunning&&rows.stream().anyMatch(this::hiddenVideo))prepare(true);
            else if(version!=visibleSourceVersion&&version!=reserveSourceVersion)prepare(false);
            else if(foreground&&feedPage&&staged==null&&!rows.isEmpty())stageNextPage();
        });}
    }
    private void maybeStart(){
        if(ReaderStartup.pending()||!ready||!foreground||loading||autoStarted||!autoRefresh||states.isEmpty())return;autoStarted=true;
        long now=System.currentTimeMillis();List<Source> stale=new ArrayList<>();
        for(Source source:HotSourceCatalog.HOT){JSONObject s=states.get(source);if(s!=null&&s.optBoolean("enabled")&&s.optLong("lastSuccessAt")<now-FeedReserve.UPDATE_MS&&s.optLong("retryAt")<=now)stale.add(source);}
        if(!stale.isEmpty())refresh(stale);
    }
    void readerReady(){if(!closed){
        ArticleSessionSnapshot.run(()->{if(deferredPublication!=null){new ArticleDiskCache(activity).publishItems(deferredPublication);deferredPublication=null;}});
        tryAdmission();if(admission!=null&&!admissionCommitting)restoreAdmission();
        maybeStart();viewport(viewport);cacheAcceptedBatch(false);
    }}
    void refresh(){refresh(HotSourceCatalog.HOT);}
    void refresh(Collection<Source> targets){if(!ready||!foreground)return;cacheAction();lastPoolRefresh=SystemClock.elapsedRealtime();armPoolUpdate();main.removeCallbacks(partialSupply);feedGeneration++;pending=0;pausePreload();loading=true;state();collector.refresh(targets);}
    void retryBrowser(Source source){if(!ready||!foreground)return;main.removeCallbacks(partialSupply);feedGeneration++;pending=0;pausePreload();loading=true;state();collector.retryInBrowser(source);}
    void stop(){stop(false);}
    void stop(boolean openingReader){if(!foreground)return;main.removeCallbacks(poolUpdate);reserveRequest++;progressEpoch++;cancelExplicitRefresh();if(firstScreenAdmissionStarted>=0){finishFirstScreenAdmission();admission=null;admissionEpoch++;admissionCommitting=false;afterAdmission=()->{};}cacheWindow.stop();foreground=false;cacheBatchKey="";cancelBodySupply();prefetchBudget.clear();stopCachePolicy();main.removeCallbacks(expirePrefetch);main.removeCallbacks(partialSupply);feedGeneration++;pending=0;
        if(openingReader){prefetchEpoch++;cancelPrefetchTick();imagePreloader.pause();preloader.finishWindow();}
        else pausePreload();
        collector.cancel();loading=false;state();persistAnchor();}
    void remember(int position,int offset){this.position=position;this.offset=offset;anchor=position>=0&&position<rows.size()?rows.get(position).eventId:"";}
    private void persistAnchor(){long id=snapshot;String value=anchor;int y=offset;if(id>0)work(()->{store.anchor(id,value,y);return null;},ignored->{});}
    private void state(){listener.state(loading||admission!=null,pending>0);}
    void readSourceHot(Source source,java.util.function.BiConsumer<List<FeedStore.Row>,JSONObject> result){
        work(()->{
            try{
                List<FeedStore.Row> rows=store.sourceHotRows(source);
                rows.removeIf(this::hiddenVideo);
                return android.util.Pair.create(rows,store.sourceState(source));
            }
            catch(RuntimeException unavailable){return null;}
        },value->{if(value==null)result.accept(null,null);else result.accept(value.first,value.second);});
    }
    boolean refreshSourceHot(Source source,Runnable onComplete){
        if(closed||!ready||!foreground||!HotSourceCatalog.eligible(source))return false;
        cacheAction();pausePreload();loading=true;state();
        collector.prioritize(source,onComplete);
        return true;
    }
    void refreshSourceHotIfStale(Source source,JSONObject state){
        long now=System.currentTimeMillis();
        if(autoRefresh&&state.optBoolean("enabled")&&state.optLong("retryAt")<=now
                &&state.optLong("lastSuccessAt")<now-FeedReserve.UPDATE_MS)refreshSourceHot(source,null);
    }
    void readSources(){work(()->{Map<Source,JSONObject> result=new EnumMap<>(Source.class);for(Source source:HotSourceCatalog.HOT)result.put(source,store.sourceState(source));return result;},value->{states=value;listener.sources(value);maybeStart();});}
    void enable(Source source,boolean enabled){pausePreload();collector.cancel();loading=false;feedGeneration++;pending=0;work(()->{store.enable(source,enabled);return null;},ignored->{readSources();prepare(true);if(enabled)refresh(Collections.singletonList(source));});}
    void clearRecommendationCache(){
        storageSpace=null;
        pausePreload();
        collector.cancel();loading=false;feedGeneration++;pending=0;state();
        work(()->{store.clearDerivedCache();return store.reclaimCacheSpace();},reclaimed->{
            anchor="";position=0;offset=0;readSources();prepare(true);
            listener.error(reclaimed?"推荐缓存已清理并释放存储空间":"推荐缓存已清理，部分存储空间暂未释放，可稍后重试");
        });
    }
    void clearArticleCache(){
        if(closed||clearingBodies)return;
        storageSpace=null;clearingBodies=true;pausePreload();
        Repository cache=new Repository(activity);cache.invalidateArticles();cache.close();ReaderImages.shared.evictAll();
        work(()->{
            try{boolean files=new ArticleDiskCache(activity).clearFiles();boolean images=new ImageDiskCache(new java.io.File(activity.getCacheDir(),"reader-images-v1")).clearFiles();boolean history=new ReadingHistory(activity).clearBodies();return files&&images&&history;}
            catch(Exception error){return false;}
        },cleared->{clearingBodies=false;listener.error(cleared?"阅读缓存已清理，阅读进度保留":"部分阅读缓存未能清理，可稍后重试");});
    }
    void storageStatus(Consumer<String> callback){work(()->DataStorageBudget.measure(activity.getDataDir()),value->callback.accept(value.description()));}
    void interacting(boolean value){if(value!=interacting)cacheAction();interacting=value;if(value){
        // A short scroll must not repeatedly restart a slow source page. Finish
        // the single in-flight body, but launch no new body or image work.
        prefetchEpoch++;cancelPrefetchTick();imagePreloader.pause();preloader.finishWindow();
    }else{viewport(viewport);}}
    void scrollState(int state){if(state==0)cacheWindow.idle();else{if(state==android.widget.AbsListView.OnScrollListener.SCROLL_STATE_TOUCH_SCROLL&&explicitRefreshRunning)cancelExplicitRefresh();cacheWindow.gesture(state==2,SystemClock.elapsedRealtime());}interacting(state!=0);}
    void scrollViewport(int first,int count,int top){cacheWindow.viewport(first,top,SystemClock.elapsedRealtime());visibleCount=Math.max(1,count);viewport(first);}
    void exposed(Collection<String> events){
        if(closed||!foreground||!feedPage||snapshot<=0||events.isEmpty()||events.size()>64||ReaderStartup.pending())return;
        long shownSnapshot=snapshot,at=System.currentTimeMillis();List<String> captured=new ArrayList<>(events);
        Set<String> wanted=new HashSet<>(captured);Map<String,ArticleProgressBinding.Scope> scopes=new HashMap<>();
        for(FeedStore.Row row:allRows)if(wanted.contains(row.eventId))for(HotCandidate member:row.entries)if(scopes.size()<64&&!scopes.containsKey(member.id)){ArticleProgressBinding.Scope scope=ArticleProgressBinding.scope(activity,member);if(scope!=null)scopes.put(member.id,scope);}
        // Optional presentation facts must not cancel collection/ranking on storage failure.
        storage.execute(()->{try{
            if(scopes.isEmpty()){store.recordExposed(shownSnapshot,captured,at);return;}
            List<HotCandidate> accepted=store.recordExposedMembers(shownSnapshot,captured,at);ArticleProgressHistory history=new ArticleProgressHistory(store.getWritableDatabase());
            for(HotCandidate member:accepted){ArticleProgressBinding.Scope scope=scopes.get(member.id);if(scope!=null&&scope.current())try{history.presented(member.id,scope.key,at,System.currentTimeMillis());}catch(RuntimeException ignored){/* Exposure facts remain committed if derivative body storage fails. */}}
        }catch(RuntimeException ignored){/* Fail open as unseen; never invent feedback or retry in the background. */}});
    }
    private List<FeedStore.Row> boardRows=Collections.emptyList();
    private int boardFirst,boardCount;
    void boardViewport(List<FeedStore.Row> entries,int first,int count){
        if(closed||feedPage||!foreground||count<=0||entries.isEmpty())return;
        if(boardRows==entries&&boardFirst==first&&boardCount==count)return;
        boardRows=entries;boardFirst=first;boardCount=count;
        if(!autoRefresh)return;
        cacheAction();
        if(!interacting){cancelPrefetchTick();schedulePrefetchTick(120);}
    }
    void feedPage(boolean value){
        boardRows=Collections.emptyList();
        if(value&&!feedPage)cacheAction();feedPage=value;armPoolUpdate();if(!value){progressEpoch++;cancelExplicitRefresh();pausePreload();}else{tryAdmission();if(admission!=null&&!admissionCommitting)restoreAdmission();viewport(viewport);}}
    private void cacheAction(){
        if(closed||!foreground)return;
        prefetchBudget.action(SystemClock.elapsedRealtime());watchCachePolicy();
        armPrefetchExpiry();
    }
    private void armPrefetchExpiry(){main.removeCallbacks(expirePrefetch);main.postDelayed(expirePrefetch,prefetchBudget.remaining(SystemClock.elapsedRealtime()));}
    private List<FeedStore.Row> cacheRows(){
        List<FeedStore.Row> selected=new ArrayList<>(rows);Set<String> ids=new HashSet<>();for(FeedStore.Row row:rows)ids.add(row.eventId);
        int limit=warmupLimit();
        for(FeedStore.Row row:admissionPool()){
            if(selected.size()>=limit)break;
            if(ids.add(row.eventId))selected.add(row);
        }
        List<FeedStore.Row> planned=staged!=null&&stagedFrom==reserve.future()?staged.rows:reserve.future();
        for(FeedStore.Row row:planned){
            if(selected.size()>=limit)break;
            if(ids.add(row.eventId))selected.add(row);
        }
        return selected;
    }
    private void cacheAcceptedBatch(boolean force){
        ArticleSessionSnapshot.run(()->cacheBatchSnapshot(force));
    }
    private void cacheBatchSnapshot(boolean force){
        if(!autoRefresh||closed||!foreground||!feedPage||(rows.isEmpty()&&admission==null)||ReaderStartup.pending())return;
        StringBuilder identity=new StringBuilder();Set<String> keep=new HashSet<>();List<Item> retainedItems=new ArrayList<>();
        List<FeedStore.Row> cacheRows=cacheRows();
        for(FeedStore.Row row:cacheRows){Item item=row.candidate.readerItem();identity.append(item.source.name()).append('|').append(item.url).append('@').append(ArticleVersion.hash(item)).append('\n');keep.add(item.url);retainedItems.add(item);}
        listener.prepareTopics(cacheRows);
        String key=HotCandidate.hash(identity.toString());if(!force&&key.equals(cacheBatchKey)){
            // Publishing releases the previous screen's disk pins even when
            // the prefetch window is unchanged. Prune without renewing its lease.
            if(cachePublicationChanged){cachePublicationChanged=false;retainCachedBodies(retainedItems,keep,false);}return;
        }
        boolean grant=force||cacheBatchKey.isEmpty();cacheBatchKey=key;cachePublicationChanged=false;
        // Replanning must not restart a still-eligible slow acquisition on each
        // language/source callback. offer() cancels only bodies outside the new window.
        prefetchEpoch++;cancelPrefetchTick();imagePreloader.pause();
        if(grant){prefetchBudget.reserve(SystemClock.elapsedRealtime(),warmupLimit());watchCachePolicy();armPrefetchExpiry();}
        retainCachedBodies(retainedItems,keep,true);
        schedulePrefetchTick(0);
    }
    private void retainCachedBodies(List<Item> retainedItems,Set<String> keep,boolean retainImages){
        Repository cache=new Repository(activity);ArticleDiskCache.Retention retained=cache.retainItems(retainedItems);cache.close();
        Runnable pruneImages=retainImages?ReaderImages.shared.retainBatch(keep):()->{};
        storage.execute(()->{try{new ArticleDiskCache(activity).pruneBatch(retained);pruneImages.run();}catch(RuntimeException ignored){/* Derivative cleanup must not undo the accepted screen. */}});
    }
    void viewport(int first){
        int next=Math.max(0,first);boolean moved=next!=viewport;viewport=next;
        // Layout/source callbacks repeatedly report the same viewport. They must
        // not keep postponing the scheduled body acquisition or cancel images.
        if(moved){viewportMoved=true;prefetchEpoch++;imagePreloader.pause();cancelPrefetchTick();}
        if(autoRefresh&&(feedPage||!boardRows.isEmpty())&&foreground&&!interacting&&!closed)schedulePrefetchTick(150);
    }
    String handoff(Item item){
        imagePreloader.pause();
        return preloader.handoff(item);
    }
    String readerPrefetchPlan(HotCandidate candidate){long now=SystemClock.elapsedRealtime();return autoRefresh&&!closed?ReaderPrefetchPlan.from(boardRows.isEmpty()?cacheRows():boardRows,candidate,cacheWindow.direction(now),cacheWindow.rapid(now)).encode():null;}
    void topicPrepared(Item item,Document document){bodyPrepared(item,document);}
    private void bodyPrepared(Item item,Document document){
        ArticleSessionSnapshot.run(()->bodyPreparedSnapshot(item,document));
    }
    private void bodyPreparedSnapshot(Item item,Document document){
        if(closed||document.cachedSession==null||!document.cachedSession.equals(ArticleDiskCache.session(item.url))||!new ArticleDiskCache(activity).namespace().equals(document.cachedNamespace)||!item.url.equals(document.url))return;
        if(feedPage)imagePreloader.prepared(item,document);
        HotCandidate prepared=preparedCandidate(item);
        if(prepared!=null&&document.hasContent()&&!ArticleText.hasOpeningPost(item,document)){bodyFailed(item);return;}
        if(prepared!=null&&ArticleVersion.readableCached(item,document,System.currentTimeMillis(),cacheOffline())&&TopicBundle.initialReady(document)&&!document.filteredVideo&&!document.loginRequired&&!document.sourceUnavailable){
            String key=FeedReadiness.key(prepared),scope=bodyScope(prepared),verifyKey=key+"|"+scope;
            if(!readiness.ready(prepared,scope,System.currentTimeMillis(),cacheAge())&&verifying.add(verifyKey)){
                new ArticleDiskCache(activity).verify(document,cacheOffline(),hit->main.post(()->{
                    verifying.remove(verifyKey);if(closed||!scope.equals(bodyScope(prepared)))return;
                    if(hit!=null){
                        String excerpt=preview(prepared,hit.document);
                        readiness.persisted(key,scope,hit.at,excerpt);
                        if(!excerpt.isEmpty()&&foreground)listener.previewReady();
                    }
                    // Failed persistence remains unready; never reclassify disk pressure as a source failure.
                    tryAdmission();
                }));
            }
        }
        ContentLanguage.Body language=BodyLanguageEvidence.classify(document);
        boolean video=BodyVideoEvidence.classify(item.source,document);
        boolean textTopic=BodyVideoEvidence.textTopic(item.source,document);
        if(language==ContentLanguage.Body.UNKNOWN&&!video&&!textTopic)return;
        HotCandidate candidate=preparedCandidate(item);
        if(candidate!=null){
            if(!ArticleVersion.matches(candidate.readerItem(),document))return;
            ArticleProgressBinding progress=foreground&&feedPage?ArticleProgressBinding.capture(activity,candidate,document):null;long progressGeneration=progressEpoch;
            long bodyAt=document.cachedAt;
            work(()->{if(progress!=null)try{progress.observe(store,()->progressGeneration==progressEpoch);}catch(RuntimeException ignored){/* Optional evidence does not interrupt existing body admission. */}
                if(video)return store.recordVideo(candidate.id,candidate.textHash,bodyAt);
                boolean changed=textTopic&&store.recordTextTopic(candidate.id,candidate.textHash,bodyAt);
                return store.recordBodyLanguage(candidate.id,candidate.textHash,language,bodyAt)||changed;
            },changed->{
                if(!changed)return;
                if(video&&foreground){
                    if(!feedPage)listener.videoRemoved(candidate.source);
                    else if(!explicitRefreshRunning&&rows.stream().anyMatch(row->row.candidate.id.equals(candidate.id))){
                        prepare(true);return;
                    }
                }
                queueBodySupply();
            });
        }
    }
    private HotCandidate preparedCandidate(Item item){
        List<FeedStore.Row> known=new ArrayList<>(allRows);known.addAll(boardRows);if(admission!=null)known.addAll(admission.rows);known.addAll(reserve.future());if(staged!=null)known.addAll(staged.rows);
        for(FeedStore.Row row:known)for(HotCandidate candidate:row.entries)if(candidate.source==item.source&&candidate.originalUrl.equals(item.url)&&candidate.title.equals(item.title)&&candidate.snippet.equals(item.snippet))return candidate;
        return null;
    }
    private void queueBodySupply(){
        if(closed||!foreground||bodySupplyQueued)return;
        bodySupplyQueued=true;main.postDelayed(preparedSupply,500);
    }
    private void flushBodySupply(){
        bodySupplyQueued=false;
        if(!closed&&foreground)prepare(false);
    }
    private void cancelBodySupply(){bodySupplyQueued=false;main.removeCallbacks(preparedSupply);}
    private void pausePreload(){prefetchEpoch++;cancelPrefetchTick();imagePreloader.pause();preloader.pause();}
    private void bodiesIdle(){if(feedPage)imagePreloader.start();}
    private void prefetchWindow(){
        if(!canPrefetch())return;
        long epoch=prefetchEpoch;
        if(storageSpace!=null&&SystemClock.elapsedRealtime()-spaceCheckedAt<15_000){startPrefetch();return;}
        work(()->DataStorageBudget.freeSpace(activity.getDataDir()),value->{
            if(epoch!=prefetchEpoch||!canPrefetch())return;
            storageSpace=value;spaceCheckedAt=SystemClock.elapsedRealtime();startPrefetch();
        });
    }
    private boolean canPrefetch(){return prefetchBudget.active(SystemClock.elapsedRealtime())&&!ReaderStartup.pending()&&autoRefresh&&(feedPage||!boardRows.isEmpty())&&!closed&&foreground&&!interacting&&collector.allowsPrefetch()&&!clearingBodies&&PrefetchPolicy.restriction(activity).isEmpty();}
    private void startPrefetch(){
        if(!canPrefetch()||storageSpace==null)return;
        if(!storageSpace.allowsPrefetch()){imagePreloader.pause();preloader.pause();return;}
        offerPrefetch();
    }
    private void offerPrefetch(){
        if(!canPrefetch())return;
        if(!feedPage){
            List<Item> window=ArticleWarmupOrder.board(boardRows,boardFirst,boardCount);
            if(listener.preparesTopics())window.removeIf(TopicPreparation::supports);
            preloader.offer(window,window.size(),Collections.emptyList());
            return;
        }
        List<Item> current=new ArrayList<>();
        for(int n:cacheWindow.positions(rows.size(),viewport,visibleCount,SystemClock.elapsedRealtime()))
            current.add(rows.get(n).candidate.readerItem());
        int viewportSize=Math.min(Math.max(1,visibleCount),rows.size()-Math.min(viewport,Math.max(0,rows.size()-1)));
        List<FeedStore.Row> admitting=admissionPool();
        List<FeedStore.Row> planned=new ArrayList<>(admitting);
        planned.addAll(staged!=null&&stagedFrom==reserve.future()?staged.rows:reserve.future());
        List<Item> future=new ArrayList<>();
        Set<String> seen=new HashSet<>();
        int limit=warmupLimit();
        int admittingCount=0;
        for(int n=0;n<planned.size()&&future.size()+current.size()<limit;n++){
            FeedStore.Row row=planned.get(n);
            if(!seen.add(row.eventId))continue;
            future.add(row.candidate.readerItem());
            if(n<admitting.size())admittingCount++;
        }
        boolean urgent=refreshAdmission||firstScreenAdmissionStarted>=0;
        int nextSize=urgent?Math.min(admittingCount,2*FeedBatch.SIZE):Math.min(future.size(),FeedBatch.SIZE);
        java.util.function.Predicate<Item> browser=item->SourceSession.usesWeb(activity,item);
        List<Item> imageWindow=ArticleWarmupOrder.arrange(current,current.size(),Collections.emptyList(),future,browser);
        List<Item> next=future.subList(0,nextSize);
        List<Item> bodyWindow=ArticleWarmupOrder.arrange(current,urgent?0:Math.min(current.size(),viewportSize+2),
                next,future.subList(nextSize,future.size()),browser);
        List<Item> priority=urgent?new ArrayList<>(next):viewportMoved
                ?new ArrayList<>(current.subList(0,Math.min(1,current.size()))):Collections.emptyList();
        viewportMoved=false;
        ArticleWarmupOrder.promoteNext(bodyWindow,next,urgent?0:Math.min(current.size(),viewportSize+2));
        int imagePriority=current.size();
        if(listener.preparesTopics()){
            imagePriority-=current.stream().filter(TopicPreparation::supports).count();
            imageWindow.removeIf(TopicPreparation::supports);
            bodyWindow.removeIf(TopicPreparation::supports);
            if(!priority.isEmpty())priority.removeIf(TopicPreparation::supports);
        }
        imagePreloader.offer(imageWindow,imagePriority);
        preloader.offer(bodyWindow,limit,priority);
    }
    void memoryPressure(){cancelBodySupply();prefetchBudget.clear();stopCachePolicy();main.removeCallbacks(expirePrefetch);pausePreload();}
    @Override public void close(){
        if(closed)return;main.removeCallbacks(poolUpdate);reserveRequest++;progressEpoch++;cancelExplicitRefresh();cancelBodySupply();prefetchBudget.clear();stopCachePolicy();main.removeCallbacks(expirePrefetch);main.removeCallbacks(partialSupply);pausePreload();preloader.close();imagePreloader.close();persistAnchor();collector.close();closed=true;storage.execute(store::close);storage.shutdown();
    }
}
