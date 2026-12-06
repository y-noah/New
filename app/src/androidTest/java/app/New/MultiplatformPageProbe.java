package app.New;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.os.Bundle;
import android.os.SystemClock;
import app.New.discovery.FeedBatch;
import app.New.discovery.FeedReadiness;
import app.New.discovery.FeedStore;
import app.New.discovery.HotCandidate;
import app.New.discovery.HotSourceCatalog;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import static app.New.Models.*;

/** Five successive home admissions over a skewed pool with real cached bodies and cold candidates. */
final class MultiplatformPageProbe {
    private final Instrumentation test;

    MultiplatformPageProbe(Instrumentation test){this.test=test;}

    private interface Work {void run()throws Exception;}

    private void ui(Work work)throws Exception{
        AtomicReference<Exception> error=new AtomicReference<>();
        test.runOnMainSync(()->{try{work.run();}catch(Exception failure){error.set(failure);}});
        if(error.get()!=null)throw error.get();
    }

    private static Field field(String name)throws Exception{
        Field field=DiscoveryController.class.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private static Method method(String name,Class<?>... arguments)throws Exception{
        Method method=DiscoveryController.class.getDeclaredMethod(name,arguments);
        method.setAccessible(true);
        return method;
    }

    @SuppressWarnings("unchecked")
    private static List<FeedStore.Row> current(DiscoveryController controller)throws Exception{
        return List.copyOf((List<FeedStore.Row>)field("rows").get(controller));
    }

    private List<FeedStore.Row> settled(DiscoveryController controller)throws Exception{
        long deadline=SystemClock.elapsedRealtime()+6000;
        AtomicReference<List<FeedStore.Row>> result=new AtomicReference<>();
        while(SystemClock.elapsedRealtime()<deadline){
            ui(()->{
                List<FeedStore.Row> rows=current(controller);
                if(!rows.isEmpty()&&!ReaderStartup.pending()&&!field("explicitRefreshRunning").getBoolean(controller))
                    result.set(rows);
            });
            if(result.get()!=null){
                ((ExecutorService)field("storage").get(controller)).submit(()->{}).get(5,TimeUnit.SECONDS);
                return result.get();
            }
            Thread.sleep(25);
        }
        throw new IllegalStateException("Feed presentation did not settle");
    }

    private static FeedStore.Row row(Source source,long token,int rank,String title){
        String url=switch(source){
            case WEIBO->"https://m.weibo.cn/detail/"+token;
            case ZHIHU->"https://www.zhihu.com/question/"+token;
            case TIEBA->"https://tieba.baidu.com/p/"+token;
            case HUPU->"https://bbs.hupu.com/"+token+".html";
            case V2EX->"https://www.v2ex.com/t/"+token;
            case THEPAPER->"https://www.thepaper.cn/newsDetail_forward_"+token;
            default->"https://"+UrlPolicy.host(source.boardPage())+"/synthetic-probe-"+token;
        };
        if(!UrlPolicy.belongs(source,url))throw new IllegalStateException("Invalid fixture URL for "+source);
        HotCandidate candidate=new HotCandidate(source,url,title+" 中文话题 "+token,"","",false,rank,null,token);
        return new FeedStore.Row(candidate.id,candidate,"");
    }

    private void saveBody(Activity home,DiscoveryController controller,FeedReadiness readiness,
            Method scope,ArticleDiskCache disk,FeedStore.Row row)throws Exception{
        Item item=row.candidate.readerItem();
        Document body=new Document();
        body.title=item.title;
        body.url=item.url;
        body.blocks.add(new Block("text","用于验证首页连续换页的已保存文章正文。"));
        ArticleVersion.capture(item,body);
        String[] identity={null};
        ui(()->{
            if(!new ArticleSession(home,item).stamp(body))throw new IllegalStateException("Fixture session changed");
            identity[0]=(String)scope.invoke(controller,row.candidate);
        });
        disk.write(body,body.cachedNamespace,body.cachedSession,body.cachedAt);
        ui(()->readiness.persisted(FeedReadiness.key(row.candidate),identity[0],body.cachedAt));
    }

    private static boolean gated(Source source){
        return source==Source.WEIBO||source==Source.ZHIHU||source==Source.TIEBA||source==Source.HUPU;
    }

    void run(){
        Bundle result=new Bundle();
        StringBuilder report=new StringBuilder();
        String dbName="test-ui-"+UUID.randomUUID()+".db";
        Activity home=null;
        int status=Activity.RESULT_OK;
        try{
            if(!test.getTargetContext().getPackageName().equals("app.New.discoveryprobe"))
                throw new IllegalStateException("Isolated discovery package required");
            long now=System.currentTimeMillis();
            List<FeedStore.Row> old=new ArrayList<>(),ranked=new ArrayList<>(),warm=new ArrayList<>();
            Set<String> blocked=new HashSet<>(),cached=new HashSet<>(),shown=new HashSet<>();
            for(int rank=1;rank<=15;rank++){
                FeedStore.Row row=row(Source.THEPAPER,now+rank,rank,"原有页面");
                old.add(row);shown.add(row.eventId);
            }
            List<Source> sources=HotSourceCatalog.HOT;
            for(int index=0;index<sources.size();index++){
                Source source=sources.get(index);
                int count=source==Source.V2EX?34:8;
                for(int rank=1;rank<=count;rank++){
                    FeedStore.Row row=row(source,now+100+index*100L+rank,rank,"候选排序");
                    ranked.add(row);
                    if((gated(source)&&rank<=5)||rank==2||source==Source.V2EX&&rank<=12){
                        warm.add(row);cached.add(row.eventId);
                    }else if(gated(source))blocked.add(row.eventId);
                }
            }
            FeedStore.Row failed=ranked.stream().filter(row->row.candidate.source==Source.THEPAPER
                    &&row.candidate.sourceRank==1).findFirst().orElseThrow();
            blocked.add(failed.eventId);
            try(FeedStore store=new FeedStore(test.getTargetContext(),dbName)){
                store.ensureCandidatePolicy();
                for(Source source:sources){
                    List<HotCandidate> items=new ArrayList<>();
                    for(FeedStore.Row row:ranked)if(row.candidate.source==source)items.add(row.candidate);
                    if(source==Source.THEPAPER)for(FeedStore.Row row:old)items.add(row.candidate);
                    store.upsertSnapshot(source,store.beginRefresh(source),items,now);
                }
                long source=store.version("sources");
                long initial=store.commitRanking(source,now,"cold","all",old);
                store.activateSnapshot(initial);
                home=test.startActivitySync(new Intent(test.getTargetContext(),DiscoveryActivity.class)
                        .putExtra("test_skip_fetch",true).putExtra("test_database",dbName)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TASK));
                if(ReadingNetwork.offline(home))throw new IllegalStateException("This probe needs a validated network for on-demand eligibility");
                Field owned=DiscoveryActivity.class.getDeclaredField("controller");
                owned.setAccessible(true);
                DiscoveryController controller=(DiscoveryController)owned.get(home);
                if(settled(controller).size()!=FeedBatch.SIZE)throw new IllegalStateException("Fixture initial page is incomplete");
                ui(()->{
                    // Authenticated Zhihu can be opened on demand in the same session.
                    for(FeedStore.Row row:ranked){
                        HotCandidate item=row.candidate;
                        if(item.source==Source.ZHIHU&&SourceSession.authenticatedZhihu(item.originalUrl)
                                ||item.source==Source.WEIBO&&SourceSession.authenticatedWeibo(item.originalUrl))blocked.remove(row.eventId);
                    }
                });
                Method scope=method("bodyScope",HotCandidate.class);
                FeedReadiness readiness=(FeedReadiness)field("readiness").get(controller);
                ArticleDiskCache disk=new ArticleDiskCache(home);
                for(FeedStore.Row row:warm)saveBody(home,controller,readiness,scope,disk,row);
                ui(()->readiness.failed(FeedReadiness.key(failed.candidate),
                        (String)scope.invoke(controller,failed.candidate),System.currentTimeMillis()));
                long pool=store.commitRanking(source,now+1,"cold","all",ranked);
                Set<Source> coverage=EnumSet.noneOf(Source.class);
                int cachedShown=0,coldShown=0;
                Method read=method("read",long.class),admit=method("tryAdmission");
                Method refresh=method("explicitRefreshing",boolean.class);
                for(int page=1;page<=5;page++){
                    long next=store.presentationSnapshot(pool,"all",List.of(),System.currentTimeMillis());
                    if(next<=0)throw new IllegalStateException("Ranking could not advance on page "+page);
                    Object snapshot=read.invoke(controller,next);
                    ui(()->{
                        refresh.invoke(controller,true);
                        field("admission").set(controller,snapshot);
                        field("refreshAdmission").setBoolean(controller,true);
                        field("refreshAdmissionStarted").setLong(controller,SystemClock.elapsedRealtime()-350);
                        field("refreshRequestedAt").setLong(controller,SystemClock.elapsedRealtime()-350);
                        field("refreshAdmissionGoal").setInt(controller,FeedBatch.SIZE);
                        field("afterAdmission").set(controller,(Runnable)()->{
                            try{refresh.invoke(controller,false);}
                            catch(Exception failure){throw new IllegalStateException(failure);}
                        });
                        admit.invoke(controller);
                    });
                    List<FeedStore.Row> actual=settled(controller);
                    // Advance the currently accepted snapshot just as the reader does.
                    // A fixed seed snapshot ages out as admission creates new revisions.
                    pool=field("snapshot").getLong(controller);
                    if(actual.size()!=FeedBatch.SIZE)throw new IllegalStateException("Short page "+page+": "+actual.size());
                    for(FeedStore.Row row:actual){
                        if(!shown.add(row.eventId))throw new IllegalStateException("Card repeated on page "+page);
                        if(blocked.contains(row.eventId))throw new IllegalStateException("Unproven or failed card on page "+page);
                        coverage.add(row.candidate.source);
                        if(cached.contains(row.eventId))cachedShown++;else coldShown++;
                    }
                    if(page==4&&!coverage.containsAll(sources))
                        throw new IllegalStateException("Missing source after four full pages: "+coverage);
                    report.append("PASS page ").append(page).append(" rows=15 sourcesSeen=").append(coverage.size()).append('\n');
                }
                if(cachedShown==0||coldShown==0)throw new IllegalStateException("Expected both disk-backed and on-demand cards");
                report.append("PASS cached=").append(cachedShown).append(" onDemand=").append(coldShown).append('\n');
            }
        }catch(Throwable failure){
            status=Activity.RESULT_CANCELED;
            report.append("ERROR ").append(android.util.Log.getStackTraceString(failure)).append('\n');
        }finally{
            if(home!=null){Activity target=home;test.runOnMainSync(target::finish);test.waitForIdleSync();}
            test.getTargetContext().deleteDatabase(dbName);
        }
        result.putString("stream",report.toString());
        test.finish(status,result);
    }
}
