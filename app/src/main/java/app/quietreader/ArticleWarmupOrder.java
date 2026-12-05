package app.quietreader;

import java.util.*;
import java.util.function.Predicate;
import static app.quietreader.Models.*;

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
