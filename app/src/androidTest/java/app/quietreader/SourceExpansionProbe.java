package app.quietreader;

import android.app.Instrumentation;
import app.quietreader.discovery.*;
import java.util.*;
import java.util.function.BiConsumer;
import static app.quietreader.Models.*;

/** Actual schema4/5/6 upgrades with new enum rows absent, not fresh-db assertions. */
final class SourceExpansionProbe {
    static void run(Instrumentation test,BiConsumer<Boolean,String> check)throws Exception{
        for(int oldVersion:new int[]{4,5,6})upgrade(test,check,oldVersion);
        aiUpgrade(test,check);
        retiredDataUpgrade(test,check);
        String name="test-tech-migration-"+UUID.randomUUID()+".db";
        try{
            try(FeedStore store=new FeedStore(test.getTargetContext(),name)){
                store.enable(Source.WEIBO,false);store.enable(Source.TIEBA,true);
                store.getWritableDatabase().delete("sources","id IN (?,?)",new String[]{Source.SOLIDOT.name(),Source.INFOQ.name()});store.getWritableDatabase().setVersion(12);
            }
            try(FeedStore store=new FeedStore(test.getTargetContext(),name)){
                check.accept(store.getWritableDatabase().getVersion()==16&&store.sourceState(Source.SOLIDOT).getBoolean("enabled")&&store.sourceState(Source.INFOQ).getBoolean("enabled"),"installed schema12 adds both technology sources");
                check.accept(!store.sourceState(Source.WEIBO).getBoolean("enabled")&&store.sourceState(Source.TIEBA).getBoolean("enabled"),"technology migration preserves existing source choices");
                store.enable(Source.INFOQ,false);
            }
            try(FeedStore store=new FeedStore(test.getTargetContext(),name)){check.accept(!store.sourceState(Source.INFOQ).getBoolean("enabled"),"reopening preserves a disabled technology source");}
        }finally{test.getTargetContext().deleteDatabase(name);}
    }
    static void retiredDataUpgrade(Instrumentation test,BiConsumer<Boolean,String> check)throws Exception{
        String name="test-retired-data-"+UUID.randomUUID()+".db";
        HotCandidate current=new HotCandidate(Source.ZHIHU,"https://www.zhihu.com/question/990023",
                "升级后仍然可读的标题","","",false,1,null,100);
        try{
            try(FeedStore store=new FeedStore(test.getTargetContext(),name)){
                store.enable(Source.TIEBA,true);
                store.upsertSnapshot(current.source,store.beginRefresh(current.source),List.of(current),100);
                store.feedback("keep", "MORE","sample",CandidateOrder.versionTarget(current),101,null,
                        current.modelText(),current.source);
                long snapshot=store.commitRanking(store.version("sources"),store.version("profile"),102,
                        "cold","all",List.of(new FeedStore.Row(current.id,current,"")));
                store.activateSnapshot(snapshot);
                var db=store.getWritableDatabase();
                String oldPayload=current.json().put("keywordHits",new org.json.JSONArray().put("legacy cue")).toString();
                db.execSQL("UPDATE candidates SET payload=? WHERE id=?",new Object[]{oldPayload,current.id});
                db.execSQL("CREATE TABLE IF NOT EXISTS saved (id TEXT PRIMARY KEY, event_id TEXT NOT NULL, payload TEXT NOT NULL, saved_at INTEGER NOT NULL)");
                db.execSQL("INSERT INTO saved VALUES ('old-saved','event','{}',100)");
                for(String source:List.of("DOUYIN","XHS","BILIBILI")){
                    db.execSQL("INSERT INTO sources(id,enabled) VALUES (?,1)",new Object[]{source});
                    db.execSQL("INSERT INTO candidates VALUES (?,?,?, 'old-hash',100,100,1,1)",
                            new Object[]{source+"-article",source,new org.json.JSONObject().put("source",source).toString()});
                }
                db.execSQL("INSERT INTO feedback (id,action,scope,target,at,sample,source) VALUES "
                        +"('retired-keyword','BLOCK','keyword','unused',103,'',''),"
                        +"('retired-article','BLOCK','article','unused',104,'',''),"
                        +"('retired-source','LESS','source','DOUYIN',105,'','DOUYIN')");
                db.execSQL("INSERT INTO feedback (id,action,scope,target,at,undo_of,sample) VALUES "
                        +"('retired-undo','UNDO','keyword','unused',106,'retired-keyword','')");
                db.setVersion(15);
            }
            try(FeedStore store=new FeedStore(test.getTargetContext(),name)){
                var db=store.getWritableDatabase();
                check.accept(db.getVersion()==16&&store.activeSnapshot()==0&&store.latestSnapshot()==0,
                        "v15 upgrade invalidates the materialized recommendation state");
                check.accept(count(db,"SELECT COUNT(*) FROM sources WHERE id IN ('DOUYIN','XHS','BILIBILI')")==0
                                &&count(db,"SELECT COUNT(*) FROM candidates WHERE source IN ('DOUYIN','XHS','BILIBILI')")==0
                                &&count(db,"SELECT COUNT(*) FROM sqlite_master WHERE type='table' AND name='saved'")==0,
                        "all discontinued sources, their cached candidates and old saved storage are gone");
                check.accept(count(db,"SELECT COUNT(*) FROM feedback")==1&&store.activeFeedback(107).length()==1
                                &&store.candidates(10,0).stream().anyMatch(item->item.id.equals(current.id))
                                &&store.sourceState(Source.TIEBA).getBoolean("enabled"),
                        "retired rule and its undo are gone while live source, preference and article survive");
                try(var cursor=db.rawQuery("SELECT payload FROM candidates WHERE id=?",new String[]{current.id})){
                    boolean cleaned=false;
                    if(cursor.moveToFirst()){
                        org.json.JSONObject payload=new org.json.JSONObject(cursor.getString(0));
                        HotCandidate restored=HotCandidate.fromJson(payload);
                        cleaned=!payload.has("keywordHits")&&restored.source==current.source
                                &&restored.title.equals(current.title)&&restored.textHash.equals(current.textHash);
                    }
                    check.accept(cleaned,"legacy match annotations are removed without changing active candidate metadata");
                }
            }
        }finally{test.getTargetContext().deleteDatabase(name);}
    }
    private static int count(android.database.sqlite.SQLiteDatabase db,String query){
        try(var cursor=db.rawQuery(query,null)){cursor.moveToFirst();return cursor.getInt(0);}
    }

