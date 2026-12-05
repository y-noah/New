package app.quietreader;

import android.app.*;
import android.content.Intent;
import android.os.*;
import java.util.*;
import java.util.concurrent.*;
import static app.quietreader.Models.*;

/** Real preloader with an indefinitely blocked browser source and cheap native bodies. */
final class WarmupPriorityProbe {
    private final Instrumentation test;
    WarmupPriorityProbe(Instrumentation test){this.test=test;}
    void run(){Activity owner=null;ArticlePreloader[] loader={null};StringBuilder report=new StringBuilder();int failures=0;
        try{
            owner=test.startActivitySync(new Intent(test.getTargetContext(),DiscoveryActivity.class).putExtra("test_skip_fetch",true).putExtra("test_database","test-ui-warm-priority-"+System.nanoTime()+".db").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TASK));
            long id=System.currentTimeMillis();Item browser=new Item(Source.ZHIHU,"慢速正文","https://www.zhihu.com/question/"+id,""),paper=new Item(Source.THEPAPER,"快速正文甲","https://www.thepaper.cn/newsDetail_forward_"+id,""),solidot=new Item(Source.SOLIDOT,"快速正文乙","https://www.solidot.org/story?sid="+id,""),future=new Item(Source.HUPU,"后续批次","https://bbs.hupu.com/"+id+".html","");
            List<Item> visible=List.of(browser,paper,solidot),started=new ArrayList<>(),prepared=new ArrayList<>();CountDownLatch blocked=new CountDownLatch(1);
            Activity activity=owner;
            test.runOnMainSync(()->{
                loader[0]=new ArticlePreloader(activity,()->{},new ArticlePreloader.Loader(){
                    public void load(Item item,Repository.Result<Document> callback){started.add(item);if(item==browser){blocked.countDown();return;}Document doc=new Document();doc.url=item.url;doc.title=item.title;doc.blocks.add(new Block("text","真实预读队列的受控正文，浏览器来源保持等待时其它正文仍应先完成。"));ArticleVersion.capture(item,doc);callback.success(doc);}
                    public void cancel(){}
                },4,()->{},true);
                loader[0].observePrepared((item,doc)->prepared.add(item));loader[0].offer(ArticleWarmupOrder.arrange(visible,2,List.of(future),List.of(),item->item.source==Source.ZHIHU),4,true);
            });
            if(!blocked.await(10,TimeUnit.SECONDS))throw new IllegalStateException("blocked source not reached");
            boolean[] valid={false};test.runOnMainSync(()->valid[0]=started.equals(List.of(paper,browser))&&prepared.equals(List.of(paper))&&visible.get(0)==browser);
            if(!valid[0])throw new IllegalStateException("displayed native body did not finish before the blocked displayed browser");
            List<Item> ordered=ArticleWarmupOrder.arrange(visible,2,List.of(future),List.of(),item->item.source==Source.ZHIHU);
            if(!ordered.equals(List.of(paper,browser,future,solidot)))throw new IllegalStateException("next batch did not precede the off-screen article");
            Item weiboStatus=new Item(Source.WEIBO,"status","https://m.weibo.cn/detail/"+id,"");
            Item weiboSearch=new Item(Source.WEIBO,"search","https://s.weibo.com/weibo?q=recipe","");
            List<Item> byRequest=ArticleWarmupOrder.arrange(List.of(),0,List.of(weiboStatus,weiboSearch),List.of(),item->item==weiboStatus);
            if(!byRequest.equals(List.of(weiboSearch,weiboStatus)))throw new IllegalStateException("same-source requests did not keep their distinct routes");
            report.append("PASS displayed native body prepared before the blocked browser\nPASS next screen precedes an off-screen current article\nPASS visible reading order remains unchanged\nPASS same source can use distinct request routes\n");
        }catch(Throwable error){failures++;report.append(android.util.Log.getStackTraceString(error));}
        finally{Activity activity=owner;test.runOnMainSync(()->{if(loader[0]!=null)loader[0].close();if(activity!=null)activity.finish();});}
        Bundle result=new Bundle();result.putString("stream",report+"checks=4 failures="+failures+"\n");test.finish(failures==0?Activity.RESULT_OK:Activity.RESULT_CANCELED,result);
    }
}
