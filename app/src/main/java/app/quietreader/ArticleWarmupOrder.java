package app.quietreader;

import java.util.*;
import java.util.function.Predicate;
import static app.quietreader.Models.*;

/** Changes acquisition order without changing the displayed or reserved feed. */
final class ArticleWarmupOrder {
    private ArticleWarmupOrder(){}

    static List<Item> arrange(List<Item> current,int viewportSize,List<Item> next,
            List<Item> later,Predicate<Source> browser){
        int shown=Math.min(current.size(),Math.max(0,viewportSize));
        List<Item> ordered=new ArrayList<>(current.size()+next.size()+later.size());
        append(ordered,current.subList(0,shown),browser);
        append(ordered,next,browser);
        append(ordered,current.subList(shown,current.size()),browser);
        ordered.addAll(later);
        return ordered;
    }

    private static void append(List<Item> ordered,List<Item> tier,Predicate<Source> browser){
        List<Item> sorted=new ArrayList<>(tier);
        // Preserve reading order within each route. Slow browser work must not
        // hold up the cheaper bodies with the same priority.
        sorted.sort(Comparator.comparingInt(item->browser.test(item.source)?2:item.source.webReading()?1:0));
        ordered.addAll(sorted);
    }
}
