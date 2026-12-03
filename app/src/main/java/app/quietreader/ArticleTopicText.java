package app.quietreader;

import app.quietreader.discovery.TopicKeywords;
import static app.quietreader.Models.*;

/** Read only the verified primary prose; comments and link summaries are separate articles. */
final class ArticleTopicText {
    private ArticleTopicText(){}

    static String from(Document document){
        if(document==null||document.loginRequired||document.sourceUnavailable||document.filteredVideo)return "";
        StringBuilder text=new StringBuilder();
        for(Section section:ReaderHtml.sections(document)){
            if(ReaderHtml.discussion(section)||ReaderHtml.collectionEntry(section))continue;
            for(Block block:section.blocks){
                if(!"text".equals(block.type)||block.value.trim().isEmpty())continue;
                if(text.length()!=0)text.append('\n');
                int length=Math.min(block.value.length(),TopicKeywords.BODY_LIMIT-text.length());
                text.append(block.value,0,length);
                if(text.length()>=TopicKeywords.BODY_LIMIT)return text.toString();
            }
        }
        // A question can carry only its title. Use one primary answer if there is
        // no question prose, never mix a whole thread's unrelated replies.
        if(text.length()==0)for(Section section:ReaderHtml.sections(document)){
            if(!section.answer)continue;
            for(Block block:section.blocks){
                if(!"text".equals(block.type)||block.value.trim().isEmpty())continue;
                if(text.length()!=0)text.append('\n');
                int length=Math.min(block.value.length(),TopicKeywords.BODY_LIMIT-text.length());
                text.append(block.value,0,length);
                if(text.length()>=TopicKeywords.BODY_LIMIT)return text.toString();
            }
            if(text.length()!=0)break;
        }
        return text.toString();
    }
}
