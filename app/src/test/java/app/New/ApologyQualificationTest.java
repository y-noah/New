package app.New;

import app.New.discovery.*;
import java.util.*;
import org.json.JSONArray;
import org.junit.Test;
import static org.junit.Assert.*;

/** Synthetic predicate-scope controls; not observed headlines or holdout. */
public final class ApologyQualificationTest {
    private static final long NOW=1793183700000L;
    private HotCandidate item(String id,String title){return new HotCandidate(Models.Source.WEIBO,"https://example.org/"+id,title,"","",false,1,null,NOW);}
    @Test public void completedReasonAndUnrelatedLaterQuestionStayAdmissible(){
        HotCandidate a=item("a","星河俱乐部就球员言论道歉");
        for(String title:List.of("如何看待星河俱乐部就球员言论道歉？","星河俱乐部就球员言论道歉，球迷是否接受？"))
            assertTrue(title,Set.of(EventClaimEvidence.Decision.CANDIDATE,EventClaimEvidence.Decision.ALREADY_GROUPED).contains(EventClaimEvidence.evaluate(a,item("b",title))));
    }
    @Test public void differentRelativeYearsAndPlannedReasonsStayDistinct(){
        HotCandidate a=item("a","星河俱乐部去年就球员言论道歉"),b=item("b","星河俱乐部前年就球员言论道歉");
        assertNotEquals(EventClaimEvidence.Decision.CANDIDATE,EventClaimEvidence.evaluate(a,b));
        for(String connector:List.of("就","为","因","针对")){
            a=item("a","星河俱乐部"+connector+"球员言论道歉");b=item("b","星河俱乐部计划"+connector+"球员言论道歉");
            assertNotEquals(connector,EventClaimEvidence.Decision.CANDIDATE,EventClaimEvidence.evaluate(a,b));
        }
    }
}
