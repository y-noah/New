package app.New;

import app.New.discovery.FeedReadiness;
import app.New.discovery.HotCandidate;
import org.junit.Test;
import static app.New.Models.*;
import static org.junit.Assert.*;

public class ArticleTextTest {
    @Test public void emptyShellCannotStopFallbackBecomeReadOrBeReused(){
        Item item=new Item(Source.INFOQ,"页面标题","https://www.infoq.cn/article/abc","");
        Document doc=SourceParser.readingArticle(item.source,
                "<h1>页面标题</h1><div class='ProseMirror'><p>页面 标题</p></div>",item.url);
        doc.cachedAt=100;ArticleVersion.capture(item,doc);
        assertFalse(SourceSession.nativeDocumentReady(item.source,doc));
        assertFalse(ArticleReadHistory.displayed(item,doc));
        assertFalse(ArticleVersion.readableCached(item,doc,101,false));
        assertFalse(ArticleVersion.readableCached(item,doc,101,true));
    }

    @Test public void onlyBlocksActuallyRenderedCount(){
        Document doc=new Document();doc.title="标题";
        doc.blocks.add(new Block("text","旧内容"));
        Section section=new Section("a","正文",false);doc.sections.add(section);
        section.blocks.add(new Block("text","\u00a0\u200b\ufeff "));
        section.blocks.add(new Block("text"," 标\n题 "));
        section.blocks.add(new Block("image","javascript:void(0)"));
        section.blocks.add(new Block("unknown","文本"));
        assertFalse(doc.hasContent());
        section.blocks.add(new Block("text","好"));
        assertTrue(doc.hasContent());
        section.blocks.clear();section.blocks.add(new Block("image","https://example.org/test.jpg"));
        assertTrue(doc.hasContent());
        assertEquals("图片帖 · 1 张图片",ArticleText.preview(doc.title,doc));
    }

    @Test public void repliesAloneMayBeReadButDoNotQualifyForHome(){
        Document doc=new Document();doc.title="帖子标题";
        Item item=new Item(Source.HUPU,doc.title,"https://bbs.hupu.com/123456.html","");
        Section first=new Section("main","主帖",false);
        first.blocks.add(new Block("text",doc.title));doc.sections.add(first);
        Section replies=new Section("r","回复 · 作者",false);
        replies.blocks.add(new Block("text","读者的留言"));doc.sections.add(replies);
        assertTrue(doc.hasContent());assertFalse(ArticleText.hasOpeningPost(item,doc));
        first.blocks.add(new Block("image","https://example.org/1.jpg"));
        assertTrue(ArticleText.hasOpeningPost(item,doc));
        first.blocks.clear();first.blocks.add(new Block("text","实际的主帖正文"));
        assertTrue(ArticleText.hasOpeningPost(item,doc));
    }

    @Test public void repliesAreNotArticlePreviewsButAnswersCanBe(){
        Document doc=new Document();
        Section reply=new Section("r","回复 · b",false);
        reply.blocks.add(new Block("text","读者意见"));doc.sections.add(reply);
        assertEquals("",ArticleText.preview("标题",doc));
        Section answer=new Section("a","回答",true);doc.sections.add(answer);
        answer.blocks.add(new Block("text","标题"));answer.blocks.add(new Block("text","实际回答"));
        assertEquals("实际回答",ArticleText.preview("标题",doc));
    }

    @Test public void verifiedExcerptIsScopedToAccountMetadataAndAge(){
        FeedReadiness feed=new FeedReadiness();
        HotCandidate a=new HotCandidate(Source.INFOQ,"https://www.infoq.cn/article/abc","标题","","",false,1,null,100);
        HotCandidate b=new HotCandidate(a.source,a.originalUrl,"新标题","","",false,1,null,100);
        feed.persisted(FeedReadiness.key(a),"account",100,"第一段");
        assertEquals("第一段",feed.preview(a,c->"account",101,10));
        assertEquals("",feed.preview(a,c->"other",101,10));
        assertEquals("",feed.preview(b,c->"account",101,10));
        assertEquals("",feed.preview(a,c->"account",111,10));
        feed.failed(FeedReadiness.key(a),"account",102);
        assertEquals("",feed.preview(a,c->"account",103,10));
    }

    @Test public void baiduListUsesItsOwnDescription()throws Exception{
        String html="<a data-rank-body href='https://www.baidu.com/s?wd=abc'><span data-rank-badge data-rank=1></span>"
                +"<b data-rank-title-text>测试标题</b><span data-rank-desc>百度提供的介绍</span></a>";
        Item item=SourceParser.list(Source.BAIDU,html).get(0);
        assertEquals("百度提供的介绍",item.snippet);
        assertEquals("",SourceParser.list(Source.BAIDU,html.replace("百度提供的介绍","测试标题")).get(0).snippet);
    }
}
