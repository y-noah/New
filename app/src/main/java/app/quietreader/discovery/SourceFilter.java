package app.quietreader.discovery;

import app.quietreader.Models.Source;
import java.util.*;

/** A view of a frozen order. Filtering never changes scores or feedback. */
public final class SourceFilter {
    private SourceFilter(){}
    public static String source(String value){try{String name=value.split("\\|",-1)[0];return HotSourceCatalog.eligible(Source.valueOf(name))?name:"all";}catch(Exception ignored){return "all";}}
    public static List<FeedStore.Row> apply(List<FeedStore.Row> rows,String filter){
        filter=source(filter);if("all".equals(filter))return new ArrayList<>(rows);
        Source source=Source.valueOf(filter);List<FeedStore.Row> selected=new ArrayList<>();
        for(FeedStore.Row row:rows){
            HotCandidate match=null;
            for(HotCandidate entry:row.entries)if(entry.id.equals(row.candidate.id)&&entry.textHash.equals(row.candidate.textHash)&&entry.source==source){match=entry;break;}
            // Filtering must retain the chosen reader entry when it qualifies,
            // including after SQLite has deserialized main/entries separately.
            if(match==null)for(HotCandidate entry:row.entries)if(entry.source==source){match=entry;break;}
            if(match!=null)selected.add(new FeedStore.Row(row.eventId,match,row.reason,row.entries,row.interestBand,row.refreshBasePosition));
        }
        return selected;
    }
}
