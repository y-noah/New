package app.New.discovery;

import app.New.Models.Source;
import java.util.ArrayList;
import java.util.DoubleSummaryStatistics;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.Test;
import static org.junit.Assert.*;

public class MultiplatformAdmissionOrderTest {
    private static FeedStore.Row row(Source source,int rank,String heat){
        return row(source,rank,heat,"rank-"+rank);
    }

    private static FeedStore.Row row(Source source,int rank,String heat,String identity){
        HotCandidate candidate=new HotCandidate(source,"https://example.com/"+source.name()+"/"+identity,
                "候选新闻 "+source.name()+" "+identity,"",heat,false,rank,null,1000);
        return new FeedStore.Row(candidate.id,candidate,"");
    }

    @Test public void coldStartCoverageSurvivesOneLargeWarmPlatformForFivePages(){
        List<FeedStore.Row> available=new ArrayList<>();
        Set<String> cached=new HashSet<>();
        List<Source> platforms=HotSourceCatalog.HOT;
        assertEquals(17,platforms.size());
        List<FeedStore.Row> warm=new ArrayList<>();
        for(Source source:platforms){
            int count=source==Source.V2EX?90:source==Source.WEIBO?36:8;
            for(int rank=1;rank<=count;rank++){
                FeedStore.Row row=row(source,rank,source==Source.WEIBO?rank+"万":"");
                // Deliberately cluster cached rows, mirroring readiness-first admission.
                if(source==Source.V2EX||rank%4==0){warm.add(row);cached.add(row.eventId);}
                else available.add(row);
            }
        }
        available.addAll(0,warm);
        Set<String> seen=new HashSet<>();
        Set<Source> covered=EnumSet.noneOf(Source.class);
        Map<Source,Long> lastShown=new EnumMap<>(Source.class);
        boolean includedCold=false,includedWarm=false;
        for(long turn=0;turn<5;turn++){
            List<FeedStore.Row> ordered=FeedSourceBalance.orderAdmission(available,turn,lastShown);
            List<FeedStore.Row> page=FeedBatch.first(ordered);
            assertEquals("page "+(turn+1),15,page.size());
            assertTrue("page "+(turn+1)+" was monopolized by the cached supply",
                    page.stream().filter(row->row.candidate.source==Source.V2EX).count()<page.size()/2);
            for(FeedStore.Row row:page){
                assertTrue("a prior card was shown again before fresh supply was exhausted",seen.add(row.eventId));
                covered.add(row.candidate.source);
                lastShown.put(row.candidate.source,turn+1);
                if(cached.contains(row.eventId))includedWarm=true;else includedCold=true;
            }
            available.removeIf(row->seen.contains(row.eventId));
            if(turn==3)assertEquals(EnumSet.copyOf(platforms),covered);
        }
        assertEquals(75,seen.size());
        assertTrue("coverage fixture must exercise the cold pool",includedCold);
        assertTrue("coverage fixture must exercise disk-ready rows",includedWarm);
    }

    @Test public void positionsAreComparableAcrossHotBoardsAndDatesHaveNoHeat(){
        for(Source source:List.of(Source.WEIBO,Source.ZHIHU,Source.CLS,Source.BAIDU,Source.TIEBA,Source.V2EX)){
            HotCandidate first=row(source,1,"100").candidate;
            HotCandidate fifth=row(source,5,"999999999").candidate;
            assertEquals("first-place baseline for "+source,1,SourceHeat.strength(first),0.0001);
            assertTrue("rank five follows rank one for "+source,SourceHeat.strength(fifth)<SourceHeat.strength(first));
        }
        assertEquals(0,SourceHeat.strength(row(Source.INFOQ,1,"999999999").candidate),0.0001);
    }

    @Test public void genuineHeatWithinOnePlatformCanBreakARankTie(){
        FeedStore.Row lower=row(Source.WEIBO,1,"1000","lower");
        FeedStore.Row higher=row(Source.WEIBO,1,"1000000","higher");
        FeedStore.Row technology=row(Source.INFOQ,1,"999999999","technology");
        List<FeedStore.Row> order=FeedSourceBalance.orderAdmission(List.of(lower,technology,higher),0,Map.of());
        assertTrue(order.indexOf(higher)<order.indexOf(lower));
        double weiboHigh=SourceHeat.metric(higher.candidate);
        double zhihuHigh=SourceHeat.metric(row(Source.ZHIHU,1,"350万热度").candidate);
        double weiboLow=SourceHeat.metric(lower.candidate);
        double zhihuLow=SourceHeat.metric(row(Source.ZHIHU,1,"15 万热度").candidate);
        assertTrue("platform adapters supply recognizable units",weiboHigh>weiboLow&&zhihuHigh>zhihuLow);
        DoubleSummaryStatistics weibo=statistics(weiboLow,weiboHigh);
        DoubleSummaryStatistics zhihu=statistics(zhihuLow,zhihuHigh);
        assertTrue("relative heat stays local despite different units and magnitudes",
                Math.abs(SourceHeat.relativeMetric(weiboHigh,weibo)-SourceHeat.relativeMetric(zhihuHigh,zhihu))<0.001);
        assertTrue("hours or invented counts from a newest-first feed are not popularity",
                !Double.isFinite(SourceHeat.metric(technology.candidate)));
    }

    private static DoubleSummaryStatistics statistics(double low,double high){
        DoubleSummaryStatistics values=new DoubleSummaryStatistics();
        values.accept(low);
        values.accept(high);
        return values;
    }
}
