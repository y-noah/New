package app.New;

import android.app.*;
import android.content.*;
import android.content.pm.ApplicationInfo;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.util.concurrent.*;

/** Minified app checks without production-class reflection; fixture phases require the isolated target. */
public final class ReleaseDiscoveryInstrumentation extends Instrumentation {
    private Bundle runArguments;
    private String phase="";
    @Override public void onCreate(Bundle args){
        super.onCreate(args);runArguments=args==null?new Bundle():new Bundle(args);phase=args==null?"":args.getString("phase","");
        start();
    }
    @Override public void onStart(){
        if(phase.equals("source-balance")){new ReleaseSourceBalanceProbe(this).run();return;}
        if(phase.equals("phone-source-audit")){new ReleaseFeedSourceAudit(this).run();return;}
        if(phase.equals("phone-baidu-summary")){new ReleasePhoneKeyReadProbe(this).verifyBaiduSummary();return;}
        if(phase.equals("phone-search")){new ReleasePhoneSearchProbe(this).run();return;}
        if(phase.equals("phone-weibo-search-diagnostic")){new ReleasePhoneSearchProbe(this).diagnoseWeibo();return;}
        if(phase.equals("phone-weibo-samples")){new ReleasePhoneSearchProbe(this).sampleWeibo();return;}
        if(phase.equals("phone-source-diagnostic")){new ReleasePhoneSearchProbe(this).diagnoseSources();return;}
        if(phase.equals("phone-weibo-middle")){new ReleasePhoneSearchProbe(this).sampleWeibo(true);return;}
        if(phase.equals("phone-reader-actions")){new ReleasePhoneReaderActionsProbe(this).run();return;}
        if(phase.equals("phone-key-reads")){new ReleasePhoneKeyReadProbe(this).run();return;}
        if(phase.equals("phone-failed-hupu")){new ReleasePhoneKeyReadProbe(this).diagnoseFailedHupu();return;}
        if(phase.equals("phone-failed-hupu-read")){new ReleasePhoneKeyReadProbe(this).verifyFailedHupu();return;}
        if(phase.equals("refresh-animation-retained")){new ReleaseRefreshAnimationProbe(this).run(runArguments);return;}
        if(phase.equals("public-tieba-times")){new ReleasePublicTiebaTimesProbe(this).run();return;}
        if(phase.equals("public-tieba-times-wide")){new ReleasePublicTiebaTimesProbe(this,true).run();return;}
        if(phase.equals("reader-early-continuation")){new ReleaseTiebaIdentityProbe(this,false,true).run();return;}
        if(phase.equals("reader-image-font")){new ReleaseTiebaIdentityProbe(this,false,true,true).run();return;}
        if(phase.equals("phone-bbc-response")){new ReleasePhoneBbcResponseProbe(this).run();return;}
        if(phase.equals("phone-presentation-stability")){new ReleasePhoneStabilityProbe(this).run();return;}
        if(phase.equals("phone-rolling-cache")){new ReleasePhoneRollingProbe(this).run(runArguments);return;}
        if(phase.equals("phone-navigation")){new ReleasePhoneNavigationProbe(this).run(runArguments);return;}
        if(phase.equals("reader-cache-choice")){new ReleaseReaderCacheChoiceProbe(this).run();return;}
        if(phase.equals("bbc-chart")){new ReleaseBbcChartProbe(this).run();return;}
        if(phase.equals("hupu-rendered-media")){new ReleaseHupuMediaProbe(this).run();return;}
        if(phase.equals("tieba-emoji-identity")){new ReleaseTiebaIdentityProbe(this).run();return;}
        if(phase.equals("tieba-child-progress")){new ReleaseTiebaIdentityProbe(this,true).run();return;}
        if(phase.equals("tieba-media-progress")){new ReleaseTiebaIdentityProbe(this).mediaOnly().run();return;}
        if(phase.equals("reading-layout")){new ReleaseReadingFlowProbe(this).runLayout(runArguments);return;}
        if(phase.equals("image-failure")){new ReleaseImageFailureProbe(this).run();return;}
        if(phase.equals("short-headlines")){new ReleaseReadingFlowProbe(this).runShortHeadlines();return;}
        if(phase.equals("appointment-event")){new ReleaseReadingFlowProbe(this).runAppointmentEvent();return;}
        if(phase.equals("appearance-layout")){new ReleaseAppearanceLayoutProbe(this).run(runArguments);return;}
        if(phase.equals("settings-insets")){new SettingsInsetsProbe(this).run();return;}
        if(phase.equals("live-reader")){new ReleaseLiveReaderProbe(this).run(runArguments);return;}
        if(phase.equals("phone-hupu-history")){new ReleasePhoneSourceProbe(this).runHupuHistory(runArguments);return;}
        if(phase.equals("phone-hupu")){new ReleasePhoneSourceProbe(this).run(runArguments);return;}
        if(phase.equals("phone-zhihu")){new ReleasePhoneSourceProbe(this).runZhihu(runArguments);return;}
        if(phase.equals("phone-tieba")){new ReleasePhoneSourceProbe(this).runTieba(runArguments);return;}
        if(phase.equals("recommendation-refresh")){new ReleaseReadingFlowProbe(this).runRefresh();return;}
        if(phase.equals("recommendation-refresh-news")){new ReleaseReadingFlowProbe(this).runRefresh(true);return;}
        if(phase.equals("current-batch-cache")){new ReleaseReadingFlowProbe(this).runCurrentBatchCache();return;}
        if(phase.equals("hupu-discussion-progress-seed")){new ReleaseReadingFlowProbe(this).runDiscussionProgress(false,true);return;}
        if(phase.equals("hupu-discussion-progress-verify")){new ReleaseReadingFlowProbe(this).runDiscussionProgress(true,true);return;}
        if(phase.equals("tieba-discussion-progress-seed")){new ReleaseReadingFlowProbe(this).runTiebaDiscussionProgress(false);return;}
        if(phase.equals("tieba-discussion-progress-verify")){new ReleaseReadingFlowProbe(this).runTiebaDiscussionProgress(true);return;}
        if(phase.equals("discussion-progress-seed")){new ReleaseReadingFlowProbe(this).runDiscussionProgress(false);return;}
        if(phase.equals("discussion-progress-verify")){new ReleaseReadingFlowProbe(this).runDiscussionProgress(true);return;}
        if(phase.equals("article-followup")){new ReleaseReadingFlowProbe(this).runFollowup();return;}
        if(phase.equals("queued-article-identity")){new ReleaseQueuedArticleIdentityProbe(this).run();return;}

        Bundle invalid=new Bundle();
        invalid.putString("stream","ERROR unknown release probe phase: "+phase+"\nchecks=0 failures=1\n");
        finish(Activity.RESULT_CANCELED,invalid);
    }

}





