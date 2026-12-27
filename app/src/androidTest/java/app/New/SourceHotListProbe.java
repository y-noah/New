package app.New;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ListView;
import android.widget.TextView;
import app.New.discovery.FeedStore;
import app.New.discovery.HotCandidate;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import static app.New.Models.*;

/** Isolates platform browsing from home ranking and public source availability. */
final class SourceHotListProbe {
    private final Instrumentation test;
    private final StringBuilder report=new StringBuilder();
    private DiscoveryActivity home;
    private MainActivity reader;

    SourceHotListProbe(Instrumentation test){this.test=test;}

    void run(){
        Context context=test.getTargetContext();
        if(!"app.New.discoveryprobe".equals(context.getPackageName())){
            Bundle result=new Bundle();result.putString("stream","Isolated discovery probe required");
            test.finish(Activity.RESULT_CANCELED,result);return;
        }
        String database="test-ui-source-hot-"+UUID.randomUUID()+".db";
        boolean passed=false;
        try{
            long now=System.currentTimeMillis();
            List<HotCandidate> zhihu=new ArrayList<>();
            for(int n=1;n<=19;n++)zhihu.add(candidate(Source.ZHIHU,"https://www.zhihu.com/question/"+(now*100+n),n,now));
            List<HotCandidate> weibo=List.of(candidate(Source.WEIBO,"https://m.weibo.cn/status/First"+now,1,now),
                    candidate(Source.WEIBO,"https://m.weibo.cn/status/Second"+now,2,now));
            HotCandidate cached=zhihu.get(0);
            try(FeedStore store=new FeedStore(context,database)){
                store.ensureCandidatePolicy();
                List<HotCandidate> reversed=new ArrayList<>(zhihu);Collections.reverse(reversed);
                check(store.upsertSnapshot(Source.ZHIHU,store.beginRefresh(Source.ZHIHU),reversed,now)
                        &&store.upsertSnapshot(Source.WEIBO,store.beginRefresh(Source.WEIBO),weibo,now),"both source snapshots are seeded");
                List<FeedStore.Row> homeRows=new ArrayList<>();
                for(HotCandidate candidate:weibo)homeRows.add(new FeedStore.Row(candidate.id,candidate,""));
                long snapshot=store.commitRanking(store.version("sources"),now,"cold","WEIBO",homeRows);
                store.activateSnapshot(snapshot);
            }
            new ArticleReadHistory(context,database).mark(cached,now);
            home=(DiscoveryActivity)test.startActivitySync(new Intent(context,DiscoveryActivity.class)
                    .putExtra("test_skip_fetch",true).putExtra("test_database",database)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TASK));
            await(()->listed(2,weibo.get(0).title),"home starts with the saved Weibo recommendation filter");
            click("内容来源");
            await(()->find(root(),"进入知乎热榜")!=null,"source settings show an explicit Zhihu entry");
            test.setInTouchMode(false);
            await(()->!list(root()).isInTouchMode(),"source settings receive keyboard navigation mode");
            ui(()->{
                View entry=find(root(),"进入知乎热榜");
                check(list(root()).getDescendantFocusability()==ViewGroup.FOCUS_AFTER_DESCENDANTS
                        &&entry.isFocusable()&&entry.requestFocus(),"source entry can be focused by keyboard");
            });
            test.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER);
            await(()->find(root(),"知乎热榜")!=null&&listed(19,cached.title),"source page shows all 19 Zhihu rows in site rank order");
            ui(()->{
                ListView list=list(root());
                View tail=list.getAdapter().getView(18,null,list);
                check(find(tail,zhihu.get(18).title)!=null,"row 19 is bindable beyond the home limit");
                check(hasPrefix(root(),"已读 · 知乎"),"source row reuses the normal read marker");
                View card=((ViewGroup)list.getChildAt(0)).getChildAt(0);
                check(list.getDescendantFocusability()==ViewGroup.FOCUS_AFTER_DESCENDANTS
                        &&card.isFocusable(),"article card can be focused by keyboard");
            });
            await(()->!ReaderStartup.pending()&&!ReaderStartup.deferred()&&!ReaderStartup.failed(),"reader startup is ready");
            String marker="隔离的共享阅读缓存正文，平台热榜应直接复用这段内容。";
            Field owner=DiscoveryActivity.class.getDeclaredField("controller");owner.setAccessible(true);
            DiscoveryController controller=(DiscoveryController)owner.get(home);
            ui(()->{
                Item item=cached.readerItem();Document body=new Document();
                body.url=item.url;body.title=item.title;body.blocks.add(new Block("text",marker));
                ArticleVersion.capture(item,body);
                Repository repository=new Repository(context);
                try{
                    repository.cacheArticle(body);
                    check(repository.cachedArticle(item)!=null,"shared article cache is ready before navigation");
                    controller.topicPrepared(item,body);
                }finally{repository.close();}
            });
            await(()->find(root(),marker)!=null,"verified body supplies the visible board-only row preview");
            Instrumentation.ActivityMonitor monitor=test.addMonitor(MainActivity.class.getName(),null,false);
            try{
                ui(()->{
                    ListView list=list(root());View card=((ViewGroup)list.getChildAt(0)).getChildAt(0);
                    check(card.performClick(),"standalone source card opens the existing reader");
                });
                reader=(MainActivity)test.waitForMonitorWithTimeout(monitor,5000);
            }finally{test.removeMonitor(monitor);}
            check(reader!=null&&reader.getIntent().getBooleanExtra("direct_reader",false),"source list hands off to the normal direct reader");
            await(()->{
                Document open=reading(reader);
                return open!=null&&cached.originalUrl.equals(open.url)&&open.blocks.stream().anyMatch(block->marker.equals(block.value));
            },"normal reader reuses the pre-seeded Repository body");
            test.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);
            await(()->home.hasWindowFocus()&&find(root(),"知乎热榜")!=null&&listed(19,cached.title),"reader Back restores the same complete source list");
            test.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);
            await(()->find(root(),"内容来源")!=null&&find(root(),"进入微博热榜")!=null,"source Back restores the source list");
            click("进入微博热榜");
            await(()->find(root(),"微博热榜")!=null&&listed(2,weibo.get(0).title),"switching platforms shows only the selected hot list");
            test.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);
            test.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);
            await(()->find(root(),"设置")!=null&&listed(2,weibo.get(0).title),"returning home preserves its original filter and rows");
            passed=true;
        }catch(Throwable failure){report.append(android.util.Log.getStackTraceString(failure)).append('\n');}
        finally{
            ui(()->{if(reader!=null&&!reader.isFinishing())reader.finish();if(home!=null)home.finish();});
            test.waitForIdleSync();
            context.deleteDatabase(database);
            context.deleteSharedPreferences("article-reads-"+HotCandidate.hash(database));
        }
        Bundle result=new Bundle();result.putString("stream",report.toString());
        test.finish(passed?Activity.RESULT_OK:Activity.RESULT_CANCELED,result);
    }
    private static HotCandidate candidate(Source source,String url,int rank,long now){
        return new HotCandidate(source,url,"隔离"+source.label+"热榜第 "+rank+" 条","","",false,rank,null,now);
    }
    private View root(){return home.getWindow().getDecorView();}
    private boolean listed(int count,String title){
        ListView list=list(root());return list!=null&&list.getCount()==count&&find(root(),title)!=null;
    }
    private static ListView list(View view){
        if(view instanceof ListView)return (ListView)view;
        if(view instanceof ViewGroup group)for(int n=0;n<group.getChildCount();n++){
            ListView found=list(group.getChildAt(n));if(found!=null)return found;
        }
        return null;
    }
    private static View find(View view,String label){
        if(view.getVisibility()!=View.VISIBLE)return null;
        if(view instanceof TextView text&&label.contentEquals(text.getText()))return view;
        if(label.equals(view.getContentDescription()))return view;
        if(view instanceof ViewGroup group)for(int n=0;n<group.getChildCount();n++){
            View found=find(group.getChildAt(n),label);if(found!=null)return found;
        }
        return null;
    }
    private static boolean hasPrefix(View view,String prefix){
        if(view.getVisibility()!=View.VISIBLE)return false;
        if(view instanceof TextView text&&text.getText().toString().startsWith(prefix))return true;
        if(view instanceof ViewGroup group)for(int n=0;n<group.getChildCount();n++)
            if(hasPrefix(group.getChildAt(n),prefix))return true;
        return false;
    }
    private void click(String label){
        ui(()->{
            View button=find(root(),label);
            check(button!=null&&button.performClick(),"activate "+label);
        });
        test.waitForIdleSync();
    }
    private void await(BooleanSupplier condition,String label)throws InterruptedException{
        long deadline=SystemClock.elapsedRealtime()+8000;
        boolean[] ready={false};
        do{
            ui(()->ready[0]=condition.getAsBoolean());
            if(ready[0])break;
            Thread.sleep(30);
        }while(SystemClock.elapsedRealtime()<deadline);
        check(ready[0],label);
    }
    private void ui(Runnable action){
        Throwable[] failure={null};
        test.runOnMainSync(()->{try{action.run();}catch(Throwable caught){failure[0]=caught;}});
        if(failure[0]!=null)throw new AssertionError(failure[0]);
    }
    private void check(boolean condition,String label){
        if(!condition)throw new AssertionError(label);
        report.append("PASS ").append(label).append('\n');
    }
    private static Document reading(MainActivity reader){
        try{Field field=MainActivity.class.getDeclaredField("reading");field.setAccessible(true);return (Document)field.get(reader);}
        catch(ReflectiveOperationException unavailable){throw new IllegalStateException(unavailable);}
    }
}
