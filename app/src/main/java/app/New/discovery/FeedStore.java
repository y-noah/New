package app.New.discovery;

import android.content.*;
import android.database.Cursor;
import android.database.sqlite.*;
import android.os.Looper;
import app.New.Models.Source;
import app.New.ArticleProgressHistory;
import app.New.ArticleReadHistory;
import org.json.*;
import java.nio.*;
import java.util.*;

/** Worker-only recommendation storage, separate from cookies and existing reader data.
 * Source commits and feed snapshots are transactions with stale-result checks.
 */
public final class FeedStore extends SQLiteOpenHelper {
    private static final int DATABASE_VERSION=19;
    public static final String DATABASE="personalized-hot-topics-v1.db";
    public static final long BODY_LANGUAGE_TTL=10*60_000L;
    public static final long VIDEO_EVIDENCE_TTL=7L*24*60*60*1000;
    private final ArticleReadHistory readHistory;
    public FeedStore(Context context){this(context,DATABASE);}
    public FeedStore(Context context,String databaseName){super(context,databaseName,null,DATABASE_VERSION);readHistory=new ArticleReadHistory(context,databaseName);setWriteAheadLoggingEnabled(true);}
    @Override public void onConfigure(SQLiteDatabase db){db.setForeignKeyConstraintsEnabled(true);}
    @Override public void onCreate(SQLiteDatabase db){
        db.execSQL("CREATE TABLE meta (key TEXT PRIMARY KEY, value INTEGER NOT NULL)");
        db.execSQL("INSERT INTO meta VALUES ('sources',0)");
        db.execSQL("CREATE TABLE sources (id TEXT PRIMARY KEY, requested INTEGER NOT NULL DEFAULT 0, committed INTEGER NOT NULL DEFAULT 0, success_at INTEGER NOT NULL DEFAULT 0, status TEXT NOT NULL DEFAULT 'EMPTY', error TEXT NOT NULL DEFAULT '', enabled INTEGER NOT NULL DEFAULT 1, retry_at INTEGER NOT NULL DEFAULT 0, failures INTEGER NOT NULL DEFAULT 0)");
        db.execSQL("CREATE TABLE candidates (id TEXT PRIMARY KEY, source TEXT NOT NULL REFERENCES sources(id), payload TEXT NOT NULL, text_hash TEXT NOT NULL, first_seen INTEGER NOT NULL, last_seen INTEGER NOT NULL, rank INTEGER NOT NULL, active INTEGER NOT NULL)");
        db.execSQL("CREATE INDEX candidates_source ON candidates(source,active,rank)");
        createBoardHistory(db);
        createSnapshots(db);
        createPresentations(db);
        FeedExposureHistory.create(db);
        ArticleProgressHistory.create(db);
        for(Source source:Source.values()){
            ContentValues v=new ContentValues();v.put("id",source.name());v.put("enabled",HotSourceCatalog.defaultEnabled(source)?1:0);db.insertOrThrow("sources",null,v);
        }
    }
    private static void createBoardHistory(SQLiteDatabase db){
        db.execSQL("CREATE TABLE board_items(source TEXT NOT NULL REFERENCES sources(id), headline TEXT NOT NULL, added_at INTEGER NOT NULL, retired_at INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(source,headline))");
        db.execSQL("CREATE INDEX board_additions ON board_items(source,added_at)");
    }
    @Override public void onUpgrade(SQLiteDatabase db,int oldVersion,int newVersion){
        if(oldVersion<16||oldVersion>=DATABASE_VERSION||newVersion!=DATABASE_VERSION)throw new IllegalStateException("Explicit data migration required");
        createBoardHistory(db);
        if(oldVersion==18)return;
        if(oldVersion==16)removeRetiredPreferences(db);
        // A snapshot can contain several sources in one serialized row.
        db.execSQL("DELETE FROM snapshots");
        db.execSQL("DELETE FROM meta WHERE key='active_snapshot'");
        for(String id:List.of("AASTOCKS","HK01_FINANCE","QBITAI","LEIPHONE_AI")){
            db.delete("candidates","source=?",new String[]{id});
            db.delete("sources","id=?",new String[]{id});
            db.delete("meta","key=?",new String[]{SOURCE_SHOWN_TURN+id});
        }
        bump(db,"sources");
    }
    private static void removeRetiredPreferences(SQLiteDatabase db){
        db.execSQL("DROP TABLE snapshot_rows");
        db.execSQL("DROP TABLE snapshots");
        createSnapshots(db);
        db.execSQL("DROP TABLE IF EXISTS feedback");
        db.execSQL("DROP TABLE IF EXISTS embeddings");
        db.execSQL("DROP TABLE IF EXISTS reranks");
        db.execSQL("DROP TABLE IF EXISTS recommendation_window");
        db.execSQL("DELETE FROM meta WHERE key IN ('profile','profile_time','interest_setup_done','read_learning_disabled','read_learning_after','interest_pool_revision','active_snapshot')");
    }
    private static void createSnapshots(SQLiteDatabase db){
        db.execSQL("CREATE TABLE snapshots (id INTEGER PRIMARY KEY AUTOINCREMENT, source_version INTEGER NOT NULL, created_at INTEGER NOT NULL, mode TEXT NOT NULL, filter TEXT NOT NULL, anchor TEXT NOT NULL DEFAULT '', offset INTEGER NOT NULL DEFAULT 0)");
        db.execSQL("CREATE TABLE snapshot_rows (snapshot INTEGER NOT NULL REFERENCES snapshots(id) ON DELETE CASCADE, position INTEGER NOT NULL, event_id TEXT NOT NULL, payload TEXT NOT NULL, reason TEXT NOT NULL, PRIMARY KEY(snapshot,position), UNIQUE(snapshot,event_id))");
    }
    /** Number of fixed-size pages in the active recommendation window. Worker only. */
    public int recommendationPages(){return recommendationPages(db());}
    private static int recommendationPages(SQLiteDatabase db){
        long stored=scalar(db,"SELECT value FROM meta WHERE key='recommendation_pages'");
        return stored>=RecommendationWindow.MIN_PAGES&&stored<=RecommendationWindow.MAX_PAGES
                ?(int)stored:RecommendationWindow.DEFAULT_PAGES;
    }
    public boolean setRecommendationPages(int pages){
        RecommendationWindow.sizeForPages(pages);
        SQLiteDatabase db=db();db.beginTransaction();try{
            boolean changed=recommendationPages(db)!=pages;
            if(changed){
                db.execSQL("INSERT OR REPLACE INTO meta VALUES ('recommendation_pages',?)",new Object[]{pages});
                bump(db,"sources");
            }
            db.setTransactionSuccessful();return changed;
        }finally{db.endTransaction();}
    }
    /** Select a bounded hot window from the current unread source supply. */
    public List<Row> selectRecommendations(List<Row> ranked,long now){
        List<Row> ordered=FeedSourceBalance.arrange(unread(ranked),balanceTurn(),quietBoards(db(),now));
        int limit=RecommendationWindow.sizeForPages(recommendationPages());
        return new ArrayList<>(ordered.subList(0,Math.min(ordered.size(),limit)));
    }
    private static void createPresentations(SQLiteDatabase db){db.execSQL("CREATE TABLE IF NOT EXISTS presentations (candidate_id TEXT PRIMARY KEY, at INTEGER NOT NULL)");}
    /** Whole delivered batch, deliberately independent from viewport exposure and taste. */
    public long balanceTurn(){return scalar(db(),"SELECT value FROM meta WHERE key='balance_turn'");}
    private static final String SOURCE_SHOWN_TURN="balance_source_seen:";
    /** Worker-side order of the controller's eligible bodies. This does not admit or count a page. */
    public List<Row> orderAdmissionPage(List<Row> eligible,String filter,String mode,long now){
        if(!"all".equals(SourceFilter.source(filter))||"newest".equals(mode)||eligible.size()<2)return eligible;
        SQLiteDatabase db=db();
        long turn=balanceTurn();
        Map<Source,Long> lastShown=new EnumMap<>(Source.class);
        try(Cursor cursor=db.rawQuery("SELECT key,value FROM meta WHERE key GLOB '"+SOURCE_SHOWN_TURN+"*'",null)){
            while(cursor.moveToNext()){
                String name=cursor.getString(0).substring(SOURCE_SHOWN_TURN.length());
                try{lastShown.put(Source.valueOf(name),cursor.getLong(1));}catch(IllegalArgumentException ignored){}
            }
        }
        return FeedSourceBalance.orderAdmission(eligible,turn,lastShown,quietBoards(db,now));
    }
    public void recordPresentation(Collection<Row> visible,long now){recordPresentation(visible,now,false);}
    public void recordPresentation(Collection<Row> visible,long now,boolean balanced){
        SQLiteDatabase db=db();db.beginTransaction();try{
            now=Math.max(now,scalar(db,"SELECT value FROM meta WHERE key='recommendation_cycle_started'"));
            if(balanced&&!visible.isEmpty()){
                StringBuilder identity=new StringBuilder();for(Row row:visible)identity.append(row.eventId).append(':').append(row.candidate.id).append('@').append(row.candidate.textHash).append('\n');
                long fingerprint=Long.parseLong(HotCandidate.hash(identity.toString()).substring(0,15),16);
                if(scalar(db,"SELECT value FROM meta WHERE key='balance_last_batch'")!=fingerprint){
                    db.execSQL("INSERT OR IGNORE INTO meta VALUES ('balance_turn',0)");
                    db.execSQL("UPDATE meta SET value=value+1 WHERE key='balance_turn'");
                    db.execSQL("INSERT OR REPLACE INTO meta VALUES ('balance_last_batch',?)",new Object[]{fingerprint});
                    long turn=scalar(db,"SELECT value FROM meta WHERE key='balance_turn'");
                    Set<Source> shown=EnumSet.noneOf(Source.class);
                    for(Row row:visible)shown.add(row.candidate.source);
                    for(Source source:shown)db.execSQL("INSERT OR REPLACE INTO meta VALUES (?,?)",
                            new Object[]{SOURCE_SHOWN_TURN+source.name(),turn});
                }
            }
            for(Row row:visible)for(HotCandidate member:row.entries){
                ContentValues value=new ContentValues();value.put("candidate_id",member.id);value.put("at",now);
                db.insertWithOnConflict("presentations",null,value,SQLiteDatabase.CONFLICT_REPLACE);
            }
            db.delete("presentations","at<?",new String[]{""+(now-7L*86400000)});
            db.execSQL("DELETE FROM presentations WHERE candidate_id IN (SELECT candidate_id FROM presentations ORDER BY at DESC,candidate_id LIMIT -1 OFFSET 2500)");db.setTransactionSuccessful();
        }finally{db.endTransaction();}
    }
    private Map<String,Long> delivered(long now){
        long cycle=scalar(db(),"SELECT value FROM meta WHERE key='recommendation_cycle_started'");now=Math.max(now,cycle);
        Map<String,Long> result=new HashMap<>();try(Cursor cursor=db().rawQuery("SELECT candidate_id,at FROM presentations WHERE at<=? AND at>=?",new String[]{""+now,""+Math.max(cycle,now-7L*86400000)})){while(cursor.moveToNext())result.put(cursor.getString(0),cursor.getLong(1));}
        return result;
    }
    public static final class RefreshFallback {
        public final long snapshot;
        public final boolean replayed;
        RefreshFallback(long snapshot,boolean replayed){this.snapshot=snapshot;this.replayed=replayed;}
    }
    /** Use the rebuilt unread window to finish a short rotation page. */
    public RefreshFallback advanceOrRecycle(long id,String filter,long now){
        return advanceOrRecycle(id,filter,now,Collections.emptySet());
    }
    /** Temporarily defer bodies which cannot be prepared for this presentation. */
    public RefreshFallback advanceOrRecycle(long id,String filter,long now,Set<String> deferredBodies){
        SQLiteDatabase db=db();db.beginTransaction();try{
            JSONObject info=snapshotInfo(id);if(info==null||!SourceFilter.source(filter).equals(info.optString("filter"))||info.optLong("sourceVersion")!=version("sources"))return new RefreshFallback(-1,false);
            List<Row> original=new ArrayList<>();for(int start=0;start<info.optInt("count");start+=200)original.addAll(readSnapshot(id,200,start));
            List<Row> eligible=SourceFilter.apply(unread(original),filter);
            eligible.removeIf(row->deferredBodies.contains(row.candidate.id));
            int windowSize=RecommendationWindow.sizeForPages(recommendationPages(db));
            if(eligible.size()>windowSize)eligible=new ArrayList<>(eligible.subList(0,windowSize));
            int pageSize=Math.min(FeedBatch.SIZE,eligible.size());
            Map<String,Long> previous=delivered(now);
            List<Row> unseen=RecommendationWindow.undelivered(eligible,previous.keySet());
            String mode=info.getString("mode");
            boolean newest="newest".equals(mode);
            if(!unseen.isEmpty()&&unseen.size()>=pageSize){
                List<Row> nextRows=newest?unseen:FeedSourceBalance.spread(unseen);
                long next=commitRanking(info.getLong("sourceVersion"),now,mode,filter,nextRows);
                db.setTransactionSuccessful();
                return new RefreshFallback(next,false);
            }
            Set<String> unseenIds=new HashSet<>();
            for(Row row:unseen)unseenIds.add(row.eventId);
            eligible.removeIf(row->unseenIds.contains(row.eventId));
            eligible.sort(Comparator.comparingLong(row->{
                long at=0;
                for(HotCandidate member:row.entries)at=Math.max(at,previous.getOrDefault(member.id,0L));
                return at;
            }));
            List<Row> nextRows;
            if(unseen.isEmpty()){
                nextRows=FeedSourceBalance.spread(eligible);
            }else{
                // Choose the refill slice before interleaving its sources so
                // newer replays cannot jump ahead of less recently shown rows.
                int refill=pageSize-unseen.size();
                nextRows=new ArrayList<>(newest?unseen:FeedSourceBalance.spread(unseen));
                if(newest)nextRows.addAll(eligible);
                else{
                    nextRows.addAll(FeedSourceBalance.spread(eligible.subList(0,refill)));
                    nextRows.addAll(FeedSourceBalance.spread(eligible.subList(refill,eligible.size())));
                }
            }
            long next=commitRanking(info.getLong("sourceVersion"),now,mode,filter,nextRows);
            if(next>0&&!eligible.isEmpty()){
                long boundary=Math.max(now,scalar(db,"SELECT COALESCE(MAX(at),0) FROM presentations")+1);
                db.execSQL("INSERT OR REPLACE INTO meta VALUES ('recommendation_cycle_started',?)",new Object[]{boundary});
            }
            db.setTransactionSuccessful();return new RefreshFallback(next,true);
        }catch(JSONException error){throw new IllegalStateException(error);}finally{db.endTransaction();}
    }
    /** Read-only refill plan. Never advance the presentation cycle before the tap. */
    public List<Row> planRefill(List<Row> ranked,Set<String> visible,long now){
        List<Row> eligible=unread(ranked);
        eligible.removeIf(row->row.entries.stream().anyMatch(member->visible.contains(member.id)));
        Map<String,Long> previous=delivered(now);
        eligible.sort(Comparator.comparingLong(row->{
            long at=0;
            for(HotCandidate member:row.entries)at=Math.max(at,previous.getOrDefault(member.id,0L));
            return at;
        }));
        return selectRecommendations(eligible,now);
    }
    public List<Row> unpresented(List<Row> rows,long now){return RecommendationWindow.undelivered(unread(rows),delivered(now).keySet());}
    /** Local next batch with the current source revision. */
    public long presentationSnapshot(long id,String filter,List<Row> preferred,long now){
        SQLiteDatabase db=db();db.beginTransaction();try{
            JSONObject info=snapshotInfo(id);
            if(info==null||!SourceFilter.source(filter).equals(info.optString("filter"))||info.optLong("sourceVersion")!=version("sources"))return -1;
            List<Row> original=new ArrayList<>();for(int start=0;start<info.optInt("count");start+=200)original.addAll(readSnapshot(id,200,start));
            List<Row> eligible=SourceFilter.apply(RecommendationWindow.undelivered(unread(original),delivered(now).keySet()),filter);
            List<Row> ordered=FeedPresentationOrder.arrange(FeedReserve.promotePrepared(eligible,preferred),delivered(now),now);
            Set<String> selected=new HashSet<>();for(Row row:ordered)selected.add(row.eventId);for(Row row:RecommendationWindow.undelivered(unread(original),delivered(now).keySet()))if(!selected.contains(row.eventId))ordered.add(row);
            long result=commitRanking(info.getLong("sourceVersion"),now,info.getString("mode"),filter,ordered);db.setTransactionSuccessful();return result;
        }catch(JSONException error){throw new IllegalStateException(error);}finally{db.endTransaction();}
    }
    private static void worker(){if(Looper.myLooper()==Looper.getMainLooper())throw new IllegalStateException("FeedStore must run off the UI thread");}
    private SQLiteDatabase db(){worker();return getWritableDatabase();}
    private static long scalar(SQLiteDatabase db,String sql,String...args){try(Cursor c=db.rawQuery(sql,args)){return c.moveToFirst()?c.getLong(0):0;}}
    private static void bump(SQLiteDatabase db,String key){db.execSQL("UPDATE meta SET value=value+1 WHERE key=?",new Object[]{key});}
    public long version(String key){if(!key.equals("sources"))throw new IllegalArgumentException("Unknown version");return scalar(db(),"SELECT value FROM meta WHERE key=?",key);}
    /** Invalidate snapshots when the source candidate policy changes. */
    public void ensureCandidatePolicy(){SQLiteDatabase db=db();db.beginTransaction();try{
        if(scalar(db,"SELECT value FROM meta WHERE key='candidate_policy'")!=8){db.execSQL("INSERT OR REPLACE INTO meta VALUES ('candidate_policy',8)");bump(db,"sources");}
        db.setTransactionSuccessful();
    }finally{db.endTransaction();}}
    public long beginRefresh(Source source){return beginRefresh(source,System.currentTimeMillis());}
    /** A negative revision means disabled or still within a passive retry deadline. */
    public long beginRefresh(Source source,long now){
        SQLiteDatabase db=db();db.beginTransaction();try{
            if(scalar(db,"SELECT COUNT(*) FROM sources WHERE id=? AND enabled=1 AND retry_at<=?",source.name(),""+now)==0)return -1;
            db.execSQL("UPDATE sources SET requested=requested+1,status='REFRESHING',error='' WHERE id=?",new Object[]{source.name()});
            long revision=scalar(db,"SELECT requested FROM sources WHERE id=?",source.name());db.setTransactionSuccessful();return revision;
        }finally{db.endTransaction();}
    }
    private static final String CHANGED_AT="board_changed:";
    private static final String ADDED_AT="board_added:";
    private static Set<Source> quietBoards(SQLiteDatabase db,long now){
        Set<Source> quiet=EnumSet.noneOf(Source.class);
        try(Cursor c=db.rawQuery("SELECT s.id,m.value,s.success_at FROM sources s JOIN meta m ON m.key=?||s.id WHERE s.enabled=1",new String[]{ADDED_AT})){
            while(c.moveToNext())if(BoardFreshness.quiet(c.getLong(1),c.getLong(2),now))quiet.add(Source.valueOf(c.getString(0)));
        }
        return quiet;
    }
    // Inside the accepted snapshot transaction. Rejected, failed and interrupted requests
    // leave the previous content clock intact. No article text is retained in this table.
    private static void recordBoard(SQLiteDatabase db,Source source,Collection<HotCandidate> items,long at){
        String id=source.name();
        db.execSQL("DELETE FROM board_items WHERE source=? AND retired_at>0 AND retired_at<=?",new Object[]{id,at-BoardFreshness.DAY});
        Set<String> active=new HashSet<>(),retired=new HashSet<>();
        try(Cursor c=db.rawQuery("SELECT headline,retired_at FROM board_items WHERE source=?",new String[]{id})){
            while(c.moveToNext())(c.getLong(1)==0?active:retired).add(c.getString(0));
        }
        if(active.isEmpty()){
            // On an upgrade use the previous committed board as the baseline.
            try(Cursor c=db.rawQuery("SELECT payload FROM candidates WHERE active=1 AND source=?",new String[]{id})){
                while(c.moveToNext())active.add(BoardFreshness.key(parse(c.getString(0))));
            }
            long previous=scalar(db,"SELECT success_at FROM sources WHERE id=?",id);
            long start=active.isEmpty()||previous<=0?at:previous;
            for(String key:active)db.execSQL("INSERT INTO board_items(source,headline,added_at) VALUES(?,?,0)",new Object[]{id,key});
            db.execSQL("INSERT OR REPLACE INTO meta VALUES (?,?)",new Object[]{CHANGED_AT+id,start});
            db.execSQL("INSERT OR REPLACE INTO meta VALUES (?,?)",new Object[]{ADDED_AT+id,start});
        }
        boolean initial=active.isEmpty();
        BoardFreshness.Delta delta=BoardFreshness.compare(items,active,retired);
        if(!delta.changed())return;
        for(String key:delta.removed)db.execSQL("UPDATE board_items SET retired_at=? WHERE source=? AND headline=?",new Object[]{at,id,key});
        for(String key:delta.returned)db.execSQL("UPDATE board_items SET retired_at=0 WHERE source=? AND headline=?",new Object[]{id,key});
        for(String key:delta.added)db.execSQL("INSERT INTO board_items(source,headline,added_at) VALUES(?,?,?)",new Object[]{id,key,initial?0:at});
        db.execSQL("INSERT OR REPLACE INTO meta VALUES (?,?)",new Object[]{CHANGED_AT+id,at});
        if(!delta.added.isEmpty())db.execSQL("INSERT OR REPLACE INTO meta VALUES (?,?)",new Object[]{ADDED_AT+id,at});
    }
    public boolean upsertSnapshot(Source source,long revision,List<HotCandidate> candidates,long at){
        if(candidates.isEmpty()||candidates.size()>500)throw new IllegalArgumentException("Source snapshot size is invalid");
        LinkedHashMap<String,HotCandidate> unique=new LinkedHashMap<>();
        for(HotCandidate candidate:candidates){if(candidate.source!=source)throw new IllegalArgumentException("Mixed source snapshot");unique.putIfAbsent(candidate.id,candidate);}
        SQLiteDatabase db=db();db.beginTransaction();try{
            if(!refreshing(db,source,revision))return false;
            recordBoard(db,source,unique.values(),at);
            db.execSQL("UPDATE candidates SET active=0 WHERE source=?",new Object[]{source.name()});
            for(HotCandidate c:unique.values()){
                long first=scalar(db,"SELECT first_seen FROM candidates WHERE id=?",c.id);
                HotCandidate incoming=c;
                try(Cursor old=db.rawQuery("SELECT payload FROM candidates WHERE id=? AND text_hash=?",new String[]{c.id,c.textHash})){
                    if(old.moveToFirst()){HotCandidate prior=parse(old.getString(0));long age=at-prior.bodyLanguageAt,videoAge=at-prior.videoEvidenceAt;
                        boolean language=c.bodyLanguage==ContentLanguage.Body.UNKNOWN&&prior.bodyLanguage!=ContentLanguage.Body.UNKNOWN&&prior.bodyLanguageAt>0&&age>=0&&age<=BODY_LANGUAGE_TTL;
                        boolean video=!c.video&&prior.videoEvidenceAt>0&&videoAge>=0&&videoAge<=VIDEO_EVIDENCE_TTL;
                        if(language||video)incoming=new HotCandidate(c.source,c.originalUrl,c.title,c.snippet,c.rawHeat,video?prior.video:c.video,c.sourceRank,c.publishedAt,c.observedAt,language?prior.bodyLanguage:c.bodyLanguage,c.sourceTag,language?prior.bodyLanguageAt:c.bodyLanguageAt,video?prior.videoEvidenceAt:c.videoEvidenceAt);
                    }
                }
                ContentValues v=new ContentValues();v.put("id",c.id);v.put("source",source.name());v.put("payload",incoming.json().toString());v.put("text_hash",c.textHash);v.put("first_seen",first==0?at:first);v.put("last_seen",at);v.put("rank",c.sourceRank);v.put("active",1);
                if(db.insertWithOnConflict("candidates",null,v,SQLiteDatabase.CONFLICT_REPLACE)==-1)throw new SQLiteException("Candidate commit failed");
            }
            ContentValues state=new ContentValues();state.put("committed",revision);state.put("success_at",at);state.put("status","READY");state.put("error","");state.put("failures",0);state.put("retry_at",0);db.update("sources",state,"id=?",new String[]{source.name()});
            // Snapshots own their own metadata.
            db.execSQL("DELETE FROM candidates WHERE id IN (SELECT id FROM candidates ORDER BY active DESC,last_seen DESC,id LIMIT -1 OFFSET 5000)");
            bump(db,"sources");db.setTransactionSuccessful();return true;
        }finally{db.endTransaction();}
    }
    public boolean failRefresh(Source source,long revision,String status,String code){
        return failRefresh(source,revision,status,code,0,System.currentTimeMillis());
    }
    private static boolean refreshing(SQLiteDatabase db,Source source,long revision){
        return scalar(db,"SELECT COUNT(*) FROM sources WHERE id=? AND requested=? AND committed<? AND enabled=1 AND status='REFRESHING'",source.name(),""+revision,""+revision)==1;
    }
    /** Worker-side guard before a second acquisition phase reuses a refresh revision. */
    public boolean refreshCurrent(Source source,long revision){return refreshing(db(),source,revision);}
    public boolean failRefresh(Source source,long revision,String status,String code,long serverRetryAt,long now){
        if(!Arrays.asList("OFFLINE","LOGIN_REQUIRED","RATE_LIMITED","UNAVAILABLE").contains(status))throw new IllegalArgumentException("Invalid failure status");
        SQLiteDatabase db=db();db.beginTransaction();try{
            if(!refreshing(db,source,revision))return false;
            int count=(int)Math.min(100,scalar(db,"SELECT failures FROM sources WHERE id=?",source.name())+1);
            ContentValues values=new ContentValues();values.put("status",status);values.put("error",HotCandidate.clean(code,120));values.put("failures",count);
            // Offline does not penalize the next user request after connectivity returns.
            values.put("retry_at",status.equals("OFFLINE")?0:RefreshBackoff.until(count,status.equals("RATE_LIMITED")?429:0,serverRetryAt,now));
            db.update("sources",values,"id=?",new String[]{source.name()});db.setTransactionSuccessful();return true;
        }finally{db.endTransaction();}
    }
    public void cancelRefresh(Source source,long revision){
        db().execSQL("UPDATE sources SET requested=requested+1,status=CASE WHEN success_at>0 THEN 'STALE' ELSE 'EMPTY' END,error='' WHERE id=? AND requested=? AND committed<? AND status='REFRESHING'",new Object[]{source.name(),revision,revision});
    }
    public JSONObject sourceState(Source source){
        long now=System.currentTimeMillis();
        try(Cursor c=db().rawQuery("SELECT requested,committed,success_at,status,error,enabled,retry_at,failures,"
                +"(SELECT value FROM meta WHERE key=?),"
                +"(SELECT count(*) FROM board_items WHERE source=? AND added_at>0 AND added_at>? AND added_at<=?) FROM sources WHERE id=?",
                new String[]{CHANGED_AT+source.name(),source.name(),""+(now-BoardFreshness.DAY),""+now,source.name()})){
        if(!c.moveToFirst())throw new IllegalStateException("Source absent");return new JSONObject().put("requested",c.getLong(0)).put("committed",c.getLong(1)).put("lastSuccessAt",c.getLong(2)).put("status",c.getString(3)).put("error",c.getString(4)).put("enabled",c.getInt(5)!=0).put("retryAt",c.getLong(6)).put("failures",c.getLong(7)).put("lastChangedAt",c.getLong(8)).put("newCount24h",c.getInt(9));
    }catch(JSONException e){throw new IllegalStateException(e);}}
    public void enable(Source source,boolean enabled){SQLiteDatabase db=db();db.beginTransaction();try{ContentValues v=new ContentValues();v.put("enabled",enabled?1:0);if(db.update("sources",v,"id=? AND enabled<>?",new String[]{source.name(),enabled?"1":"0"})>0){
        db.execSQL("UPDATE sources SET requested=requested+1,status=CASE WHEN status='REFRESHING' THEN CASE WHEN success_at>0 THEN 'STALE' ELSE 'EMPTY' END ELSE status END WHERE id=?",new Object[]{source.name()});bump(db,"sources");
    }db.setTransactionSuccessful();}finally{db.endTransaction();}}
    public List<HotCandidate> candidates(int limit,int offset){
        if(limit<1||limit>5000||offset<0)throw new IllegalArgumentException("Invalid page");List<HotCandidate> rows=new ArrayList<>();
        try(Cursor c=db().rawQuery("SELECT c.payload FROM candidates c JOIN sources s ON s.id=c.source WHERE c.active=1 AND s.enabled=1 ORDER BY c.rank,c.last_seen DESC,c.id LIMIT ? OFFSET ?",new String[]{""+limit,""+offset})){
            while(c.moveToNext())rows.add(parse(c.getString(0)));
        }return rows;
    }
    /** Current platform order, independent of recommendation membership and read history. */
    public List<Row> sourceHotRows(Source source){
        if(!HotSourceCatalog.eligible(source))return Collections.emptyList();
        List<Row> rows=new ArrayList<>();
        try(Cursor cursor=db().rawQuery("SELECT payload FROM candidates WHERE source=? AND active=1 ORDER BY rank,last_seen DESC,id",
                new String[]{source.name()})){
            while(cursor.moveToNext()){
                HotCandidate candidate=parse(cursor.getString(0));
                if(HotSourceCatalog.contentEligible(candidate))rows.add(new Row(candidate.id,candidate,""));
            }
        }
        return rows;
    }
    private static HotCandidate parse(String payload){try{return HotCandidate.fromJson(new JSONObject(payload));}catch(JSONException e){throw new IllegalStateException("Stored candidate is invalid",e);}}
    /** Evidence belongs to the exact candidate metadata version that was prefetched. */
    public boolean recordBodyLanguage(String id,String textHash,ContentLanguage.Body language){
        return recordBodyLanguage(id,textHash,language,System.currentTimeMillis());
    }
    public boolean recordBodyLanguage(String id,String textHash,ContentLanguage.Body language,long bodyAt){
        long age=System.currentTimeMillis()-bodyAt;
        if(language==ContentLanguage.Body.UNKNOWN||bodyAt<=0||age<0||age>BODY_LANGUAGE_TTL)return false;
        SQLiteDatabase db=db();db.beginTransaction();try{
            HotCandidate existing;
            try(Cursor c=db.rawQuery("SELECT payload FROM candidates WHERE id=? AND text_hash=? AND active=1",new String[]{id,textHash})){
                if(!c.moveToFirst())return false;existing=parse(c.getString(0));
            }
            if(existing.bodyLanguageAt>bodyAt||existing.bodyLanguage==language&&existing.bodyLanguageAt==bodyAt)return false;
            boolean changed=existing.bodyLanguage!=language;
            HotCandidate updated=new HotCandidate(existing.source,existing.originalUrl,existing.title,existing.snippet,existing.rawHeat,existing.video,existing.sourceRank,existing.publishedAt,existing.observedAt,language,existing.sourceTag,bodyAt,existing.videoEvidenceAt);
            ContentValues value=new ContentValues();value.put("payload",updated.json().toString());
            db.update("candidates",value,"id=? AND text_hash=?",new String[]{id,textHash});if(changed)bump(db,"sources");db.setTransactionSuccessful();return changed;
        }finally{db.endTransaction();}
    }
    /** Positive whole-topic video evidence; never a preference or a blacklist event. */
    public boolean recordVideo(String id,String textHash,long bodyAt){
        return recordTopicType(id,textHash,true,bodyAt);
    }
    /** A verified later primary text body can correct inferred video type, never
     * override source-provided video metadata. Its watermark rejects late positives. */
    public boolean recordTextTopic(String id,String textHash,long bodyAt){
        return recordTopicType(id,textHash,false,bodyAt);
    }
    private boolean recordTopicType(String id,String textHash,boolean video,long bodyAt){
        long age=System.currentTimeMillis()-bodyAt;
        if(bodyAt<=0||age<0||age>VIDEO_EVIDENCE_TTL)return false;
        SQLiteDatabase db=db();db.beginTransaction();try{
            HotCandidate existing;
            try(Cursor c=db.rawQuery("SELECT payload FROM candidates WHERE id=? AND text_hash=? AND active=1",new String[]{id,textHash})){
                if(!c.moveToFirst())return false;existing=parse(c.getString(0));
            }
            if((existing.video&&existing.videoEvidenceAt==0)||existing.videoEvidenceAt>=bodyAt)return false;
            boolean changed=existing.video!=video;
            HotCandidate updated=new HotCandidate(existing.source,existing.originalUrl,existing.title,existing.snippet,existing.rawHeat,video,existing.sourceRank,existing.publishedAt,existing.observedAt,existing.bodyLanguage,existing.sourceTag,existing.bodyLanguageAt,bodyAt);
            ContentValues value=new ContentValues();value.put("payload",updated.json().toString());
            db.update("candidates",value,"id=? AND text_hash=?",new String[]{id,textHash});if(changed)bump(db,"sources");db.setTransactionSuccessful();return changed;
        }finally{db.endTransaction();}
    }
    /** Display and read history are stored as observation facts. */
    public int recordExposed(long snapshot,Collection<String> events,long at){return FeedExposureHistory.exposed(db(),snapshot,events,at);}
    public void recordConsumed(HotCandidate candidate,long at){FeedExposureHistory.consumed(db(),candidate,at);readHistory.mark(candidate,at);}
    public List<Row> unread(List<Row> rows){
        worker();
        return readHistory.unread(rows);
    }
    public Map<String,FeedRefreshOrder.Recent> recentExposure(Collection<Row> rows,long now){return FeedExposureHistory.recent(db(),rows,now);}
    public List<HotCandidate> recordExposedMembers(long snapshot,Collection<String> events,long at){Map<String,HotCandidate> members=new LinkedHashMap<>();FeedExposureHistory.exposed(db(),snapshot,events,at,members);return new ArrayList<>(members.values());}
    public boolean currentCandidate(HotCandidate expected){try(Cursor c=db().rawQuery("SELECT c.payload FROM candidates c JOIN sources s ON s.id=c.source WHERE c.id=? AND c.text_hash=? AND c.active=1 AND s.enabled=1",new String[]{expected.id,expected.textHash})){
        if(!c.moveToFirst())return false;HotCandidate actual=parse(c.getString(0));return HotSourceCatalog.contentEligible(actual)&&ContentLanguage.eligible(actual.title,actual.snippet,actual.bodyLanguage);
    }}
    public static final class Row {
        public final String eventId,reason;
        public final HotCandidate candidate;
        public final int refreshBasePosition;
        public final List<HotCandidate> entries;
        public Row(String eventId,HotCandidate candidate,String reason){this(eventId,candidate,reason,Collections.singletonList(candidate));}
        public Row(String eventId,HotCandidate candidate,String reason,List<HotCandidate> entries){this(eventId,candidate,reason,entries,-1);}
        public Row(String eventId,HotCandidate candidate,String reason,List<HotCandidate> entries,int refreshBasePosition){
            if(refreshBasePosition< -1||refreshBasePosition>=5000)throw new IllegalArgumentException("Invalid feed ordering metadata");
            this.eventId=eventId;this.candidate=candidate;this.reason=reason;
            this.entries=Collections.unmodifiableList(new ArrayList<>(entries));this.refreshBasePosition=refreshBasePosition;
        }
        public Row withRefreshBasePosition(int position){return new Row(eventId,candidate,reason,entries,position);}
        private volatile String encoded;
        public String encoded(){
            String value=encoded;
            if(value==null)encoded=value=payload().toString();
            return value;
        }
        JSONObject payload(){
            JSONObject value=candidate.json();JSONArray sources=new JSONArray();for(HotCandidate entry:entries)sources.put(entry.json());
            try{
                value.put("groupEntries",sources);
                if(refreshBasePosition>=0)value.put("refreshOrderVersion",1).put("refreshBasePosition",refreshBasePosition);
                return value;
            }catch(JSONException ex){throw new IllegalStateException(ex);}
        }
        static Row read(String event,String payload,String reason){
            try{
                JSONObject value=new JSONObject(payload);HotCandidate main=HotCandidate.fromJson(value);
                JSONArray sources=value.optJSONArray("groupEntries");List<HotCandidate> entries=new ArrayList<>();
                if(sources!=null)for(int n=0;n<sources.length();n++)entries.add(HotCandidate.fromJson(sources.getJSONObject(n)));
                if(entries.isEmpty())entries.add(main);
                Object position=value.opt("refreshBasePosition");int base=-1;
                if(value.optInt("refreshOrderVersion")==1&&position instanceof Number){
                    double number=((Number)position).doubleValue();if(number>=0&&number<5000&&number==Math.rint(number))base=(int)number;
                }
                return new Row(event,main,reason,entries,base);
            }catch(JSONException ex){throw new IllegalStateException(ex);}
        }
    }
    /** -1 means inputs changed while inference was running. No stale feed is published. */
    public long commitRanking(long sourceVersion,long at,String mode,String filter,List<Row> rows){
        if(rows.size()>5000)throw new IllegalArgumentException("Feed too large");SQLiteDatabase db=db();db.beginTransaction();try{
            if(scalar(db,"SELECT value FROM meta WHERE key='sources'")!=sourceVersion){db.setTransactionSuccessful();return -1;}
            ContentValues v=new ContentValues();v.put("source_version",sourceVersion);v.put("created_at",at);v.put("mode",mode);v.put("filter",filter);long id=db.insertOrThrow("snapshots",null,v);
            int position=0;for(Row row:unread(rows)){ContentValues item=new ContentValues();item.put("snapshot",id);item.put("position",position++);item.put("event_id",row.eventId);item.put("payload",row.encoded());item.put("reason",HotCandidate.clean(row.reason,120));db.insertOrThrow("snapshot_rows",null,item);}
            long active=scalar(db,"SELECT value FROM meta WHERE key='active_snapshot'");
            if(active>0)db.execSQL("DELETE FROM snapshots WHERE id<>? AND id NOT IN (SELECT id FROM snapshots ORDER BY id DESC LIMIT 2)",new Object[]{active});
            else db.execSQL("DELETE FROM snapshots WHERE id NOT IN (SELECT id FROM snapshots ORDER BY id DESC LIMIT 3)");db.setTransactionSuccessful();return id;
        }finally{db.endTransaction();}
    }
    public List<Row> readSnapshot(long snapshot,int limit,int offset){if(limit<1||limit>200||offset<0)throw new IllegalArgumentException("Invalid feed page");List<Row> rows=new ArrayList<>();try(Cursor c=db().rawQuery("SELECT event_id,payload,reason FROM snapshot_rows WHERE snapshot=? ORDER BY position LIMIT ? OFFSET ?",new String[]{""+snapshot,""+limit,""+offset})){while(c.moveToNext())rows.add(Row.read(c.getString(0),c.getString(1),c.getString(2)));}return rows;}
    /** Explicit user presentation only. No preference/model changes and no activation.
     * -1 requests a fresh ranking when any saved context/member is no longer valid. */
    public long refreshSnapshot(long id,String filter,long now){
        return refreshSnapshot(id,filter,now,null);
    }
    public interface ProgressLookup {long progress(Row row,FeedRefreshOrder.Recent recent,long now);}
    public long refreshSnapshot(long id,String filter,long now,ProgressLookup progress){
        SQLiteDatabase db=db();db.beginTransaction();try{
            JSONObject info=snapshotInfo(id);
            if(info==null||!SourceFilter.source(filter).equals(info.optString("filter"))||info.optLong("sourceVersion")!=version("sources")){db.setTransactionSuccessful();return -1;}
            List<Row> original=new ArrayList<>();int count=info.optInt("count");for(int start=0;start<count;start+=200)original.addAll(readSnapshot(id,200,start));
            Map<String,HotCandidate> allowed=new HashMap<>();for(Row row:CandidateOrder.arrange(candidates(5000,0),false))for(HotCandidate member:row.entries)allowed.put(member.id,member);
            for(Row row:original)for(HotCandidate member:row.entries){HotCandidate current=allowed.get(member.id);if(current==null||!current.json().toString().equals(member.json().toString())){db.setTransactionSuccessful();return -1;}}
            if("newest".equals(info.optString("mode"))){long next=commitRanking(info.optLong("sourceVersion"),now,"newest",filter,unpresented(original,now));db.setTransactionSuccessful();return next;}
            Set<Integer> positions=new HashSet<>();boolean complete=true;for(Row row:original)if(row.refreshBasePosition<0||row.refreshBasePosition>=original.size()||!positions.add(row.refreshBasePosition)){complete=false;break;}
            List<Row> baseline=new ArrayList<>();for(int n=0;n<original.size();n++)baseline.add(complete?original.get(n):original.get(n).withRefreshBasePosition(n));
            Map<String,FeedRefreshOrder.Recent> recent=new HashMap<>(recentExposure(baseline,now));
            if(progress!=null){int lookups=0;for(Row row:baseline){FeedRefreshOrder.Recent seen=recent.get(row.eventId);if(seen==null||++lookups>128)continue;
                try{long proof=progress.progress(row,seen,now);if(proof>Math.max(seen.shownAt,seen.readAt)&&proof<=now)recent.put(row.eventId,new FeedRefreshOrder.Recent(seen.shownAt,seen.readAt,proof));}catch(RuntimeException unavailable){/* Optional derivative evidence cannot interrupt refresh. */}
            }}
            Map<String,Long> delivery=delivered(now);
            for(Row row:baseline){FeedRefreshOrder.Recent seen=recent.get(row.eventId);if(seen!=null&&seen.verifiedProgressAt>Math.max(seen.shownAt,seen.readAt))for(HotCandidate member:row.entries)delivery.remove(member.id);}
            List<Row> ordered=FeedPresentationOrder.arrange(RecommendationWindow.undelivered(unread(FeedRefreshOrder.forRows(baseline,recent,now)),delivery.keySet()),delivery,now);
            boolean changed=original.size()!=ordered.size();for(int n=0;!changed&&n<original.size();n++)if(!original.get(n).eventId.equals(ordered.get(n).eventId)||!original.get(n).candidate.id.equals(ordered.get(n).candidate.id)||original.get(n).entries.size()!=ordered.get(n).entries.size()){changed=true;}
            long result=changed?commitRanking(info.optLong("sourceVersion"),now,info.optString("mode"),filter,ordered):id;
            db.setTransactionSuccessful();return result;
        }finally{db.endTransaction();}
    }
    /** A reserve only changes presentation, after refreshSnapshot has validated membership. */
    public long promoteReserve(long id,String filter,List<Row> preferred,long now){
        if(preferred.isEmpty())return id;
        try{
            JSONObject info=snapshotInfo(id);if(info==null)return -1;
            List<Row> original=new ArrayList<>();for(int start=0;start<info.getInt("count");start+=200)original.addAll(readSnapshot(id,200,start));
            List<Row> eligible=SourceFilter.apply(RecommendationWindow.undelivered(unread(original),delivered(now).keySet()),filter);
            List<Row> promoted=FeedPresentationOrder.arrange(FeedReserve.promotePrepared(eligible,preferred),delivered(now),now);
            if(promoted==eligible)return id;
            Set<String> selected=new HashSet<>();List<Row> ordered=new ArrayList<>();
            // Preserve the complete prepared queue. If a first-screen body fails,
            // its replacement must come from the next prepared screen, not an old
            // visible row near the top of the original ranking.
            for(Row row:promoted){ordered.add(row);selected.add(row.eventId);}
            for(Row row:RecommendationWindow.undelivered(unread(original),delivered(now).keySet()))if(!selected.contains(row.eventId))ordered.add(row);
            boolean unchanged=ordered.size()==original.size();
            for(int n=0;unchanged&&n<ordered.size();n++)unchanged=ordered.get(n).eventId.equals(original.get(n).eventId)&&ordered.get(n).candidate.id.equals(original.get(n).candidate.id)&&ordered.get(n).entries.size()==original.get(n).entries.size();
            if(unchanged)return id;
            return commitRanking(info.getLong("sourceVersion"),now,info.getString("mode"),filter,ordered);
        }catch(JSONException failure){throw new IllegalStateException(failure);}
    }
    /** Recover already ranked bodies from recent snapshots without changing the rotation. */
    public List<Row> recentRefreshRows(String filter,String mode,int limit){
        if(limit<=0)return Collections.emptyList();
        filter=SourceFilter.source(filter);
        SQLiteDatabase db=db();
        List<Long> snapshots=new ArrayList<>();
        try(Cursor cursor=db.rawQuery("SELECT id FROM snapshots WHERE filter=? AND mode=? ORDER BY id DESC LIMIT 8",
                new String[]{filter,mode})){
            while(cursor.moveToNext())snapshots.add(cursor.getLong(0));
        }
        if(snapshots.isEmpty())return Collections.emptyList();
        Set<String> events=new HashSet<>(),members=new HashSet<>();
        List<Row> result=new ArrayList<>();
        for(long snapshot:snapshots){
            for(int offset=0;;offset+=200){
                List<Row> page=readSnapshot(snapshot,200,offset);
                List<Row> eligible=SourceFilter.apply(readHistory.unread(page),filter);
                for(Row row:eligible){
                    if(events.contains(row.eventId)
                            ||members.contains(row.candidate.id)||row.entries.stream().anyMatch(entry->members.contains(entry.id)))continue;
                    events.add(row.eventId);
                    members.add(row.candidate.id);
                    for(HotCandidate entry:row.entries)members.add(entry.id);
                    result.add(row);
                    if(result.size()==limit)return result;
                }
                if(page.size()<200)break;
            }
        }
        return result;
    }

