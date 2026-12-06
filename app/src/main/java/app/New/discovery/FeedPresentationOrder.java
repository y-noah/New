package app.New.discovery;

import java.util.*;

/** Order unseen entries first, then earlier presentations. */
public final class FeedPresentationOrder {
    private FeedPresentationOrder(){}
    public static List<FeedStore.Row> arrange(List<FeedStore.Row> ranked,Map<String,Long> delivered,long now){
        List<FeedStore.Row> result=new ArrayList<>(ranked);
        result.sort(Comparator.comparingLong(row->lastDelivery(row,delivered,now)));
        return FeedSourceBalance.spread(result);
    }
    private static long lastDelivery(FeedStore.Row row,Map<String,Long> delivered,long now){
        long at=0;for(HotCandidate member:row.entries){long value=delivered.getOrDefault(member.id,0L);if(value>0&&value<=now)at=Math.max(at,value);}
        return at;
    }
}
