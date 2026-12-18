package app.New;

import org.junit.Test;
import static org.junit.Assert.*;
import static app.New.Models.*;

public class ReaderLoadStatusTest {
    @Test public void slowReadShortcutKeepsItsDeadlineThroughHandoffAndRotation(){
        assertEquals(3000,ReaderLoadStatus.remaining(4000,4000));
        assertEquals(1,ReaderLoadStatus.remaining(4000,6999));
        assertEquals(0,ReaderLoadStatus.remaining(4000,7000));
        assertEquals(0,ReaderLoadStatus.remaining(4000,45000));
    }
    @Test public void previewShowsOnlyDistinctSummaries(){
        String title="测试标题及内容";
        for(String snippet:new String[]{"",null," 标题 ","测试标题及内容"}){
            assertEquals("",ReaderLoadStatus.summary(new Item(Source.ITHOME,title,"","",false,snippet,null)));
        }
        assertEquals("独立摘要",ReaderLoadStatus.summary(new Item(Source.ITHOME,title,"","",false," 独立摘要 ",null)));
    }
    private String reason(int status){return ReaderLoadStatus.reason(ArticleFailure.http("原因",status,0));}
    @Test public void notFoundDoesNotClaimDeletionOrRequireLogin(){
        assertTrue(reason(404).contains("未找到"));
        assertFalse(reason(404).contains("登录"));
        assertTrue(reason(410).contains("移除"));
        assertTrue(reason(401).contains("登录"));
        assertTrue(reason(403).contains("权限"));
        assertTrue(reason(429).contains("频率"));
        assertTrue(reason(503).contains("服务"));
    }
    @Test public void parserAndConnectionErrorsRetainSpecificRecoveryInformation(){
        assertTrue(ReaderLoadStatus.reason(ArticleFailure.from(new java.net.ConnectException())).contains("网络"));
        assertTrue(ReaderLoadStatus.reason(ArticleFailure.from(new java.net.SocketTimeoutException())).contains("超时"));
        assertEquals("页面未提供可提取正文",ReaderLoadStatus.reason(ArticleFailure.unknown("页面未提供可提取正文")));
    }
}
