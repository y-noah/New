package app.New.discovery;

import java.util.*;

/** Headline turnover is independent of transport success, rank, heat and changing URL tracking parameters. */
final class BoardFreshness {
    private BoardFreshness(){}
    static final long DAY=86_400_000L;
    // Count only demonstrated stagnation. An offline interval alone proves nothing.
    static boolean quiet(long added,long success,long now){
        return added>0&&success<=now&&success-added>=2*DAY;
    }
    static String key(HotCandidate item){return HotCandidate.hash(item.title);}
    static final class Delta {
        final Set<String> added=new HashSet<>(),returned=new HashSet<>(),removed=new HashSet<>();
        boolean changed(){return !added.isEmpty()||!returned.isEmpty()||!removed.isEmpty();}
    }
    static Delta compare(Collection<HotCandidate> rows,Set<String> active,Set<String> retired){
        Delta delta=new Delta();
        delta.removed.addAll(active);
        for(HotCandidate row:rows){
            String key=key(row);
            if(active.contains(key))delta.removed.remove(key);
            else if(retired.contains(key))delta.returned.add(key);
            else delta.added.add(key);
        }
        return delta;
    }
}
