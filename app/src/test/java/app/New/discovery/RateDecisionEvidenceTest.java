package app.New.discovery;

import app.New.Models;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;
import static app.New.discovery.EventClaimEvidence.Decision.*;

public class RateDecisionEvidenceTest {
    private final long now=1_793_240_000_000L;
    private HotCandidate item(Models.Source source,String title){return new HotCandidate(source,"https://example.org/"+source+"/"+HotCandidate.hash(title),title,"","",false,1,null,now);}
    private EventClaimEvidence.Decision decision(String a,String b){return EventClaimEvidence.evaluate(item(Models.Source.CLS,a),item(Models.Source.WEIBO,b));}
    @Test public void explicitDecisionCanHaveOneSidedDissentDetails(){
        for(String bank:List.of("美联储","欧洲央行","英国央行")){
            String a=bank+"如期维持基准利率不变 两名票委主张加息25个基点",b=bank+"宣布维持利率不变";
            assertEquals(CANDIDATE,decision(a,b));assertEquals(CANDIDATE,decision(b,a));
        }
    }
    @Test public void sharedNumericAndDirectionalDetailsCannotBeErased(){
        String a="美联储维持利率不变，两名票委主张加息25个基点";
        for(String tail:List.of("两名票委主张降息25个基点","两名票委主张加息50个基点","三名票委主张加息25个基点"))assertEquals(CONFLICT,decision(a,"美联储维持利率不变，"+tail));
        assertEquals(CONFLICT,decision("美联储维持利率不变，目标区间为3.75%至4%","美联储维持利率不变，目标区间为4%至4.25%"));
        assertEquals(CONFLICT,decision("美联储维持基准利率不变","美联储维持政策利率不变"));
    }
    @Test public void unknownReportsPlansAndOtherBanksNeverBorrowTheMainDecision(){
        String a="美联储宣布维持利率不变";
        for(String b:List.of("美联储预计维持利率不变","美联储是否维持利率不变","美联储去年维持利率不变","美联储下次会议将维持利率不变","美联储维持利率不变，明年将加息两次","美联储维持利率不变，市场人士预计未来降息","美联储维持利率不变，目标区间为4%至3.75%","美联储维持利率不变，零名票委主张加息25个基点"))assertNotEquals(b,CANDIDATE,decision(a,b));
        assertEquals(CONFLICT,decision(a,"欧洲央行宣布维持利率不变"));
        assertNotEquals(CANDIDATE,decision(a,"美联储宣布加息25个基点"));
    }
    @Test public void completeNumericAttributesAcceptFormattingButRejectAmbiguousClauses(){
        assertEquals(CANDIDATE,decision("美联储维持利率不变，目标区间为3.750%至4.00%，两名票委主张加息25.0个基点","美联储宣布维持利率不变，2名票委主张加息25个基点，目标区间为3.75%至4%"));
        assertEquals(CANDIDATE,decision("美联储维持利率不变，目标区间为3.75%至4%","美联储宣布维持利率不变"));
        for(String title:List.of("美联储维持利率不变，","美联储维持利率不变，目标区间为4%至4%","美联储维持利率不变，两名票委主张加息0个基点","美联储维持利率不变，两名票委主张加息25个基点，两名票委主张加息25个基点","美联储维持利率不变，两名票委可能主张加息25个基点"))assertNull(title,RateDecisionEvidence.parse(title));
    }
}
