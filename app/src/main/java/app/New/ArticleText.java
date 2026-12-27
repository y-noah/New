package app.New;

import static app.New.Models.*;
import app.New.discovery.HotCandidate;

final class ArticleText {
    private ArticleText(){}

    private static boolean space(char c){
        return Character.isWhitespace(c)||Character.isSpaceChar(c)||Character.getType(c)==Character.FORMAT;
    }
    // A short reply can be meaningful. Only discard invisible text and the heading itself.
    static boolean distinct(String title,String text){
        if(text==null)return false;
        int at=0;
        for(int i=0;i<text.length();i++){
            char c=text.charAt(i);
            if(space(c))continue;
            while(at<title.length()&&space(title.charAt(at)))at++;
            if(at==title.length()||title.charAt(at++)!=c)return true;
        }
        while(at>0&&at<title.length()&&space(title.charAt(at)))at++;
        return at>0&&at<title.length();
    }

    // Keep real short reports. A question prompt or an explicitly labelled lead is not the article.
    static boolean incomplete(Document doc){
        if(doc.sections.isEmpty())return false;
        Section first=doc.sections.get(0);
        if(first.label.equals("微博")||first.label.startsWith("微博 · ")){
            for(Block block:first.blocks)if("text".equals(block.type)){
                String line=block.value.trim();
                if(line.endsWith("展开c")||line.endsWith("展开 c"))return true;
            }
        }
        if(first.label.startsWith("问题补充"))return AnswerStream.answers(doc)==0;
        if(doc.sections.size()!=1||!first.label.startsWith("正文")||first.answer)return false;
        String only=null;
        for(Block block:first.blocks){
            if(!"text".equals(block.type)||!distinct(doc.title,block.value))continue;
            if(only!=null)return false;
            only=block.value.trim();
        }
        return only!=null&&(only.matches("(?s)^(?:【(?:导读|摘要|内容提要)】|(?:导读|摘要|内容提要)[:：]).*")
                ||only.endsWith("展开阅读全文")||only.endsWith("打开App查看全文")||only.endsWith("登录后查看全文"));
    }

    // Keep discussion threads available in the source's own list even if the
    // original post is empty. Replies alone cannot qualify a home recommendation.
    static boolean hasOpeningPost(Item item,Document doc){
        if(item.source!=Source.HUPU&&item.source!=Source.V2EX)return true;
        for(Section part:ReaderHtml.sections(doc)){
            if(ReaderHtml.discussion(part))continue;
            for(Block block:part.blocks){
                if("image".equals(block.type)&&UrlPolicy.https(block.value))return true;
                if("text".equals(block.type)&&distinct(item.title,block.value)&&distinct(doc.title,block.value))return true;
            }
        }
        return false;
    }
    static String summary(String title,String text){
        String value=HotCandidate.clean(text,1600);
        return distinct(title,value)&&!title.contains(value)?value:"";
    }

    static String preview(String title,Document doc){
        int images=0;
        for(Section part:ReaderHtml.sections(doc)){
            if(ReaderHtml.discussion(part)&&!part.answer)continue;
            for(Block block:part.blocks){
                if("image".equals(block.type)&&UrlPolicy.https(block.value))images++;
                if(!"text".equals(block.type)||!distinct(doc.title,block.value))continue;
                if(BaiduNews.REPORT.equals(part.id)&&!block.inlineLinks.isEmpty())continue;
                String value=summary(title,block.value);
                if(!value.isEmpty())return value.codePointCount(0,value.length())>130?HotCandidate.clean(value,130)+"…":value;
            }
        }
        return images>0?"图片帖 · "+images+" 张图片":"";
    }
}
