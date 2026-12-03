package app.quietreader;

import android.app.AlertDialog;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.View;
import android.widget.ListView;
import app.quietreader.discovery.CandidateOrder;
import app.quietreader.discovery.FeedStore;
import app.quietreader.discovery.EditorialTopic;
import app.quietreader.discovery.HotCandidate;
import app.quietreader.discovery.TopicKeywords;
import org.json.JSONArray;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import static app.quietreader.Models.*;

final class KeywordFeedbackProbe {
    private final Instrumentation test;
    KeywordFeedbackProbe(Instrumentation test){this.test=test;}

    private static Object field(Object owner,String name){
        try{
            Field value=owner.getClass().getDeclaredField(name);
            value.setAccessible(true);
            return value.get(owner);
        }catch(ReflectiveOperationException error){throw new IllegalStateException(error);}
    }
    private static HotCandidate news(Source source,String url,String title,long now){
        return new HotCandidate(source,url,title,"","",false,1,null,now);
    }
    private void seedBody(Context context,HotCandidate candidate,String text)throws Exception{
        Document doc=new Document();
        doc.url=candidate.originalUrl;doc.title=candidate.title;
        Block block=new Block("text",text);
        Section primary=new Section("body","正文",false);
        primary.blocks.add(block);doc.blocks.add(block);doc.sections.add(primary);
        ArticleVersion.capture(candidate.readerItem(),doc);
        boolean[] stamped={false};
        test.runOnMainSync(()->stamped[0]=new ArticleSession(context,candidate.readerItem()).stamp(doc));
        require(stamped[0],"fixture uses reader session");
        new ArticleDiskCache(context).write(doc,doc.cachedNamespace,doc.cachedSession,doc.cachedAt);
    }
    private static void require(boolean valid,String reason){if(!valid)throw new AssertionError(reason);}
    void run(){
        Context context=test.getTargetContext();
        String database="test-ui-keyword-"+UUID.randomUUID()+".db";
        DiscoveryActivity home=null;
        StringBuilder result=new StringBuilder();
        int outcome=android.app.Activity.RESULT_CANCELED;
        try{
            long now=System.currentTimeMillis();
            HotCandidate generic=news(Source.THEPAPER,"https://www.thepaper.cn/newsDetail_forward_"+now,"这是一个新进展",now);
            HotCandidate bodyOnly=news(Source.ITHOME,"https://www.ithome.com/0/999/"+(now%1000+100)+".htm","今天开了一场会",now);
            HotCandidate titleHit=news(Source.CLS,"https://www.cls.cn/detail/"+now,"固态电池安全标准公布",now);
            HotCandidate control=news(Source.V2EX,"https://www.v2ex.com/t/"+now,"聊聊周末徒步路线",now);
            HotCandidate sports=news(Source.WEIBO,"https://s.weibo.com/weibo?q=basketball"+now,"杨毅说咱打不过沙特纯粹是菜",now);
            List<HotCandidate> fixtures=List.of(generic,bodyOnly,titleHit,control,sports);
            try(FeedStore storage=new FeedStore(context,database)){
                for(Source source:Source.values())storage.enable(source,fixtures.stream().anyMatch(item->item.source==source));
                for(HotCandidate candidate:fixtures){
                    storage.upsertSnapshot(candidate.source,storage.beginRefresh(candidate.source),List.of(candidate),now);
                }
                storage.finishInterestSetup(List.of(),Map.of(),now);
            }
            seedBody(context,generic,"固态电池正式进入量产阶段。企业公布固态电池的生产方案。固态电池采用硫化物电解质，产业链正在扩建产能。");
            seedBody(context,bodyOnly,"产业协会会议讨论固态电池与动力电池标准。");
            home=(DiscoveryActivity)test.startActivitySync(new Intent(context,DiscoveryActivity.class)
                .putExtra("test_skip_fetch",true).putExtra("test_database",database)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            DiscoveryActivity owner=home;
            DiscoveryController controller=(DiscoveryController)field(owner,"controller");
            AtomicBoolean visible=new AtomicBoolean(false);
            long readyDeadline=SystemClock.elapsedRealtime()+12000;
            while(!visible.get()&&SystemClock.elapsedRealtime()<readyDeadline){
                test.runOnMainSync(()->visible.set(((List<?>)field(controller,"rows")).size()==fixtures.size()));
                if(!visible.get())Thread.sleep(25);
            }
            require(visible.get(),"all controlled candidates are visible before the feedback");
            Method show=DiscoveryActivity.class.getDeclaredMethod("showDisinterest",HotCandidate.class);show.setAccessible(true);
            test.runOnMainSync(()->{
                try{show.invoke(owner,sports);}
                catch(ReflectiveOperationException error){throw new IllegalStateException(error);}
                AlertDialog dialog=(AlertDialog)field(owner,"topicFeedbackDialog");
                require("不推荐「篮球」".equals(dialog.getListView().getItemAtPosition(0)),
                        "the example headline shows Basketball before a body callback");
                dialog.dismiss();
            });
            long[] samples=new long[300];
            for(int n=0;n<samples.length;n++){
                long start=SystemClock.elapsedRealtimeNanos();
                EditorialTopic.classify(fixtures.get(n%fixtures.size()),"");
                samples[n]=SystemClock.elapsedRealtimeNanos()-start;
            }
            java.util.Arrays.sort(samples);
            result.append("PASS title-only Basketball option; matching samples=300 p50Us=")
                  .append(samples[149]/1000).append(" p95Us=").append(samples[284]/1000).append('\n');
            // Exercise the Activity dialog and real scoped cache acquisition.
            long started=SystemClock.elapsedRealtime();
            test.runOnMainSync(()->{
                try{show.invoke(owner,generic);}
                catch(ReflectiveOperationException error){throw new IllegalStateException(error);}
            });
            long menuMs=SystemClock.elapsedRealtime()-started;
            AtomicInteger word=new AtomicInteger(-1);
            long deadline=started+8000;
            while(word.get()<0&&SystemClock.elapsedRealtime()<deadline){
                test.runOnMainSync(()->{
                    AlertDialog dialog=(AlertDialog)field(owner,"topicFeedbackDialog");
                    require(dialog!=null&&dialog.isShowing(),"keyword menu opens");
                    ListView entries=dialog.getListView();
                    for(int n=0;n<entries.getCount();n++)if("不推荐「电池和储能」".equals(entries.getItemAtPosition(n)))word.set(n);
                });
                if(word.get()<0)Thread.sleep(20);
            }
            require(word.get()>=0,"generic headline receives a catalogue label from cached original body");
            result.append("PASS selectable body label, menuMs=").append(menuMs)
                .append(" readyMs=").append(SystemClock.elapsedRealtime()-started).append('\n');
            test.runOnMainSync(()->{
                AlertDialog dialog=(AlertDialog)field(owner,"topicFeedbackDialog");
                ListView entries=dialog.getListView();int position=word.get();
                View row=entries.getChildAt(position-entries.getFirstVisiblePosition());
                require(entries.performItemClick(row,position,entries.getAdapter().getItemId(position)),"select keyword in dialog");
            });
            String[] feedbackId={null};
            deadline=SystemClock.elapsedRealtime()+10000;
            try(FeedStore storage=new FeedStore(context,database)){
                while(feedbackId[0]==null&&SystemClock.elapsedRealtime()<deadline){
                    JSONArray history=storage.activeFeedback(System.currentTimeMillis());
                    for(int n=0;n<history.length();n++){
                        var feedback=history.getJSONObject(n);
                        if("editorial_topic".equals(feedback.optString("scope")))feedbackId[0]=feedback.getString("id");
                    }
                    if(feedbackId[0]==null)Thread.sleep(25);
                }
                require(feedbackId[0]!=null,"keyword feedback saved through dialog");
                String topic=TopicKeywords.topicKey(EditorialTopic.BATTERY_STORAGE);
                List<HotCandidate> candidates=storage.candidates(100,0);
                while(candidates.stream().noneMatch(item->item.id.equals(bodyOnly.id)&&item.keywordHits.contains(topic))
                        &&SystemClock.elapsedRealtime()<deadline){
                    Thread.sleep(25);candidates=storage.candidates(100,0);
                }
                require(candidates.stream().anyMatch(item->item.id.equals(bodyOnly.id)&&item.keywordHits.contains(topic)),
                        "saving the rule indexes a verified secondary-source body with a generic title");
                JSONArray applied=storage.activeFeedback(System.currentTimeMillis());
                require(TopicKeywords.active(applied).equals(Set.of(topic)),"rule scope is global");
                Set<String> remaining=ids(candidates,applied);
                require(remaining.contains(control.id)&&!remaining.contains(generic.id)&&!remaining.contains(titleHit.id)
                        &&!remaining.contains(bodyOnly.id),"global rule blocks original, title match, body match and preserves control");
                result.append("PASS both title and body matches across platforms, unrelated article preserved\n");
                storage.undo(feedbackId[0],System.currentTimeMillis());
                Set<String> restored=ids(storage.candidates(100,0),storage.activeFeedback(System.currentTimeMillis()));
                require(restored.containsAll(Set.of(generic.id,bodyOnly.id,titleHit.id,control.id)),"undo restores all candidate types");
                result.append("PASS undo restores original and cross-platform matches\n");
            }
            result.append("checks=4 failures=0\n");
            outcome=android.app.Activity.RESULT_OK;
        }catch(Throwable error){
            result.append(android.util.Log.getStackTraceString(error));
        }finally{
            if(home!=null){
                DiscoveryActivity closing=home;
                DiscoveryController controller=(DiscoveryController)field(home,"controller");
                test.runOnMainSync(()->{controller.close();closing.finish();});
                try{((ExecutorService)field(controller,"storage")).awaitTermination(5,TimeUnit.SECONDS);}
                catch(InterruptedException error){Thread.currentThread().interrupt();}
            }
            context.deleteDatabase(database);
        }
        Bundle bundle=new Bundle();bundle.putString("stream",result.toString());
        test.finish(outcome,bundle);
    }
    private Set<String> ids(List<HotCandidate> candidates,JSONArray feedback){
        Set<String> result=new java.util.HashSet<>();
        for(FeedStore.Row row:CandidateOrder.forModels(candidates,feedback))for(HotCandidate item:row.entries)result.add(item.id);
        return result;
    }
}
