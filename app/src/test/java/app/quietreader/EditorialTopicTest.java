package app.quietreader;

import app.quietreader.discovery.CandidateOrder;
import app.quietreader.discovery.EditorialTopic;
import app.quietreader.discovery.HotCandidate;
import app.quietreader.discovery.TopicKeywords;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import java.util.List;
import java.util.Set;
import static app.quietreader.Models.Source;
import static org.junit.Assert.*;

public class EditorialTopicTest {
    private static HotCandidate candidate(Source source,String url,String title,String tag){
        return new HotCandidate(source,url,title,"","",false,1,null,1,
                app.quietreader.discovery.ContentLanguage.Body.UNKNOWN,tag);
    }

    @Test public void regionalGeminiSubscriptionWithAccountChallengeProducesSeparateTargets(){
        HotCandidate post=candidate(Source.V2EX,"https://www.v2ex.com/t/1261756",
                "土区买的一年 99 档哈基米突然要求认证，手机号认证无法发送认证码，只剩下人脸","node:gemini");
        List<EditorialTopic> topics=EditorialTopic.classify(post,"");
        assertEquals(List.of(EditorialTopic.SMS_VERIFICATION_FAILURE,EditorialTopic.ACCOUNT_VERIFICATION,
                EditorialTopic.FACE_VERIFICATION,EditorialTopic.REGIONAL_SUBSCRIPTIONS,EditorialTopic.AI_SUBSCRIPTIONS),topics);
    }

    @Test public void selectingAnSmsLabelDoesNotHideGeneralGeminiOrUnrelatedArticles()throws Exception{
        HotCandidate anchor=candidate(Source.V2EX,"https://www.v2ex.com/t/1261756",
                "手机号认证无法发送认证码","node:gemini");
        HotCandidate related=candidate(Source.THEPAPER,"https://www.thepaper.cn/newsDetail_forward_999",
                "新平台登录时一直收不到短信验证码","");
        HotCandidate ai=candidate(Source.ITHOME,"https://www.ithome.com/0/999/123.htm",
                "Gemini 新增文档摘要功能","");
        HotCandidate reset=candidate(Source.WEIBO,"https://s.weibo.com/weibo?q=reset",
                "输入短信验证码后可以重置密码","");
        String label=TopicKeywords.topicKey(EditorialTopic.SMS_VERIFICATION_FAILURE);
        JSONArray feedback=new JSONArray().put(new JSONObject().put("scope","editorial_topic")
                .put("action","BLOCK").put("target",label+"@"+anchor.id));
        assertEquals(Set.of(ai.id,reset.id),
                Set.copyOf(CandidateOrder.forModels(List.of(anchor,related,ai,reset),feedback)
                        .stream().map(row->row.candidate.id).toList()));
        assertEquals(Set.of(label),TopicKeywords.matches(reset,"用户反馈始终收不到短信验证码。",Set.of(label)));
        assertTrue(TopicKeywords.matches(ai,"伴侣关系处于危机。",Set.of(label)).isEmpty());
    }

    @Test public void manuallyEnteredWordsRetainBoundaries(){
        HotCandidate article=candidate(Source.V2EX,"https://www.v2ex.com/t/1","跑步 training 笔记","");
        assertTrue(TopicKeywords.matches(article,"",Set.of("ai")).isEmpty());
        assertEquals(Set.of("ai"),TopicKeywords.matches(article,"AI 工具有新的用法",Set.of("ai")));
        assertEquals("ai",TopicKeywords.key("ＡＩ"));
    }

    @Test public void anIndirectMatchHeadlineIdentifiesBasketballAcrossPlatforms()throws Exception{
        HotCandidate example=candidate(Source.WEIBO,"https://s.weibo.com/weibo?q=basketball",
                "杨毅说咱打不过沙特纯粹是菜","");
        HotCandidate sameSport=candidate(Source.HUPU,"https://bbs.hupu.com/644238045.html",
                "中国男篮不敌沙特，无缘锁定世预赛晋级","");
        HotCandidate anotherSport=candidate(Source.THEPAPER,"https://www.thepaper.cn/newsDetail_forward_1",
                "沙特队冲击男足世界杯名额","");
        HotCandidate unrelated=candidate(Source.BBC,"https://www.bbc.com/zhongwen/articles/c1",
                "沙特宣布下调原油售价","");
        assertEquals(List.of(EditorialTopic.BASKETBALL),EditorialTopic.classify(example,""));
        assertEquals(List.of(EditorialTopic.FOOTBALL),EditorialTopic.classify(anotherSport,""));
        assertTrue(EditorialTopic.classify(unrelated,"").isEmpty());
        String topic=TopicKeywords.topicKey(EditorialTopic.BASKETBALL);
        JSONArray feedback=new JSONArray().put(new JSONObject().put("scope","editorial_topic")
                .put("action","BLOCK").put("target",topic+"@"+example.id));
        assertEquals(Set.of(anotherSport.id,unrelated.id),
                Set.copyOf(CandidateOrder.forModels(List.of(example,sameSport,anotherSport,unrelated),feedback)
                        .stream().map(row->row.candidate.id).toList()));
    }

    @Test public void headlinesProduceFineLabelsWithoutTakingTheirPlatformsGeneralCategory(){
        HotCandidate economy=candidate(Source.HK01_FINANCE,"https://www.hk01.com/財經/1",
                "美元指數回落，人民幣兌美元匯率走強","CHINA_ECONOMY");
        HotCandidate science=candidate(Source.ITHOME,"https://www.ithome.com/0/999/123.htm",
                "载人飞船完成对接，天宫空间站送来最新画面","");
        HotCandidate social=candidate(Source.THEPAPER,"https://www.thepaper.cn/newsDetail_forward_9",
                "相亲平台服务费引发争议","浦江头条");
        HotCandidate weather=candidate(Source.WEIBO,"https://s.weibo.com/weibo?q=weather",
                "第十二号台风生成，沿海发布台风预警","");
        assertEquals(List.of(EditorialTopic.FOREIGN_EXCHANGE),EditorialTopic.classify(economy,""));
        assertEquals(List.of(EditorialTopic.SPACE_EXPLORATION),EditorialTopic.classify(science,""));
        assertEquals(List.of(EditorialTopic.DATING),EditorialTopic.classify(social,""));
        assertEquals(List.of(EditorialTopic.TROPICAL_CYCLONES),EditorialTopic.classify(weather,""));
        assertEquals(List.of(EditorialTopic.TROPICAL_CYCLONES,EditorialTopic.EARTHQUAKES),
                EditorialTopic.classify(weather,"文末也提到另一个地区发生地震。"));
    }
}
