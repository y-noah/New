package app.New;

import android.content.Context;
import app.New.discovery.FeedStore;
import app.New.discovery.HotCandidate;
import java.util.concurrent.*;
import java.util.function.BooleanSupplier;
import static app.New.Models.Document;

/** Records completed reading against the article and session actually displayed. */
final class ReadingConsumption {
    private static final ThreadPoolExecutor writer=new ThreadPoolExecutor(
            0,1,10,TimeUnit.SECONDS,new ArrayBlockingQueue<>(16),
            task->new Thread(task,"reading-consumption"),new ThreadPoolExecutor.DiscardPolicy());

    static void record(Context context,String diagnosticDatabase,HotCandidate candidate,Document document){
        Context app=context.getApplicationContext();
        long at=System.currentTimeMillis();
        BooleanSupplier current=guard(app,candidate,document);
        ArticleProgressBinding progress=ArticleProgressBinding.capture(app,candidate,document);
        String database=ArticleReadHistory.database(app,diagnosticDatabase);
        writer.execute(()->{
            if(!current.getAsBoolean())return;
            try(FeedStore store=new FeedStore(app,database)){
                if(!current.getAsBoolean())return;
                store.recordConsumed(candidate,at);
                if(progress!=null)progress.consumed(store,at);
            }catch(RuntimeException ignored){/* Reading remains available if local progress cannot be recorded. */}
        });
    }
    private static BooleanSupplier guard(Context context,HotCandidate candidate,Document doc){
        if(doc==null||!ArticleVersion.matches(candidate.readerItem(),doc)||!ArticleSession.contentCurrent(doc)||doc.cachedSession==null||!doc.cachedSession.equals(ArticleDiskCache.session(doc.url))||!new ArticleDiskCache(context).namespace().equals(doc.cachedNamespace))return ()->false;
        ArticleSession session=new ArticleSession(context,candidate.readerItem());TiebaTopic.Resolved topic=doc.topic;
        return ()->session.current()&&(topic==null||topic.postSession.equals(ArticleDiskCache.session(topic.postUrl)));
    }
}
