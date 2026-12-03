package app.quietreader;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;
import app.quietreader.discovery.HotCandidate;
import app.quietreader.discovery.EditorialTopic;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiConsumer;
import static app.quietreader.Models.*;

/** Loads one article through the same session-checked reader without opening a reading screen. */
final class ArticleTopicLookup implements AutoCloseable {
    private static final long SOURCE_WAIT_MS=24_000;
    private final Activity owner;
    private final HotCandidate candidate;
    private final BiConsumer<List<EditorialTopic>,Boolean> result;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final Runnable timeout=()->complete("");
    private ArticlePreloader loader;
    private Repository cache;
    private boolean settled,closed;

    ArticleTopicLookup(Activity owner,HotCandidate candidate,BiConsumer<List<EditorialTopic>,Boolean> result){
        this.owner=owner;this.candidate=candidate;this.result=result;
    }

    void start(){
        Item item=candidate.readerItem();
        cache=new Repository(owner);
        main.postDelayed(timeout,SOURCE_WAIT_MS);
        Document body=cache.cachedArticle(item);
        if(usable(item,body)){complete(ArticleTopicText.from(body));return;}
        cache.restoreArticle(item,stored->{
            if(closed||settled)return;
            if(usable(item,stored)){complete(ArticleTopicText.from(stored));return;}
            loader=new ArticlePreloader(owner,()->{},null,1,()->main.post(()->complete("")));
            loader.observePrepared((prepared,document)->{
                String text=usable(item,document)?ArticleTopicText.from(document):"";
                main.post(()->complete(text));
            });
            loader.offer(List.of(item),1,true);
        });
    }
    private boolean usable(Item item,Document body){
        return body!=null&&ArticleVersion.matches(item,body)&&ArticleSession.contentCurrent(body)
                &&ArticleVersion.readableCached(item,body,System.currentTimeMillis(),cache.offline());
    }

    private void complete(String body){
        if(closed||settled)return;
        settled=true;
        stopSource();
        CompletableFuture.supplyAsync(()->EditorialTopic.classify(candidate,body))
            .whenComplete((words,error)->main.post(()->{
                if(!closed&&!owner.isDestroyed())result.accept(error==null?words:List.of(),!body.isEmpty());
            }));
    }

    private void stopSource(){
        main.removeCallbacks(timeout);
        if(loader!=null){loader.close();loader=null;}
        if(cache!=null){cache.close();cache=null;}
    }

    @Override public void close(){closed=true;stopSource();}
}
