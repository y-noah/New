package app.quietreader.discovery;

import app.quietreader.Models.Source;
import org.junit.Test;
import java.util.*;
import static org.junit.Assert.*;

public final class GroupedRecommendationRefinementTest {
    private static HotCandidate candidate(Source source,String url,int rank){
        return new HotCandidate(source,url,"Candidate "+rank,"","",false,rank,null,1);
    }

    @Test public void alreadyOfferedGroupedCardConsumesOneSlotEvenAfterItLeavesTheRankedPool(){
        HotCandidate first=candidate(Source.V2EX,"https://www.v2ex.com/t/1",1);
        HotCandidate second=candidate(Source.BBC,"https://www.bbc.com/news/second",2);
        HotCandidate another=candidate(Source.V2EX,"https://www.v2ex.com/t/3",3);
        FeedStore.Row grouped=new FeedStore.Row("shown-event",first,"",List.of(first,second));
        List<FeedStore.Row> pool=new ArrayList<>();
        pool.add(grouped);
        pool.add(new FeedStore.Row(another.id,another,""));
        for(int n=4;n<=22;n++){
            HotCandidate unseen=candidate(Source.V2EX,"https://www.v2ex.com/t/"+n,n);
            pool.add(new FeedStore.Row(unseen.id,unseen,""));
        }

        int size=RecommendationWindow.sizeForPages(1);
        Map<String,Boolean> decisions=new HashMap<>();
        RecommendationWindow.select(pool,decisions,Set.of(),Set.of(),false,Set.of(),size);
        Set<String> provisional=new HashSet<>(decisions.keySet());
        Set<String> offered=Set.of(first.id,second.id,another.id);
        Map<String,String> events=Map.of(first.id,grouped.eventId,second.id,grouped.eventId);

        List<FeedStore.Row> refined=RecommendationWindow.select(
                pool.subList(2,pool.size()),decisions,offered,provisional,true,offered,events,size);
        assertEquals(size-2,refined.size());
        assertTrue(refined.stream().noneMatch(row->offered.contains(row.candidate.id)));
    }
}
