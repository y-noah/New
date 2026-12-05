package app.quietreader;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityNodeInfo;
import app.quietreader.discovery.FeedBatch;
import app.quietreader.discovery.FeedStore;
import app.quietreader.discovery.HotCandidate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import static app.quietreader.Models.Source;

final class RecommendationPagesProbe {
    private final Instrumentation test;
    private final StringBuilder report=new StringBuilder();
    private int checks,failures;
    RecommendationPagesProbe(Instrumentation test){this.test=test;}

    private void check(boolean ok,String label){
        checks++;if(!ok)failures++;
        report.append(ok?"PASS ":"FAIL ").append(label).append('\n');
    }
    private static List<FeedStore.Row> pool(long now){
        List<FeedStore.Row> rows=new ArrayList<>();
        for(int n=0;n<300;n++){
            HotCandidate candidate=new HotCandidate(Source.THEPAPER,
                    "https://www.thepaper.cn/newsDetail_forward_"+(now+n),
                    "分页验证的中文候选 "+(n+1),"","",false,n+1,null,now);
            rows.add(new FeedStore.Row(candidate.id,candidate,""));
        }
        return rows;
    }
    private void expectBatches(List<FeedStore.Row> selected,int pages){
        Set<String> unique=new HashSet<>();
        int count=0;
        while(count<selected.size()){
            List<FeedStore.Row> batch=FeedBatch.first(selected.subList(count,selected.size()));
            if(batch.size()!=15)break;
            for(FeedStore.Row row:batch)unique.add(row.eventId);
            count+=batch.size();
        }
        check(selected.size()==pages*15&&count==selected.size()&&unique.size()==selected.size(),
                pages+" configured pages select "+(pages*15)+" distinct rows in full 15-row batches");
    }
    private Activity launch(Context context,String database){
        return test.startActivitySync(new Intent(context,DiscoveryActivity.class)
                .putExtra("test_database",database).putExtra("test_skip_fetch",true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TASK));
    }
    private void openSettings(Activity home,int expected)throws Exception{
        DiscoveryController controller=controller(home);
        long until=SystemClock.elapsedRealtime()+5000;
        boolean[] loaded={false};
        do{
            test.runOnMainSync(()->loaded[0]=controller.recommendationPages()==expected);
            if(loaded[0])break;
            Thread.sleep(40);
        }while(SystemClock.elapsedRealtime()<until);
        if(!loaded[0])throw new IllegalStateException("Discovery did not load the saved page count");
        click("设置");
        click("推荐页数与总量");
    }
    private static AccessibilityNodeInfo named(AccessibilityNodeInfo node,String label){
        if(node==null)return null;
        if(node.isVisibleToUser()&&(label.contentEquals(node.getText()==null?"":node.getText())
                ||label.contentEquals(node.getContentDescription()==null?"":node.getContentDescription())))return node;
        for(int n=0;n<node.getChildCount();n++){
            AccessibilityNodeInfo found=named(node.getChild(n),label);
            if(found!=null)return found;
        }
        return null;
    }
    private static boolean scroll(AccessibilityNodeInfo node,int action){
        if(node==null)return false;
        if(node.isScrollable()&&node.performAction(action))return true;
        for(int n=0;n<node.getChildCount();n++)if(scroll(node.getChild(n),action))return true;
        return false;
    }
    private AccessibilityNodeInfo waitFor(String label,int direction)throws Exception{
        long until=SystemClock.elapsedRealtime()+7000;
        do{
            AccessibilityNodeInfo root=test.getUiAutomation().getRootInActiveWindow();
            AccessibilityNodeInfo found=named(root,label);
            if(found!=null)return found;
            if(direction!=0)scroll(root,direction);
            Thread.sleep(120);
        }while(SystemClock.elapsedRealtime()<until);
        throw new IllegalStateException("Missing settings control "+label);
    }
    private void click(String label)throws Exception{
        int direction=label.equals("2 页 · 30 条")?AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
                :label.equals("推荐页数与总量")?AccessibilityNodeInfo.ACTION_SCROLL_FORWARD:0;
        AccessibilityNodeInfo node=waitFor(label,direction);
        while(node!=null&&!node.isClickable())node=node.getParent();
        if(node==null||!node.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            throw new IllegalStateException("Could not click settings control "+label);
        test.waitForIdleSync();
    }
    private static DiscoveryController controller(Activity activity)throws Exception{
        var owner=DiscoveryActivity.class.getDeclaredField("controller");
        owner.setAccessible(true);
        return (DiscoveryController)owner.get(activity);
    }
    private void finish(Activity activity)throws Exception{
        if(activity==null)return;
        var storage=DiscoveryController.class.getDeclaredField("storage");
        storage.setAccessible(true);
        ExecutorService worker=(ExecutorService)storage.get(controller(activity));
        test.runOnMainSync(activity::finish);
        test.waitForIdleSync();
        worker.awaitTermination(5,TimeUnit.SECONDS);
    }
    private static boolean checked(AccessibilityNodeInfo node){
        while(node!=null){
            if(node.isCheckable())return node.isChecked();
            node=node.getParent();
        }
        return false;
    }
    private static boolean storedPages(Context context,String database,int expected)throws Exception{
        long until=SystemClock.elapsedRealtime()+5000;
        do{
            try(FeedStore store=new FeedStore(context,database)){
                if(store.recommendationPages()==expected)return true;
            }
            Thread.sleep(40);
        }while(SystemClock.elapsedRealtime()<until);
        return false;
    }
    private void verifySettings(Context context)throws Exception{
        String database="test-ui-pages-"+UUID.randomUUID()+".db";
        Activity home=null;
        try{
            if(!context.getPackageName().equals("app.quietreader.discoveryprobe"))
                throw new IllegalStateException("Isolated discovery package required");
            // Callers may inspect the DB while the real controller persists the selected option.
            home=launch(context,database);
            openSettings(home,8);
            check(checked(waitFor("8 页 · 120 条",0)),"settings initially marks eight pages selected");
            click("2 页 · 30 条");
            click("保存");
            check(storedPages(context,database,2),"saving the two-page option persists it to the real database");
            finish(home);home=null;
            home=launch(context,database);
            openSettings(home,2);
            check(checked(waitFor("2 页 · 30 条",AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)),
                    "reopening Discovery and its settings shows the saved two-page selection");
            click("取消");
        }finally{
            finish(home);
            context.deleteDatabase(database);
        }
    }
    void run(){
        Context context=test.getTargetContext();
        String database="test-recommendation-pages-"+UUID.randomUUID()+".db";
        try{
            long now=System.currentTimeMillis();
            List<FeedStore.Row> rows=pool(now);
            try(FeedStore store=new FeedStore(context,database)){
                check(store.recommendationPages()==8,"new installations default to eight pages");
                expectBatches(store.selectRecommendations(rows,now),8);
                check(store.setRecommendationPages(2)&&store.recommendationPages()==2,
                        "changing to two pages is accepted");
                expectBatches(store.selectRecommendations(rows,now+1),2);
            }
            try(FeedStore store=new FeedStore(context,database)){
                check(store.recommendationPages()==2,"the selected page count survives reopening the database");
                expectBatches(store.selectRecommendations(rows,now+2),2);
                check(store.setRecommendationPages(1),"one page is selectable");
                expectBatches(store.selectRecommendations(rows,now+3),1);
                check(store.setRecommendationPages(20),"twenty pages are selectable");
                expectBatches(store.selectRecommendations(rows,now+4),20);
                check(!store.setRecommendationPages(20),"setting the existing page count is a no-op");
                boolean invalid=false;
                try{store.setRecommendationPages(21);}catch(IllegalArgumentException expected){invalid=true;}
                check(invalid&&store.recommendationPages()==20,"out-of-range values do not replace the saved count");
            }
            verifySettings(context);
        }catch(Throwable error){failures++;report.append("ERROR ").append(android.util.Log.getStackTraceString(error)).append('\n');}
        finally{context.deleteDatabase(database);}
        Bundle result=new Bundle();
        result.putString("stream",report+"checks="+checks+" failures="+failures+'\n');
        test.finish(failures==0?Activity.RESULT_OK:Activity.RESULT_CANCELED,result);
    }
}
