package app.quietreader;

/** Non-accumulating lease. Only user actions or the authorized foreground refresh cycle renew it. */
final class ActionPrefetchBudget {
    static final long WINDOW_MS=20_000;
    private long deadline;
    void action(long now){deadline=Math.max(deadline,now+WINDOW_MS);}
    /** A bounded warmup for the recommendation window, leaving time for local ranking. */
    void reserve(long now,int count){deadline=now+Math.min(270_000L,Math.max(WINDOW_MS,Math.min(app.quietreader.discovery.FeedReserve.CAPACITY,Math.max(0,count))*5_000L));}
    long remaining(long now){return Math.max(0,deadline-now);}
    boolean active(long now){return remaining(now)>0;}
    void clear(){deadline=0;}
}
