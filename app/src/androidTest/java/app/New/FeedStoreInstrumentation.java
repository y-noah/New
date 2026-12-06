package app.New;

import android.app.*;
import android.os.Bundle;
import app.New.discovery.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Real SQLite transactions, using an isolated temporary database, no source requests. */
public final class FeedStoreInstrumentation extends Instrumentation {
    private int checks,failures;
    private boolean liveSources;
    private boolean liveBrowser;
    private boolean discoveryUi;
    private String restartPhase,restartId,liveSource,liveTarget;
    private int cacheRounds=100;
    private final StringBuilder report=new StringBuilder();
    private void check(boolean good,String label){checks++;if(!good)failures++;report.append(good?"PASS ":"FAIL ").append(label).append('\n');}
    @Override public void onCreate(Bundle args){super.onCreate(args);if(args!=null){restartPhase=args.getString("mode");restartId=args.getString("probeId");liveSource=args.getString("source");liveTarget=args.getString("target","");String count=args.getString("rounds");if(count!=null)try{cacheRounds=Math.max(1,Math.min(100,Integer.parseInt(count)));}catch(NumberFormatException ignored){}}liveSources=args!=null&&"live-sources".equals(args.getString("mode"));liveBrowser=args!=null&&"live-browser".equals(args.getString("mode"));discoveryUi=args!=null&&"discovery-ui".equals(args.getString("mode"));start();}
    private static HotCandidate fixture(Models.Source source,int id,long now){return new HotCandidate(source,"https://example.org/topic/"+id,"合成中文话题"+id,"验证事务与缓存的合成内容","热度不参与跨平台相加",false,id+1,null,now);}
    @Override public void onStart(){
        String database="test-discovery-"+UUID.randomUUID()+".db";
        if("source-hot".equals(restartPhase)){new SourceHotListProbe(this).run();return;}
        if("batch-cache".equals(restartPhase)){new BatchCacheRetentionProbe(this).run();return;}
        if("refresh-tap".equals(restartPhase)||"refresh-pull".equals(restartPhase)){
            new RefreshPresentationProbe(this,"refresh-pull".equals(restartPhase),false,false).run();return;
        }
        if("read-storage-reliability".equals(restartPhase)){new ReadStorageReliabilityProbe(this).run();return;}
        if("dynamic-reliability".equals(restartPhase)){new DynamicReliabilityProbe(this).run();return;}
        if("read-reliability-scope".equals(restartPhase)){new ReadReliabilityProbe(this).run(false,1,9);return;}
        if("read-reliability-baseline".equals(restartPhase)||"read-reliability".equals(restartPhase)){boolean baseline="read-reliability-baseline".equals(restartPhase);new ReadReliabilityProbe(this).run(baseline,baseline?3:200);return;}
        if("source-balance".equals(restartPhase)){new SourceBalanceStoreProbe(this).run();return;}
        if("presentation-store".equals(restartPhase)){new PresentationStoreProbe(this).run();return;}
        if("presentation-stability".equals(restartPhase)){new PresentationStabilityProbe(this).run();return;}
        if("home-exit".equals(restartPhase)){new HomeExitProbe(this).run();return;}
        if("zhihu-slow-expansion".equals(restartPhase)){new ZhihuExpansionProbe(this).run();return;}
        if("dynamic-deadline".equals(restartPhase)||"dynamic-deadline-baseline".equals(restartPhase)){new DynamicDeadlineProbe(this).run("dynamic-deadline-baseline".equals(restartPhase));return;}
        if("login-extraction-worker".equals(restartPhase)){new LoginExtractionWorkerProbe(this).run();return;}
        if("promoted-reader-budget".equals(restartPhase)){new PromotedReaderBudgetProbe(this).run();return;}
        if("repository-transport".equals(restartPhase)){new RepositoryTransportProbe(this).run();return;}
        if("refresh-animation".equals(restartPhase)){new RefreshPresentationProbe(this,false,true).run();return;}
        if("home-fixed-batch".equals(restartPhase)){new RefreshPresentationProbe(this,false,false,true).run();return;}
        if("work-failure-scope".equals(restartPhase)){new WorkFailureScopeProbe(this).run();return;}
        if("article-followup".equals(restartPhase)){new ArticleFollowupProbe(this).run();return;}
        if("refresh-pull-pending".equals(restartPhase)||"refresh-exposure-boundary".equals(restartPhase)){new RefreshPresentationProbe(this,"refresh-pull-pending".equals(restartPhase)).run();return;}
        if("article-progress-scope".equals(restartPhase)){new ArticleProgressScopeProbe(this).run();return;}
        if("reader-image-font".equals(restartPhase)||"reader-image-font-background".equals(restartPhase)){new ReaderImageFontContinuationProbe(this,"reader-image-font-background".equals(restartPhase)).run();return;}
        if("article-progress-history".equals(restartPhase)){new ArticleProgressHistoryProbe(this).run();return;}
        if("article-progress".equals(restartPhase)){new ArticleProgressProbe(this).run();return;}
        if("tieba-child-times".equals(restartPhase)){new TiebaReplyTimesProbe(this).run();return;}
        if("discussion-reply-evidence".equals(restartPhase)){new DiscussionReplyEvidenceProbe(this).run();return;}
        if("hupu-discussion-progress".equals(restartPhase)){new DiscussionProgressProbe(this,Models.Source.HUPU).run();return;}
        if("tieba-discussion-progress".equals(restartPhase)){new DiscussionProgressProbe(this,Models.Source.TIEBA).run();return;}
        if("discussion-progress".equals(restartPhase)){new DiscussionProgressProbe(this).run();return;}
        if("recommendation-refresh-discussion".equals(restartPhase)){new RecommendationRefreshProbe(this,true).run();return;}
        if("recommendation-refresh".equals(restartPhase)){new RecommendationRefreshProbe(this).run();return;}
        if("refresh-snapshot".equals(restartPhase)){new RefreshSnapshotProbe(this).run();return;}
        if("exposure-viewport".equals(restartPhase)){new ExposureViewportProbe(this).run();return;}
        if("exposure-history".equals(restartPhase)){new ExposureHistoryProbe(this).run();return;}
        if("update-dot-top".equals(restartPhase)){new UpdateDotTopProbe(this).run();return;}
        if("reader-early-continuation".equals(restartPhase)||"reader-early-passive".equals(restartPhase)||"reader-early-background".equals(restartPhase)){new ReaderEarlyContinuationProbe(this,"reader-early-passive".equals(restartPhase)?"passive":"reader-early-background".equals(restartPhase)?"background":"forward").run();return;}
        if("explicit-feed-cache-action".equals(restartPhase)){new ExplicitFeedCacheActionProbe(this).run();return;}
        if("default-cache-pressure".equals(restartPhase)){new DefaultCachePressureProbe(this).run();return;}
        if("queued-article-identity".equals(restartPhase)){new QueuedArticleIdentityProbe(this).run();return;}
        if("cached-render-timing".equals(restartPhase)){new CachedRenderTimingProbe(this).run();return;}
        if("baidu-cache-recovery".equals(restartPhase)){new BaiduCacheRecoveryProbe(this).run();return;}
        if("live-cache-strict".equals(restartPhase)){new LiveCacheOpenRoundsProbe(this,cacheRounds,120_000,true).run();return;}
        if("live-cache-open-rounds-home-minute".equals(restartPhase)){new LiveCacheOpenRoundsProbe(this,0,60000).run();return;}if("live-cache-open-rounds-dwell".equals(restartPhase)){new LiveCacheOpenRoundsProbe(this,5000).run();return;}if("live-cache-open-rounds".equals(restartPhase)){new LiveCacheOpenRoundsProbe(this).run();return;}if("live-batch-cache".equals(restartPhase)){new LiveBatchCacheProbe(this).run();return;}
        if("live-prefetch-natural-expiry".equals(restartPhase)){new LivePrefetchSessionProbe(this,true,true,true).run();return;}
        if("reader-cache-choice".equals(restartPhase)){new ReaderCacheChoiceProbe(this).run();return;}
        if("live-bbc-chart".equals(restartPhase)){new LivePrefetchProbe(this,"BBC","https://www.bbc.com/zhongwen/articles/c680zjdvk7kgo/simp").run();return;}
        if("bbc-cache-diagnosis".equals(restartPhase)){new BbcCacheDiagnosisProbe(this).run();return;}
        if("live-prefetch-multisource".equals(restartPhase)){new LivePrefetchSessionProbe(this,true,true).run();return;}
        if("image-cache-limit".equals(restartPhase)){new ImageCacheLimitProbe(this).run();return;}
        if("settings-insets".equals(restartPhase)){new SettingsInsetsProbe(this).run();return;}
        if("reader-source-accessibility".equals(restartPhase)){new ReaderSourceAccessibilityProbe(this).run();return;}
        if("feed-startup".equals(restartPhase)){new FeedStartupProbe(this).run();return;}
        if("feed-startup-no-stacks".equals(restartPhase)){new FeedStartupProbe(this,false).run();return;}
        if("recommendation-pages".equals(restartPhase)){new RecommendationPagesProbe(this).run();return;}
        if("refresh-full-page".equals(restartPhase)){new RefreshFullPageProbe(this).run();return;}
        if("multiplatform-pages".equals(restartPhase)){new MultiplatformPageProbe(this).run();return;}
        if("store-migrate-v17".equals(restartPhase)){new CurrentStoreMigrationProbe(this).run();return;}
        if("reader-native-cancel".equals(restartPhase)||"reader-native-explicit".equals(restartPhase)){new ReaderNativeFrameProbe(this,"reader-native-cancel".equals(restartPhase)).run();return;}
        if("reserve-feed-cold-lifecycle".equals(restartPhase)){new ReserveFeedProbe(this,false,true).run();return;}
        if("reserve-feed-failure".equals(restartPhase)){new ReserveFeedProbe(this,true).run();return;}
        if("reserve-feed".equals(restartPhase)){new ReserveFeedProbe(this).run();return;}
        if("feed-navigation".equals(restartPhase)){new FeedNavigationProbe(this).run();return;}
        if("legacy-navigation-removal".equals(restartPhase)){new LegacyNavigationRemovalProbe(this).run();return;}
        if("minimal-reader-dark".equals(restartPhase)||"minimal-reader-light".equals(restartPhase)){new ReaderActionsProbe(this,"minimal-reader-dark".equals(restartPhase)).run();return;}
        if("cached-reader-latency-cold".equals(restartPhase)||"cached-reader-latency-warm".equals(restartPhase)){new CachedReaderLatencyProbe(this,"cached-reader-latency-warm".equals(restartPhase)).run();return;}
        if("discovery-supply".equals(restartPhase)){new DiscoverySupplyProbe(this).run();return;}
        if("discovery-prefetch-supply".equals(restartPhase)){new DiscoveryPrefetchSupplyProbe(this).run();return;}
        if("discovery-prefetch-supply-warm".equals(restartPhase)){new DiscoveryPrefetchSupplyProbe(this,true).run();return;}
        if("live-discovery-supply".equals(restartPhase)){new LiveDiscoverySupplyProbe(this).run();return;}
        if("pending-acceptance-race".equals(restartPhase)){new PendingAcceptanceRaceProbe(this).run();return;}
        if("live-prefetch-session".equals(restartPhase)){new LivePrefetchSessionProbe(this).run();return;}
        if("live-prefetch-session-warm".equals(restartPhase)){new LivePrefetchSessionProbe(this,true).run();return;}
        if("prefetch-disk-reuse".equals(restartPhase)){new PrefetchDiskReuseProbe(this).run();return;}
        if("prefetch-account-cooldown".equals(restartPhase)){new PrefetchAccountCooldownProbe(this).run();return;}
        if("reader-startup-cancel".equals(restartPhase)){new ReaderStartupFailureProbe(this,true).run();return;}
        if("reader-startup-failure".equals(restartPhase)){new ReaderStartupFailureProbe(this).run();return;}
        if("reader-startup".equals(restartPhase)){new ReaderStartupProbe(this).run();return;}
        if("image-prefetch".equals(restartPhase)){new ImagePrefetchProbe(this).run();return;}
        if("image-prefetch-policy".equals(restartPhase)){new ImagePrefetchProbe(this,true).run();return;}
        if("live-image-prefetch".equals(restartPhase)){new LiveImagePrefetchProbe(this,liveSource).run();return;}
        if("reader-rotation".equals(restartPhase)){new ReaderRotationProbe(this).run();return;}
        if("reader-rotation-loading".equals(restartPhase)){new ReaderRotationProbe(this,true).run();return;}
        if("pending-article-rotation".equals(restartPhase)){new PendingArticleRotationProbe(this).run();return;}
        if("promoted-native-rotation".equals(restartPhase)){new PendingArticleRotationProbe(this,true).run();return;}
        if("dynamic-rotation".equals(restartPhase)){new DynamicRotationProbe(this).run();return;}
        if("image-preview-layout".equals(restartPhase)){new ImagePreviewLayoutProbe(this).run();return;}
        if("reader-image-failure".equals(restartPhase)){new ReaderImageFailureProbe(this).run();return;}
        if("reader-image-flow".equals(restartPhase)){new ReaderImageFlowProbe(this).run();return;}
        if("zhihu-captured-images".equals(restartPhase)){new ReaderImageFlowProbe(this).capturedZhihuAnswer();return;}
        if("reader-image-ownership".equals(restartPhase)){new ReaderImageOwnershipProbe(this).run();return;}
        if("shared-image-sockets".equals(restartPhase)){new SharedImageSocketProbe(this).run();return;}
        if("history-position-prepare".equals(restartPhase)||"history-position-restore".equals(restartPhase)){new ReaderHistoryProcessProbe(this,restartPhase.endsWith("prepare"),restartId,liveTarget).run();return;}
        if("reader-image-session".equals(restartPhase)){new ReaderImageSessionProbe(this).run();return;}
        if("image-offline-prepare".equals(restartPhase)||"image-offline-restore".equals(restartPhase)){new ImageOfflineProbe(this,restartPhase.endsWith("prepare")?"prepare":"restore",restartId).run();return;}
        if("image-cache-clear".equals(restartPhase)){new ImageCacheClearProbe(this).run();return;}
        if("board-commit".equals(restartPhase)){new BoardCommitProbe(this).run();return;}
        if("board-commit-hydration".equals(restartPhase)){new BoardCommitProbe(this,true).run();return;}
        if("answer-api-budget".equals(restartPhase)){new AnswerApiBudgetProbe(this).run();return;}
        if("discussion-flow".equals(restartPhase)){new DiscussionFlowProbe(this).run();return;}
        if("reader-link-navigation".equals(restartPhase)){new ReaderLinkNavigationProbe(this).run();return;}
        if("webview-accessibility-control".equals(restartPhase)){new ReaderTypographyProbe(this,false,true,"screenreader".equals(liveTarget)).run(true);return;}
        if("reader-layout-dark".equals(restartPhase)||"reader-layout-light".equals(restartPhase)){new ReaderTypographyProbe(this,"reader-layout-dark".equals(restartPhase),("normal".equals(liveTarget)||"screenreader-normal".equals(liveTarget)),liveTarget!=null&&liveTarget.startsWith("screenreader-")).run();return;}
        if("v2ex-fallback".equals(restartPhase)){new V2exFallbackProbe(this).run();return;}
        if("reader-prefetch".equals(restartPhase)){new ReaderPrefetchProbe(this).run();return;}
        if("directional-prefetch".equals(restartPhase)){new DirectionalPrefetchProbe(this).run();return;}
        if("socket-cancellation".equals(restartPhase)){new SocketCancellationProbe(this).run();return;}
        if("webview-socket-cancellation".equals(restartPhase)){new WebViewSocketCancellationProbe(this).run();return;}
        if("answer-stream-background".equals(restartPhase)){new AnswerStreamBackgroundProbe(this).run();return;}
        if("prefetch-lifecycle".equals(restartPhase)){new PrefetchLifecycleProbe(this).run();return;}
        if("live-prefetch".equals(restartPhase)){new LivePrefetchProbe(this,liveSource).run();return;}
        if("slow-image-reading".equals(restartPhase)){new SlowImageReadingProbe(this).run();return;}
        if("slow-image-only".equals(restartPhase)){new SlowImageReadingProbe(this,true).run();return;}
        if("tieba-emoji-light".equals(restartPhase)||"tieba-emoji-dark".equals(restartPhase)||"tieba-emoji-live".equals(restartPhase)){new TiebaEmojiProbe(this,"tieba-emoji-dark".equals(restartPhase),"tieba-emoji-live".equals(restartPhase)).run();return;}
        if("login-back-flow".equals(restartPhase)){new LoginBackFlowProbe(this).run();return;}
        if("login-read-flow".equals(restartPhase)){new LoginReadFlowProbe(this).run();return;}
        if("hupu-native-routing".equals(restartPhase)){new HupuNativeRoutingProbe(this).run();return;}
        if("tieba-topic-flow".equals(restartPhase)){new TiebaTopicFlowProbe(this).run();return;}
        if("tieba-virtual-replies".equals(restartPhase)){new TiebaRepliesProbe(this).run();return;}
        if("tieba-child-progress".equals(restartPhase)){new TiebaNestedProgressProbe(this).run();return;}
        if("tieba-rehydrate".equals(restartPhase)){new TiebaRepliesProbe(this,true).run();return;}
        if("tieba-rehydrate-slow".equals(restartPhase)){new TiebaRepliesProbe(this,true,true).run();return;}
        if("tieba-selection-ui".equals(restartPhase)){new TiebaSelectionUiProbe(this).run();return;}
        if("tieba-process-prepare".equals(restartPhase)||"tieba-process-cleanup".equals(restartPhase)){new TiebaSelectionUiProbe(this,restartPhase.endsWith("prepare")?"prepare":"cleanup",restartId).run();return;}
        if("tieba-live-replies".equals(restartPhase)){new TiebaLiveRepliesProbe(this).run();return;}
        if("tieba-virtual-ui".equals(restartPhase)||"tieba-virtual-ui-dark".equals(restartPhase)){new TiebaVirtualUiProbe(this,"tieba-virtual-ui-dark".equals(restartPhase)).run();return;}
        if("video-evidence-flow".equals(restartPhase)){new VideoEvidenceFlowProbe(this).run();return;}
        if("legacy-video-revalidation".equals(restartPhase)){new LegacyVideoRevalidationProbe(this).run();return;}
        if("article-version-flow".equals(restartPhase)){new ArticleVersionFlowProbe(this).run();return;}
        if("video-evidence-store".equals(restartPhase)){try{VideoEvidenceStoreProbe.run(this,this::check);}catch(Exception error){failures++;report.append("ERROR ").append(error).append('\n');}report.append("checks=").append(checks).append(" failures=").append(failures).append('\n');Bundle result=new Bundle();result.putString("stream",report.toString());finish(failures==0?Activity.RESULT_OK:Activity.RESULT_CANCELED,result);return;}
        if("storage-churn".equals(restartPhase)||"storage-churn-physical".equals(restartPhase)){try{StorageChurnProbe.run(this,this::check,"storage-churn-physical".equals(restartPhase));}catch(Exception error){failures++;report.append("ERROR ").append(error).append('\n');}report.append("checks=").append(checks).append(" failures=").append(failures).append('\n');Bundle result=new Bundle();result.putString("stream",report.toString());finish(failures==0?Activity.RESULT_OK:Activity.RESULT_CANCELED,result);return;}
        if("article-disk".equals(restartPhase)){try{ArticleDiskCacheProbe.run(this,this::check);}catch(Exception error){failures++;report.append("ERROR ").append(error).append('\n');}report.append("checks=").append(checks).append(" failures=").append(failures).append('\n');Bundle result=new Bundle();result.putString("stream",report.toString());finish(failures==0?Activity.RESULT_OK:Activity.RESULT_CANCELED,result);return;}
        if("cookie-rotation".equals(restartPhase)){new CookieRotationProbe(this).run();return;}
        if("structured-reader-flow".equals(restartPhase)){new StructuredReaderFlowProbe(this).run();return;}
        if("explicit-video-reading".equals(restartPhase)){new ExplicitVideoFlowProbe(this).run();return;}
        if("multiple-video-reading".equals(restartPhase)){new ExplicitVideoFlowProbe(this,true).run();return;}
        if("body-language-flow".equals(restartPhase)){new BodyLanguageFlowProbe(this).run();return;}
        if("live-text-refresh".equals(restartPhase)){new LiveTextRefreshProbe(this).run();return;}
        if("live-text-sources".equals(restartPhase)){new HotSourceLiveProbe(this,true,null,true).run();return;}
        if("batch-cache-retention".equals(restartPhase)){new BatchCacheRetentionProbe(this).run();return;}
        if("batch-full-prefetch".equals(restartPhase)){new BatchFullPrefetchProbe(this).run();return;}
        if("live-production-sources".equals(restartPhase)){new HotSourceLiveProbe(this,true).run();return;}
        if("live-production-source".equals(restartPhase)){new HotSourceLiveProbe(this,true,Models.Source.valueOf(liveSource)).run();return;}
        if("inline-video".equals(restartPhase)){new InlineVideoProbe(this).run();return;}
        if("inline-video-no-capture".equals(restartPhase)){new InlineVideoProbe(this,false).run();return;}
        if("dynamic-handoff".equals(restartPhase)){new DynamicHandoffProbe(this).run();return;}
        if("promoted-rotation".equals(restartPhase)){new DynamicHandoffProbe(this,true).run();return;}
        if("promoted-background".equals(restartPhase)){new DynamicHandoffProbe(this,true,true).run();return;}
        if("layout-dark".equals(restartPhase)||"layout-light".equals(restartPhase)){new DiscoveryLayoutProbe(this,"layout-dark".equals(restartPhase)).run();return;}
        if("live-articles".equals(restartPhase)){new ArticleLiveProbe(this,liveSource).run();return;}
        if("live-articles-browser".equals(restartPhase)){new ArticleLiveProbe(this,liveSource).browserOnly().run();return;}
        if("live-articles-native".equals(restartPhase)){new ArticleLiveProbe(this,liveSource).nativeFirst().run();return;}
        if("live-articles-ui".equals(restartPhase)){new ArticleLiveProbe(this,liveSource,true).run();return;}
        if("live-video-ui".equals(restartPhase)){new ArticleLiveProbe(this,liveSource,true,true).run();return;}
        if("live-note-target".equals(restartPhase)){new ArticleLiveProbe(this,liveSource,false,false,liveTarget).run();return;}
        if("tieba-live-times".equals(restartPhase)){new ArticleLiveProbe(this,"TIEBA",false,false,liveTarget).browserOnly().withReplyTimes().run();return;}
        if("live-note-target-ui".equals(restartPhase)){new ArticleLiveProbe(this,liveSource,true,false,liveTarget).run();return;}
        if("cache-restart-write".equals(restartPhase)||"cache-restart-read".equals(restartPhase)){ArticleRestartProbe.run(this,restartPhase,restartId);return;}
        if(liveSources){new HotSourceLiveProbe(this).run();return;}
        if(liveBrowser){new HotSourceBrowserProbe(this,liveSource,liveTarget).run();return;}
        if(discoveryUi){new DiscoveryUiProbe(this).run();return;}
        Map<String,?> sessionBefore=getTargetContext().getSharedPreferences("source-session",0).getAll();
        long snapshot=-1;HotCandidate first=fixture(Models.Source.ZHIHU,1,100);
        try{
            try(FeedStore store=new FeedStore(getTargetContext(),database)){
                long old=store.beginRefresh(Models.Source.ZHIHU),fresh=store.beginRefresh(Models.Source.ZHIHU);
                check(!store.upsertSnapshot(Models.Source.ZHIHU,old,Arrays.asList(first),100),"stale source request cannot commit");
                check(store.upsertSnapshot(Models.Source.ZHIHU,fresh,Arrays.asList(first,first),100),"current source request commits");
                check(store.candidates(100,0).size()==1,"repeated source identity is idempotent");
                long sources=store.version("sources");
                check(!store.upsertSnapshot(Models.Source.ZHIHU,fresh,Arrays.asList(first),200)&&store.version("sources")==sources,"repeated successful revision cannot fake freshness");
                long failed=store.beginRefresh(Models.Source.ZHIHU);
                check(store.failRefresh(Models.Source.ZHIHU,failed,"OFFLINE","NETWORK"),"failure updates its own request");
                check(store.sourceState(Models.Source.ZHIHU).getLong("lastSuccessAt")==100&&store.candidates(100,0).size()==1,"failure preserves successful timestamp and cached candidates");
                check(!store.failRefresh(Models.Source.ZHIHU,old,"UNAVAILABLE","STALE"),"stale failure cannot overwrite current source state");

                snapshot=store.commitRanking(sources,150,"cold","all",Arrays.asList(new FeedStore.Row("event-one",first,"合成理由")));
                check(snapshot>0&&store.readSnapshot(snapshot,50,0).size()==1,"frozen feed snapshot commits and reads");
                boolean rolledBack=false;
                try{store.commitRanking(sources,160,"cold","all",Arrays.asList(new FeedStore.Row("same",first,""),new FeedStore.Row("same",first,"")));}catch(android.database.sqlite.SQLiteConstraintException expected){rolledBack=true;}
                check(rolledBack&&store.latestSnapshot()==snapshot,"interrupted invalid snapshot rolls back all rows and header");
                store.enable(Models.Source.ZHIHU,false);
                check(store.candidates(100,0).isEmpty(),"disabled source leaves the candidate pool");
                check(store.commitRanking(sources,210,"cold","all",Collections.emptyList())==-1,"changed source settings invalidate queued ranking");
                store.enable(Models.Source.ZHIHU,true);
                store.activateSnapshot(snapshot);
                for(int n=0;n<5;n++)store.commitRanking(store.version("sources"),230+n,"cold","all",Arrays.asList(new FeedStore.Row("new-event-"+n,first,"")));
                check(store.activeSnapshot()==snapshot&&store.readSnapshot(snapshot,50,0).size()==1,"pending feed updates cannot evict the snapshot being read");
                try(android.database.Cursor count=store.getWritableDatabase().rawQuery("SELECT COUNT(*) FROM snapshots",null)){count.moveToFirst();check(count.getInt(0)<=3,"pinned feed and pending updates remain within three snapshots");}
            }
            try(FeedStore store=new FeedStore(getTargetContext(),database)){
                check(store.getWritableDatabase().getVersion()==17&&store.sourceState(Models.Source.ZHIHU).getLong("retryAt")==0,"current schema opens with retry, expiry, rerank cache and source provenance");
                check(store.candidates(100,0).size()==1&&store.readSnapshot(snapshot,50,0).size()==1,"reopening preserves live candidates and the active frozen feed");
                store.clearDerivedCache();
                check(store.candidates(100,0).isEmpty()&&store.latestSnapshot()==0,"clear derived cache removes candidates and snapshots");
                check(store.sourceState(Models.Source.ZHIHU).getLong("lastSuccessAt")==0,"cache clear cannot advertise absent content as fresh");
                long cancelled=store.beginRefresh(Models.Source.ZHIHU);
                store.cancelRefresh(Models.Source.ZHIHU,cancelled);
                check(!store.upsertSnapshot(Models.Source.ZHIHU,cancelled,Arrays.asList(first),300),"cancel invalidates late commit at the database boundary");
                long disabled=store.beginRefresh(Models.Source.ZHIHU);
                store.enable(Models.Source.ZHIHU,false);
                check(!store.upsertSnapshot(Models.Source.ZHIHU,disabled,Arrays.asList(first),300)&&store.beginRefresh(Models.Source.ZHIHU)<0,"disabled source refuses pending commits and new requests");
                store.enable(Models.Source.ZHIHU,true);
                long limited=store.beginRefresh(Models.Source.ZHIHU,1000);
                check(store.failRefresh(Models.Source.ZHIHU,limited,"RATE_LIMITED","HTTP429",200_000,1000),"rate limit recorded");
                check(store.beginRefresh(Models.Source.ZHIHU,199_999)<0&&store.sourceState(Models.Source.ZHIHU).getLong("retryAt")==200_000,"server retry deadline persists without new requests");
                check(!store.upsertSnapshot(Models.Source.ZHIHU,limited,Arrays.asList(first),300)&&!store.failRefresh(Models.Source.ZHIHU,limited,"OFFLINE","late"),"terminal failure cannot be overwritten by duplicate callbacks");
                long resumed=store.beginRefresh(Models.Source.ZHIHU,200_000);
                check(store.upsertSnapshot(Models.Source.ZHIHU,resumed,Arrays.asList(first),200_001)&&store.sourceState(Models.Source.ZHIHU).getLong("retryAt")==0,"successful user retry resets backoff");
                long beforePolicy=store.version("sources");store.ensureCandidatePolicy();long afterPolicy=store.version("sources");store.ensureCandidatePolicy();
                check(afterPolicy==beforePolicy+1&&store.version("sources")==afterPolicy,"new candidate language policy invalidates old snapshots exactly once");
            }
            try(FeedStore language=new FeedStore(getTargetContext(),database+"-language")){
                long request=language.beginRefresh(Models.Source.ZHIHU);language.upsertSnapshot(Models.Source.ZHIHU,request,Collections.singletonList(first),100);
                long version=language.version("sources");
                check(!language.recordBodyLanguage(first.id,"obsolete",ContentLanguage.Body.NON_CHINESE)&&language.version("sources")==version,"stale body language evidence cannot change a newer metadata version");
                check(language.recordBodyLanguage(first.id,first.textHash,ContentLanguage.Body.NON_CHINESE)&&CandidateOrder.arrange(language.candidates(100,0),false).isEmpty(),"persisted non-Chinese body evidence excludes the next recommendation");
                long changed=language.version("sources");
                check(!language.recordBodyLanguage(first.id,first.textHash,ContentLanguage.Body.NON_CHINESE)&&language.version("sources")==changed,"repeated body language evidence does not repeatedly invalidate ranking");
                HotCandidate evidence=language.candidates(100,0).get(0);long bodyAt=evidence.bodyLanguageAt;
                HotCandidate refreshed=new HotCandidate(first.source,first.originalUrl,first.title,first.snippet,"new heat",false,7,null,bodyAt+1000);
                long next=language.beginRefresh(first.source);language.upsertSnapshot(first.source,next,Collections.singletonList(refreshed),bodyAt+1000);
                HotCandidate retained=language.candidates(100,0).get(0);
                check(retained.bodyLanguage==ContentLanguage.Body.NON_CHINESE&&retained.bodyLanguageAt==bodyAt&&retained.sourceRank==7&&retained.rawHeat.equals("new heat"),"refresh preserves fresh exact-version body evidence while updating source rank and heat");
                next=language.beginRefresh(first.source);language.upsertSnapshot(first.source,next,Collections.singletonList(refreshed),bodyAt+2000);
                check(language.candidates(100,0).get(0).bodyLanguageAt==bodyAt,"repeated source refresh cannot renew the original body evidence timestamp");
                next=language.beginRefresh(first.source);language.upsertSnapshot(first.source,next,Collections.singletonList(refreshed),bodyAt+FeedStore.BODY_LANGUAGE_TTL+1);
                check(language.candidates(100,0).get(0).bodyLanguage==ContentLanguage.Body.UNKNOWN,"expired body evidence returns to unknown on source refresh");
                language.recordBodyLanguage(first.id,first.textHash,ContentLanguage.Body.NON_CHINESE);
                HotCandidate updated=new HotCandidate(first.source,first.originalUrl,first.title,"已有新的中文内容摘要","",false,1,null,System.currentTimeMillis());
                next=language.beginRefresh(first.source);language.upsertSnapshot(first.source,next,Collections.singletonList(updated),System.currentTimeMillis());
                check(language.candidates(100,0).get(0).bodyLanguage==ContentLanguage.Body.UNKNOWN&&!language.recordBodyLanguage(first.id,first.textHash,ContentLanguage.Body.NON_CHINESE),"changed content metadata discards old body evidence and rejects late results");
                check(!language.recordBodyLanguage(updated.id,updated.textHash,ContentLanguage.Body.NON_CHINESE,System.currentTimeMillis()-FeedStore.BODY_LANGUAGE_TTL-1000)&&!language.recordBodyLanguage(updated.id,updated.textHash,ContentLanguage.Body.NON_CHINESE,System.currentTimeMillis()+60000),"stale cached bodies and future timestamps cannot renew language evidence");
            }finally{getTargetContext().deleteDatabase(database+"-language");}
            try(FeedStore store=new FeedStore(getTargetContext(),database)){
                HotCandidate other=fixture(Models.Source.WEIBO,2,100);
                long grouped=store.commitRanking(store.version("sources"),System.currentTimeMillis(),"cold","all",Arrays.asList(new FeedStore.Row("group-test",first,"匹配标题摘要日期",Arrays.asList(first,other))));
                List<HotCandidate> entries=store.readSnapshot(grouped,10,0).get(0).entries;
                check(entries.size()==2&&entries.get(1).originalUrl.equals(other.originalUrl)&&entries.get(1).source==Models.Source.WEIBO,"frozen grouped snapshot preserves every original source entry");
                long anchored=store.commitRanking(store.version("sources"),System.currentTimeMillis(),"cold","all",Arrays.asList(new FeedStore.Row("prefix",other,""),new FeedStore.Row("group-test",first,"",Arrays.asList(first,other))));
                store.anchor(anchored,first.id,-12);
                check(store.snapshotInfo(anchored).getInt("position")==1&&store.snapshotInfo(anchored).getInt("offset")==-12,"old source-content anchor resolves to its grouped snapshot row");
            }
            new HotSourceCollectorProbe(this,this::check).run();
            SourceExpansionProbe.run(this,this::check);
            ArticleDiskCacheProbe.run(this,this::check);
            check(sessionBefore.equals(getTargetContext().getSharedPreferences("source-session",0).getAll()),"recommendation operations preserve source session settings");
        }catch(Throwable ex){failures++;report.append("ERROR ").append(ex.getClass().getName()).append(": ").append(ex.getMessage()).append('\n');}
        finally{getTargetContext().deleteDatabase(database);}
        report.append("checks=").append(checks).append(" failures=").append(failures).append('\n');
        try(FileOutputStream out=new FileOutputStream(new File(getTargetContext().getExternalFilesDir(null),"discovery-store-probe.txt"))){out.write(report.toString().getBytes(StandardCharsets.UTF_8));}catch(Exception ex){failures++;}
        Bundle result=new Bundle();result.putString("stream",report.toString());result.putInt("checks",checks);result.putInt("failures",failures);finish(failures==0?Activity.RESULT_OK:Activity.RESULT_CANCELED,result);
    }
}




