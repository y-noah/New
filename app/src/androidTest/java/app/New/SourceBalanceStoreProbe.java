package app.New;
import android.app.*;
import android.os.*;
import app.New.discovery.*;
import org.json.*;
import java.util.*;
import java.util.concurrent.*;
import static app.New.Models.*;
/** Isolated SQLite source configuration and eligibility; never writes user data. */
final class SourceBalanceStoreProbe {
    private final Instrumentation test;private int checks,failures;private final StringBuilder report=new StringBuilder();
    SourceBalanceStoreProbe(Instrumentation test){this.test=test;}
    private void check(boolean ok,String label){checks++;if(!ok)failures++;report.append(ok?"PASS ":"FAIL ").append(label).append('\n');}
    void run(){String name="test-source-balance-"+UUID.randomUUID()+".db";
        try{
            try(FeedStore store=new FeedStore(test.getTargetContext(),name)){
                store.enable(Source.TIEBA,true);store.enable(Source.HUPU,false);store.enable(Source.WEIBO,false);
            }
            try(FeedStore store=new FeedStore(test.getTargetContext(),name)){
                check(store.getWritableDatabase().getVersion()==19&&store.sourceState(Source.NYT).getBoolean("enabled"),"NYT is enabled by default");
                check(!store.sourceState(Source.WEIBO).getBoolean("enabled")&&!store.sourceState(Source.HUPU).getBoolean("enabled")&&store.sourceState(Source.TIEBA).getBoolean("enabled"),"source choices survive reopening");
                long now=System.currentTimeMillis();HotCandidate topic=new HotCandidate(Source.TIEBA,"https://tieba.baidu.com/p/1234567890","中文文字主题","","",false,1,null,now);
                store.ensureCandidatePolicy();long revision=store.beginRefresh(Source.TIEBA);store.upsertSnapshot(Source.TIEBA,revision,List.of(topic),now);
                check(store.currentCandidate(topic)&&CandidateOrder.arrange(store.candidates(5000,0),false).size()==1,"enabled text source passes candidate and snapshot eligibility");
                long at=now-10_000;
                HotCandidate story=new HotCandidate(Source.BBC,"https://www.bbc.com/zhongwen/1","原有新闻","","",false,1,null,at);
                HotCandidate added=new HotCandidate(Source.BBC,"https://www.bbc.com/zhongwen/2","新增新闻","","",false,2,null,at);
                store.upsertSnapshot(Source.BBC,store.beginRefresh(Source.BBC),List.of(story),at);
                check(store.sourceState(Source.BBC).getInt("newCount24h")==0,"first board is a baseline");
                store.upsertSnapshot(Source.BBC,store.beginRefresh(Source.BBC),List.of(added,story),at+1);
                store.upsertSnapshot(Source.BBC,store.beginRefresh(Source.BBC),List.of(story,added),at+2);
                store.failRefresh(Source.BBC,store.beginRefresh(Source.BBC),"OFFLINE","fixture");
                JSONObject stats=store.sourceState(Source.BBC);
                check(stats.getLong("lastSuccessAt")==at+2&&stats.getLong("lastChangedAt")==at+1&&stats.getInt("newCount24h")==1,
                        "rank-only and failed refreshes preserve the content clock");
                store.upsertSnapshot(Source.BBC,store.beginRefresh(Source.BBC),List.of(story),at+3);
                store.upsertSnapshot(Source.BBC,store.beginRefresh(Source.BBC),List.of(story,added),at+4);
                check(store.sourceState(Source.BBC).getInt("newCount24h")==1,"a returning headline is not double-counted");
                store.enable(Source.BBC,false);
                store.enable(Source.TIEBA,false);check(!store.currentCandidate(topic)&&store.candidates(5000,0).isEmpty(),"disabling text source removes it immediately");
                FeedStore.Row first=new FeedStore.Row(topic.id,topic,"");long initial=store.balanceTurn();
                store.recordPresentation(List.of(first),now,true);check(store.balanceTurn()==initial+1,"actual balanced presentation advances allocation turn");
                store.recordPresentation(List.of(first),now+1,true);check(store.balanceTurn()==initial+1,"body refresh or repeated publication cannot spend another allocation turn");
                HotCandidate another=new HotCandidate(Source.ZHIHU,"https://www.zhihu.com/question/123","另一条中文主题","","",false,1,null,now);
                store.recordPresentation(List.of(new FeedStore.Row(another.id,another,"")),now+2,false);check(store.balanceTurn()==initial+1,"single-source and newest views do not skew mixed allocation");
                store.enable(Source.NYT,false);
            }
            try(FeedStore store=new FeedStore(test.getTargetContext(),name)){check(!store.sourceState(Source.NYT).getBoolean("enabled"),"new source opt-out persists on reopen");check(store.balanceTurn()==1,"allocation turn persists after process/store reopen");check(store.sourceState(Source.BBC).getInt("newCount24h")==1,"board history persists on reopen");}
        }catch(Throwable error){failures++;report.append("ERROR ").append(error).append('\n');}
        finally{test.getTargetContext().deleteDatabase(name);}
        report.append("checks=").append(checks).append(" failures=").append(failures).append('\n');Bundle out=new Bundle();out.putString("stream",report.toString());test.finish(failures==0?Activity.RESULT_OK:Activity.RESULT_CANCELED,out);
    }
}