    /** Freeze the verified first screen; language evidence may advance the source version. */
    public long admitPrepared(String mode,String filter,List<Row> ranked,List<Row> target,long now){
        if(target.isEmpty())return -1;
        long sourceVersion=version("sources");
        for(Row row:target)for(HotCandidate member:row.entries)if(!currentCandidate(member))return -1;
        return commitRanking(sourceVersion,now,mode,filter,admissionOrder(ranked,target));
    }
    public static List<Row> admissionOrder(List<Row> ranked,List<Row> target){
        List<Row> ordered=new ArrayList<>(target);
        Set<String> selected=new HashSet<>();
        for(Row row:target)selected.add(row.eventId);
        for(Row row:ranked)if(!selected.contains(row.eventId))ordered.add(row);
        return ordered;
    }
    public long latestSnapshot(){return scalar(db(),"SELECT MAX(id) FROM snapshots");}
    public long activeSnapshot(){long id=scalar(db(),"SELECT value FROM meta WHERE key='active_snapshot'");return scalar(db(),"SELECT COUNT(*) FROM snapshots WHERE id=?",""+id)>0?id:latestSnapshot();}
    public void activateSnapshot(long id){SQLiteDatabase db=db();if(scalar(db,"SELECT COUNT(*) FROM snapshots WHERE id=?",""+id)==0)throw new IllegalArgumentException("Snapshot absent");db.execSQL("INSERT OR REPLACE INTO meta VALUES ('active_snapshot',?)",new Object[]{id});}
    public JSONObject snapshotInfo(long id){try(Cursor c=db().rawQuery("SELECT mode,filter,anchor,offset,created_at,source_version FROM snapshots WHERE id=?",new String[]{""+id})){
        if(!c.moveToFirst())return null;
        return new JSONObject().put("id",id).put("mode",c.getString(0)).put("filter",c.getString(1)).put("anchor",c.getString(2)).put("offset",c.getInt(3)).put("createdAt",c.getLong(4)).put("sourceVersion",c.getLong(5)).put("count",scalar(db(),"SELECT COUNT(*) FROM snapshot_rows WHERE snapshot=?",""+id)).put("position",anchorPosition(id,c.getString(2)));
    }catch(JSONException ex){throw new IllegalStateException(ex);}}
    /** Called once by the foreground owner, before creating any new collection jobs. */
    public void recoverInterruptedRefreshes(){db().execSQL("UPDATE sources SET requested=requested+1,status=CASE WHEN success_at>0 THEN 'STALE' ELSE 'EMPTY' END,error='' WHERE status='REFRESHING'");}
    private int anchorPosition(long snapshot,String anchor){
        if(anchor==null||anchor.isEmpty())return 0;
        try(Cursor exact=db().rawQuery("SELECT position FROM snapshot_rows WHERE snapshot=? AND event_id=?",new String[]{""+snapshot,anchor})){if(exact.moveToFirst())return exact.getInt(0);}
        try(Cursor rows=db().rawQuery("SELECT position,event_id,payload,reason FROM snapshot_rows WHERE snapshot=? ORDER BY position",new String[]{""+snapshot})){
            while(rows.moveToNext())if(EventGroups.matches(Row.read(rows.getString(1),rows.getString(2),rows.getString(3)),anchor))return rows.getInt(0);
        }return 0;
    }
    public void anchor(long snapshot,String eventId,int offset){ContentValues v=new ContentValues();v.put("anchor",eventId);v.put("offset",offset);db().update("snapshots",v,"id=?",new String[]{""+snapshot});}
    public void clearDerivedCache(){SQLiteDatabase db=db();db.beginTransaction();try{db.delete("snapshots",null,null);db.delete("candidates",null,null);db.delete("board_items",null,null);db.delete("meta","key GLOB ? OR key GLOB ?",new String[]{CHANGED_AT+"*",ADDED_AT+"*"});db.delete("article_progress",null,null);db.execSQL("UPDATE sources SET requested=requested+1,status='EMPTY',error='',success_at=0");bump(db,"sources");db.setTransactionSuccessful();}finally{db.endTransaction();}}
    /** Explicit user cleanup only. VACUUM is intentionally never part of scrolling or inference. */
    public boolean reclaimCacheSpace(){
        SQLiteDatabase db=db();if(db.inTransaction())throw new IllegalStateException("Compaction requires a committed transaction");
        try{
            if(!checkpoint(db))return false;
            db.execSQL("VACUUM");
            return checkpoint(db);
        }catch(SQLiteException unavailable){return false;}
    }
    private static boolean checkpoint(SQLiteDatabase db){
        try(Cursor result=db.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)",null)){return result.moveToFirst()&&result.getInt(0)==0;}
    }
}