    private static void aiUpgrade(Instrumentation test,BiConsumer<Boolean,String> check)throws Exception{
        String name="test-ai-migration-"+UUID.randomUUID()+".db";
        try{
            try(FeedStore store=new FeedStore(test.getTargetContext(),name)){
                store.enable(Source.WEIBO,false);store.feedback("keep-less","LESS","source","V2EX",100,null,"",Source.V2EX);
                store.getWritableDatabase().delete("sources","id IN (?,?)",new String[]{Source.QBITAI.name(),Source.LEIPHONE_AI.name()});
                store.getWritableDatabase().execSQL("INSERT OR REPLACE INTO meta VALUES ('interest_source_quota_V2EX',1)");store.getWritableDatabase().setVersion(13);
            }
            try(FeedStore store=new FeedStore(test.getTargetContext(),name)){
                check.accept(store.sourceState(Source.QBITAI).getBoolean("enabled")&&store.sourceState(Source.LEIPHONE_AI).getBoolean("enabled"),"schema13 adds the two AI sources");
                check.accept(!store.sourceState(Source.WEIBO).getBoolean("enabled")&&store.activeFeedback(101).length()==1,"AI migration preserves disabled sources and platform feedback");
                try(var cursor=store.getWritableDatabase().rawQuery("SELECT COUNT(*) FROM meta WHERE key GLOB 'interest_source_*'",null)){cursor.moveToFirst();check.accept(cursor.getInt(0)==0,"migration removes retired zero-quota state");}
                store.enable(Source.QBITAI,false);
            }
            try(FeedStore store=new FeedStore(test.getTargetContext(),name)){check.accept(!store.sourceState(Source.QBITAI).getBoolean("enabled"),"AI source stays disabled after reopening");}
        }finally{test.getTargetContext().deleteDatabase(name);}
    }
    private static void upgrade(Instrumentation test,BiConsumer<Boolean,String> check,int oldVersion)throws Exception{
        String name="test-source-expansion-"+UUID.randomUUID()+".db";HotCandidate saved=new HotCandidate(Source.ZHIHU,"https://www.zhihu.com/question/990022","升级保留的中文收藏","","",false,1,null,100);
        try{
            try(FeedStore store=new FeedStore(test.getTargetContext(),name)){
                store.enable(Source.WEIBO,false);store.enable(Source.TIEBA,true);app.quietreader.discovery.LegacySavedFixture.recordHistoricalInterest(store,saved.id,saved,100);store.feedback("keep-more","MORE","sample",CandidateOrder.versionTarget(saved),101,null,saved.modelText(),saved.source);
                if(oldVersion==4)store.getWritableDatabase().delete("sources","id=?",new String[]{Source.ITHOME.name()});
                if(oldVersion<6)store.getWritableDatabase().delete("sources","id=?",new String[]{Source.THEPAPER.name()});
                store.getWritableDatabase().delete("sources","id=?",new String[]{Source.BBC.name()});store.getWritableDatabase().execSQL("DROP TABLE feed_exposure");store.getWritableDatabase().execSQL("DROP TABLE article_progress");store.getWritableDatabase().execSQL("DROP TABLE presentations");store.getWritableDatabase().execSQL("DROP TABLE recommendation_window");store.getWritableDatabase().setVersion(oldVersion);
            }
            try(FeedStore store=new FeedStore(test.getTargetContext(),name)){
                check.accept(store.getWritableDatabase().getVersion()==16&&store.sourceState(Source.ITHOME).getBoolean("enabled")&&store.sourceState(Source.THEPAPER).getBoolean("enabled")&&store.sourceState(Source.BBC).getBoolean("enabled"),"schema"+oldVersion+" upgrade inserts absent text source rows without resetting the database");
                check.accept(!store.sourceState(Source.WEIBO).getBoolean("enabled")&&store.sourceState(Source.TIEBA).getBoolean("enabled")&&store.activeFeedback(102).length()==2,"source expansion preserves old toggles and historical and explicit feedback");
                store.enable(Source.BBC,false);
                store.enable(Source.ITHOME,false);
                store.enable(Source.THEPAPER,false);
            }
            try(FeedStore store=new FeedStore(test.getTargetContext(),name)){check.accept(!store.sourceState(Source.ITHOME).getBoolean("enabled")&&!store.sourceState(Source.THEPAPER).getBoolean("enabled")&&!store.sourceState(Source.BBC).getBoolean("enabled"),"reopening does not re-enable newly disabled text sources after schema"+oldVersion+" upgrade");}
        }finally{test.getTargetContext().deleteDatabase(name);}
    }
}
