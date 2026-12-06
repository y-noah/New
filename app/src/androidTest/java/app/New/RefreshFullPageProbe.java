package app.New;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewTreeObserver;
import android.widget.ListView;
import app.New.discovery.FeedBatch;
import app.New.discovery.FeedReadiness;
import app.New.discovery.FeedStore;
import app.New.discovery.HotCandidate;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import static app.New.Models.*;

/** Drives the real refresh admission gate with controlled disk-backed body proofs. */
final class RefreshFullPageProbe {
    private final Instrumentation test;
    private final StringBuilder report=new StringBuilder();
    private int checks,failures;
    RefreshFullPageProbe(Instrumentation test){this.test=test;}

    private void check(boolean ok,String label){
        checks++;if(!ok)failures++;
        report.append(ok?"PASS ":"FAIL ").append(label).append('\n');
    }
    private static Field field(Class<?> type,String name)throws Exception{
        Field field=type.getDeclaredField(name);field.setAccessible(true);return field;
    }
    private interface Work {void run()throws Exception;}
    private void ui(Work work)throws Exception{
        AtomicReference<Exception> error=new AtomicReference<>();
        test.runOnMainSync(()->{try{work.run();}catch(Exception failure){error.set(failure);}});
        if(error.get()!=null)throw error.get();
    }
    private static void await(BooleanSupplier complete)throws Exception{
        await("admission state did not settle",complete);
    }
    private static void await(String description,BooleanSupplier complete)throws Exception{
        long end=SystemClock.elapsedRealtime()+5000;
        while(!complete.getAsBoolean()&&SystemClock.elapsedRealtime()<end)Thread.sleep(25);
        if(!complete.getAsBoolean())throw new IllegalStateException(description);
    }
    private static void refreshClock(DiscoveryController controller,long elapsed)throws Exception{
        long started=SystemClock.elapsedRealtime()-elapsed;
        field(DiscoveryController.class,"refreshRequestedAt").setLong(controller,started);
        field(DiscoveryController.class,"refreshAdmissionStarted").setLong(controller,started);
    }
    private static void fixtureAdmission(DiscoveryController controller,Object pending,boolean recovered)throws Exception{
        field(DiscoveryController.class,"admission").set(controller,pending);
        field(DiscoveryController.class,"admissionCommitting").setBoolean(controller,false);
        field(DiscoveryController.class,"explicitRefreshRunning").setBoolean(controller,true);
        field(DiscoveryController.class,"refreshAdmission").setBoolean(controller,true);
        field(DiscoveryController.class,"refreshAdmissionRecovered").setBoolean(controller,recovered);
        field(DiscoveryController.class,"refreshAdmissionGoal").setInt(controller,FeedBatch.SIZE);
    }
    private static List<FeedStore.Row> rows(Source source,long token,String prefix,int first,int size){
        List<FeedStore.Row> rows=new ArrayList<>();
        for(int i=first;i<first+size;i++){
            String url=(source==Source.ZHIHU?"https://www.zhihu.com/question/"
                    :"https://www.thepaper.cn/newsDetail_forward_")+(token+i);
            HotCandidate candidate=new HotCandidate(source,url,
                    prefix+"的中文测试标题 "+(i+1),"","",false,i+1,null,token);
            rows.add(new FeedStore.Row(candidate.id,candidate,""));
        }
        return rows;
    }
    private List<String> visible(DiscoveryController controller)throws Exception{
        return visible(controller,row->row.eventId);
    }

