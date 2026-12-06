package app.New;

import app.New.discovery.*;
import java.util.*;
import org.json.JSONArray;
import org.junit.Test;
import static org.junit.Assert.*;
import static app.New.discovery.EventClaimEvidence.Decision.*;

/** Synthetic guard cases plus the existing developer tuning pair, not holdout. */
public class InstitutionStatementPipelineTest {
    private static final long NOW=1_793_183_700_000L;
    private static final String LONG="央视体育青少中心：不认可皇马的表态，在道歉没有到位之前一切免谈";
    private static final String SHORT="总台体育青少中心发言人：不认可皇马的表态";
    private static final String EXCERPT="在皇马的道歉没有到位之前，一切免谈。";
    private HotCandidate item(String id,String title,String excerpt){return new HotCandidate(Models.Source.CLS,"https://example.org/"+id,title,excerpt,"",false,1,NOW-1000,NOW);}
    private List<FeedStore.Row> rows(HotCandidate a,HotCandidate b){return List.of(new FeedStore.Row(a.id,a,"a"),new FeedStore.Row(b.id,b,"b"));}
    @Test public void exactInstitutionAndSpokespersonAreNotAStorySpecificRule(){
        HotCandidate a=item("a","星河研究院：支持青禾公司的决定",""),b=item("b","星河研究院发言人：支持青禾公司的决定","");
        assertEquals(CANDIDATE,EventClaimEvidence.evaluate(a,b));
        for(String title:new String[]{"星辰研究院：支持青禾公司的决定","星河研究院：反对青禾公司的决定","星河研究院：支持青禾集团的决定","星河研究院：支持青禾公司的声明","星河研究院：去年支持青禾公司的决定","星河研究院：支持青禾公司的决定，后续进展值得关注"})
            assertNotEquals(title,CANDIDATE,EventClaimEvidence.evaluate(a,item("c",title,"")));
    }
    @Test public void borrowedExcerptCannotSupplySpeakerStanceOrCurrentAssertion(){
        HotCandidate a=item("a",LONG,"");
        for(String title:new String[]{"总台财经节目中心发言人：不认可皇马的表态","总台体育青少中心发言人：认可皇马的表态","总台体育青少中心发言人：尚未就皇马表态作出回应","总台体育青少中心发言人：网传不认可皇马的表态不实","总台体育青少中心发言人：是否认可皇马的表态","总台体育青少中心发言人：去年不认可皇马的表态","网友假冒总台体育青少中心：不认可皇马的表态","总台体育青少中心回应：不认可皇马的表态系断章取义"}){
            HotCandidate b=item("b",title,EXCERPT);assertNotEquals(title,CANDIDATE,EventClaimEvidence.evaluate(a,b));
        }
    }
    @Test public void conditionNeedsLiteralCrossSupportAndNoDenialOrTemporalWrapper(){
        HotCandidate a=item("a",LONG,"");
        for(String excerpt:new String[]{"","皇马的道歉还没到位。","在其他俱乐部的道歉没有到位之前，一切免谈。","去年："+EXCERPT,"网传"+EXCERPT+"不实","否认曾说过："+EXCERPT,"声明没有提及："+EXCERPT})
            assertNotEquals(excerpt,CANDIDATE,EventClaimEvidence.evaluate(a,item("b",SHORT,excerpt)));
        assertEquals(CANDIDATE,EventClaimEvidence.evaluate(a,item("b",SHORT,EXCERPT)));
        assertEquals(CANDIDATE,EventClaimEvidence.evaluate(a,item("b",SHORT,EXCERPT+"其他安排另行公布。")));
        HotCandidate explicit=item("c",SHORT+"，在皇马的道歉没有到位之前一切免谈","");
        assertEquals(CANDIDATE,EventClaimEvidence.evaluate(a,explicit));
        assertEquals(CANDIDATE,EventClaimEvidence.evaluate(explicit,a));
    }
}
