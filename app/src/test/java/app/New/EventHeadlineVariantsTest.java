package app.New;

import app.New.Models.Source;
import app.New.discovery.*;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class EventHeadlineVariantsTest {
    private static final long NOW=1792983557214L;
    private static HotCandidate item(Source source,String title,String excerpt,Long published){
        return new HotCandidate(source,"https://example.org/"+source+"/"+HotCandidate.hash(title),
                title,excerpt,"",false,1,published,NOW);
    }
    private static HotCandidate report(String title){return item(Source.CLS,title,"",NOW);}
    private static HotCandidate headline(String title){return item(Source.WEIBO,title,"",null);}
    private static List<FeedStore.Row> group(HotCandidate... values){
        return CandidateOrder.arrange(Arrays.asList(values),false);
    }

    @Test public void publisherLabelsAndCompletionAdverbsPreserveModelsNumbersAndStages(){
        HotCandidate a=report("快讯：星河科技正式发布新一代 Nova 12 手机");
        HotCandidate b=headline("星河科技发布新一代Nova 12手机");
        List<FeedStore.Row> rows=group(a,b);
        assertEquals(1,rows.size());
        assertEquals(2,rows.get(0).entries.size());
        assertTrue(EventGroups.matches(rows.get(0),a.id));
        assertTrue(EventGroups.matches(rows.get(0),b.id));
        assertEquals(rows.get(0).eventId,group(b,a).get(0).eventId);
        for(String other:List.of("星河科技将发布新一代Nova 12手机","星河科技发布新一代Nova 13手机",
                "星河科技开售新一代Nova 12手机","星河科技发布新一代Nova 12手机，售价1999元",
                "星河科技发布新一代Nova 12手机引争议","如何看待星河科技发布新一代Nova 12手机？"))
            assertEquals(other,2,group(a,headline(other)).size());
    }

    @Test public void quakeRephrasingNeedsTheSameLocationMagnitudeAndDate(){
        HotCandidate a=report("甘肃会宁发生5.7级地震");
        String variant="甘肃会宁发生地震，震级为５．７级";
        assertEquals(1,group(a,headline(variant)).size());
        for(String other:List.of("甘肃会宁发生地震，震级为5.8级","甘肃会宁发生地震，震级为57级",
                "甘肃定西发生地震，震级为5.7级","甘肃会宁发生地震，震级为5.7级，已致3人受伤"))
            assertEquals(other,2,group(a,headline(other)).size());
        assertEquals(2,group(a,item(Source.CLS,variant,"",NOW)).size());
        assertEquals(2,group(a,item(Source.V2EX,variant,"",NOW)).size());
        assertEquals(2,group(a,item(Source.WEIBO,variant,"",NOW-86400000L)).size());
        assertEquals(2,group(a,item(Source.WEIBO,variant,"震级修订为5.9级",NOW)).size());
    }

    @Test public void onlyReportedElectionOutcomeMergesWithoutImpactsOrOpinion(){
        HotCandidate a=report("巴西总统卢拉赢得连任");
        String result="卢拉成功连任，当选巴西新一任总统";
        assertEquals(1,group(a,headline(result)).size());
        for(String other:List.of(result+"，怎样看待这一结果？",result+"，对本国经济有何影响？",
                result+"，支持者高歌庆祝",result.replace("巴西","法国"),result.replace("卢拉","张三")))
            assertEquals(other,2,group(a,headline(other)).size());
    }

    @Test public void noSpeculationOrBridgingConflictingCompensationReports(){
        HotCandidate a=item(Source.CLS,"星河科技致歉，公布补偿方案","星河科技致歉，向会员提供25%补偿。",NOW);
        HotCandidate b=headline("星河科技道歉并宣布补偿方案");
        assertEquals(1,group(a,b).size());
        assertEquals(2,group(a,headline("星河科技道歉并宣布赔偿方案")).size());
        assertEquals(2,group(a,headline("星河科技道歉并宣布补偿方案，会员不满")).size());
        assertEquals(2,group(a,item(Source.WEIBO,b.title,"星河科技否认已道歉并发布补偿方案",null)).size());
        HotCandidate c=item(Source.THEPAPER,"星河科技道歉并公布补偿方案","星河科技道歉，向会员提供40%补偿。",NOW);
        assertEquals(3,group(a,b,c).size());
    }
}
