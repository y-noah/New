package app.New;
import app.New.discovery.*;
import org.json.*;
import org.junit.Test;
import java.util.*;
import static org.junit.Assert.*;

public class CandidateOrderTest {
    @Test public void videoMetadataIsExcludedFromRecommendations(){
        List<HotCandidate> input=new ArrayList<>();
        for(Models.Source source:Models.Source.values())input.add(new HotCandidate(source,"https://example.org/video/"+source.name(),"中文视频标题"+source.name(),"","",true,1,null,1));
        HotCandidate article=row(Models.Source.ZHIHU,2,"图文标题",null,1);input.add(article);
        List<FeedStore.Row> result=CandidateOrder.arrange(input,false);
        assertEquals(1,result.size());
        assertTrue(result.stream().anyMatch(row->row.candidate.id.equals(article.id)));
        assertFalse(result.get(0).candidate.video);
    }
    private HotCandidate row(Models.Source source,int rank,String title,Long date,long observed){return new HotCandidate(source,"https://"+(source==Models.Source.ZHIHU?"www.zhihu.com":"www.v2ex.com")+"/topic/"+rank,title,"","9999999",false,rank,date,observed);}
    @Test public void sourceHeatAndArrivalOrderDoNotPromoteDuplicates(){
        HotCandidate a=row(Models.Source.ZHIHU,2,"次名",null,1),b=row(Models.Source.V2EX,1,"首名",null,1);
        List<FeedStore.Row> result=CandidateOrder.arrange(Arrays.asList(a,b,b),false);
        assertEquals(2,result.size());assertEquals(b.id,result.get(0).eventId);
        assertEquals(result.get(0).eventId,CandidateOrder.arrange(Arrays.asList(b,a),false).get(0).eventId);
    }
    @Test public void unknownPublicationDatesNeverBecomeNewest(){
        HotCandidate unknown=row(Models.Source.ZHIHU,1,"刚抓到但无日期",null,99999),known=row(Models.Source.V2EX,9,"已知日期",100L,101);
        assertEquals(known.id,CandidateOrder.arrange(Arrays.asList(unknown,known),true).get(0).eventId);
    }
}
