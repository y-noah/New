package app.quietreader;

import app.quietreader.discovery.*;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;
import static app.quietreader.Models.*;

public class SourceFilterTest {
    private HotCandidate item(Source source,int id){return new HotCandidate(source,"https://example.org/"+id,"中文测试"+id,"","",false,id,null,1);}
    @Test public void filterKeepsOrderAndSelectsMatchingGroupedEntry(){
        HotCandidate a=item(Source.ZHIHU,1),b=item(Source.WEIBO,2),c=item(Source.WEIBO,3);
        FeedStore.Row grouped=new FeedStore.Row("event",a,"原顺序",Arrays.asList(a,b));
        List<FeedStore.Row> rows=Arrays.asList(grouped,new FeedStore.Row("later",c,"原顺序"));
        List<FeedStore.Row> selected=SourceFilter.apply(rows,"WEIBO");
        assertEquals(2,selected.size());assertSame(b,selected.get(0).candidate);assertEquals("event",selected.get(0).eventId);
        assertEquals(2,selected.get(0).entries.size());assertSame(c,selected.get(1).candidate);assertSame(a,grouped.candidate);
        assertEquals(rows,SourceFilter.apply(rows,"all"));
    }
    @Test public void unsupportedFilterFallsBackAndAbsentSourceIsEmpty(){
        FeedStore.Row row=new FeedStore.Row("event",item(Source.ZHIHU,1),"");
        assertEquals("all",SourceFilter.source("IFANR"));assertEquals("all",SourceFilter.source(null));
        assertEquals(List.of(row),SourceFilter.apply(List.of(row),"all|TECH"));
        assertEquals("all",SourceFilter.source("DOUYIN"));
        assertEquals(1,SourceFilter.apply(Collections.singletonList(row),"bad").size());
        assertTrue(SourceFilter.apply(Collections.singletonList(row),"V2EX").isEmpty());
    }
}
