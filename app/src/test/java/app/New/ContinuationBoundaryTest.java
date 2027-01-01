package app.New;

import org.json.*;
import org.junit.Test;
import java.util.*;
import static org.junit.Assert.*;
import static app.New.Models.*;

/** Independent review regressions: duplicate pages, excluded media and malformed cursors. */
public class ContinuationBoundaryTest {
    private final Item item=new Item(Source.ZHIHU,"问题","https://www.zhihu.com/question/123","");
    private Document page(String data)throws Exception {
        return ZhihuAnswers.parse(item,new JSONObject("{\"data\":"+data+"}"));
    }
    @Test public void questionFirstPagePreservesContextAndRejectsAnswerDeepLinks()throws Exception {
        assertTrue(ZhihuAnswers.firstPage(item).contains("question.detail&limit=4&offset=0"));
        assertTrue(ZhihuAnswers.first(item).contains("limit=10&offset=0"));
        assertTrue(ZhihuAnswers.firstPage(item).startsWith("https://www.zhihu.com/api/v4/questions/123/answers?"));
        assertEquals("",ZhihuAnswers.firstPage(new Item(Source.ZHIHU,"单条回答",item.url+"/answer/456","")));
        JSONObject question=new JSONObject().put("id",123).put("detail","<p>问题背景</p>");
        JSONArray data=new JSONArray();
        for(int id=1;id<=2;id++)data.put(new JSONObject().put("id",id).put("question",question).put("content","<p>这是回答"+id+"</p>"));
        Document result=ZhihuAnswers.parse(item,new JSONObject().put("data",data));
        assertEquals(2,AnswerStream.answers(result));
        assertEquals(1,result.sections.stream().filter(part->part.id.equals("zhihu-question-123")).count());
    }
    @Test public void repeatingApiPageDoesNotInventProgress()throws Exception {
        Document first=page("[{\"id\":1,\"content\":\"<p>原回答</p>\"}]");
        Set<String> ids=AnswerStream.answerIds(first);
        AnswerStream.merge(first,page("[{\"id\":1,\"content\":\"<p>原回答增加正文</p>\"}]"));
        assertEquals(1,AnswerStream.answers(first));
        assertFalse(AnswerStream.hasNewAnswers(first,ids));
        assertTrue(ReaderHtml.render(first,Source.ZHIHU,19).contains("增加正文"));
    }
    @Test public void mediaReclassificationNeverRevivesOnLaterDuplicate()throws Exception {
        Document first=page("[{\"id\":1,\"content\":\"<p>旧预览</p>\"}]");
        AnswerStream.merge(first,page("[{\"id\":1,\"type\":\"video_answer\",\"content\":\"<p>视频回答</p>\"},{\"id\":2,\"content\":\"<p>文字回答</p>\"}]"));
        AnswerStream.merge(first,page("[{\"id\":1,\"content\":\"<p>旧预览又返回</p>\"}]"));
        assertEquals(new HashSet<>(Arrays.asList("2")),AnswerStream.answerIds(first));
        assertEquals(1,first.filteredVideos);
    }
    @Test public void emptyApiPageKeepsPriorAnswers()throws Exception {
        Document first=page("[{\"id\":1,\"content\":\"<p>已有内容</p>\"}]");
        AnswerStream.merge(first,page("[]"));
        assertEquals(1,AnswerStream.answers(first));
    }
    @Test public void malformedAndOffOriginCursorsAreRejected(){
        for(String bad:new String[]{"", "/api/v4/questions/123/answers?offset=10", "https://www.zhihu.com.evil.test/api/v4/questions/123/answers", "https://www.zhihu.com/api/v4/questions/123/answers/../456/answers", "https://www.zhihu.com/api/v4/questions/123/answers%2fextra"})
            assertEquals("",ZhihuAnswers.next(item,bad));
    }
}
