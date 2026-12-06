package app.New.discovery;

import app.New.Models.Source;
import java.util.List;
import java.util.Set;
import org.junit.Test;
import static org.junit.Assert.*;

public final class RecommendationWindowTest {
    @Test public void pageCountRemainsFixedAtFifteenItemsEach(){
        assertEquals(120,RecommendationWindow.SIZE);
        assertEquals(15,RecommendationWindow.sizeForPages(1));
        assertEquals(75,RecommendationWindow.sizeForPages(5));
        assertEquals(300,RecommendationWindow.sizeForPages(20));
        assertThrows(IllegalArgumentException.class,()->RecommendationWindow.sizeForPages(0));
        assertThrows(IllegalArgumentException.class,()->RecommendationWindow.sizeForPages(21));
    }

    @Test public void anAlreadyDeliveredAlternateSuppressesItsWholeGroupedCard(){
        HotCandidate primary=new HotCandidate(Source.V2EX,"https://www.v2ex.com/t/1","合成主题甲","","",false,1,null,1);
        HotCandidate alternate=new HotCandidate(Source.THEPAPER,"https://www.thepaper.cn/newsDetail_forward_2","合成主题甲","","",false,1,null,1);
        HotCandidate distinct=new HotCandidate(Source.V2EX,"https://www.v2ex.com/t/3","合成主题乙","","",false,2,null,1);
        FeedStore.Row group=new FeedStore.Row(primary.id,primary,"",List.of(primary,alternate));
        FeedStore.Row fresh=new FeedStore.Row(distinct.id,distinct,"");
        assertEquals(List.of(fresh),RecommendationWindow.undelivered(List.of(group,fresh),Set.of(alternate.id)));
    }
}
