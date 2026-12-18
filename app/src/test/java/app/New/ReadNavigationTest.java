package app.New;

import org.junit.Test;
import static org.junit.Assert.*;

public class ReadNavigationTest {
    private static final String OLD="https://s.weibo.com/weibo?q=test",NEXT="https://m.weibo.cn/search?containerid=test";
    @Test public void readableBodiesRecheckPromptlyWithoutShorteningGateWait(){
        Models.Document doc=new Models.Document();
        doc.blocks.add(new Models.Block("text","正文"));
        assertTrue(ReadNavigation.recheckDelay(doc,1)<300);
        assertFalse(ReadNavigation.settled(doc,1,true));
        assertFalse(ReadNavigation.settled(doc,2,false));
        doc.loginRequired=true;
        assertEquals(1200,ReadNavigation.recheckDelay(doc,1));
        doc.loginRequired=false;doc.sourceUnavailable=true;
        assertEquals(1200,ReadNavigation.recheckDelay(doc,2));
    }
    @Test public void emptyTopicAndUnavailableShellCanHydrateAfterSecondSnapshot(){
        Models.Document shell=new Models.Document();shell.sourceUnavailable=true;
        for(int sample=1;sample<5;sample++){
            assertFalse(ReadNavigation.topicExhausted(sample));
            assertFalse(ReadNavigation.settled(shell,sample,true));
        }
        assertTrue(ReadNavigation.topicExhausted(5));
        assertTrue(ReadNavigation.settled(shell,5,true));
        assertFalse(ReadNavigation.settled(shell,5,false));
        shell.sourceUnavailable=false;shell.loginRequired=true;
        assertFalse(ReadNavigation.settled(shell,2,true));
        shell.loginRequired=false;shell.blocks.add(new Models.Block("text","正文"));
        assertFalse(ReadNavigation.settled(shell,1,true));
        assertTrue(ReadNavigation.settled(shell,2,true));
    }
    @Test public void upgradeRejectsOldFinishWithNullOrOldCommittedAddress(){
        ReadNavigation gate=new ReadNavigation();gate.begin(NEXT);
        assertFalse(gate.ready(OLD,null));assertFalse(gate.ready(OLD,OLD));assertTrue(gate.pending());
        assertTrue(gate.ready(NEXT,NEXT));assertFalse(gate.pending());
    }
    @Test public void lateOldFinishCannotClaimTheNewCommittedDocument(){
        ReadNavigation gate=new ReadNavigation();gate.begin(NEXT);assertTrue(gate.ready(NEXT,NEXT));
        assertFalse(gate.ready(OLD,NEXT));
    }
    @Test public void acceptedRedirectUpdatesExpectedDestination(){
        ReadNavigation gate=new ReadNavigation();gate.begin(NEXT);
        String visitor="https://visitor.passport.weibo.cn/visitor/visitor";gate.begin(visitor);
        assertFalse(gate.ready(NEXT,NEXT));assertTrue(gate.ready(visitor,visitor));
        gate.begin(NEXT);assertTrue(gate.ready(NEXT,NEXT));
    }
    @Test public void snapshotFromEarlierNavigationNeverBecomesCurrentAgain(){
        ReadNavigation gate=new ReadNavigation();long old=gate.revision();assertTrue(gate.current(old));
        gate.begin(NEXT);assertFalse(gate.current(old));assertFalse(gate.current(gate.revision()));
        gate.ready(NEXT,NEXT);assertFalse(gate.current(old));assertTrue(gate.current(gate.revision()));
    }
    @Test public void initialNormalPageRequiresMatchingNonemptyCurrentAddress(){
        ReadNavigation gate=new ReadNavigation();assertFalse(gate.ready(null,null));assertFalse(gate.ready("",""));
        assertFalse(gate.ready(OLD,NEXT));assertTrue(gate.ready(OLD,OLD));
    }
}
