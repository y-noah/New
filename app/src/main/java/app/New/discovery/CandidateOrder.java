package app.New.discovery;

import java.util.*;

/** Stable source rank and source-provided publication order. */
public final class CandidateOrder {
    private CandidateOrder(){}
    public static List<FeedStore.Row> arrange(List<HotCandidate> candidates,boolean newest){
        Map<String,HotCandidate> identities=new HashMap<>();
        for(HotCandidate c:candidates){
            if(!HotSourceCatalog.contentEligible(c))continue;
            if(!ContentLanguage.eligible(c.title,c.snippet,c.bodyLanguage))continue;
            HotCandidate previous=identities.get(c.id);if(previous==null||c.observedAt>previous.observedAt)identities.put(c.id,c);
        }
        List<HotCandidate> sorted=new ArrayList<>(identities.values());
        Comparator<HotCandidate> order=Comparator.comparingInt((HotCandidate c)->c.sourceRank).thenComparing(c->c.id);
        if(newest)order=Comparator.comparing((HotCandidate c)->c.publishedAt,Comparator.nullsLast(Comparator.reverseOrder())).thenComparing(order);
        sorted.sort(order);List<FeedStore.Row> result=new ArrayList<>();
        for(HotCandidate c:sorted)result.add(new FeedStore.Row(c.id,c,newest?(c.publishedAt==null?"来源未提供发布时间":"按来源提供的时间排列"):"按来源内名次排列"));
        return EventGroups.group(result);
    }
}
