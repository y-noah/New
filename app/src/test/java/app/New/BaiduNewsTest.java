package app.New;

import java.util.*;
import org.jsoup.Jsoup;
import org.junit.Test;
import static app.New.Models.*;
import static org.junit.Assert.*;

public class BaiduNewsTest {
    static final String TOPIC="明年续保交强险 保单可能多一笔钱";
    static final Item ITEM=new Item(Source.BAIDU,TOPIC,"https://www.baidu.com/s?wd=test&sa=fyb_news","",false,"车船税将调整。",null);
    static final String STORY="https://www.yoojia.com/article/123456789.html";
    static final String TITLE="明年续保交强险，保单可能多一笔钱！部分车辆政策调整";
    static String search(String title,String target){
        return "<title>百度资讯搜索_"+TOPIC+"</title><div id=content_left><div tpl=news-normal mu='"+target+"'>"
                +"<h3><a href='"+target+"'>"+title+"</a></h3><div class=c-abstract>仅为检索摘要</div></div></div>";
    }
    static String page(String text){
        return "<h1>"+TITLE+"</h1><div class='highlight_highlight__aa23'>"+text
                +"<aside><p>推荐文章</p></aside></div><p>页脚广告</p>";
    }
    @Test public void expandedHeadlinesPreserveSubjectNumbersAndNegation(){
        assertTrue(BaiduNews.matches("电视台跨晚节目单","电视台跨年晚会节目单公布"));
        assertTrue(BaiduNews.matches("歌手甲唱上海滩完全没跑调","歌手甲在跨年晚会上唱上海滩竟没跑调"));
        assertFalse(BaiduNews.matches("今年地铁票价调整","今年地铁票价不调整"));
        assertFalse(BaiduNews.matches("明年工资上涨20个百分点","明年工资上涨10个百分点"));
    }
    @Test public void briefPhotoReportRequiresDistinctPublisherImagesWithMatchingCaptions(){
        String url="https://news.china.com/socialgd/10000169/20261231/50109402.html";
        String image="<p class=pcenter><img alt='"+TITLE+"' src='https://img0.utuku.imgcdc.com/480x0/news/20261231/58e62f63-d075-44b1-a5a9-a547c02ba506.jpg'></p>";
        String text="<h1 id=chan_newsTitle>"+TITLE+"</h1><div id=chan_newsDetail><p>"+"现场记者拍摄并报道了活动现场的实际情况。".repeat(5)+"</p>";
        assertNotNull(BaiduNews.parse(ITEM,url,text+image.replace(TITLE,TOPIC)+image.replace("58e62f63","34567890")+"</div>"));
        assertNull(BaiduNews.parse(ITEM,url,text+image+image+"</div>"));
    }
    @Test public void storyCanQuoteTrendButMustCorroborateItIndependently(){
        String topic="音乐会压轴表演来了";
        String detail="全员大合唱";
        Item item=new Item(Source.BAIDU,topic,ITEM.url,"",false,"今晚音乐会的压轴表演由全员大合唱开场，引发观众阵阵欢呼。",null);
        String title="跨年音乐会压轴曲目引发热议";
        String search=search(title,STORY).replace(TOPIC,topic).replace("仅为检索摘要",topic);
        assertEquals(List.of(STORY),BaiduNews.candidates(item,search));
        String html=page("<p>音乐会现场传来消息：“"+topic+"！”</p><p>"+detail+"</p>"+"<p>记者采访了当晚亲临现场的几位观众，大家分享了各自最喜欢的歌曲。</p>".repeat(6)).replace(TITLE,title);
        assertNotNull(BaiduNews.parse(item,STORY,html));
        assertNull(BaiduNews.parse(item,STORY,html.replace(detail,"乐手独奏")));
        assertNull(BaiduNews.parse(item,STORY,html.replace(topic,"另一首歌来了")));
        assertNull(BaiduNews.parse(item,STORY,html.replace(title,"其他热门消息与演出")));
    }
    @Test public void rewordedReportMustMatchTheNumberAndSeveralOtherDetails(){
        String topic="老人迎106岁生日 晚辈齐聚送祝福";
        Item item=new Item(Source.BAIDU,topic,ITEM.url,"",false,"四川一位老人迎来106岁生日，现场晚辈齐聚送祝福，祖孙同堂。",null);
        String title="四川一位老人迎来106岁生日";
        String url="https://roll.sohu.com/a/123456789_123456";
        assertEquals(List.of(url),BaiduNews.candidates(item,search(title,url).replace(TOPIC,topic)));
        String html="<h1>"+title+"</h1><article id=mp-editor><p>四川的老人在家中迎来106岁生日，晚辈前来祝福。</p>"
                +"<p>家人从各地带来了礼物，还准备了蛋糕。大家一起拍了纪念照。</p>".repeat(6)+"</article>";
        assertNotNull(BaiduNews.parse(item,url,html));
        assertNull(BaiduNews.parse(item,url,html.replace("106岁","1106岁")));
        assertNull(BaiduNews.parse(item,url,html.replace("迎来106岁生日，","迎来105岁生日，")));
        assertNull(BaiduNews.parse(item,url,html.replace("四川的老人在家中","这一天有人").replace("晚辈前来祝福","大家拍照")));
    }
    @Test public void opaquePhotoIdsNeverBecomeLinksRelativeToAnArticle(){
        String url="https://roll.sohu.com/a/123456789_123456";
        String cover="//q3.itc.cn/images01/20261231/0123456789abcdef0123456789abcdef.jpeg";
        String page="<head><meta property='og:image' content='"+cover+"'></head><h1>"+TITLE+"</h1><article id=mp-editor>"
                +"<p>现场记者采访了多位投保人，并调查了相关费用的变化和生效时间。</p>".repeat(7)
                +"<p><img data-src='OpaqueData+Opaque/PhotoId=='></p></article>";
        Document story=BaiduNews.parse(ITEM,url,page);
        assertTrue(story.containsImage("https:"+cover));
        assertFalse(story.containsImage("https://roll.sohu.com/a/OpaqueData+Opaque/PhotoId=="));
        assertTrue(BaiduNews.report(story));
        assertEquals(url,story.blocks.get(0).inlineLinks.get(0).url);
        Document embedded=BaiduNews.parse(ITEM,url,page.replace("OpaqueData+Opaque/PhotoId==","https://q1.itc.cn/photo.jpeg"));
        assertTrue(embedded.containsImage("https://q1.itc.cn/photo.jpeg"));
        assertFalse(embedded.containsImage("https:"+cover));
        Document noCover=BaiduNews.parse(ITEM,url,page.replace("q3.itc.cn","q3.itc.cn.example.com"));
        assertFalse(noCover.blocks.stream().anyMatch(b->b.type.equals("image")));
    }
    @Test public void recurringPolicyNeedsBothTheDateAndAmountEvenForCachedReports(){
        String topic="滨城公积金调整";
        Item item=new Item(Source.BAIDU,topic,ITEM.url,"",false,
                "12月31日发布通知，装修提取不超过25万元，2月1日起施行。",null);
        String url=BaiduNews.FINANCE+"region/2026-12-31/doc-abc123def.shtml";
        String index="<a href='"+url+"'>"+topic+"！最新规定</a>";
        assertEquals(url,BaiduNews.published(item,BaiduNews.headlines(BaiduNews.FINANCE,index)));
        String body="<h1 class=main-title>"+topic+"</h1><div id=artibody class=article><p>12月31日，主管部门发布通知。</p>"
                +"<p>装修房屋可申请提取，家庭合计每次不超过25万元，提交申请须备齐规定材料。</p>".repeat(6)
                +"<div class=appendQr_wrap>扫码关注</div></div>";
        Document report=BaiduNews.parse(item,url,body);
        assertNotNull(report);
        assertFalse(report.blocks.stream().anyMatch(b->b.value.contains("扫码关注")));
        assertTrue(ArticleVersion.selected(item,report));
        assertNull(BaiduNews.parse(item,url,body.replace("12月31日","4月29日")));
        assertNull(BaiduNews.parse(item,url,body.replace("25万元","125万元")));
        Item previous=new Item(Source.BAIDU,topic,ITEM.url,"",false,"4月29日的通知规定贷款上限为70万元。",null);
        assertFalse(ArticleVersion.selected(previous,report));
        assertTrue(BaiduNews.search(item).contains("25"));
        String changedTitle=body.replace(topic,"滨城住房公积金提取条件改变");
        assertNotNull(BaiduNews.parse(item,url,changedTitle));
        assertNull(BaiduNews.parse(item,url,changedTitle.replace("滨城","江城")));
    }
    @Test public void shortHeadlineNeedsIndependentEvidenceAndCanRetainAnIllustratedFullArticle(){
        String title="客户端上新功能";
        String url=BaiduNews.CHINA+"socialgd/10000169/20270101/100001.html";
        String intro="客户端最新公告称，文章评论已支持语音留言，读者可以点击收听并转换为文字，也可以通过麦克风图标录制语音，原有的表情功能保持不变。";
        Item item=new Item(Source.BAIDU,title,ITEM.url,"",false,intro,null);
        String image="<p class=pcenter><img alt='"+title+"' src='https://img0.utuku.imgcdc.com/480x0/news/20270101/58e62f63-d075-44b1-a5a9-a547c02ba506.jpg'></p>";
        String text="<h1 id=chan_newsTitle>"+title+"</h1><div id=chan_newsDetail><p>语音留言现已开放使用。"
                +"长按麦克风图标说话，松开后可选择发送或撤回。".repeat(3)+"</p>"+image
                +"<p>"+"读者打开文章后可在评论区体验声音互动和文字转换功能。".repeat(2)+"</p></div>";
        Document story=BaiduNews.parse(item,url,text);
        assertNotNull(story);
        assertEquals(url,BaiduNews.publisherUrl(item,story));
        assertEquals("",BaiduNews.publisherUrl(new Item(Source.BAIDU,title,ITEM.url+"2",""),story));
        assertTrue(BaiduNews.currentReport(item,story));
        assertNull(BaiduNews.parse(item,url,text.replace(image,"")));
        String unrelated=text.replace("语音留言","应用首页").replace("麦克风图标","通知栏图标");
        assertNull(BaiduNews.parse(item,url,unrelated));
        Document old=BaiduNews.parse(new Item(Source.BAIDU,title,ITEM.url,""),url,unrelated);
        assertNotNull(old);assertFalse(BaiduNews.currentReport(item,old));
    }
    @Test public void anExplicitVideoNeedsTheExactEventAndYearAndCannotHideAReport(){
        String title="新年第一天 广场放飞10000羽和平鸽";
        String link="https://video.sina.cn/news/2027-01-01/detail-example.d.html";
        Item item=new Item(Source.BAIDU,title,ITEM.url,"",false,"2027年1月1日，广场举行活动，放飞10000羽和平鸽。",null);
        String page=search("广场放飞10000羽和平鸽",link).replace(TOPIC,title).replace("仅为检索摘要","新浪视频 2027年第1天，现场实拍。");
        assertTrue(BaiduNews.results(item,page).video());
        assertFalse(BaiduNews.results(item,page.replace("2027年","2025年")).video());
        assertFalse(BaiduNews.results(item,page.replace("video.sina.cn","video.sina.cn.example.com")).video());
        assertFalse(BaiduNews.results(item,page.replace("广场放飞10000羽和平鸽</a>","广场放飞20000羽和平鸽</a>")).video());
        String report=page.replace(link,STORY);
        assertEquals(List.of(STORY),BaiduNews.candidates(item,report));
        assertFalse(BaiduNews.results(item,report).video());
        String html=page("<p>2027年广场的升旗仪式上，10000羽和平鸽伴随乐声从人群头顶飞过，迎来新年的第一天。</p>".repeat(6))
                .replace(TITLE,"广场放飞10000羽和平鸽");
        assertNotNull(BaiduNews.parse(item,STORY,html));
        assertNull(BaiduNews.parse(item,STORY,html.replace("2027年","2025年")));
    }
    @Test public void photoCoverageMustMatchDateAndHaveMultipleOriginalCaptions(){
        String date="20250101",id="a".repeat(32);
        String url=BaiduNews.XINHUA+"photo/"+date+"/"+id+"/c.html";
        Item item=new Item(Source.BAIDU,"2025年第一天的中国",ITEM.url,"",false,"在全国各地迎接第一缕晨光。",null);
        String title="2025新年日出";
        assertEquals(url,BaiduNews.published(item,BaiduNews.headlines(BaiduNews.PHOTOS,"<a href='"+url+"'>"+title+"</a>")));
        String html="<h1><span class=title>"+title+"</span></h1><div id=detail data='datasource:"+date+id+"'><div id=detailContent>";
        for(String place:List.of("沿海","平原","高原")){
            String suffix=String.valueOf(html.length()).repeat(32).substring(0,32);
            html+="<p><img src='"+date+id+"_"+date+suffix+".jpg'></p><p>2025年1月1日，人们在"+place+"看日出，伴随着晨光迎接新的一年到来。新华社记者摄影报道。</p>"
                    +"<p>摄影记者记录了人们看到第一缕阳光时的笑脸。<b style='display:none'>pagebreak</b></p>";
        }
        html+="</div></div>";
        Document story=BaiduNews.parse(item,url,html);
        assertNotNull(story);
        assertFalse(story.blocks.stream().anyMatch(b->b.value.contains("pagebreak")));
        assertNull(BaiduNews.parse(item,url,html.replace("2025年1月1日","2024年1月1日")));
        assertNull(BaiduNews.parse(item,url,html.replace("高原","平原")));
        Item flight=new Item(Source.BAIDU,"新年第一天 城市广场放飞500羽和平鸽",ITEM.url,"",false,"2025年1月1日，城市广场举行了活动。",null);
        String other=html.replace(title,"城市广场举行活动");
        assertNull(BaiduNews.parse(flight,url,other));
        assertNotNull(BaiduNews.parse(flight,url,other.replace("高原看日出","城市广场放飞和平鸽")));
    }
    @Test public void cnrMetaOnlyControlsTheEncodingForCnr(){
        String url="https://www.cnr.cn/newscenter/native/gd/20251228/t20251228_123456789.shtml";
        String html="<meta charset=gb2312><h1>"+TITLE+"</h1><div class=article-main><div class=article-content>"
                +"<p>记者采访相关部门，了解保险政策改变和续保手续的具体细节。</p>".repeat(8)+"</div></div>";
        byte[] data=html.getBytes(java.nio.charset.Charset.forName("GB18030"));
        assertEquals(html,BaiduNews.decode(url,data));
        String listing="<meta charset=gb2312><a href='"+url+"'><span><strong>"+TITLE+"</strong><em>新闻摘要</em></span></a>";
        String decoded=BaiduNews.decode(BaiduNews.CNR,listing.getBytes(java.nio.charset.Charset.forName("GB18030")));
        assertEquals(Map.of(TITLE,url),BaiduNews.headlines(BaiduNews.CNR,decoded));
        assertNotEquals(html,BaiduNews.decode(STORY,data));
        assertNotNull(BaiduNews.parse(ITEM,url,BaiduNews.decode(url,data)));
        assertFalse(BaiduNews.allowedPublisher(url.replace("t20251228","t20251227")));
        assertFalse(BaiduNews.allowedPublisher(url.replace("www.cnr.cn","www.cnr.cn.example.org")));
    }
    @Test public void matchingVideoWithOnlyTheBoardCaptionIsNotAReport(){
        String url="https://baijiahao.baidu.com/s?id=123456789012345678";
        String intro="记者梳理了网络上广为流传的说法，提醒大家通过官方渠道核实信息。";
        Item topic=new Item(Source.BAIDU,TOPIC,ITEM.url,"",false,intro,null);
        String page="<title>专题 | "+TOPIC+"</title><div id=ssr-content><div data-testid=article><p>"+intro+"</p>"
                +"<video></video><p>来源：报社</p></div></div>";
        assertTrue(BaiduNews.parse(topic,url,page).filteredVideo);
        String credits="<p>来源：城市新闻报道中心新媒体编辑部</p><p>值班编辑：张三、李四、王五</p><p>责任编辑：新闻编辑部编辑小组</p>";
        assertTrue(BaiduNews.parse(topic,url,page.replace("来源：报社","核实消息，谨慎传播。".repeat(4)+credits)).filteredVideo);
        assertNull(BaiduNews.parse(topic,url,page.replace("<video></video>","")));
        assertNull(BaiduNews.parse(topic,url,page.replace(TOPIC,"另一个话题")));
        Document story=BaiduNews.parse(topic,url,page.replace("来源：报社","这里是独立的新闻正文以及来自多个渠道的核实结果。".repeat(9)));
        assertTrue(story.hasContent());assertFalse(story.filteredVideo);
    }
    @Test public void publicNewsBodiesExcludeSidebarsAndKeepFoldedParagraphs(){
        Map<String,String> pages=Map.of(
            "https://news.qq.com/rain/a/20261231A0IFO200","<div id=article-content><div class=rich_media_content>%s</div></div>",
            "https://www.163.com/dy/article/K17ET24D0531CPV5.html","<div class=post_body>%s<div class=post_statement>平台声明</div></div>",
            "https://m.sohu.com/a/931537190_121982760","<article><section id=articleContent>%s</section></article>",
            "https://www.sohu.com/a/931537190_121982760","<article id=mp-editor>%s</article>",
            "https://cj.sina.cn/articles/view/1300649185/4d8654e1020015aw0","<div id=artibody>%s</div>");
        String paragraphs="<p>记者采访了保险公司，以下为本次调整的具体内容和实施时间。</p>".repeat(6)
                +"<div class='hidden-content hide'><p>正文的最后一个段落。</p></div>";
        for(Map.Entry<String,String> page:pages.entrySet()){
            String url=page.getKey();
            assertEquals(List.of(url),BaiduNews.candidates(ITEM,search(TITLE,url)));
            Document story=BaiduNews.parse(ITEM,url,"<h1>"+TITLE+"</h1>"+page.getValue().replace("%s",paragraphs)+"<p>站外推荐</p>");
            assertNotNull(url,story);
            assertTrue(story.blocks.get(story.blocks.size()-1).value.contains("最后一个段落"));
            assertTrue(BaiduNews.candidates(ITEM,search(TITLE,url.replace(".com/",".com.invalid/").replace(".cn/",".cn.invalid/"))).isEmpty());
        }
    }
    @Test public void aReactionNeedsTheNamedWorkAndEventInTheFullStory(){
        Item reaction=new Item(Source.BAIDU,"舞台效果引发讨论",ITEM.url,"",false,
                "跨年音乐会隆重举行，合唱团队与嘉宾一同演唱《山水长卷》，导演介绍动态舞台的灯光设计，观众感到惊喜。",null);
        String article=page("<p>跨年音乐会特别安排嘉宾与合唱团队在动态舞台上演唱《山水长卷》，介绍这部作品。</p>".repeat(6))
                .replace(TITLE,"跨年音乐会嘉宾与合唱团队同上动态舞台");
        assertNotNull(BaiduNews.parse(reaction,STORY,article));
        assertNull(BaiduNews.parse(reaction,STORY,article.replace("山水长卷","昨天的故事")));
        assertNull(BaiduNews.parse(reaction,STORY,article.replace("跨年音乐会嘉宾与合唱团队同上动态舞台","去年演出引发讨论")));
    }
    @Test public void compactEventNameMustBeInTheHeadingAndStory(){
        Item topic=new Item(Source.BAIDU,"演奏者唱《花儿》引发热议",ITEM.url,"",false,"演奏者在新春庆典晚会上演唱《花儿》。",null);
        String article=page("<p>在这场新春庆典中，演奏者演唱《花儿》，畅谈歌曲诞生的背景。</p>".repeat(8)).replace(TITLE,"新春庆典：演奏者现场演绎《花儿》");
        assertNotNull(BaiduNews.parse(topic,STORY,article));
        assertNull(BaiduNews.parse(topic,STORY,article.replace("这场新春庆典","此次校园演出")));
    }
    @Test public void shortWorkNamesNeedSeparateEventEvidence(){
        Item topic=new Item(Source.BAIDU,"演奏者唱《花儿》引发热议",ITEM.url,"",false,"演奏者在庆典晚会现场演唱《花儿》。",null);
        String article=page("<p>这位演奏者演唱《花儿》，庆典晚会现场首次介绍创作过程和创作灵感。</p>".repeat(8)).replace(TITLE,"演奏者现场演绎《花儿》");
        assertNotNull(BaiduNews.parse(topic,STORY,article));
        assertNull(BaiduNews.parse(topic,STORY,article.replace("庆典晚会现场","音乐节")));
    }
    @Test public void relatedWorkMustAlsoMatchTheEventAndArtistInTheArticle(){
        Item topic=new Item(Source.BAIDU,"演奏者跨年晚会获赞",ITEM.url,"",false,"演奏者在跨年晚会上演奏《山水长卷》。",null);
        String article=page("<p>演奏者跨年晚会现场演奏《山水长卷》，首次介绍创作过程和创作灵感。</p>".repeat(8)).replace(TITLE,"演奏者现场演绎《山水长卷》");
        assertNotNull(BaiduNews.parse(topic,STORY,article));
        assertNull(BaiduNews.parse(topic,STORY,article.replace("跨年晚会","音乐节")));
        assertNull(BaiduNews.parse(topic,STORY,article.replace("山水长卷","另一作品")));
    }
    @Test public void articleHeadingTakesPrecedenceOverChannelLogo(){
        String url="https://k.sina.com.cn/article_12345_abc123.html";
        String article="<h1 class=channel-logo>频道名称</h1><h1 class=main-title>"+TITLE+"</h1>"
                +"<div id=article><p>续保流程和详细规定。</p>"+"<p>这里为车主介绍续保时间、申请材料和车船税调整细则。</p>".repeat(8)+"</div>";
        assertNotNull(BaiduNews.parse(ITEM,url,article));
        assertNull(BaiduNews.parse(ITEM,url,article.replace(TITLE,"另一条报道")));
    }
    @Test public void baijiahaoOnlyUsesArticleRegionAndNeverTheSearchControls(){
        String url="https://baijiahao.baidu.com/s?id=1880827045919051248";
        String html="<title>"+TOPIC+"</title><div id=ssr-content><p>百度首页</p><p>搜索</p><img src='https://example.com/search.png'>"
                +"<div data-testid=article>"+"<p>这是实际的文字报道，讲解续保政策和适用时间以及车主需要准备的材料。</p>".repeat(7)
                +"</div><p>相关推荐</p></div>";
        Document doc=BaiduNews.parse(ITEM,url,html);
        assertNotNull(doc);
        String rendered=ReaderHtml.render(doc,Source.BAIDU,14);
        assertFalse(rendered.contains("百度首页"));assertFalse(rendered.contains("search.png"));
        assertTrue(rendered.contains("实际的文字报道"));
        assertNull(BaiduNews.parse(ITEM,url,html.replace("data-testid=article","data-testid=menu")));
    }
    @Test public void rejectsOnlyExplicitInteractiveCardsWithoutReports()throws Exception{
        String data="<!--s-data:{\"data\":{\"cards\":[{\"component\":\"rankList\",\"content\":[{\"word\":\"直播现场\",\"labelTagName\":\"直播中\",\"desc\":\"\"}]}]}}-->";
        String row="<a data-rank-body href='https://www.baidu.com/s?wd=1'><i data-rank-badge data-rank=1></i><span data-rank-title-text>直播现场</span></a>";
        String dom=row+row.replace("直播现场","普通新闻").replace("wd=1","wd=2");
        assertEquals(2,AdditionalSources.list(Source.BAIDU,dom).size());
        List<Item> news=AdditionalSources.list(Source.BAIDU,data+dom);
        assertEquals(1,news.size());assertEquals("普通新闻",news.get(0).title);
        String celebration=data.replace("直播中","庆祝");
        assertEquals(1,AdditionalSources.list(Source.BAIDU,celebration+dom).size());
        assertEquals(2,AdditionalSources.list(Source.BAIDU,celebration.replace("\"desc\":\"\"","\"desc\":\"现场报道\"")+dom).size());
        assertEquals(2,AdditionalSources.list(Source.BAIDU,data.replace("直播中","热点")+dom).size());
    }
    @Test public void xinhuaAcceptsOnlyFullGalleriesFromTheSameArticle(){
        String date="20260305",id="a".repeat(32);
        String url=BaiduNews.XINHUA+"politics/"+date+"/"+id+"/c.html";
        Item topic=new Item(Source.BAIDU,"大会发言金句来了",ITEM.url,"");
        assertEquals(url,BaiduNews.published(topic,BaiduNews.headlines(BaiduNews.XINHUA,"<a href='"+url+"'>大会发言金句</a>")));
        String start="<h1><span class=title>金句来了！代表大会发言回顾</span></h1><div id=detail data='datasource:"+date+id+"'><span id=detailContent>";
        String html=start;
        for(int i=0;i<3;i++)html+="<p><img src='"+date+id+"_"+date+"b".repeat(31)+i+".jpeg'></p>";
        Document story=BaiduNews.parse(topic,url,html);
        assertNotNull(story);
        assertEquals(3,story.blocks.stream().filter(b->b.type.equals("image")).count());
        assertNull(BaiduNews.parse(topic,url,html.replace("datasource:","other:")));
        assertNull(BaiduNews.parse(topic,url,html.replace("2.jpeg","1.jpeg")));
        assertNull(BaiduNews.parse(topic,url,html.replace("大会发言","大会闭幕")));
    }
    @Test public void quotedStoryRequiresAnActualVerbatimPassage(){
        String url=BaiduNews.SINA+"c/2026-12-31/doc-abcdef1234.shtml";
        String title="某地气象部门发布冬季出行指南";
        String quote="气温骤降时，请注意道路结冰，提前规划路线，减速慢行，保持足够的安全距离。";
        Item topic=new Item(Source.BAIDU,"减速慢行保持足够的安全距离",ITEM.url,"",false,title+quote,null);
        String story="<h1 class=main-title>"+title+"</h1><div id=article class=article><p>"+quote+"</p><p>"+"详细的地区天气预报和出行建议。".repeat(15)+"</p></div>";
        assertNotNull(BaiduNews.parse(topic,url,story));
        assertNull(BaiduNews.parse(topic,url,story.replace(quote,"另一个城市的新闻")));
    }
    @Test public void publisherIndexAndArticleMustBothMatch(){
        String url=BaiduNews.CCTV+"2026/12/22/ARTIabc123.shtml";
        String index="<a href='"+url+"'>"+TITLE+"</a><a href='https://news.cctv.com.example.org/page'>"+TOPIC+"</a>";
        Map<String,String> links=BaiduNews.headlines(BaiduNews.CCTV,index);
        assertEquals(1,links.size());assertEquals(url,BaiduNews.published(ITEM,links));
        StringBuilder story=new StringBuilder("<p>图文解读这次调整的具体内容和详细变化。</p>".repeat(4));
        for(int i=0;i<8;i++)story.append("<p><img src='//p1.img.cctvpic.com/photoworkspace/contentimg/2026/12/22/").append(i).append(".jpg'></p>");
        String html="<h1>"+TITLE+"</h1><script>var contentdate = '"+story.toString().replace("'","\"")+"';</script><div id=content_area></div>";
        Document doc=BaiduNews.parse(ITEM,url,html);
        assertNotNull(doc);assertEquals(8,doc.blocks.stream().filter(b->b.type.equals("image")).count());
        assertNull(BaiduNews.parse(ITEM,url,html.replace(TITLE,"另一个事件")));
        assertNull(BaiduNews.parse(ITEM,url,html.replace("var contentdate","other_data")));
        assertNull(BaiduNews.parse(ITEM,url,html.replace("cctvpic.com","example.org")));
    }
    @Test public void splitStoryRequiresThePublishersOwnCompleteArticle(){
        String base=BaiduNews.CHINA+"socialgd/10001/20261226/101";
        String first=base+".html",full=base+"_all.html";
        assertEquals(first,BaiduNews.published(ITEM,BaiduNews.headlines(BaiduNews.ROLLING,"<a href='"+first+"'>"+TITLE+"</a>")));
        String article="<h1>站点名称</h1><h1 id=chan_newsTitle>"+TITLE+"</h1><div id=chan_newsDetail>"
                +"<p>这是一篇测试报道，列出此次政策变化、适用范围和执行时间，以及其他细节。</p>".repeat(6)+"</div>";
        String paged=article+"<div id=chan_multipageNumN><a href='101_all.html#page_2'>全文</a></div>";
        assertEquals(full,BaiduNews.completeUrl(first,Jsoup.parse(paged,first)));
        assertEquals("",BaiduNews.completeUrl(first,Jsoup.parse(paged.replace("101_all","102_all"),first)));
        assertNull(BaiduNews.parse(ITEM,first,paged));
        assertNotNull(BaiduNews.parse(ITEM,full,article));
    }
    @Test public void resolvesOnlyMatchingPublisherAddresses(){
        assertEquals(List.of(STORY),BaiduNews.candidates(ITEM,search(TITLE,STORY)));
        assertTrue(BaiduNews.candidates(ITEM,search("其他保单",STORY)).isEmpty());
        assertTrue(BaiduNews.candidates(ITEM,search(TITLE,STORY).replace("百度资讯搜索_"+TOPIC,"百度资讯搜索_另一条").trim()).isEmpty());
        assertTrue(BaiduNews.candidates(ITEM,search(TITLE,STORY).replace("href='"+STORY,"href='"+STORY+"0")).isEmpty());
        for(String url:List.of("https://127.0.0.1/article/123.html","https://www.yoojia.com.example.org/article/123.html",
                "https://www.yoojia.com/redirect", "https://www.yoojia.com:123/article/123.html"))
            assertTrue(BaiduNews.candidates(ITEM,search(TITLE,url)).isEmpty());
        assertFalse(BaiduNews.matches("今天发布的通知是真的","今天发布的通知不是真的"));
        assertTrue(BaiduNews.matches(TOPIC,"车主注意，明年续保交强险，保单上可能多一笔钱"));
    }
    @Test public void reportRendersWithAttributionAndSurvivesCacheRoundTrip()throws Exception{
        String text="<p>这段测试文字说明续保政策和适用时间，文章正文分别介绍处理方式和实际情况。</p>".repeat(5)
                +"<p>这里是报道最后一段，不能只保留开头。</p>";
        Document d=BaiduNews.parse(ITEM,STORY,page(text));
        assertNotNull(d);ArticleVersion.capture(ITEM,d);d.cachedAt=100;
        Document restored=ReadingHistory.restore(new org.json.JSONObject().put("bodyAt",d.cachedAt).put("document",ReadingHistory.encode(d)));
        assertEquals(ITEM.url,restored.url);
        assertTrue(ArticleVersion.matches(ITEM,restored));
        assertTrue(ArticleReadHistory.displayed(ITEM,restored));
        assertTrue(ArticleVersion.readableCached(ITEM,restored,101,false));
        org.jsoup.nodes.Document html=Jsoup.parse(ReaderHtml.render(restored,ITEM.source,14));
        assertEquals(STORY,html.selectFirst(".part a[href]").attr("href"));
        assertTrue(html.text().contains("最后一段"));assertFalse(html.text().contains("推荐文章"));
        assertFalse(html.text().contains("页脚广告"));assertFalse(html.text().contains(ITEM.snippet));
        assertTrue(ArticleText.preview(TOPIC,restored).startsWith("这段测试文字"));
    }
    @Test public void rejectsPreviewChallengeAndWrongArticle(){
        String paragraphs="<p>这条正文是一个测试样本，必须核实文章标题。</p>".repeat(12);
        assertNull(BaiduNews.parse(ITEM,STORY,page("<p>只有导读</p>")));
        assertNull(BaiduNews.parse(ITEM,STORY,"<title>百度安全验证</title>"));
        assertNull(BaiduNews.parse(ITEM,STORY,page(paragraphs+"<p>登录后查看全文</p>")));
        assertNull(BaiduNews.parse(ITEM,STORY,page(paragraphs).replace(TITLE,"相似但并非同一事件")));
        assertNull(BaiduNews.parse(ITEM,STORY,page("<p>车船税将调整。</p>")));
    }
    @Test public void staleBoardAndSearchSummariesAreNotReadsEvenOffline()throws Exception{
        for(String id:List.of("search-intro","search-summary")){
            Document d=new Document();d.title=TOPIC;d.url=ITEM.url;d.cachedAt=100;
            Section s=new Section(id,"来源摘要",false);s.blocks.add(new Block("text",ITEM.snippet));
            d.sections.add(s);d.blocks.addAll(s.blocks);ArticleVersion.capture(ITEM,d);
            Document decoded=ReadingHistory.restore(new org.json.JSONObject().put("bodyAt",d.cachedAt).put("document",ReadingHistory.encode(d)));
            assertTrue(decoded.sourceUnavailable);
            assertFalse(ArticleReadHistory.displayed(ITEM,decoded));
            assertFalse(ArticleVersion.readableCached(ITEM,decoded,101,true));
            assertFalse(ArticleVersion.readableCached(ITEM,decoded,101,false));
        }
        Document missing=BaiduNews.missing(ITEM);
        assertFalse(missing.hasContent());assertFalse(ArticleReadHistory.displayed(ITEM,missing));
        assertTrue(missing.notice.contains("完整报道"));
    }
    @Test public void incompleteSourcesMustContinueLoading(){
        Document doc=new Document();doc.title="测试主题";doc.url="https://www.zhihu.com/question/123";
        Section prompt=new Section("q","问题补充",false);prompt.blocks.add(new Block("text","问题描述"));doc.sections.add(prompt);
        assertFalse(SourceSession.nativeDocumentReady(Source.ZHIHU,doc));
        assertFalse(ArticleReadHistory.readable(doc));
        assertTrue(ReaderHtml.render(doc,Source.ZHIHU,14).contains("尚未加载回答"));
        Section answer=new Section("answer","回答",true);answer.blocks.add(new Block("text","可以。"));doc.sections.add(answer);
        assertTrue(ArticleReadHistory.readable(doc));
        doc.sections.clear();Section lead=new Section("a","正文",false);lead.blocks.add(new Block("text","导读：开头部分"));doc.sections.add(lead);
        assertFalse(ArticleReadHistory.readable(doc));assertFalse(SourceSession.nativeDocumentReady(Source.INFOQ,doc));
        lead.blocks.add(new Block("text","第二段是新闻内容。"));assertTrue(ArticleReadHistory.readable(doc));
    }
    @Test public void accessAndDeadlineFailuresAreNeverBodies()throws Exception{
        for(Document doc:List.of(BaiduNews.verification(ITEM),BaiduNews.timeout(ITEM))){
            assertTrue(doc.sourceUnavailable);
            assertFalse(ArticleReadHistory.readable(doc));
            assertTrue(SourceSession.nativeDocumentReady(Source.BAIDU,doc));
        }
        try(RequestQueue queue=new RequestQueue()){
            RequestQueue.Ticket ticket=queue.register();
            ticket.limitNetwork(0);
            assertThrows(java.net.SocketTimeoutException.class,ticket::checkNetwork);
            ticket.check();
        }
    }
    @Test public void opensFirstWeiboPostBeyondCollapsedPreview(){
        Document doc=new Document();doc.url="https://s.weibo.com/weibo?q=test";
        for(String id:List.of("a","b")){
            Section section=new Section(id,"微博 · 测试",false);
            section.blocks.add(new Block("text","这段微博很长。".repeat(40)+"结尾"+id));doc.sections.add(section);
        }
        Set<String> expanded=new HashSet<>();ReaderHtml.expandPrimary(doc,expanded);
        String html=ReaderHtml.render(doc,Source.WEIBO,14,false,expanded,false);
        assertTrue(html.contains("结尾a"));assertFalse(html.contains("结尾b"));
    }
}