    @SuppressWarnings("unchecked")
    private List<String> visible(DiscoveryController controller,java.util.function.Function<FeedStore.Row,String> key)
            throws Exception{
        AtomicReference<List<String>> ids=new AtomicReference<>();
        ui(()->{
            List<FeedStore.Row> rows=(List<FeedStore.Row>)field(DiscoveryController.class,"rows").get(controller);
            ids.set(rows.stream().map(key).toList());
        });
        return ids.get();
    }
    private void prepare(Activity activity,DiscoveryController controller,FeedReadiness readiness,
            Method bodyScope,ArticleDiskCache disk,List<FeedStore.Row> rows)throws Exception{
        for(FeedStore.Row row:rows){
            Item item=row.candidate.readerItem();
            Document body=new Document();
            body.url=item.url;body.title=item.title;
            ArticleVersion.capture(item,body);
            body.blocks.add(new Block("text","用于证明刷新正文已经落盘的合成内容。"));
            String[] scope={null};
            ui(()->{
                if(!new ArticleSession(activity,item).stamp(body))
                    throw new IllegalStateException("fixture session could not be stamped");
                scope[0]=(String)bodyScope.invoke(controller,row.candidate);
            });
            disk.write(body,body.cachedNamespace,body.cachedSession,body.cachedAt);
            if(disk.read(body.url,body.cachedNamespace,body.cachedSession,false,System.currentTimeMillis())==null)
                throw new IllegalStateException("fixture body could not be read from disk");
            ui(()->readiness.persisted(FeedReadiness.key(row.candidate),scope[0],body.cachedAt));
        }
    }
    private long stageSnapshot(String database,List<FeedStore.Row> rows)throws Exception{
        try(FeedStore store=new FeedStore(test.getTargetContext(),database)){
            long now=System.currentTimeMillis();
            return store.commitRanking(store.version("sources"),
                    now,"cold","all",rows);
        }
    }
    private void verifyRankedFallback(int cachedCount)throws Exception{
        String database="test-ui-"+UUID.randomUUID()+".db";
        long now=System.currentTimeMillis();
        List<FeedStore.Row> old=rows(Source.ZHIHU,now,"Current page",0,FeedBatch.SIZE);
        List<FeedStore.Row> cold=rows(Source.ZHIHU,now,"Cold ranking",30,FeedBatch.SIZE);
        List<FeedStore.Row> cached=rows(Source.ZHIHU,now,"Earlier unread ranking",60,cachedCount);
        List<HotCandidate> all=new ArrayList<>();
        for(List<FeedStore.Row> batch:List.of(old,cold,cached))
            for(FeedStore.Row row:batch)all.add(row.candidate);
        try{
            try(FeedStore store=new FeedStore(test.getTargetContext(),database)){
                store.ensureCandidatePolicy();
                store.upsertSnapshot(Source.ZHIHU,store.beginRefresh(Source.ZHIHU),all,now);
            }
            long oldId=stageSnapshot(database,old);
            try(FeedStore store=new FeedStore(test.getTargetContext(),database)){
                store.activateSnapshot(oldId);
            }
            Activity activity=test.startActivitySync(new Intent(test.getTargetContext(),DiscoveryActivity.class)
                    .putExtra("test_skip_fetch",true).putExtra("test_database",database)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TASK));
            try{
                DiscoveryController controller=(DiscoveryController)field(DiscoveryActivity.class,"controller").get(activity);
                List<String> oldIds=old.stream().map(row->row.eventId).toList();
                await(()->{
                    try{return visible(controller).equals(oldIds)&&!ReaderStartup.pending();}
                    catch(Exception failure){throw new IllegalStateException(failure);}
                });
                Method read=DiscoveryController.class.getDeclaredMethod("read",long.class);read.setAccessible(true);
                Method admit=DiscoveryController.class.getDeclaredMethod("tryAdmission");admit.setAccessible(true);
                Method bodyScope=DiscoveryController.class.getDeclaredMethod("bodyScope",HotCandidate.class);bodyScope.setAccessible(true);
                FeedReadiness readiness=(FeedReadiness)field(DiscoveryController.class,"readiness").get(controller);
                prepare(activity,controller,readiness,bodyScope,new ArticleDiskCache(activity),cached);
                long priorId=stageSnapshot(database,cached),coldId=stageSnapshot(database,cold);
                check(priorId>0&&coldId>0,"fixture has separate prior cached, current, and cold rankings");
                Object pending=read.invoke(controller,coldId);
                Field admission=field(DiscoveryController.class,"admission");
                Field committing=field(DiscoveryController.class,"admissionCommitting");
                Field recovered=field(DiscoveryController.class,"refreshAdmissionRecovered");
                ui(()->{
                    fixtureAdmission(controller,pending,false);
                    // Cross the real recovery threshold, then let the queued work settle
                    // without spending the simulated deadline on the instrumentation fixture.
                    refreshClock(controller,700);
                    admit.invoke(controller);
                    if(!recovered.getBoolean(controller))
                        throw new IllegalStateException("Cold ranking did not start local recovery");
                    refreshClock(controller,-10_000);
                });
                if(cachedCount==FeedBatch.SIZE){
                    List<String> expected=cached.stream().map(row->row.candidate.id).toList();
                    BooleanSupplier fullPage=()->{
                        try{
                            List<String> shown=visible(controller,row->row.candidate.id);
                            return shown.size()==FeedBatch.SIZE&&shown.containsAll(expected);
                        }catch(Exception failure){throw new IllegalStateException(failure);}
                    };
                    await("15 cached rows were not published after local recovery",fullPage);
                    check(fullPage.getAsBoolean(),"15 cached unread rows from a prior ranking replace the cold page without reusing visible rows");
                }else{
                    await("insufficient local recovery did not settle",()->{
                        AtomicReference<Boolean> settled=new AtomicReference<>();
                        try{
                            ui(()->settled.set(recovered.getBoolean(controller)&&admission.get(controller)==pending
                                    &&!committing.getBoolean(controller)));
                            return settled.get();
                        }catch(Exception failure){throw new IllegalStateException(failure);}
                    });
                    check(visible(controller).equals(oldIds),
                            "14 cached unread rows and a cold ranking keep the exact old full page after local fallback");
                    AtomicReference<Boolean> stopped=new AtomicReference<>();
                    ui(()->{
                        refreshClock(controller,2_500);
                        ((Runnable)field(DiscoveryController.class,"refreshAdmissionTimeout").get(controller)).run();
                        stopped.set(admission.get(controller)==null
                                &&!field(DiscoveryController.class,"explicitRefreshRunning").getBoolean(controller));
                    });
                    check(Boolean.TRUE.equals(stopped.get())&&visible(controller).equals(oldIds),
                            "insufficient local fallback keeps the full page at deadline");
                }
            }finally{
                test.runOnMainSync(activity::finish);
                test.waitForIdleSync();
            }
        }finally{
            test.getTargetContext().deleteDatabase(database);
        }
    }
    private void verifyToolbarSpeed()throws Exception{
        String database="test-ui-"+UUID.randomUUID()+".db";
        long now=System.currentTimeMillis();
        List<FeedStore.Row> old=rows(Source.ZHIHU,now,"Current toolbar page",0,FeedBatch.SIZE);
        List<FeedStore.Row> ready=rows(Source.ZHIHU,now,"Next cached toolbar page",30,FeedBatch.SIZE);
        List<FeedStore.Row> ranked=new ArrayList<>(old);
        ranked.addAll(ready);
        Activity activity=null;
        try{
            try(FeedStore store=new FeedStore(test.getTargetContext(),database)){
                store.ensureCandidatePolicy();
                store.upsertSnapshot(Source.ZHIHU,store.beginRefresh(Source.ZHIHU),
                        ranked.stream().map(row->row.candidate).toList(),now);
            }
            try(FeedStore store=new FeedStore(test.getTargetContext(),database)){
                store.activateSnapshot(stageSnapshot(database,ranked));
            }
            activity=test.startActivitySync(new Intent(test.getTargetContext(),DiscoveryActivity.class)
                    .putExtra("test_skip_fetch",true).putExtra("test_database",database)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TASK));
            DiscoveryActivity home=(DiscoveryActivity)activity;
            Field owner=field(DiscoveryActivity.class,"controller");
            DiscoveryController startup=(DiscoveryController)owner.get(home);
            List<String> oldIds=old.stream().map(row->row.eventId).toList();
            await(()->pageEquals(startup,oldIds));
            Method bodyScope=DiscoveryController.class.getDeclaredMethod("bodyScope",HotCandidate.class);bodyScope.setAccessible(true);
            Field bodyReadiness=field(DiscoveryController.class,"readiness");
            ArticleDiskCache disk=new ArticleDiskCache(home);
            prepare(home,startup,(FeedReadiness)bodyReadiness.get(startup),bodyScope,disk,ranked);
            AtomicReference<DiscoveryController> live=new AtomicReference<>();
            ui(()->{
                startup.close();
                HotSourceCollector.Transport offline=new HotSourceCollector.Transport(){
                    public HotSourceCollector.Request start(Source source,boolean browser,Repository.Result<List<Item>> result){
                        throw new IllegalStateException("Toolbar timing fixture unexpectedly requested a network board");
                    }
                    public boolean offline(){return true;}
                };
                DiscoveryController controller=new DiscoveryController(home,home,true,offline,null,false);
                field(DiscoveryController.class,"autoStarted").setBoolean(controller,true);
                field(DiscoveryController.class,"lastPoolRefresh").setLong(controller,SystemClock.elapsedRealtime());
                owner.set(home,controller);
                live.set(controller);
                controller.start();
            });
            DiscoveryController controller=live.get();
            await(()->pageEquals(controller,oldIds));
            prepare(home,controller,(FeedReadiness)bodyReadiness.get(controller),bodyScope,disk,ready);
            test.waitForIdleSync();
            measureToolbarRefresh(home,controller,ready.stream().map(row->row.eventId).toList());
        }finally{
            if(activity!=null){Activity target=activity;test.runOnMainSync(target::finish);test.waitForIdleSync();}
            test.getTargetContext().deleteDatabase(database);
        }
    }
    private boolean pageEquals(DiscoveryController controller,List<String> expected){
        try{return visible(controller).equals(expected)&&!ReaderStartup.pending();}
        catch(Exception failure){throw new IllegalStateException(failure);}
    }
    private void measureToolbarRefresh(DiscoveryActivity home,DiscoveryController controller,List<String> expected)throws Exception{
        ListView list=(ListView)field(DiscoveryActivity.class,"list").get(home);
        View updates=(View)field(DiscoveryActivity.class,"updates").get(home);
        Field refreshing=field(DiscoveryActivity.class,"refreshing");
        long[] times={0,0,0};
        boolean[] full={true};
        ViewTreeObserver.OnPreDrawListener frame=()->{
            if(list.getAdapter().getCount()!=FeedBatch.SIZE)full[0]=false;
            View first=list.getChildAt(0);
            if(times[1]==0&&first!=null&&expected.contains(first.getTag()))times[1]=SystemClock.elapsedRealtime();
            return true;
        };
        try{
            ui(()->{
                if(!list.isShown()||!updates.isShown()||refreshing.getBoolean(home))
                    throw new IllegalStateException("Refresh toolbar is not ready");
                list.getViewTreeObserver().addOnPreDrawListener(frame);
                times[0]=SystemClock.elapsedRealtime();
                if(!updates.performClick()||!refreshing.getBoolean(home))
                    throw new IllegalStateException("Refresh toolbar did not start the real refresh action");
            });
            await(()->{
                try{
                    ui(()->{if(times[2]==0&&!refreshing.getBoolean(home))times[2]=SystemClock.elapsedRealtime();});
                    return times[1]>0&&times[2]>0;
                }catch(Exception failure){throw new IllegalStateException(failure);}
            });
        }finally{
            ui(()->{if(list.getViewTreeObserver().isAlive())list.getViewTreeObserver().removeOnPreDrawListener(frame);});
        }
        long draw=times[1]-times[0],stop=times[2]-times[0];
        check(full[0]&&pageEquals(controller,expected),"toolbar refresh draws the full cached page without a short intermediate page");
        check(draw<1_800&&stop<1_800,"toolbar cached refresh first frame "+draw+" ms, spinner stopped "+stop+" ms");
    }
    void run(){
        String database="test-ui-"+UUID.randomUUID()+".db";
        Activity activity=null;
        try{
            if(!test.getTargetContext().getPackageName().equals("app.New.discoveryprobe"))
                throw new IllegalStateException("Isolated discovery package required");
            long now=System.currentTimeMillis(),nextId,initialId;
            List<FeedStore.Row> old=rows(Source.THEPAPER,now,"旧一批",0,FeedBatch.SIZE);
            List<FeedStore.Row> incoming=rows(Source.ZHIHU,now,"新一批",20,18);
            List<FeedStore.Row> challenger=rows(Source.ZHIHU,now,"超时的一批",40,18);
            List<FeedStore.Row> rapid=rows(Source.THEPAPER,now,"快速刷新有缓存",60,12);
            rapid.addAll(rows(Source.ZHIHU,now,"缺少正文的动态来源",72,3));
            rapid.addAll(rows(Source.THEPAPER,now,"已失败的原生正文",75,1));
            rapid.addAll(rows(Source.THEPAPER,now,"可按需打开的新闻",76,3));
            try(FeedStore store=new FeedStore(test.getTargetContext(),database)){
                store.ensureCandidatePolicy();
                List<HotCandidate> all=new ArrayList<>();
                for(FeedStore.Row row:old)all.add(row.candidate);
                for(FeedStore.Row row:incoming)all.add(row.candidate);
                for(FeedStore.Row row:challenger)all.add(row.candidate);
                for(FeedStore.Row row:rapid)all.add(row.candidate);
                for(Source source:List.of(Source.THEPAPER,Source.ZHIHU)){
                    store.upsertSnapshot(source,store.beginRefresh(source),
                            all.stream().filter(candidate->candidate.source==source).toList(),now);
                }
                initialId=store.commitRanking(store.version("sources"),now,"cold","all",old);
                store.activateSnapshot(initialId);
                nextId=store.commitRanking(store.version("sources"),now+1,"cold","all",incoming);
            }
            activity=test.startActivitySync(new Intent(test.getTargetContext(),DiscoveryActivity.class)
                    .putExtra("test_skip_fetch",true).putExtra("test_database",database)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TASK));
            DiscoveryController controller=(DiscoveryController)field(DiscoveryActivity.class,"controller").get(activity);
            Field current=field(DiscoveryController.class,"snapshot");
            await(()->{
                try{return current.getLong(controller)==initialId&&!ReaderStartup.pending();}
                catch(IllegalAccessException error){throw new IllegalStateException(error);}
            });
            List<String> oldIds=old.stream().map(row->row.eventId).toList();
            check(visible(controller).equals(oldIds),"existing normal page starts with 15 unique rows");

            Method read=DiscoveryController.class.getDeclaredMethod("read",long.class);read.setAccessible(true);
            Object next=read.invoke(controller,nextId);
            Method admit=DiscoveryController.class.getDeclaredMethod("tryAdmission");admit.setAccessible(true);
            Method bodyScope=DiscoveryController.class.getDeclaredMethod("bodyScope",HotCandidate.class);bodyScope.setAccessible(true);
            FeedReadiness readiness=(FeedReadiness)field(DiscoveryController.class,"readiness").get(controller);
            ArticleDiskCache disk=new ArticleDiskCache(activity);
            prepare(activity,controller,readiness,bodyScope,disk,incoming.subList(0,14));

            Field admission=field(DiscoveryController.class,"admission");
            ui(()->{
                fixtureAdmission(controller,next,true);
                // Body admission and local fallbacks are exercised in separate scenarios.
                refreshClock(controller,350);
                admit.invoke(controller);
            });
            test.waitForIdleSync();
            AtomicReference<Boolean> waiting=new AtomicReference<>();
            ui(()->waiting.set(admission.get(controller)==next
                    &&!field(DiscoveryController.class,"admissionCommitting").getBoolean(controller)));
            check(Boolean.TRUE.equals(waiting.get())&&visible(controller).equals(oldIds),
                    "14 of 15 required gated bodies keep the old page beyond the native-fill grace");

            prepare(activity,controller,readiness,bodyScope,disk,incoming.subList(14,FeedBatch.SIZE));
            ui(()->{refreshClock(controller,-10_000);admit.invoke(controller);});
            List<String> acceptedIds=incoming.subList(0,FeedBatch.SIZE).stream().map(row->row.eventId).toList();
            await("the fifteenth proof did not publish the pending page",()->pageEquals(controller,acceptedIds));
            check(visible(controller).equals(acceptedIds),
                    "the same pending refresh publishes exactly 15 unique eligible rows when proofs complete");

            check(field(DiscoveryController.class,"REFRESH_LIMIT_MS").getLong(null)==2_400,
                    "the refresh hard deadline is 2400 ms");
            Object stalled=read.invoke(controller,stageSnapshot(database,challenger));
            prepare(activity,controller,readiness,bodyScope,disk,challenger.subList(0,14));
            AtomicReference<Boolean> stopped=new AtomicReference<>();
            ui(()->{
                fixtureAdmission(controller,stalled,false);
                field(DiscoveryController.class,"admissionCommitting").setBoolean(controller,true);
                refreshClock(controller,2_500);
                Runnable timeout=(Runnable)field(DiscoveryController.class,"refreshAdmissionTimeout").get(controller);
                timeout.run();
                stopped.set(admission.get(controller)==null
                        &&!field(DiscoveryController.class,"explicitRefreshRunning").getBoolean(controller));
            });
            check(Boolean.TRUE.equals(stopped.get())&&visible(controller).equals(acceptedIds),
                    "the hard deadline ends a stalled admission and preserves the exact previous page");
            prepare(activity,controller,readiness,bodyScope,disk,challenger.subList(14,15));
            ui(()->admit.invoke(controller));
            test.waitForIdleSync();
            check(visible(controller).equals(acceptedIds),
                    "a late final body cannot publish after the refresh deadline cleared its request");

            Object fast=read.invoke(controller,stageSnapshot(database,rapid));
            prepare(activity,controller,readiness,bodyScope,disk,rapid.subList(0,12));
            long[] previousSnapshot={0};
            ui(()->{
                previousSnapshot[0]=current.getLong(controller);
                HotCandidate failed=rapid.get(15).candidate;
                readiness.failed(FeedReadiness.key(failed),(String)bodyScope.invoke(controller,failed),
                        System.currentTimeMillis());
                fixtureAdmission(controller,fast,true);
                refreshClock(controller,350);
                admit.invoke(controller);
            });
            await(()->{
                try{return current.getLong(controller)!=previousSnapshot[0];}
                catch(IllegalAccessException error){throw new IllegalStateException(error);}
            });
            List<String> quickIds=new ArrayList<>(rapid.subList(0,12).stream().map(row->row.eventId).toList());
            quickIds.addAll(rapid.subList(16,19).stream().map(row->row.eventId).toList());
            check(visible(controller).equals(quickIds),
                    "12 cached rows and three native-safe on-demand rows replace the page while skipping uncached Zhihu and known failed native rows");
        }catch(Throwable error){failures++;report.append("ERROR ").append(android.util.Log.getStackTraceString(error)).append('\n');}
        finally{
            if(activity!=null){Activity target=activity;test.runOnMainSync(target::finish);test.waitForIdleSync();}
            test.getTargetContext().deleteDatabase(database);
        }
        for(int cachedCount:List.of(FeedBatch.SIZE,FeedBatch.SIZE-1)){
            try{verifyRankedFallback(cachedCount);}
            catch(Throwable error){failures++;report.append("ERROR ").append(android.util.Log.getStackTraceString(error)).append('\n');}
        }
        try{verifyToolbarSpeed();}
        catch(Throwable error){failures++;report.append("ERROR ").append(android.util.Log.getStackTraceString(error)).append('\n');}
        Bundle result=new Bundle();
        result.putString("stream",report+"checks="+checks+" failures="+failures+'\n');
        test.finish(failures==0?Activity.RESULT_OK:Activity.RESULT_CANCELED,result);
    }
}
