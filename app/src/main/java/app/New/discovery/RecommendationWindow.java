package app.New.discovery;

import java.util.*;

/** Size limit and delivery filtering for a hot-list window. */
public final class RecommendationWindow {
    public static final int POOL_SIZE=300;
    public static final int MIN_PAGES=1, DEFAULT_PAGES=8, MAX_PAGES=20;
    public static final int SIZE=DEFAULT_PAGES*FeedBatch.SIZE;

    public static int sizeForPages(int pages){
        if(pages<MIN_PAGES||pages>MAX_PAGES)throw new IllegalArgumentException("Invalid recommendation page count");
        return pages*FeedBatch.SIZE;
    }
    private RecommendationWindow(){}
    public static List<FeedStore.Row> undelivered(List<FeedStore.Row> rows,Set<String> delivered){
        List<FeedStore.Row> result=new ArrayList<>();
        for(FeedStore.Row row:rows){boolean shown=false;for(HotCandidate member:row.entries)if(delivered.contains(member.id)){shown=true;break;}if(!shown)result.add(row);}
        return result;
    }
}
