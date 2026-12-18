package app.New;

import java.util.*;
import app.New.discovery.FeedStore;
import java.util.function.Predicate;
import static app.New.Models.*;

/** Changes acquisition order without changing the displayed or reserved feed. */
final class ArticleWarmupOrder {
    private ArticleWarmupOrder(){}

    static List<Item> arrange(List<Item> current,int viewportSize,List<Item> next,
            List<Item> later,Predicate<Item> browser){
        int shown=Math.min(current.size(),Math.max(0,viewportSize));
        List<Item> ordered=new ArrayList<>(current.size()+next.size()+later.size());
        append(ordered,current.subList(0,shown),browser);
        append(ordered,next,browser);
        append(ordered,current.subList(shown,current.size()),browser);
        ordered.addAll(later);
        return ordered;
    }

    /** Independent boards keep their displayed order and never evict the home window. */
    static List<Item> board(List<FeedStore.Row> rows,int first,int count){
        List<Item> result=new ArrayList<>();
        if(first<0||first>=rows.size()||count<=0)return result;
        int end=first+Math.min(rows.size()-first,Math.min(12,count)+2);
        for(int i=first;i<end;i++)if(!rows.get(i).candidate.video)result.add(rows.get(i).candidate.readerItem());
        return result;
    }

    /** Slow next-page requests must not displace visible articles. */
    static void promoteNext(List<Item> ordered,List<Item> next,int after){
        for(Source source:List.of(Source.ZHIHU,Source.HUPU)){
            for(Item item:next){
                if(item.source!=source)continue;
                if((source==Source.HUPU||SourceSession.authenticatedZhihu(item.url))&&ordered.remove(item))
                    ordered.add(Math.min(after,ordered.size()),item);
                break;
            }
        }
    }

    private static void append(List<Item> ordered,List<Item> tier,Predicate<Item> browser){
        List<Item> structured=new ArrayList<>(),dynamic=new ArrayList<>();
        for(Item item:tier){
            if(browser.test(item))dynamic.add(item);
            else if(item.source.webReading())structured.add(item);
            else ordered.add(item);
        }
        ordered.addAll(structured);
        ordered.addAll(dynamic);
    }
}
