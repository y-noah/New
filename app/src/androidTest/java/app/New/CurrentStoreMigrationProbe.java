package app.New;

import android.app.Activity;
import android.app.Instrumentation;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.os.Bundle;
import app.New.discovery.FeedStore;
import app.New.discovery.HotCandidate;
import java.util.List;
import java.util.UUID;
import static app.New.Models.Source;

final class CurrentStoreMigrationProbe {
    private static final List<String> RETIRED=List.of("feedback","embeddings","reranks","recommendation_window");
    private final Instrumentation test;

    CurrentStoreMigrationProbe(Instrumentation test){this.test=test;}

    private static long count(SQLiteDatabase db,String statement,String... args){
        try(Cursor rows=db.rawQuery(statement,args)){
            return rows.moveToFirst()?rows.getLong(0):0;
        }
    }

    void run(){
        String name="test-ui-store-upgrade-"+UUID.randomUUID()+".db";
        Bundle result=new Bundle();
        int status=Activity.RESULT_CANCELED;
        long now=System.currentTimeMillis();
        HotCandidate article=new HotCandidate(Source.THEPAPER,"https://www.thepaper.cn/newsDetail_forward_"+now,
                "保留的阅读历史测试","","",false,1,null,now);
        try{
            try(FeedStore store=new FeedStore(test.getTargetContext(),name)){
                store.upsertSnapshot(Source.THEPAPER,store.beginRefresh(Source.THEPAPER),List.of(article),now);
                store.setRecommendationPages(5);
                store.recordConsumed(article,now);
                long snapshot=store.commitRanking(store.version("sources"),now,"cold","all",
                        List.of(new FeedStore.Row("before-upgrade",article,"")));
                store.activateSnapshot(snapshot);
                SQLiteDatabase db=store.getWritableDatabase();
                db.execSQL("ALTER TABLE snapshots ADD COLUMN profile_version INTEGER NOT NULL DEFAULT 0");
                for(String table:RETIRED){
                    db.execSQL("CREATE TABLE "+table+" (payload TEXT)");
                    db.execSQL("INSERT INTO "+table+" VALUES ('retired fixture')");
                }
                db.execSQL("INSERT INTO sources(id) VALUES ('QBITAI')");
                db.execSQL("INSERT INTO candidates VALUES ('obsolete','QBITAI','{}','',0,0,1,1)");
                db.execSQL("DROP TABLE board_items");
                db.setVersion(16);
            }
            try(FeedStore reopened=new FeedStore(test.getTargetContext(),name)){
                SQLiteDatabase db=reopened.getWritableDatabase();
                for(String table:RETIRED){
                    if(count(db,"SELECT count(*) FROM sqlite_master WHERE name=?",table)!=0)
                        throw new IllegalStateException("Retired table survived: "+table);
                }
                if(count(db,"SELECT count(*) FROM sources WHERE id='QBITAI'")!=0||count(db,"SELECT count(*) FROM candidates WHERE id='obsolete'")!=0
                        ||db.getVersion()!=19||reopened.recommendationPages()!=5||reopened.activeSnapshot()!=0
                        ||!reopened.currentCandidate(article)||!new ArticleReadHistory(test.getTargetContext(),name).seen(article)
                        ||count(db,"SELECT count(*) FROM feed_exposure WHERE read_at>0")!=1){
                    throw new IllegalStateException("Migration did not retain active source metadata, settings and read facts");
                }
                long id=reopened.commitRanking(reopened.version("sources"),now,"cold","all",
                        List.of(new FeedStore.Row("kept",article,"")));
                reopened.activateSnapshot(id);
                db.execSQL("DROP TABLE board_items");
                db.setVersion(18);
            }
            try(FeedStore updated=new FeedStore(test.getTargetContext(),name)){
                if(updated.activeSnapshot()<=0||!updated.currentCandidate(article)||updated.recommendationPages()!=5)
                    throw new IllegalStateException("v18 migration dropped the active snapshot or settings");
                updated.upsertSnapshot(Source.THEPAPER,updated.beginRefresh(Source.THEPAPER),List.of(article),now+1);
                org.json.JSONObject board=updated.sourceState(Source.THEPAPER);
                if(board.getLong("lastChangedAt")!=now||board.getInt("newCount24h")!=0)
                    throw new IllegalStateException("Unchanged migrated board counted as new");
                result.putString("stream","PASS v16 and v18 upgrades preserve live data and initialize headline history\n");
                status=Activity.RESULT_OK;
            }
        }catch(Throwable failure){
            result.putString("stream",android.util.Log.getStackTraceString(failure));
        }finally{
            test.getTargetContext().deleteDatabase(name);
            test.getTargetContext().deleteSharedPreferences("article-reads-"+HotCandidate.hash(name));
        }
        test.finish(status,result);
    }
}
