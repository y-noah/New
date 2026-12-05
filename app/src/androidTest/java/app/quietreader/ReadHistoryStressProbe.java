package app.quietreader;

import android.app.*;
import android.os.*;
import app.quietreader.discovery.*;
import java.util.*;
import static app.quietreader.Models.*;

/** Deterministic multi-source stress on real SQLite; never runs on a user's phone. */
final class ReadHistoryStressProbe {
    private final Instrumentation test;private int checks,failures;private StringBuilder report=new StringBuilder();
    ReadHistoryStressProbe(Instrumentation test){this.test=test;}
    private void check(boolean ok,String text){checks++;if(!ok){failures++;report.append("FAIL ").append(text).append('\n');}}
    private String url(Source source,int n){switch(source){case V2EX:return "https://www.v2ex.com/t/"+n+"#reply10";case ZHIHU:return "https://www.zhihu.com/question/"+n;case ITHOME:return "https://www.ithome.com/0/900/"+n+".htm";case CLS:return "https://www.cls.cn/detail/"+n;case THEPAPER:return "https://www.thepaper.cn/newsDetail_forward_"+n;default:return "https://www.bbc.com/zhongwen/articles/c"+n;}}
    private List<FeedStore.Row> all(FeedStore store,long id)throws Exception{List<FeedStore.Row> rows=new ArrayList<>();int count=store.snapshotInfo(id).getInt("count");for(int n=0;n<count;n+=200)rows.addAll(store.readSnapshot(id,200,n));return rows;}
    private long rebuild(FeedStore store,List<FeedStore.Row> candidates,long now)throws Exception{
        List<FeedStore.Row> selected=store.selectRecommendations(candidates,now);
        check(selected.size()<=RecommendationWindow.SIZE,"rebuild keeps the recommendation window bounded");
        return store.commitRanking(store.version("sources"),store.profile(now).getLong("version"),now,"cold","all",FeedSourceBalance.spread(selected));
    }
    private void retainsOldReadFacts(String database,ArticleReadHistory history,long now){
        HotCandidate old=new HotCandidate(Source.ZHIHU,"https://www.zhihu.com/question/99009100",
                "长期保留的已读原文","","",false,1,null,now);
        HotCandidate fresh=new HotCandidate(Source.THEPAPER,"https://www.thepaper.cn/newsDetail_forward_99009101",
                "同一个事件的新来源","","",false,1,null,now);
        history.mark(old,now-181L*86400000);
        check(history.seen(old),"read facts remain effective beyond the former 180-day limit");
        var log=test.getTargetContext().getSharedPreferences("article-reads-"+HotCandidate.hash(database),0);
        var edit=log.edit();
        for(int n=0;n<5005;n++)edit.putLong("test-history-"+n,now);
        check(edit.commit(),"large isolated history writes successfully");
        HotCandidate another=new HotCandidate(Source.ZHIHU,"https://www.zhihu.com/question/99009102",
                "追加的另一条文章","","",false,2,null,now);
        history.mark(another,now);
        check(history.seen(old)&&log.getLong("test-history-0",0)==now,
                "marking another item does not evict old records above 5000");
        FeedStore.Row grouped=new FeedStore.Row("group",fresh,"",List.of(fresh,old));
        check(history.unread(List.of(grouped)).isEmpty(),"read grouped articles cannot return with a different representative");
    }
    void run(){String database="test-ui-read-stress-"+UUID.randomUUID()+".db";long start=SystemClock.elapsedRealtime();
        try{
            if(!test.getTargetContext().getPackageName().equals("app.quietreader.discoveryprobe")||!Build.HARDWARE.equals("ranchu"))throw new IllegalStateException("emulator only");
            Source[] sources={Source.V2EX,Source.ZHIHU,Source.ITHOME,Source.CLS,Source.THEPAPER,Source.BBC};int[] supplies={180,80,50,65,90,40};long now=System.currentTimeMillis();Set<String> consumed=new HashSet<>();ArticleReadHistory history=new ArticleReadHistory(test.getTargetContext(),database);
            List<FeedStore.Row> initial=new ArrayList<>();
            try(FeedStore seed=new FeedStore(test.getTargetContext(),database)){
                for(Source s:Source.values())seed.enable(s,Arrays.asList(sources).contains(s));
                for(int s=0;s<sources.length;s++){List<HotCandidate> candidates=new ArrayList<>();for(int n=0;n<supplies[s];n++){HotCandidate c=new HotCandidate(sources[s],url(sources[s],800000+s*10000+n),"混排已读独立事件"+(s*10000+n),"不依靠候选数量决定平台权重","",false,n+1,null,now);candidates.add(c);initial.add(new FeedStore.Row(c.id,c,""));}seed.upsertSnapshot(sources[s],seed.beginRefresh(sources[s]),candidates,now);}
                long id=rebuild(seed,initial,now);seed.activateSnapshot(id);
            }
            long maxMs=0;for(int round=0;round<120;round++)try(FeedStore store=new FeedStore(test.getTargetContext(),database)){
                long began=SystemClock.elapsedRealtime(),at=System.currentTimeMillis();List<FeedStore.Row> before=all(store,store.activeSnapshot());
                if(round%10==0){List<FeedStore.Row> updated=new ArrayList<>();List<HotCandidate> v2ex=new ArrayList<>();for(FeedStore.Row row:initial){HotCandidate c=row.candidate;if(c.source==Source.V2EX){c=new HotCandidate(c.source,c.originalUrl.replace("reply10","reply"+(100+round)),c.title+"更新"+round,c.snippet,"9999",false,c.sourceRank,null,at);v2ex.add(c);}updated.add(new FeedStore.Row(c.id,c,""));}store.upsertSnapshot(Source.V2EX,store.beginRefresh(Source.V2EX),v2ex,at);long id=rebuild(store,updated,at);store.activateSnapshot(id);before=all(store,id);}
                long id=round%2==0?store.presentationSnapshot(store.activeSnapshot(),"all",before,at):store.refreshSnapshot(store.activeSnapshot(),"all",at);
                check(id>0,"round "+round+" snapshot accepted");if(id<0)throw new IllegalStateException("invalid snapshot "+round);
                List<FeedStore.Row> all=all(store,id);
                boolean recycled=all.isEmpty();
                if(recycled){
                    List<FeedStore.Row> candidates=new ArrayList<>();
                    for(HotCandidate candidate:store.candidates(5000,0))candidates.add(new FeedStore.Row(candidate.id,candidate,""));
                    id=store.advanceOrRecycle(rebuild(store,candidates,at),"all",at).snapshot;
                    all=all(store,id);
                }
                store.activateSnapshot(id);List<FeedStore.Row> batch=FeedBatch.first(all);
                check(all.stream().noneMatch(r->consumed.contains(ArticleReadIdentity.key(r.candidate))),"round "+round+" no consumed identity across all saved rows");
                check(batch.size()==Math.min(FeedBatch.SIZE,all.size()),"round "+round+" allows a short last page");
                check(batch.stream().map(r->ArticleReadIdentity.key(r.candidate)).distinct().count()==batch.size(),"round "+round+" no duplicate originals within a batch");
                store.recordPresentation(batch,at,true);
                for(int offset:new int[]{0,8})if(offset<batch.size()){HotCandidate c=batch.get(offset).candidate;history.mark(c,at);consumed.add(ArticleReadIdentity.key(c));}
                if(round%13==0){
                    List<HotCandidate> retained=store.candidates(5000,0);store.clearDerivedCache();List<FeedStore.Row> restored=new ArrayList<>();
                    for(Source source:sources){List<HotCandidate> group=new ArrayList<>();for(HotCandidate c:retained)if(c.source==source){group.add(c);restored.add(new FeedStore.Row(c.id,c,""));}store.upsertSnapshot(source,store.beginRefresh(source),group,at);}
                    long restoredId=rebuild(store,restored,at);store.activateSnapshot(restoredId);
                    check(all(store,restoredId).stream().noneMatch(r->consumed.contains(ArticleReadIdentity.key(r.candidate))),"round "+round+" cache clear and recollection do not restore read originals");
                }
                check(store.activeFeedback(at).length()==0,"round "+round+" no synthetic preferences from reads");
                if(!batch.isEmpty())check(new ArticleReadHistory(test.getTargetContext(),database).seen(batch.get(0).candidate),"round "+round+" record survives new owner/cache clear");
                maxMs=Math.max(maxMs,SystemClock.elapsedRealtime()-began);
                if(round%20==19){Bundle progress=new Bundle();progress.putString("stream","mixed-source rounds="+(round+1)+" failures="+failures+"\n");test.sendStatus(0,progress);}
            }
            retainsOldReadFacts(database,history,now);
            report.append("rounds=120 sourceCount=6 originalCandidates=505 readOriginals=").append(consumed.size()).append(" elapsedMs=").append(SystemClock.elapsedRealtime()-start).append(" maxRoundMs=").append(maxMs).append('\n');
        }catch(Throwable e){failures++;report.append(android.util.Log.getStackTraceString(e));}
        finally{test.getTargetContext().deleteDatabase(database);test.getTargetContext().deleteSharedPreferences("article-reads-"+HotCandidate.hash(database));}
        Bundle result=new Bundle();result.putString("stream",report.append("checks=").append(checks).append(" failures=").append(failures).append('\n').toString());test.finish(failures==0?Activity.RESULT_OK:Activity.RESULT_CANCELED,result);
    }
}
