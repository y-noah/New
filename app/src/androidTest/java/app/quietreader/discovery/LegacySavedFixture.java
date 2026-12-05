package app.quietreader.discovery;

import java.util.UUID;

/** Seeds only the historical ranking signal that remains meaningful after the old saved list is removed. */
public final class LegacySavedFixture {
    private LegacySavedFixture(){}

    public static boolean recordHistoricalInterest(FeedStore store, String eventId, HotCandidate candidate, long at){
        return store.feedback(UUID.randomUUID().toString(),"SAVED","sample","saved:"+candidate.id,
                at,at+14L*86_400_000,candidate.modelText(),candidate.source);
    }
}
