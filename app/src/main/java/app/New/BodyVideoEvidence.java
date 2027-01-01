package app.New;

import static app.New.Models.*;

/** Only the whole topic's observed type, never an embedded clip or a video reply. */
final class BodyVideoEvidence {
    private static final int REPORT_LENGTH=60;
    // Apply the same test to a source card before extraction and to its saved
    // article. Count only the author's prose, excluding tags and player chrome.
    static int proseLength(String text){
        String prose=text.replaceAll("#[^#\\n]+#|https?://\\S+|展开全文|全文$|视频加载中","").trim();
        return prose.codePointCount(0,prose.length());
    }
    static boolean independent(int characters){return characters>=REPORT_LENGTH;}
    static boolean classify(Source source,Document doc){
        if(doc.loginRequired||doc.sourceUnavailable)return false;
        if(source==Source.WEIBO&&VideoPolicy.weiboTopic(doc.url))return false;
        if(doc.filteredVideo)return true;
        if(!doc.videoTopic)return false;
        // Posters, player controls, video captions and replies are not a main article.
        int characters=0;
        for(Section part:ReaderHtml.sections(doc)){
            if(ReaderHtml.discussion(part)&&!part.answer||part.label.startsWith("视频简介"))continue;
            for(Block b:part.blocks){
                if("image".equals(b.type)&&UrlPolicy.https(b.value)&&!b.value.equals(doc.videoPoster))return false;
                if("text".equals(b.type)&&ArticleText.distinct(doc.title,b.value)){
                    characters+=proseLength(b.value);
                    if(independent(characters))return false;
                }
            }
        }
        return true;
    }
    /** Absence of a video tag is not evidence. Require substantial primary prose;
     * replies, summaries, notices and later thread pages cannot reclassify a topic. */
    static boolean textTopic(Source source,Document doc){
        if(doc.loginRequired||doc.sourceUnavailable||classify(source,doc)||doc.videoTopic||doc.filteredVideo)return false;
        if(source==Source.WEIBO&&VideoPolicy.weiboTopic(doc.url))return false;
        if(source==Source.HUPU&&java.net.URI.create(doc.url).getPath().matches("/\\d+-\\d+\\.html"))return false;
        int letters=0;
        for(Section section:doc.sections){
            if(section.answer||!(section.label.equals("正文")||section.label.startsWith("正文 · ")||section.label.equals("主帖")||section.label.startsWith("主帖 · ")||section.label.equals("问题补充")))continue;
            for(Block block:section.blocks)if(block.type.equals("text")){
                for(int offset=0;offset<block.value.length();){int cp=block.value.codePointAt(offset);offset+=Character.charCount(cp);if(Character.isLetter(cp)&&++letters>=200)return true;}
            }
        }
        return false;
    }
}
