package app.New;

import org.junit.Test;
import static org.junit.Assert.*;
import static app.New.Models.*;

public class TiebaMobilePostTest {
    private final Item post=new Item(Source.TIEBA,"帖子","https://tieba.baidu.com/p/7654321","");
    private static final String HTML="""
        <script>const recommendations=[{"thread_id":"12345"}]; const post={thread_id:'7654321'};</script>
        <ul id='pblist'>
        <li fn='1' data-tid='12345'><div class='list_main'><div class='post_title_embed'>帖子标题</div>
        <div class='list_item_top_name'><span class='user_name'>作者</span></div>
        <div class="list_item_top"><div class='content' lz='1'>完整主帖内容<div class="pb_img_item" data-url="http://tiebapic.baidu.com/forum/a.jpg"></div><div id='diversBanner'>广告</div></div></div></div></li>
        <li fn='2' data-tid='12346'><div class='list_main'><div class='content' lz='0'>第一条回复</div>
        <ul><li class='list_item_floor' pid='12347'><span class='floor_content'>回复楼层</span></li></ul></div></li>
        </ul>""";
    @Test public void galleryUsesAllImagesOfTheSamePostAndExcludesItsBadge(){
        String grid="<div class=pb_imgs><div id=pb_imgs_div><div data-url='https://tiebapic.baidu.com/forum/a.jpg'>"
                +"<img class=pic_icon src='https://tb2.bdstatic.com/icon.png'>2图</div></div><div class=img_desc>下载贴吧APP</div></div>";
        String photo="<span class=pbimgwapper><div data-class=BDE_Image data-url=\"https://tiebapic.baidu.com/forum/a.jpg\"></div></span>";
        String script="<script>F.use('spb/widget/pb_imgs',function(){var v={tid:7654321,contentTotal:'"+photo+photo.replace("a.jpg","b.jpg")+"'};});</script>";
        String page=HTML.replace("<div class=\"pb_img_item\" data-url=\"http://tiebapic.baidu.com/forum/a.jpg\"></div>",grid)+script;
        Document d=TiebaMobilePost.parse(page,post);
        assertTrue(d.containsImage("https://tiebapic.baidu.com/forum/a.jpg"));
        assertTrue(d.containsImage("https://tiebapic.baidu.com/forum/b.jpg"));
        assertFalse(d.containsImage("https://tb2.bdstatic.com/icon.png"));
        assertFalse(d.blocks.stream().anyMatch(b->b.value.contains("下载贴吧APP")));
        assertFalse(TiebaMobilePost.parse(page.replace("tid:7654321","tid:9999999"),post).containsImage("https://tiebapic.baidu.com/forum/b.jpg"));
    }
    @Test public void unmarkedMobileSmileyIsInline(){
        String emoji="<img src='https://tb2.bdstatic.com/tb/editor/images/client/image_emoticon22.png'>";
        Document doc=TiebaMobilePost.parse(HTML.replace("完整主帖内容","正文"+emoji+emoji),post);
        assertEquals(2,doc.sections.get(0).blocks.get(0).inlineImages.size());
    }
    @Test public void admitsOnlyTheRequestedThread(){
        assertEquals("https://tieba.baidu.com/mo/q/m?kz=7654321",TiebaMobilePost.url(post.url));
        assertNull(TiebaMobilePost.parse(HTML.replace("7654321","8888888"),post));
        assertNull(TiebaMobilePost.parse(HTML.replace("完整主帖内容","<video></video>"),post));
        assertNull(TiebaMobilePost.parse(HTML.replace("fn='1'","fn='3'"),post));
        Document doc=TiebaMobilePost.parse(HTML,post);
        assertNotNull(doc);
        assertEquals(3,doc.sections.size());
        assertEquals("12345",doc.sections.get(0).sourcePostId);
        assertEquals("12346",doc.sections.get(1).sourcePostId);
        assertEquals("12347",doc.sections.get(2).sourceChildId);
        assertEquals(doc.sections.get(1).id,doc.sections.get(2).parentSectionId);
        assertTrue(doc.virtualDiscussion);
        assertTrue(doc.blocks.stream().anyMatch(b->b.type.equals("image")));
        assertFalse(doc.blocks.stream().anyMatch(b->b.value.contains("广告")));
    }
}
