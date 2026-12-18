package app.New;

import android.app.Activity;
import app.New.discovery.FeedReserve;
import java.util.*;
import java.util.function.*;
import static app.New.Models.*;

/** Keep slow Weibo searches independent of Zhihu and native articles. An open takes over its own request. */
final class DiscoveryWarmup implements AutoCloseable {
    private final Activity activity;
    private final BiConsumer<Item,Document> ready;
    private final Consumer<Item> failure;
    private final Runnable idle;
    private ArticlePreloader nativeReader,webReader,searchReader;
    DiscoveryWarmup(Activity activity,BiConsumer<Item,Document> ready,Consumer<Item> failure,Runnable idle){
        this.activity=activity;this.ready=ready;this.failure=failure;this.idle=idle;
        nativeReader=create();webReader=create();searchReader=create();
    }
    private ArticlePreloader create(){
        ArticlePreloader reader=new ArticlePreloader(activity,()->{},null,FeedReserve.CAPACITY,this::checkIdle,true).wholeTopics();
        reader.observePrepared(ready);reader.observeFailure(failure);
        return reader;
    }
    private void checkIdle(){if(!nativeReader.busy()&&!webReader.busy()&&!searchReader.busy())idle.run();}
    void offer(List<Item> ordered,int limit,List<Item> urgent){
        List<Item> nativeItems=new ArrayList<>(),webItems=new ArrayList<>(),searchItems=new ArrayList<>();
        for(Item item:ordered){
            if(nativeItems.size()+webItems.size()+searchItems.size()>=limit)break;
            (item.source==Source.WEIBO?searchItems:SourceSession.usesWeb(activity,item)?webItems:nativeItems).add(item);
        }
        offerLane(nativeReader,nativeItems,limit,urgent);
        offerLane(webReader,webItems,limit,urgent);
        offerLane(searchReader,searchItems,limit,urgent);
    }
    private static void offerLane(ArticlePreloader reader,List<Item> items,int limit,List<Item> urgent){
        // A priority change in a different lane must not cancel an unrelated live fetch.
        reader.offer(items,limit,true,Collections.disjoint(items,urgent)?Collections.emptyList():urgent);
    }
    String handoff(Item item){
        String token=ArticleHandoff.offer(item,nativeReader);
        if(token!=null)nativeReader=create();
        else{
            token=ArticleHandoff.offer(item,webReader);
            if(token!=null)webReader=create();
        }
        if(token==null){
            token=ArticleHandoff.offer(item,searchReader);
            if(token!=null)searchReader=create();
        }
        return token;
    }
    void finishWindow(){nativeReader.finishWindow();webReader.finishWindow();searchReader.finishWindow();}
    void pause(){nativeReader.pause();webReader.pause();searchReader.pause();}
    public void close(){nativeReader.close();webReader.close();searchReader.close();}
}
