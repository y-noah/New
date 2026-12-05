package app.quietreader;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.os.Bundle;
import android.os.SystemClock;
import app.quietreader.discovery.FeedBatch;
import app.quietreader.discovery.FeedReadiness;
import app.quietreader.discovery.FeedStore;
import app.quietreader.discovery.HotCandidate;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import static app.quietreader.Models.*;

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
        long end=SystemClock.elapsedRealtime()+5000;
        while(!complete.getAsBoolean()&&SystemClock.elapsedRealtime()<end)Thread.sleep(25);
        if(!complete.getAsBoolean())throw new IllegalStateException("admission state did not settle");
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
    @SuppressWarnings("unchecked")
    private List<String> visible(DiscoveryController controller)throws Exception{
        AtomicReference<List<String>> ids=new AtomicReference<>();
        ui(()->{
            List<FeedStore.Row> rows=(List<FeedStore.Row>)field(DiscoveryController.class,"rows").get(controller);
            ids.set(rows.stream().map(row->row.eventId).toList());
        });
        return ids.get();
    }
    private void prepare(Activity activity,DiscoveryController controller,FeedReadiness readiness,
            Method bodyScope,ArticleDiskCache disk,List<FeedStore.Row> rows)throws Exception{
        for(FeedStore.Row row:rows){
            Item item=row.candidate.readerItem();
            Document body=new Document();
            body.url=item.url;body.title=item.title;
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
            return store.commitRanking(store.version("sources"),store.profile(now).getLong("version"),
                    now,"cold","all",rows);
        }
    }
    void run(){
        String database="test-ui-"+UUID.randomUUID()+".db";
        Activity activity=null;
        try{
            if(!test.getTargetContext().getPackageName().equals("app.quietreader.discoveryprobe"))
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
                long profile=store.profile(now).getLong("version");
                initialId=store.commitRanking(store.version("sources"),profile,now,"cold","all",old);
                store.activateSnapshot(initialId);
                nextId=store.commitRanking(store.version("sources"),profile,now+1,"cold","all",incoming);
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
                admission.set(controller,next);
                field(DiscoveryController.class,"explicitRefreshRunning").setBoolean(controller,true);
                field(DiscoveryController.class,"refreshAdmission").setBoolean(controller,true);
                field(DiscoveryController.class,"refreshAdmissionGoal").setInt(controller,FeedBatch.SIZE);
                // Cross the native-fill grace without sleeping while these rows still require body proof.
                field(DiscoveryController.class,"refreshAdmissionStarted")
                        .setLong(controller,SystemClock.elapsedRealtime()-1_250);
                admit.invoke(controller);
            });
            test.waitForIdleSync();
            AtomicReference<Boolean> waiting=new AtomicReference<>();
            ui(()->waiting.set(admission.get(controller)==next
                    &&!field(DiscoveryController.class,"admissionCommitting").getBoolean(controller)));
            check(Boolean.TRUE.equals(waiting.get())&&visible(controller).equals(oldIds),
                    "14 of 15 required gated bodies keep the old page beyond the native-fill grace");

            prepare(activity,controller,readiness,bodyScope,disk,incoming.subList(14,FeedBatch.SIZE));
            ui(()->admit.invoke(controller));
            await(()->{
                try{return current.getLong(controller)!=initialId;}
                catch(IllegalAccessException error){throw new IllegalStateException(error);}
            });
            List<String> acceptedIds=incoming.subList(0,FeedBatch.SIZE).stream().map(row->row.eventId).toList();
            check(visible(controller).equals(acceptedIds),
                    "the same pending refresh publishes exactly 15 unique eligible rows when proofs complete");

            Object stalled=read.invoke(controller,stageSnapshot(database,challenger));
            prepare(activity,controller,readiness,bodyScope,disk,challenger.subList(0,14));
            AtomicReference<Boolean> stopped=new AtomicReference<>();
            ui(()->{
                admission.set(controller,stalled);
                field(DiscoveryController.class,"explicitRefreshRunning").setBoolean(controller,true);
                field(DiscoveryController.class,"refreshAdmission").setBoolean(controller,true);
                field(DiscoveryController.class,"refreshAdmissionGoal").setInt(controller,FeedBatch.SIZE);
                field(DiscoveryController.class,"admissionCommitting").setBoolean(controller,true);
                field(DiscoveryController.class,"refreshAdmissionStarted")
                        .setLong(controller,SystemClock.elapsedRealtime()-6_100);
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
                admission.set(controller,fast);
                field(DiscoveryController.class,"explicitRefreshRunning").setBoolean(controller,true);
                field(DiscoveryController.class,"refreshAdmission").setBoolean(controller,true);
                field(DiscoveryController.class,"refreshAdmissionRecovered").setBoolean(controller,false);
                field(DiscoveryController.class,"refreshAdmissionGoal").setInt(controller,FeedBatch.SIZE);
                field(DiscoveryController.class,"refreshAdmissionStarted")
                        .setLong(controller,SystemClock.elapsedRealtime()-1_250);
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
        Bundle result=new Bundle();
        result.putString("stream",report+"checks="+checks+" failures="+failures+'\n');
        test.finish(failures==0?Activity.RESULT_OK:Activity.RESULT_CANCELED,result);
    }
}
