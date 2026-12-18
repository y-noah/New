package app.New.discovery;

import app.New.Models.Source;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class BoardFreshnessTest {
    private HotCandidate item(Source source,String title,int rank){
        return new HotCandidate(source,"https://example.com/"+rank,title,"",""+rank,false,rank,null,1);
    }
    @Test public void isolatesRealNewHeadlinesFromHeatOrderTrackingAndReentries(){
        HotCandidate a=item(Source.V2EX,"第一条",1),b=item(Source.V2EX,"第二条",2),c=item(Source.V2EX,"第三条",3);
        Set<String> active=Set.of(BoardFreshness.key(a),BoardFreshness.key(b));
        BoardFreshness.Delta same=BoardFreshness.compare(List.of(item(Source.V2EX,"第二条",1),item(Source.V2EX,"第一条",2)),active,Set.of());
        assertFalse(same.changed());
        BoardFreshness.Delta next=BoardFreshness.compare(List.of(b,c,c),active,Set.of(BoardFreshness.key(b)));
        assertEquals(Set.of(BoardFreshness.key(a)),next.removed);
        assertEquals(Set.of(BoardFreshness.key(c)),next.added);
        assertTrue(next.returned.isEmpty());
        BoardFreshness.Delta back=BoardFreshness.compare(List.of(a,b),Set.of(BoardFreshness.key(b)),Set.of(BoardFreshness.key(a)));
        assertTrue(back.added.isEmpty());
        assertEquals(Set.of(BoardFreshness.key(a)),back.returned);
    }
    @Test public void noPenaltyForClockSkewOrMissingObservations(){
        long day=BoardFreshness.DAY;
        assertFalse(BoardFreshness.quiet(0,4*day,5*day));
        assertFalse(BoardFreshness.quiet(day,day+1,5*day));
        assertFalse(BoardFreshness.quiet(day,6*day,5*day));
        assertTrue(BoardFreshness.quiet(day,3*day,5*day));
    }
    @Test public void halveQuietShareAndKeepTheExistingRotationGuarantee(){
        List<FeedStore.Row> pool=new ArrayList<>();
        for(Source source:List.of(Source.ZHIHU,Source.WEIBO,Source.V2EX)){
            for(int rank=1;rank<=40;rank++){
                HotCandidate item=item(source,"标题"+rank,rank);
                pool.add(new FeedStore.Row(item.id,item,""));
            }
        }
        Set<Source> quiet=Set.of(Source.V2EX);
        List<FeedStore.Row> weighted=FeedSourceBalance.arrange(pool,0,quiet);
        assertEquals(120,new HashSet<>(weighted).size());
        for(Source source:List.of(Source.ZHIHU,Source.WEIBO,Source.V2EX))
            assertEquals(source==Source.V2EX?3:6,weighted.subList(0,15).stream().filter(r->r.candidate.source==source).count());
        List<FeedStore.Row> rotated=FeedSourceBalance.orderAdmission(pool,3,Map.of(Source.WEIBO,3L,Source.ZHIHU,3L),quiet);
        assertEquals(Source.V2EX,rotated.get(0).candidate.source);
        assertEquals(120,new HashSet<>(rotated).size());
    }
}
