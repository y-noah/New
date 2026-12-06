package app.New;

import android.app.*;
import android.content.*;
import android.content.pm.ApplicationInfo;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.graphics.Rect;
import android.os.*;
import android.view.*;
import android.view.accessibility.AccessibilityNodeInfo;
import android.webkit.*;
import android.widget.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import org.json.*;

/** Synthetic supply/cache, real minified controllers and UI. Android APIs only. */
final class ReleaseReadingFlowProbe {
    private final Instrumentation test;
    private Activity home,reader;
    private boolean holdReplayScreen;
    private final Map<Activity,Boolean> replayScreenFlags=new WeakHashMap<>();
    /** Test-only lifecycle observation; decor draw is not a presented body frame. */
    private static final class LaunchTimeline implements Application.ActivityLifecycleCallbacks {
        final java.util.concurrent.atomic.AtomicLongArray times=new java.util.concurrent.atomic.AtomicLongArray(10);
        private View decor;private android.view.ViewTreeObserver.OnDrawListener draw;
        private boolean reader(Activity owner){return owner.getClass().getName().equals("app.New.MainActivity");}
        private void tick(int index){times.compareAndSet(index,0,SystemClock.elapsedRealtime());}
        @Override public void onActivityPreCreated(Activity owner,Bundle state){if(reader(owner))tick(0);}
        @Override public void onActivityCreated(Activity owner,Bundle state){if(!reader(owner))return;tick(1);decor=owner.getWindow().getDecorView();draw=()->{tick(4);decor.post(this::removeDraw);};decor.getViewTreeObserver().addOnDrawListener(draw);}
        // Created is dispatched inside super.onCreate; only PostCreated bounds the full override.
        @Override public void onActivityPostCreated(Activity owner,Bundle state){if(reader(owner))tick(7);}
        @Override public void onActivityStarted(Activity owner){if(reader(owner))tick(2);}
        @Override public void onActivityPostStarted(Activity owner){if(reader(owner))tick(8);}
        @Override public void onActivityPostResumed(Activity owner){if(reader(owner))tick(9);}
        @Override public void onActivityResumed(Activity owner){if(reader(owner))tick(3);}
        @Override public void onActivityPaused(Activity owner){}
        @Override public void onActivityStopped(Activity owner){}
        @Override public void onActivitySaveInstanceState(Activity owner,Bundle state){}
        @Override public void onActivityDestroyed(Activity owner){}
        void removeDraw(){if(decor!=null&&draw!=null&&decor.getViewTreeObserver().isAlive())decor.getViewTreeObserver().removeOnDrawListener(draw);draw=null;}
        JSONObject report(long start,long monitor,long idle)throws JSONException{
            JSONObject result=new JSONObject();String[] names={"preCreateMs","createdMs","startedMs","resumedMs","firstDecorDrawMs","dispatchStartedMs","dispatchEndedMs","postCreatedMs","postStartedMs","postResumedMs"};
            for(int n=0;n<names.length;n++){long value=times.get(n);result.put(names[n],value==0?-1:value-start);}
            return result.put("monitorReturnedMs",monitor==0?-1:monitor-start).put("idleWaitEndedMs",idle==0?-1:idle-start).put("scope","test lifecycle/decor observation; Created is inside super; PostCreated bounds full onCreate; not presented body frame");
        }
    }
    /** Explicit diagnostic only: stack sampling changes scheduling and is never a frame benchmark. */
    private static final class FirstReaderStacks implements AutoCloseable {
        private final List<JSONObject> samples=Collections.synchronizedList(new ArrayList<>());
        private final Thread worker;
        private volatile boolean stopped;
        FirstReaderStacks(long start){
            Thread mainThread=Looper.getMainLooper().getThread();
            worker=new Thread(()->{
                android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
                while(!stopped&&SystemClock.elapsedRealtime()-start<15000&&samples.size()<75){
                    long before=SystemClock.elapsedRealtime();StackTraceElement[] trace=mainThread.getStackTrace();
                    try{JSONArray frames=new JSONArray();for(int n=0;n<Math.min(trace.length,48);n++)frames.put(trace[n].toString());
                        samples.add(new JSONObject().put("elapsedMs",before-start).put("captureMs",SystemClock.elapsedRealtime()-before).put("frames",frames));
                    }catch(JSONException error){throw new IllegalStateException(error);}
                    try{Thread.sleep(200);}catch(InterruptedException end){return;}
                }
            },"first-reader-stack-diagnostic");worker.setDaemon(true);worker.start();
        }
        @Override public void close(){stopped=true;worker.interrupt();try{worker.join(2000);}catch(InterruptedException end){Thread.currentThread().interrupt();}}
        void append(StringBuilder report){synchronized(samples){for(JSONObject sample:samples)report.append("FIRST_READER_STACK ").append(sample).append('\n');}
            report.append("FIRST_READER_STACK_SCOPE test-only main-thread snapshots; sampling changes scheduling; not frame or energy evidence; workerStopped=").append(!worker.isAlive()).append('\n');}
    }
    private void holdReplayScreen(Activity owner){
        if(!holdReplayScreen||owner==null)return;
        ui(()->{Window window=owner.getWindow();if(!replayScreenFlags.containsKey(owner))replayScreenFlags.put(owner,(window.getAttributes().flags&WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)!=0);window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);});
    }
    private void restoreReplayScreens(){
        ui(()->{for(Map.Entry<Activity,Boolean> entry:replayScreenFlags.entrySet()){
            Window window=entry.getKey().getWindow();if(!entry.getValue())window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            if(((window.getAttributes().flags&WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)!=0)!=entry.getValue())throw new IllegalStateException("Replay screen flag not restored");
        }replayScreenFlags.clear();});holdReplayScreen=false;
    }
    private String uncachedLiveUrl="";
    private UiAutomation automation(){return test.getUiAutomation();}
    private int checks,failures;
    private final StringBuilder report=new StringBuilder("MINIFIED FLOW: synthetic Chinese supply and cached bodies; not live-source or personal-quality evidence\n");
    private final List<JSONObject> candidates=new ArrayList<>();
    private final List<String> ids=new ArrayList<>(),hashes=new ArrayList<>();
    private static final String DATABASE="personalized-hot-topics-v1.db";
    ReleaseReadingFlowProbe(Instrumentation test){this.test=test;}
    private Context context(){return test.getTargetContext();}
    private void ui(Runnable action){test.runOnMainSync(action);}
    private void check(boolean ok,String label){checks++;if(!ok)failures++;report.append(ok?"PASS ":"FAIL ").append(label).append('\n');}
    // Match FeedStore's WAL mode: observation must not repeatedly try switching
    // the live application's journal to TRUNCATE while prefetch writes evidence.
    private SQLiteDatabase db(){return SQLiteDatabase.openDatabase(context().getDatabasePath(DATABASE).getPath(),null,SQLiteDatabase.OPEN_READWRITE|SQLiteDatabase.ENABLE_WRITE_AHEAD_LOGGING);}
    private long scalar(String sql){try(SQLiteDatabase db=db();Cursor c=db.rawQuery(sql,null)){return c.moveToFirst()?c.getLong(0):0;}}
    private String string(String sql){try(SQLiteDatabase db=db();Cursor c=db.rawQuery(sql,null)){return c.moveToFirst()?c.getString(0):"";}}
    private static String hash(String text)throws Exception{StringBuilder result=new StringBuilder();for(byte b:MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)))result.append(String.format(Locale.ROOT,"%02x",b&255));return result.toString();}
    private View find(View root,String label){if(root instanceof TextView){String description=String.valueOf(root.getContentDescription());if(label.contentEquals(((TextView)root).getText())||label.equals(description)||label.equals("●")&&Set.of("刷新","查看更新","正在刷新").contains(description))return root;}if(root instanceof ViewGroup)for(int n=0;n<((ViewGroup)root).getChildCount();n++){View found=find(((ViewGroup)root).getChildAt(n),label);if(found!=null)return found;}return null;}
    private <T extends View>T view(View root,Class<T> type){if(type.isInstance(root))return type.cast(root);if(root instanceof ViewGroup)for(int n=0;n<((ViewGroup)root).getChildCount();n++){T found=view(((ViewGroup)root).getChildAt(n),type);if(found!=null)return found;}return null;}
    private boolean shown(String label){boolean[] result={false};ui(()->{View found=find(home.getWindow().getDecorView(),label);result[0]=found!=null&&found.isShown();});return result[0];}
    private void click(String label){ui(()->{if(label.equals("设置")){for(int n=0;n<3;n++){View back=find(home.getWindow().getDecorView(),"返回");if(back==null)break;back.performClick();}}View target=find(home.getWindow().getDecorView(),label);if(target==null||!target.isShown())throw new IllegalStateException("Missing home control: "+label);target.performClick();});test.waitForIdleSync();}
    private void menu(String label)throws Exception{
        long until=SystemClock.elapsedRealtime()+6000;
        while(SystemClock.elapsedRealtime()<until){AccessibilityNodeInfo root=automation().getRootInActiveWindow();if(root!=null)for(AccessibilityNodeInfo node:matching(root,label)){
            if(!node.isVisibleToUser()||!label.contentEquals(node.getText()==null?"":node.getText()))continue;
            if(node.isClickable()&&node.performAction(AccessibilityNodeInfo.ACTION_CLICK)){test.waitForIdleSync();return;}
            Rect rect=new Rect();node.getBoundsInScreen(rect);if(rect.isEmpty())continue;
            long now=SystemClock.uptimeMillis();MotionEvent down=MotionEvent.obtain(now,now,MotionEvent.ACTION_DOWN,rect.centerX(),rect.centerY(),0),up=MotionEvent.obtain(now,now+60,MotionEvent.ACTION_UP,rect.centerX(),rect.centerY(),0);
            try{test.sendPointerSync(down);test.sendPointerSync(up);}finally{down.recycle();up.recycle();}test.waitForIdleSync();return;
        }Thread.sleep(50);}throw new IllegalStateException("Missing visible menu: "+label);
    }
    private List<AccessibilityNodeInfo> matching(AccessibilityNodeInfo root,String label){List<AccessibilityNodeInfo> result=new ArrayList<>();if(root==null)return result;if(root.getText()!=null&&root.getText().toString().contains(label)||root.getContentDescription()!=null&&root.getContentDescription().toString().contains(label))result.add(root);for(int n=0;n<root.getChildCount();n++)result.addAll(matching(root.getChild(n),label));return result;}
    private boolean accessible(String label){for(AccessibilityNodeInfo node:matching(automation().getRootInActiveWindow(),label)){Rect bounds=new Rect();node.getBoundsInScreen(bounds);if(node.isVisibleToUser()&&!bounds.isEmpty())return true;}return false;}
    private void waitText(String label,long ms)throws Exception{long until=SystemClock.elapsedRealtime()+ms;while(SystemClock.elapsedRealtime()<until){if(accessible(label))return;Thread.sleep(100);}throw new IllegalStateException("Visible text timeout: "+label);}
    private void waitHome(long ms)throws Exception{long until=SystemClock.elapsedRealtime()+ms;while(SystemClock.elapsedRealtime()<until){if(shown("设置"))return;Thread.sleep(100);}throw new IllegalStateException("Visible home settings control timeout");}
    private void launch(){home=test.startActivitySync(new Intent().setClassName(context().getPackageName(),"app.New.DiscoveryActivity").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TASK));test.waitForIdleSync();}
    private void waitHomeFocus()throws Exception{long end=SystemClock.elapsedRealtime()+6000;do{boolean[] focused={false};ui(()->focused[0]=home!=null&&!home.isFinishing()&&home.hasWindowFocus());if(focused[0])return;Thread.sleep(40);}while(SystemClock.elapsedRealtime()<end);throw new IllegalStateException("Home did not regain focus after model dialog dismissal");}
    private void seed()throws Exception{
        String[] titles={"合成话题：明星红毯造型讨论","合成话题：手机电池续航与散热测试","合成话题：手机电池老化和充电策略","合成话题：安卓手机功耗与后台管理","合成话题：周末徒步路线与装备","合成话题：家用路由器组网经验"};
        long now=System.currentTimeMillis();
        for(int n=0;n<titles.length;n++){
            // A new URL generation avoids the previous run's real in-memory or
            // reading-history cache winning over freshly written fixture files.
            String url="https://www.v2ex.com/t/"+now+n,snippet=n==0?"合成摘要：娱乐明星活动。":n<4?"合成摘要：分享手机续航、散热和电池使用经验。":"合成摘要：社区交流使用经验。";
            JSONObject value=new JSONObject().put("source","V2EX").put("url",url).put("title",titles[n]).put("snippet",snippet).put("heat","").put("video",false).put("rank",n+1).put("publishedAt",JSONObject.NULL).put("observedAt",now);
            value.put("bodyLanguage","CHINESE").put("bodyLanguageAt",now).put("videoEvidenceAt",now);
            candidates.add(value);ids.add(hash("V2EX\n"+url));hashes.add(hash("hot-title-v2\n"+titles[n]+"\n"+snippet));
        }
        persistSeed(now);
    }
    private void persistSeed(long now)throws Exception{
        try(SQLiteDatabase db=db()){
            db.beginTransaction();try{
                // This package contains only this probe's synthetic data. Never use installprobe.
                for(String table:new String[]{"snapshot_rows","snapshots","candidates","presentations"})db.delete(table,null,null);
                db.execSQL("UPDATE sources SET enabled=0,status='EMPTY',requested=requested+1");
                db.execSQL("UPDATE sources SET enabled=1,status='STALE',success_at=?,retry_at=? WHERE id='V2EX'",new Object[]{now,now+86400000L});
                for(int n=0;n<candidates.size();n++){ContentValues c=new ContentValues();c.put("id",ids.get(n));c.put("source",candidates.get(n).getString("source"));c.put("payload",candidates.get(n).toString());c.put("text_hash",hashes.get(n));c.put("first_seen",now);c.put("last_seen",now);c.put("rank",n+1);c.put("active",1);db.insertOrThrow("candidates",null,c);db.execSQL("UPDATE sources SET enabled=1,status='READY',success_at=?,retry_at=? WHERE id=?",new Object[]{now,now+86400000L,candidates.get(n).getString("source")});}
                db.execSQL("INSERT OR REPLACE INTO meta VALUES ('sources',20),('active_snapshot',0)");
                db.setTransactionSuccessful();
            }finally{db.endTransaction();}
        }
        String namespace=context().getSharedPreferences("article-cache",0).getString("namespace","initial");
        for(int n=0;n<candidates.size();n++){
            String url=candidates.get(n).getString("url");if(url.equals(uncachedLiveUrl))continue;String[] cookie={null};ui(()->cookie[0]=CookieManager.getInstance().getCookie(url));
            context().getSharedPreferences("reading-history",0).edit().remove(url).commit();
            String session=fixtureSession(url,cookie[0]);JSONArray blocks=new JSONArray();
            for(int p=0;p<24;p++)blocks.put(new JSONObject().put("type","text").put("value",p==0?"合成阅读正文起点：这段内容来自独立测试缓存，并非真实平台文章。":"合成正文第"+p+"段：用于检查统一阅读排版、滚动以及返回卡片列表的行为。内容不代表真实新闻或个人推荐效果。").put("images",new JSONArray()).put("links",new JSONArray()));
            JSONObject section=new JSONObject().put("id","flow-body").put("label","合成作者 · 阅读测试").put("answer",false).put("blocks",blocks);
            JSONObject doc=new JSONObject().put("url",url).put("title",candidates.get(n).getString("title")).put("byline","合成作者").put("metadataHash",hashes.get(n)).put("tiebaReplyRevision",TiebaReplyRelations.REVISION).put("hupuBodyRevision",HupuDiscussion.BODY_REVISION).put("sections",new JSONArray().put(section));
            if("TIEBA".equals(candidates.get(n).getString("source"))&&"/hottopic/browse/hottopic".equals(java.net.URI.create(url).getPath())){
                String post="https://tieba.baidu.com/p/"+(99009000000L+n);String[] postCookie={null};ui(()->postCookie[0]=CookieManager.getInstance().getCookie(post));
                JSONObject choice=new JSONObject().put("source","TIEBA").put("title","合成缓存对应帖（仅测试）").put("url",post).put("detail","").put("video",false);
                doc.put("topicResolution",new JSONObject().put("topic",url).put("post",post).put("session",fixtureSession(post,postCookie[0])).put("at",now).put("choices",new JSONArray().put(choice)));
            }
            File root=new File(context().getCacheDir(),"article-bodies-v1");if(!root.isDirectory()&&!root.mkdirs())throw new IOException("Fixture cache directory unavailable");
            try(FileOutputStream out=new FileOutputStream(new File(root,hash(namespace+"\n"+session+"\n"+url)+".json"))){out.write(new JSONObject().put("at",now).put("document",doc).put("related",new JSONArray()).toString().getBytes(StandardCharsets.UTF_8));}
        }
    }
    // Serialization reference for seeding only; does not validate cookie/session policy.
    private String fixtureSession(String url,String raw)throws Exception{
        if(raw==null)raw="";
        java.net.URI uri=java.net.URI.create(url);String host=uri.getHost(),path=uri.getPath();
        if("https".equals(uri.getScheme())&&"www.zhihu.com".equals(host)&&uri.getPort()==-1&&path.matches("/question/[1-9][0-9]*(?:/answer/[1-9][0-9]*)?/?")){
            // Seeding serialization reference only. Account validation is tested separately.
            boolean authenticated=false;
            for(String field:raw.split(";")){String value=field.trim();if(fixtureCookieName(value).equals("z_c0")&&value.indexOf('=')>=0&&!value.substring(value.indexOf('=')+1).trim().isEmpty())authenticated=true;}
            List<String> fields=new ArrayList<>();
            for(String field:raw.split(";")){
                String value=field.trim(),name=fixtureCookieName(value);
                if(name.equals("_xsrf")||name.equals("_zap")||name.equals("_gid")||name.equals("_gat")||name.equals("_ga")||name.startsWith("_ga_")||name.startsWith("_gat_"))continue;
                if(name.matches("Hm_(?:lpvt|lvt)_[a-fA-F0-9]{32}"))continue;
                if(authenticated&&(name.equals("BEC")||name.equals("JOID")||name.equals("osd")||name.equals("SESSIONID")))continue;
                if(!value.isEmpty())fields.add(value);
            }
            fields.sort(Comparator.comparing(ReleaseReadingFlowProbe::fixtureCookieName));
            return hash("zhihu-content-v2;"+String.join("; ",fields));
        }
        boolean tieba="tieba.baidu.com".equals(host)&&(path.matches("/p/\\d+/?")||path.startsWith("/hottopic/"));
        if("www.baidu.com".equals(host)&&"/s".equals(path)||tieba){
            List<String> account=new ArrayList<>();
            for(String field:raw.split(";")){int at=field.indexOf('=');if(at<=0)continue;String name=field.substring(0,at).trim().toUpperCase(Locale.ROOT);if(tieba&&Set.of("BAIDUID","BAIDUID_BFESS","BAIDU_WISE_UID","HMACCOUNT").contains(name))continue;if(name.matches("BDUSS.*|[PS]TOKEN.*|PASSID.*|.*(?:SESSION|AUTH|TOKEN|LOGIN|USER|ACCOUNT).*|.*UID|SID|SSON"))account.add(field.trim());}
            Collections.sort(account);return hash((tieba?"tieba-account-v2;":"baidu-account-v1;")+String.join("; ",account));
        }
        return hash(raw);
    }
    private static String fixtureCookieName(String value){int at=value.indexOf('=');return at>0?value.substring(0,at).trim():value;}
    private long active(){return scalar("SELECT value FROM meta WHERE key='active_snapshot'");}
    private void returnToFeed(){
        ui(()->{for(int n=0;n<4;n++){View back=find(home.getWindow().getDecorView(),"返回");if(back==null)break;back.performClick();}});
        test.waitForIdleSync();
        if(!shown("设置"))throw new IllegalStateException("Replay failed to return from settings to the feed");
    }
    private boolean isolatedReplayTarget(){return Arrays.asList("app.New.flowprobe","app.New.discoveryprobe").contains(context().getPackageName());}
    void runShortHeadlines(){
        try{
            if(!"app.New.discoveryprobe".equals(context().getPackageName()))throw new IllegalStateException("Isolated discovery target required");
            check((context().getApplicationInfo().flags&ApplicationInfo.FLAG_DEBUGGABLE)==0,"short-headline test uses actual minified nondebuggable app");
            holdReplayScreen=true;launchReplay(false);ui(home::finish);test.waitForIdleSync();Thread.sleep(700);home=null;
            JSONObject fixture;try(InputStream in=test.getContext().getAssets().open("observed-short-headlines-20261026.json")){fixture=new JSONObject(new String(in.readAllBytes(),StandardCharsets.UTF_8));}
            JSONArray pool=fixture.getJSONArray("candidates");
            for(int n=0;n<pool.length();n++){JSONObject value=pool.getJSONObject(n);candidates.add(value);ids.add(hash(value.getString("source")+"\n"+value.getString("url")));hashes.add(hash("hot-title-v2\n"+value.getString("title")+"\n"+value.optString("snippet")));}
            check(candidates.size()==6,"six exact public records, not invented headline variants");persistSeed(System.currentTimeMillis());launchReplay(false);
            long until=SystemClock.elapsedRealtime()+10000;while(active()==0&&SystemClock.elapsedRealtime()<until)Thread.sleep(50);long frozen=active();
            check(frozen>0&&scalar("SELECT COUNT(*) FROM snapshot_rows WHERE snapshot="+frozen)==3,"ordinary cold feed displays three events from six short-title records");
            check(scalar("SELECT COUNT(*) FROM snapshot_rows WHERE snapshot="+frozen+" AND json_array_length(payload,'$.groupEntries')=2")==3,"every persisted card preserves both original source entries");
            Set<String> members=new HashSet<>();try(SQLiteDatabase db=db();Cursor cursor=db.rawQuery("SELECT payload FROM snapshot_rows WHERE snapshot=?",new String[]{Long.toString(frozen)})){while(cursor.moveToNext()){JSONObject row=new JSONObject(cursor.getString(0));JSONArray entries=row.getJSONArray("groupEntries");boolean representative=false;for(int n=0;n<entries.length();n++){JSONObject entry=entries.getJSONObject(n);check(members.add(hash(entry.getString("source")+"\n"+entry.getString("url"))),"each public source identity occurs only once");if(row.getString("source").equals(entry.getString("source"))&&row.getString("url").equals(entry.getString("url"))){representative=true;check(row.getString("heat").equals(entry.getString("heat")),"representative retains raw source heat without addition");}}check(representative,"card representative is one of its original source entries");}}
            check(members.equals(new HashSet<>(ids)),"exact six-member source and URL set is conserved");
            String title="香港将上线网约车";waitText(title,10000);screenshot("release-short-headlines.png");
            groupedSourcePicker(title);
            check(accessible("微博 · "+title)&&accessible("百度 · "+title),"grouped picker exposes both original source labels");
            menu("关闭");
        }catch(Throwable error){failures++;report.append("ERROR ").append(android.util.Log.getStackTraceString(error)).append('\n');}
        finally{restoreReplayScreens();ui(()->{if(home!=null&&!home.isFinishing())home.finish();});test.waitForIdleSync();}
        report.append("checks=").append(checks).append(" failures=").append(failures).append('\n');Bundle result=new Bundle();result.putString("stream",report.toString());test.finish(failures==0?Activity.RESULT_OK:Activity.RESULT_CANCELED,result);
    }
    private void groupedSourcePicker(String title)throws Exception{
        ui(()->{
            View card=find(home.getWindow().getDecorView(),title);
            while(card!=null&&!card.isLongClickable()&&card.getParent() instanceof View)card=(View)card.getParent();
            if(card==null||!card.performLongClick())throw new IllegalStateException("Grouped source picker unavailable");
        });
        waitText("选择阅读来源",5000);
        check(!accessible("分开显示这些来源")&&!accessible("平台推荐偏好"),"grouped long press exposes only source choice");
    }
    private AccessibilityNodeInfo accessibleButton(String name)throws Exception{
        AccessibilityNodeInfo target=null;long until=SystemClock.elapsedRealtime()+5000;
        while(target==null&&SystemClock.elapsedRealtime()<until){
            for(AccessibilityNodeInfo node:matching(automation().getRootInActiveWindow(),name)){
                if(!node.isVisibleToUser()||!node.isClickable())continue;
                CharSequence description=node.getContentDescription(),text=node.getText();
                if(name.contentEquals(description==null?"":description)||name.contentEquals(text==null?"":text)){target=node;break;}
            }
            if(target==null)Thread.sleep(50);
        }
        if(target==null)throw new IllegalStateException("Accessible button missing: "+name);
        Rect bounds=new Rect();target.getBoundsInScreen(bounds);float density=context().getResources().getDisplayMetrics().density;
        check("android.widget.Button".contentEquals(target.getClassName())&&target.isFocusable(),"connected button role and keyboard focus: "+name);
        check(bounds.width()>=48*density-1&&bounds.height()>=48*density-1,"connected action has visible 48dp target: "+name);
        check(target.performAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS),"connected accessibility focus accepted: "+name);
        target.performAction(AccessibilityNodeInfo.ACTION_CLEAR_ACCESSIBILITY_FOCUS);
        return target;
    }
    /** Exact public appointment pair through minified cold feed and real menus; no production reflection. */
    void runAppointmentEvent(){
        android.accessibilityservice.AccessibilityServiceInfo priorAccessibility=null;
        try{
            if(!"app.New.discoveryprobe".equals(context().getPackageName()))throw new IllegalStateException("Isolated discovery target required");
            priorAccessibility=automation().getServiceInfo();
            android.accessibilityservice.AccessibilityServiceInfo exploration=automation().getServiceInfo();
            exploration.flags|=android.accessibilityservice.AccessibilityServiceInfo.FLAG_REQUEST_TOUCH_EXPLORATION_MODE;
            automation().setServiceInfo(exploration);
            android.view.accessibility.AccessibilityManager accessibility=(android.view.accessibility.AccessibilityManager)context().getSystemService(Context.ACCESSIBILITY_SERVICE);
            long focusDeadline=SystemClock.elapsedRealtime()+5000;while(!accessibility.isTouchExplorationEnabled()&&SystemClock.elapsedRealtime()<focusDeadline)Thread.sleep(50);
            check(accessibility.isTouchExplorationEnabled(),"touch exploration enabled for actual accessibility focus checks");
            if(!accessibility.isTouchExplorationEnabled())throw new IllegalStateException("Touch exploration unavailable");
            check((context().getApplicationInfo().flags&ApplicationInfo.FLAG_DEBUGGABLE)==0,"appointment test uses minified nondebuggable target");
            holdReplayScreen=true;launchReplay(false);ui(home::finish);test.waitForIdleSync();Thread.sleep(700);home=null;
            JSONObject fixture;try(InputStream in=test.getContext().getAssets().open("fixtures/observed-event-fresh-pairs-20261026.json")){fixture=new JSONObject(new String(in.readAllBytes(),StandardCharsets.UTF_8));}
            JSONArray pairs=fixture.getJSONArray("pairs");
            for(int n=0;n<pairs.length();n++){JSONObject pair=pairs.getJSONObject(n);if(!pair.getJSONObject("left").getString("title").contains("总导演"))continue;
                if(!"same".equals(pair.getString("label")))throw new IllegalStateException("Fixture label changed");
                for(String side:List.of("left","right")){JSONObject value=pair.getJSONObject(side);candidates.add(value);ids.add(hash(value.getString("source")+"\n"+value.getString("url")));hashes.add(hash("hot-title-v2\n"+value.getString("title")+"\n"+value.optString("snippet")));}
            }
            check(candidates.size()==2,"exact two recorded director records retained");persistSeed(System.currentTimeMillis());launchReplay(false);
            long until=SystemClock.elapsedRealtime()+10000;while(active()==0&&SystemClock.elapsedRealtime()<until)Thread.sleep(50);long frozen=active();
            check(frozen>0&&scalar("SELECT COUNT(*) FROM snapshot_rows WHERE snapshot="+frozen)==1,"minified cold feed groups exact appointment into one event");
            JSONObject row=new JSONObject(string("SELECT payload FROM snapshot_rows WHERE snapshot="+frozen+" LIMIT 1"));JSONArray entries=row.getJSONArray("groupEntries");
            Set<String> members=new HashSet<>();boolean representative=false;
            for(int n=0;n<entries.length();n++){JSONObject entry=entries.getJSONObject(n);members.add(hash(entry.getString("source")+"\n"+entry.getString("url")));if(row.getString("source").equals(entry.getString("source"))&&row.getString("url").equals(entry.getString("url"))){representative=true;check(row.getString("heat").equals(entry.getString("heat")),"appointment representative keeps source heat without addition");}}
            check(entries.length()==2&&members.equals(new HashSet<>(ids))&&representative,"appointment retains both exact source identities and valid representative");
            String title=row.getString("title");waitText(title,10000);
            accessibleButton("刷新");
            check(accessibleButton("设置").performAction(AccessibilityNodeInfo.ACTION_CLICK),"connected settings action opens settings");test.waitForIdleSync();waitText("阅读外观",5000);
            check(accessibleButton("返回").performAction(AccessibilityNodeInfo.ACTION_CLICK),"connected back action restores feed");test.waitForIdleSync();waitText(title,5000);
            check(!accessible("话题选项："+title),"connected news card has no three-dot options control");
            groupedSourcePicker(title);
            for(JSONObject candidate:candidates)check(accessible(candidate.getString("title")),"source picker exposes each original title");
            menu("关闭");
            check(accessibleButton("内容来源").performAction(AccessibilityNodeInfo.ACTION_CLICK),"source entry opens directly from home");
            waitText("进入知乎热榜",5000);
            check(accessibleButton("返回").performAction(AccessibilityNodeInfo.ACTION_CLICK),"source entry returns directly to the grouped feed");
            waitText(title,5000);
        }catch(Throwable error){failures++;report.append("ERROR ").append(android.util.Log.getStackTraceString(error)).append('\n');}
        finally{restoreReplayScreens();ui(()->{if(home!=null&&!home.isFinishing())home.finish();});test.waitForIdleSync();if(priorAccessibility!=null)automation().setServiceInfo(priorAccessibility);}
        report.append("scope=exact recorded appointment regression through R8 UI; not independent quality, account or ARM validation\nchecks=").append(checks).append(" failures=").append(failures).append('\n');Bundle result=new Bundle();result.putString("stream",report.toString());test.finish(failures==0?Activity.RESULT_OK:Activity.RESULT_CANCELED,result);
    }
    private void launchReplay(){launchReplay(false);}
    private void launchReplay(boolean activePrefetch){home=test.startActivitySync(new Intent().setClassName(context().getPackageName(),"app.New.DiscoveryActivity").putExtra("test_skip_fetch",!activePrefetch).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TASK));holdReplayScreen(home);test.waitForIdleSync();}
    private void layoutAudit(View root,int[] counts){
        if(root instanceof TextView&&root.isShown()){
            TextView text=(TextView)root;android.text.Layout layout=text.getLayout();Rect visible=new Rect();
            if(text.getText().length()>0&&layout!=null&&text.getGlobalVisibleRect(visible)&&visible.height()>=text.getHeight()-1&&text.getEllipsize()==null){
                counts[0]++;Rect ink=new Rect();String content=layout.getText().toString();
                for(int n=0;n<layout.getLineCount();n++){int start=layout.getLineStart(n),end=layout.getLineEnd(n);while(end>start&&Character.isWhitespace(content.charAt(end-1)))end--;if(start==end)continue;text.getPaint().getTextBounds(content,start,end,ink);int baseline=text.getBaseline()+layout.getLineBaseline(n)-layout.getLineBaseline(0),top=baseline+ink.top,bottom=baseline+ink.bottom;
                    if(top<text.getCompoundPaddingTop()-1||bottom>text.getHeight()-text.getCompoundPaddingBottom()+1){counts[1]++;report.append("CLIPPED_INK ").append(text.getText()).append(" top=").append(top).append(" bottom=").append(bottom).append(" padding=").append(text.getCompoundPaddingTop()).append('/').append(text.getCompoundPaddingBottom()).append(" height=").append(text.getHeight()).append('\n');break;}}
                for(int n=0;n<layout.getLineCount();n++)if(layout.getLineWidth(n)>text.getWidth()-text.getCompoundPaddingLeft()-text.getCompoundPaddingRight()+1){counts[1]++;report.append("WIDE_TEXT ").append(text.getText()).append('\n');break;}
            }
        }
        if(root instanceof ViewGroup)for(int n=0;n<((ViewGroup)root).getChildCount();n++)layoutAudit(((ViewGroup)root).getChildAt(n),counts);
    }
    private void layoutCapture(String theme,String page)throws Exception{
        Thread.sleep(350);int[] counts={0,0};Activity owner=reader!=null?reader:home;ui(()->layoutAudit(owner.getWindow().getDecorView(),counts));
        check(counts[0]>0&&counts[1]==0,"fully visible native text fits its measured control: "+page+" count="+counts[0]);screenshot("release-layout-"+theme+"-"+page+".png");
    }
    private void layoutMenu(String label)throws Exception{
        for(int attempt=0;attempt<12;attempt++){
            if(accessible(label)){menu(label);return;}
            AccessibilityNodeInfo root=automation().getRootInActiveWindow(),scroll=null;
            java.util.ArrayDeque<AccessibilityNodeInfo> queue=new java.util.ArrayDeque<>();if(root!=null)queue.add(root);
            while(!queue.isEmpty()){AccessibilityNodeInfo node=queue.removeFirst();if(node.isScrollable()&&node.isVisibleToUser()){scroll=node;break;}for(int n=0;n<node.getChildCount();n++){AccessibilityNodeInfo child=node.getChild(n);if(child!=null)queue.addLast(child);}}
            if(scroll==null||!scroll.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD))break;test.waitForIdleSync();Thread.sleep(100);
        }
        throw new IllegalStateException("Unreachable layout action: "+label);
    }
    private WebView layoutReader(View root){if(root instanceof WebView){String url=((WebView)root).getUrl();if(url!=null&&url.startsWith("https://new.invalid/"))return (WebView)root;}if(root instanceof ViewGroup)for(int n=0;n<((ViewGroup)root).getChildCount();n++){WebView found=layoutReader(((ViewGroup)root).getChildAt(n));if(found!=null)return found;}return null;}
    private JSONObject layoutDom(WebView web)throws Exception{
        long deadline=SystemClock.elapsedRealtime()+6000;
        do{java.util.concurrent.CountDownLatch done=new java.util.concurrent.CountDownLatch(1);String[] raw={null};boolean[] enabled={false};
            ui(()->{enabled[0]=web.getSettings().getJavaScriptEnabled();web.getSettings().setJavaScriptEnabled(true);web.evaluateJavascript("JSON.stringify({width:document.documentElement.clientWidth,scrollWidth:document.documentElement.scrollWidth,body:!!document.body&&document.body.innerText.includes('合成阅读正文起点'),expanded:!!document.body&&document.body.innerText.includes('合成正文第3段')})",value->{raw[0]=value;web.getSettings().setJavaScriptEnabled(enabled[0]);done.countDown();});});
            if(!done.await(2,java.util.concurrent.TimeUnit.SECONDS)){ui(()->web.getSettings().setJavaScriptEnabled(enabled[0]));throw new IllegalStateException("Layout DOM callback timeout");}
            if(raw[0]!=null&&!raw[0].equals("null")){JSONObject result=new JSONObject(new JSONArray("["+raw[0]+"]").getString(0));if(result.optBoolean("body")&&result.optInt("width")>0)return result;}Thread.sleep(100);
        }while(SystemClock.elapsedRealtime()<deadline);throw new IllegalStateException("Layout DOM navigation timeout");
    }
    void runLayout(Bundle args){
        android.content.SharedPreferences appearance=context().getSharedPreferences("appearance",0);boolean hadMode=appearance.contains("mode");int previousMode=appearance.getInt("mode",0);String theme=args.getString("theme","dark");
        android.content.SharedPreferences readerPrefs=context().getSharedPreferences("MainActivity",0);boolean hadFont=readerPrefs.contains("font");int previousFont=readerPrefs.getInt("font",19);
        try{
            if(!isolatedReplayTarget()||!Arrays.asList("dark","light").contains(theme))throw new IllegalStateException("Isolated layout target/theme required");
            check((context().getApplicationInfo().flags&ApplicationInfo.FLAG_DEBUGGABLE)==0,"layout target is actual minified nondebuggable app");
            appearance.edit().putInt("mode",theme.equals("dark")?2:1).commit();readerPrefs.edit().putInt("font",28).commit();holdReplayScreen=true;launchReplay(false);waitHome(10000);ui(home::finish);test.waitForIdleSync();Thread.sleep(700);home=null;
            seed();launchReplay(false);waitText(candidates.get(0).getString("title"),10000);
            report.append("LAYOUT theme=").append(theme).append(" widthDp=").append(home.getResources().getConfiguration().screenWidthDp).append(" fontScale=").append(home.getResources().getConfiguration().fontScale).append(" readerFont=").append(readerPrefs.getInt("font",19)).append('\n');
            layoutCapture(theme,"home");click("设置");layoutCapture(theme,"settings");
            layoutMenu("缓存与存储");layoutCapture(theme,"storage");click("返回");click("返回");
            click("内容来源");layoutCapture(theme,"sources-top");
            ui(()->{ListView list=view(home.getWindow().getDecorView(),ListView.class);if(list==null)throw new IllegalStateException("Source list absent");list.setSelection(list.getCount()-1);});test.waitForIdleSync();layoutCapture(theme,"sources-bottom");returnToFeed();
            Instrumentation.ActivityMonitor monitor=test.addMonitor("app.New.MainActivity",null,false);
            try{ui(()->{View target=find(home.getWindow().getDecorView(),candidates.get(0).optString("title"));while(target!=null&&!target.isClickable())target=(View)target.getParent();if(target==null)throw new IllegalStateException("Layout card absent");target.performClick();});reader=test.waitForMonitorWithTimeout(monitor,12000);}finally{test.removeMonitor(monitor);}
            if(reader==null)throw new IllegalStateException("Layout reader absent");holdReplayScreen(reader);waitText("合成阅读正文起点",15000);
            WebView[] web={null};ui(()->web[0]=layoutReader(reader.getWindow().getDecorView()));if(web[0]==null)throw new IllegalStateException("Own rendered reader absent");
            JSONObject folded=layoutDom(web[0]);check(folded.getBoolean("body")&&folded.getInt("width")>0&&folded.getInt("scrollWidth")<=folded.getInt("width")+1,"folded cached text body has no document-wide horizontal overflow");report.append("FOLDED_DOM ").append(folded).append('\n');layoutCapture(theme,"reader-folded");
            layoutMenu("1 · 展开阅读 ↓");JSONObject expanded;long expandedDeadline=SystemClock.elapsedRealtime()+8000;do{expanded=layoutDom(web[0]);if(expanded.optBoolean("expanded"))break;Thread.sleep(100);}while(SystemClock.elapsedRealtime()<expandedDeadline);check(expanded.getBoolean("expanded")&&expanded.getInt("scrollWidth")<=expanded.getInt("width")+1,"actual expand retains full body without document-wide horizontal overflow");report.append("EXPANDED_DOM ").append(expanded).append('\n');ui(()->web[0].scrollTo(0,0));layoutCapture(theme,"reader-expanded");
        }catch(Throwable error){failures++;report.append("ERROR ").append(error.getClass().getSimpleName()).append(':').append(error.getMessage()).append('\n');dump(automation().getRootInActiveWindow(),0);try{screenshot("release-layout-"+theme+"-failure.png");}catch(Exception ignored){}}
        finally{restoreReplayScreens();ui(()->{if(reader!=null)reader.finish();if(home!=null)home.finish();});test.waitForIdleSync();android.content.SharedPreferences.Editor restore=appearance.edit();if(hadMode)restore.putInt("mode",previousMode);else restore.remove("mode");restore.commit();check(appearance.contains("mode")==hadMode&&appearance.getInt("mode",0)==previousMode,"layout probe restores original appearance mode");android.content.SharedPreferences.Editor fontRestore=readerPrefs.edit();if(hadFont)fontRestore.putInt("font",previousFont);else fontRestore.remove("font");fontRestore.commit();check(readerPrefs.contains("font")==hadFont&&readerPrefs.getInt("font",19)==previousFont,"layout probe restores original reading font");}
        report.append("checks=").append(checks).append(" failures=").append(failures).append('\n');Bundle result=new Bundle();result.putString("stream",report.toString());test.finish(failures==0?Activity.RESULT_OK:Activity.RESULT_CANCELED,result);
    }
    /** Seeded body hashes with real app-created account scopes and natural exposure.
     * Uses only Android/SQLite APIs; no reference to minified production classes. */
    void runFollowup(){
        try{
            if(!isolatedReplayTarget())throw new IllegalStateException("Dedicated flow package required");
            check((context().getApplicationInfo().flags&ApplicationInfo.FLAG_DEBUGGABLE)==0,"follow-up target is genuinely minified and non-debuggable");
            launch();waitHome(10000);long retained=active();report.append("FOLLOWUP_RETAINED snapshot=").append(retained).append(" rows=").append(scalar("SELECT COUNT(*) FROM snapshot_rows WHERE snapshot="+retained)).append(" neverExposed=").append(scalar("SELECT COUNT(*) FROM snapshot_rows s WHERE s.snapshot="+retained+" AND NOT EXISTS (SELECT 1 FROM feed_exposure e WHERE e.key='event:'||s.event_id AND e.shown_at>0)")).append('\n');ui(home::finish);test.waitForIdleSync();Thread.sleep(500);home=null;
            seed();long now=System.currentTimeMillis();
            for(int n=6;n<30;n++){String title="离线后续报道候选第"+n+"项";candidates.add(new JSONObject(candidates.get(0).toString()).put("title",title).put("rank",n+1));ids.add("");hashes.add(hash("hot-title-v2\n"+title+"\n"+candidates.get(n).getString("snippet")));}
            for(int n=0;n<candidates.size();n++){String url="https://www.thepaper.cn/newsDetail_forward_"+(now+n+1000),title=candidates.get(n).getString("title")+" · 轮次"+now;candidates.get(n).put("source","THEPAPER").put("url",url).put("title",title);ids.set(n,hash("THEPAPER\n"+url));hashes.set(n,hash("hot-title-v2\n"+title+"\n"+candidates.get(n).getString("snippet")));}
            // Let the production grouper accept the pair, so automatic pending
            // rankings preserve it instead of replacing a test-injected grouping.
            candidates.get(29).put("title",candidates.get(0).getString("title")).put("snippet",candidates.get(0).getString("snippet"));hashes.set(29,hashes.get(0));
            persistSeed(now);launch();waitHome(10000);waitText(candidates.get(0).getString("title"),10000);long initial=active();
            ui(home::finish);test.waitForIdleSync();Thread.sleep(500);home=null;
            JSONObject merged=new JSONObject(string("SELECT payload FROM snapshot_rows WHERE snapshot="+initial+" ORDER BY position LIMIT 1"));JSONArray members=merged.getJSONArray("groupEntries");
            check(members.length()==2,"production grouping retains both same-headline article URLs in the actual representative event");
            JSONObject after=merged,before=members.getJSONObject(0).getString("url").equals(after.getString("url"))?members.getJSONObject(1):members.getJSONObject(0);
            String beforeId=hash(before.getString("source")+"\n"+before.getString("url")),afterId=hash(after.getString("source")+"\n"+after.getString("url"));
            String event=string("SELECT event_id FROM snapshot_rows WHERE snapshot="+initial+" ORDER BY position LIMIT 1");
            try(SQLiteDatabase db=db()){db.execSQL("DELETE FROM article_progress WHERE identity IN (?,?)",new Object[]{beforeId,afterId});db.execSQL("DELETE FROM feed_exposure WHERE key IN (?,?)",new Object[]{"member:"+beforeId,"member:"+afterId});}
            launch();waitHome(10000);waitText(after.getString("title"),10000);long until=SystemClock.elapsedRealtime()+10000;
            while(SystemClock.elapsedRealtime()<until&&scalar("SELECT COUNT(*) FROM article_progress WHERE identity IN ('"+beforeId+"','"+afterId+"') AND presented_at>0")<2)Thread.sleep(50);
            check(scalar("SELECT COUNT(*) FROM article_progress WHERE identity IN ('"+beforeId+"','"+afterId+"') AND presented_at>0")==2,"actual accepted group dwell captures both article account scopes without seeding cookies or scope keys");
            String beforeScope=string("SELECT scope FROM article_progress WHERE identity='"+beforeId+"' ORDER BY presented_at DESC LIMIT 1"),afterScope=string("SELECT scope FROM article_progress WHERE identity='"+afterId+"' ORDER BY presented_at DESC LIMIT 1");
            long shown=Math.max(scalar("SELECT MAX(presented_at) FROM article_progress WHERE identity='"+beforeId+"'"),scalar("SELECT MAX(presented_at) FROM article_progress WHERE identity='"+afterId+"'"));Thread.sleep(30);long fresh=System.currentTimeMillis();
            String old=followupBody(beforeId,beforeScope,shown-1000,shown-2000,false).toString(),updated=followupBody(afterId,afterScope,fresh-1,fresh-2,true).toString();
            try(SQLiteDatabase db=db()){
                db.execSQL("UPDATE article_progress SET baseline=?,latest=?,latest_at=?,verified_at=0,touched_at=?,bytes=? WHERE identity=? AND scope=?",new Object[]{old,old,shown-1000,fresh,old.length()*2,beforeId,beforeScope});
                db.execSQL("UPDATE article_progress SET latest=?,latest_at=?,verified_at=0,touched_at=?,bytes=? WHERE identity=? AND scope=?",new Object[]{updated,fresh-1,fresh,updated.length(),afterId,afterScope});
            }
            long original=active(),profile=scalar("SELECT value FROM meta WHERE key='profile'");
            report.append("FOLLOWUP_READY original=").append(original).append(" latest=").append(scalar("SELECT MAX(id) FROM snapshots")).append(" group=").append(event).append(" shown=").append(shown).append(" modified=").append(fresh-2).append(" members=").append(string("SELECT json_array_length(payload,'$.groupEntries') FROM snapshot_rows WHERE snapshot="+original+" ORDER BY position LIMIT 1")).append('\n');
            check(scalar("SELECT COUNT(*) FROM article_progress WHERE identity IN ('"+beforeId+"','"+afterId+"') AND verified_at>0")==0,"fixture has no same-article revision shortcut; cross-URL body comparison is required");
            click(shown("查看更新")?"查看更新":"刷新");until=SystemClock.elapsedRealtime()+10000;while(active()==original&&SystemClock.elapsedRealtime()<until)Thread.sleep(50);long refreshed=active();
            report.append("FOLLOWUP_ACCEPTED snapshot=").append(refreshed).append(" first=").append(string("SELECT event_id FROM snapshot_rows WHERE snapshot="+refreshed+" ORDER BY position LIMIT 1")).append(" member=").append(string("SELECT json_extract(payload,'$.url') FROM snapshot_rows WHERE snapshot="+refreshed+" ORDER BY position LIMIT 1")).append('\n');
            check(refreshed!=original&&event.equals(string("SELECT event_id FROM snapshot_rows WHERE snapshot="+refreshed+" ORDER BY position LIMIT 1")),"real R8 refresh retains the evidenced follow-up ahead of unseen peers in the same quality band");
            check(after.getString("url").equals(string("SELECT json_extract(payload,'$.url') FROM snapshot_rows WHERE snapshot="+refreshed+" ORDER BY position LIMIT 1"))&&shown(after.getString("title")),"promoted visible card uses the new report URL and title");
            until=SystemClock.elapsedRealtime()+10000;while(scalar("SELECT MAX(shown_at) FROM feed_exposure WHERE key='member:"+afterId+"'")<=fresh&&SystemClock.elapsedRealtime()<until)Thread.sleep(50);
            check(scalar("SELECT MAX(shown_at) FROM feed_exposure WHERE key='member:"+afterId+"'")>fresh,"actual refreshed dwell consumes the follow-up through normal exposure persistence");
            long unseen=scalar("SELECT COUNT(*) FROM snapshot_rows s WHERE s.snapshot="+refreshed+" AND NOT EXISTS (SELECT 1 FROM feed_exposure e WHERE e.key='event:'||s.event_id AND e.shown_at>0)");report.append("FOLLOWUP_UNSEEN_AFTER_DWELL ").append(unseen).append('\n');check(unseen>0,"this run has genuinely unseen alternatives after consuming the follow-up, independent of retained prior fixtures");
            click(shown("查看更新")?"查看更新":"刷新");until=SystemClock.elapsedRealtime()+10000;while(active()==refreshed&&SystemClock.elapsedRealtime()<until)Thread.sleep(50);
            check(!event.equals(string("SELECT event_id FROM snapshot_rows WHERE snapshot="+active()+" ORDER BY position LIMIT 1")),"a consumed follow-up cannot repeatedly bypass cooldown on the next real refresh");
        }catch(Throwable error){failures++;report.append("ERROR ").append(android.util.Log.getStackTraceString(error)).append('\n');}
        finally{ui(()->{if(home!=null&&!home.isFinishing())home.finish();});test.waitForIdleSync();}
        report.append("checks=").append(checks).append(" failures=").append(failures).append('\n');Bundle result=new Bundle();result.putString("stream",report.toString());test.finish(failures==0?Activity.RESULT_OK:Activity.RESULT_CANCELED,result);
    }
    private JSONObject followupBody(String identity,String scope,long acquired,long modified,boolean update)throws Exception{
        JSONArray body=new JSONArray(),marked=new JSONArray();for(int n=0;n<(update?428:300);n++){body.put(Integer.toHexString(n));if(update&&n>=300)marked.put(Integer.toHexString(n));}
        return new JSONObject().put("version","marked-body-revision-v1").put("identity",identity).put("scope",scope).put("acquiredAt",acquired).put("modifiedAt",modified).put("body",body).put("marked",marked);
    }
    private String discussionProse(int seed){Random random=new Random(seed);StringBuilder text=new StringBuilder();for(int n=0;n<300;n++)text.append((char)(0x4e00+random.nextInt(3000)));return text.toString();}
    /** Serialized synthetic body only: production decoder/fingerprinter must derive its own proof. */
    private File discussionBody(JSONObject candidate,String metadata,long acquired,long replyAt)throws Exception{
        String url=candidate.getString("url"),namespace=context().getSharedPreferences("article-cache",0).getString("namespace","initial");String[] cookie={null};ui(()->cookie[0]=CookieManager.getInstance().getCookie(url));
        boolean hupu="HUPU".equals(candidate.getString("source")),tieba="TIEBA".equals(candidate.getString("source"));String mainId=tieba?"tieba-post-"+hash("synthetic-main").substring(0,24):hupu?"hupu-main-"+java.net.URI.create(url).getPath().replace("/","").replace(".html",""):"v2ex-main";
        JSONObject main=new JSONObject().put("id",mainId).put("label","正文").put("answer",false).put("blocks",new JSONArray().put(new JSONObject().put("type","text").put("value",discussionProse(1)).put("images",new JSONArray()).put("links",new JSONArray())));JSONArray sections=new JSONArray().put(main);
        if(replyAt>0)sections.put(new JSONObject().put("id",hupu?"hupu-reply-90001":"v2ex-r_90001").put("label","回复").put("answer",false).put("sourceReplyEvidence",new JSONObject().put("version",hupu?"hupu-reply-created-v1":"v2ex-reply-created-v1").put("createdAt",replyAt)).put("blocks",new JSONArray().put(new JSONObject().put("type","text").put("value","【最新进展】"+discussionProse(2)).put("images",new JSONArray()).put("links",new JSONArray()))));
        if(tieba){
            if(replyAt>0)sections.remove(1);
            String parent="tieba-post-"+hash("post_content_154074790043").substring(0,24);
            sections.put(new JSONObject().put("id",parent).put("sourcePostId","154074790043").put("label","回复").put("answer",false).put("blocks",new JSONArray().put(new JSONObject().put("type","text").put("value",discussionProse(3)).put("images",new JSONArray()).put("links",new JSONArray()))));
            if(replyAt>0)sections.put(new JSONObject().put("id","tieba-post-"+hash("lzl:154076383836").substring(0,24)).put("label","回复").put("answer",false).put("nestedReply",true).put("parentSectionId",parent).put("sourceReplyEvidence",new JSONObject().put("version","tieba-child-created-v1").put("createdAt",replyAt)).put("blocks",new JSONArray().put(new JSONObject().put("type","text").put("value","【最新进展】"+discussionProse(2)).put("images",new JSONArray()).put("links",new JSONArray()))));
        }
        JSONObject document=new JSONObject().put("url",url).put("title",candidate.getString("title")).put("metadataHash",metadata).put("discussionPage",1).put("sections",sections);
        if(hupu)document.put("hupuBodyRevision",HupuDiscussion.BODY_REVISION);
        if(tieba)document.put("tiebaReplyRevision",4).put("virtualDiscussion",true);
        File root=new File(context().getCacheDir(),"article-bodies-v1");if(!root.isDirectory()&&!root.mkdirs())throw new IOException("Discussion cache directory unavailable");
        File file=new File(root,hash(namespace+"\n"+fixtureSession(url,cookie[0])+"\n"+url)+".json");try(FileOutputStream out=new FileOutputStream(file)){out.write(new JSONObject().put("at",acquired).put("document",document).put("related",new JSONArray()).toString().getBytes(StandardCharsets.UTF_8));}return file;
    }
    /** Two independent process phases preserve real scopes/exposures while replacing a synthetic disk body.
     * The host force-stops ONLY this isolated package between phases to discard static memory cache. */
    void runDiscussionProgress(boolean verify){runDiscussionProgress(verify,false);}
    void runDiscussionProgress(boolean verify,boolean hupu){runDiscussionProgress(verify,hupu,false);}
    void runTiebaDiscussionProgress(boolean verify){runDiscussionProgress(verify,false,true);}
    private void runDiscussionProgress(boolean verify,boolean hupu,boolean tieba){
        try{
            if(!isolatedReplayTarget())throw new IllegalStateException("Dedicated isolated flow package required");
            check((context().getApplicationInfo().flags&ApplicationInfo.FLAG_DEBUGGABLE)==0,"discussion target is non-debuggable/minified; Android APIs and serialized body fixtures only");
            String evidenceVersion=tieba?"marked-tieba-child-v1":"marked-new-reply-v1";
            android.content.SharedPreferences state=context().getSharedPreferences(tieba?"release-tieba-discussion-progress-probe":hupu?"release-hupu-discussion-progress-probe":"release-discussion-progress-probe",0);
            if(!verify){
                launch();waitHome(10000);ui(home::finish);test.waitForIdleSync();Thread.sleep(500);home=null;
                seed();long now=System.currentTimeMillis();
                for(int n=6;n<30;n++){String title="离线讨论刷新候选第"+n+"项",url="https://www.v2ex.com/t/"+(now+n+1000);candidates.add(new JSONObject(candidates.get(0).toString()).put("url",url).put("title",title).put("rank",n+1));ids.add(hash("V2EX\n"+url));hashes.add("");}
                for(int n=0;n<candidates.size();n++){JSONObject candidate=candidates.get(n);candidate.put("title",candidate.getString("title")+" · 轮次"+now);hashes.set(n,hash("hot-title-v2\n"+candidate.getString("title")+"\n"+candidate.getString("snippet")));}
                if(hupu)for(int n=0;n<candidates.size();n++){String url="https://bbs.hupu.com/"+(now+n+1000)+".html";candidates.get(n).put("source","HUPU").put("url",url);ids.set(n,hash("HUPU\n"+url));}
                if(tieba)for(int n=0;n<candidates.size();n++){String url="https://tieba.baidu.com/p/"+(now+n+1000);candidates.get(n).put("source","TIEBA").put("url",url);ids.set(n,hash("TIEBA\n"+url));}
                persistSeed(now);discussionBody(candidates.get(0),hashes.get(0),now,0);
                launch();waitHome(10000);waitText(candidates.get(0).getString("title"),10000);String identity=ids.get(0);long until=SystemClock.elapsedRealtime()+15000;
                while(SystemClock.elapsedRealtime()<until&&scalar("SELECT COUNT(*) FROM article_progress WHERE identity='"+identity+"' AND presented_at>0 AND baseline<>'' AND json_extract(baseline,'$.discussion.version')='"+evidenceVersion+"'")==0)Thread.sleep(50);
                check(scalar("SELECT COUNT(*) FROM article_progress WHERE identity='"+identity+"' AND presented_at>0 AND baseline<>'' AND json_extract(baseline,'$.modifiedAt')=0")==1,"actual R8 preloader and natural visible-card dwell establish a scoped main-only hash baseline without invented source time");
                long original=active(),shown=scalar("SELECT MAX(presented_at) FROM article_progress WHERE identity='"+identity+"'");String event=string("SELECT event_id FROM snapshot_rows WHERE snapshot="+original+" AND json_extract(payload,'$.url')='"+candidates.get(0).getString("url")+"'");
                click(shown("查看更新")?"查看更新":"刷新");until=SystemClock.elapsedRealtime()+10000;while(active()==original&&SystemClock.elapsedRealtime()<until)Thread.sleep(50);long cooled=active();
                check(cooled!=original&&!event.equals(string("SELECT event_id FROM snapshot_rows WHERE snapshot="+cooled+" ORDER BY position LIMIT 1")),"actual update dot cools the naturally exposed thread behind unseen same-band content");
                check(scalar("SELECT position FROM snapshot_rows WHERE snapshot="+cooled+" AND event_id='"+event+"'")>=8,"target thread is outside the initial viewport before the independent update phase");
                check(scalar("SELECT COUNT(*) FROM article_progress WHERE identity='"+identity+"' AND verified_at>0")==0,"seed phase has no injected progress proof");
                state.edit().putString("candidate",candidates.get(0).toString()).putString("identity",identity).putString("metadata",hashes.get(0)).putString("event",event).putLong("shown",shown).putLong("cooled",cooled).commit();
            }else{
                String identity=state.getString("identity",""),event=state.getString("event","");if(!identity.matches("[0-9a-f]{64}")||event.isEmpty())throw new IllegalStateException("Completed seed phase required");
                JSONObject candidate=new JSONObject(state.getString("candidate",""));long shown=state.getLong("shown",0),cooled=state.getLong("cooled",0),replyAt=System.currentTimeMillis()/1000*1000;
                if(replyAt<=shown){Thread.sleep(1100);replyAt=System.currentTimeMillis()/1000*1000;}if(replyAt<=shown)throw new IllegalStateException("New reply must follow real exposure");
                long acquired=System.currentTimeMillis();File body=discussionBody(candidate,state.getString("metadata",""),acquired,replyAt);long inode=android.system.Os.stat(body.getPath()).st_ino;
                check(active()==cooled&&scalar("SELECT COUNT(*) FROM article_progress WHERE identity='"+identity+"' AND verified_at>0")==0,"independent phase starts from the cooled snapshot and no derivative proof");
                launch();waitHome(10000);long until=SystemClock.elapsedRealtime()+15000;
                while(SystemClock.elapsedRealtime()<until&&scalar("SELECT COUNT(*) FROM article_progress WHERE identity='"+identity+"' AND verified_at>"+shown)==0)Thread.sleep(50);
                check(scalar("SELECT COUNT(*) FROM article_progress WHERE identity='"+identity+"' AND verified_at="+replyAt+" AND latest_at="+acquired+" AND json_extract(latest,'$.version')='"+evidenceVersion+"'")==1,"real R8 disk decoder, preloader observer and fingerprint worker derive new-reply proof without seeded hashes or scalar proof");
                check(active()==cooled&&scalar("SELECT MAX(presented_at) FROM article_progress WHERE identity='"+identity+"'")==shown,"preparing an offscreen updated body changes neither active list nor actual presentation baseline");
                click(shown("查看更新")?"查看更新":"刷新");until=SystemClock.elapsedRealtime()+10000;while(active()==cooled&&SystemClock.elapsedRealtime()<until)Thread.sleep(50);long accepted=active();waitText(candidate.getString("title"),10000);
                check(accepted!=cooled&&event.equals(string("SELECT event_id FROM snapshot_rows WHERE snapshot="+accepted+" ORDER BY position LIMIT 1")),"real R8 dot and scoped prefilter promote the updated discussion at its original interest quality");
                until=SystemClock.elapsedRealtime()+10000;while(SystemClock.elapsedRealtime()<until&&scalar("SELECT COUNT(*) FROM article_progress WHERE identity='"+identity+"' AND presented_at>="+replyAt+" AND verified_at=0")==0)Thread.sleep(50);
                check(scalar("SELECT COUNT(*) FROM article_progress WHERE identity='"+identity+"' AND presented_at>="+replyAt+" AND verified_at=0")==1,"actual renewed visible-card dwell consumes the proof rather than repeatedly promoting it");
                check(scalar("SELECT COUNT(*) FROM snapshot_rows s WHERE snapshot="+accepted+" AND NOT EXISTS (SELECT 1 FROM feed_exposure e WHERE e.key='event:'||s.event_id AND e.shown_at>0)")>0,"an unseen alternative remains before the next explicit update");
                click(shown("查看更新")?"查看更新":"刷新");until=SystemClock.elapsedRealtime()+10000;while(active()==accepted&&SystemClock.elapsedRealtime()<until)Thread.sleep(50);
                check(active()!=accepted&&!event.equals(string("SELECT event_id FROM snapshot_rows WHERE snapshot="+active()+" ORDER BY position LIMIT 1")),"next explicit update returns to unseen-first after consuming discussion progress");
                check(body.isFile()&&android.system.Os.stat(body.getPath()).st_ino==inode,"updated disk body is reused without being rewritten by preload or explicit refresh");state.edit().clear().commit();
            }
        }catch(Throwable error){failures++;report.append("ERROR ").append(android.util.Log.getStackTraceString(error)).append('\n');}
        finally{ui(()->{if(home!=null&&!home.isFinishing())home.finish();});test.waitForIdleSync();}
        report.append("checks=").append(checks).append(" failures=").append(failures).append('\n');Bundle result=new Bundle();result.putString("stream",report.toString());test.finish(failures==0?Activity.RESULT_OK:Activity.RESULT_CANCELED,result);
    }
    private Set<String> batchUrls(long snapshot,int count)throws Exception{
        Set<String> urls=new LinkedHashSet<>();for(int n=0;n<count;n++)urls.add(new JSONObject(string("SELECT payload FROM snapshot_rows WHERE snapshot="+snapshot+" AND position="+n)).getString("url"));return urls;
    }
    private void waitBatchPrepared(Set<String> urls)throws Exception{
        List<String> identities=new ArrayList<>();for(String url:urls)identities.add(hash("THEPAPER\n"+url));
        String sql="SELECT COUNT(DISTINCT identity) FROM article_progress WHERE latest_at>0 AND identity IN ('"+String.join("','",identities)+"')";
        long until=SystemClock.elapsedRealtime()+15000;while(SystemClock.elapsedRealtime()<until&&scalar(sql)<urls.size())Thread.sleep(30);
        check(scalar(sql)==urls.size(),"every displayed R8 article has actual prepared-body evidence before any article click");
    }
    void runCurrentBatchCache(){
        try{
            if(!isolatedReplayTarget())throw new IllegalStateException("Dedicated flow package required");
            check((context().getApplicationInfo().flags&ApplicationInfo.FLAG_DEBUGGABLE)==0,"whole-batch cache target is actual R8 without production reflection");
            launch();waitHome(10000);ui(home::finish);test.waitForIdleSync();Thread.sleep(500);home=null;
            seed();long now=System.currentTimeMillis();
            for(int n=6;n<95;n++){String title="有限批次正文缓存验证第"+n+"项";JSONObject value=new JSONObject(candidates.get(0).toString()).put("title",title).put("rank",n+1);candidates.add(value);ids.add("");hashes.add(hash("hot-title-v2\n"+title+"\n"+value.getString("snippet")));}
            for(int n=0;n<candidates.size();n++){String url="https://www.thepaper.cn/newsDetail_forward_"+(now+n+1000);candidates.get(n).put("source","THEPAPER").put("url",url);ids.set(n,hash("THEPAPER\n"+url));}
            persistSeed(now);try(SQLiteDatabase fixtureDb=db()){fixtureDb.delete("feed_exposure",null,null);}
            File root=new File(context().getCacheDir(),"article-bodies-v1");String namespace=context().getSharedPreferences("article-cache",0).getString("namespace","initial");Map<String,File> files=new LinkedHashMap<>();Map<String,byte[]> payloads=new LinkedHashMap<>();
            for(JSONObject candidate:candidates){String url=candidate.getString("url");String[] cookie={null};ui(()->cookie[0]=CookieManager.getInstance().getCookie(url));File file=new File(root,hash(namespace+"\n"+fixtureSession(url,cookie[0])+"\n"+url)+".json");JSONObject fixture=new JSONObject(new String(java.nio.file.Files.readAllBytes(file.toPath()),StandardCharsets.UTF_8));fixture.getJSONObject("document").put("sourceUpdateEvidence",new JSONObject().put("version","source-modified-v1").put("modifiedAt",now-1000));JSONObject section=fixture.getJSONObject("document").getJSONArray("sections").getJSONObject(0);section.put("label","正文");JSONArray prose=new JSONArray();java.util.Random random=new java.util.Random(20261029);for(int p=0;p<24;p++){StringBuilder text=new StringBuilder("合成缓存验证文字：");for(int c=0;c<80;c++)text.append((char)(0x4e00+random.nextInt(1800)));prose.put(new JSONObject().put("type","text").put("value",text.toString()).put("images",new JSONArray()).put("links",new JSONArray()));}section.put("blocks",prose);byte[] bytes=fixture.toString().getBytes(StandardCharsets.UTF_8);java.nio.file.Files.write(file.toPath(),bytes);files.put(url,file);payloads.put(url,bytes);}
            File orphan=new File(root,hash("outside-current-and-reserve-window")+".json");try(FileOutputStream out=new FileOutputStream(orphan)){out.write("{}".getBytes(StandardCharsets.UTF_8));}
            launch();waitHome(10000);waitText(candidates.get(0).getString("title"),10000);int[] count={0};ui(()->count[0]=view(home.getWindow().getDecorView(),ListView.class).getCount());long first=active();Set<String> before=batchUrls(first,count[0]);
            check(count[0]==15,"whole finite batch contains fifteen topics from a ninety-five-topic source pool");waitBatchPrepared(before);
            long until=SystemClock.elapsedRealtime()+5000;while(SystemClock.elapsedRealtime()<until&&orphan.exists())Thread.sleep(30);
            Set<String> eligibleFiles=new HashSet<>();for(File file:files.values())eligibleFiles.add(file.getName());
            check(!orphan.exists()&&Arrays.stream(root.listFiles()).filter(f->f.getName().endsWith(".json")).allMatch(f->eligibleFiles.contains(f.getName()))&&Arrays.stream(root.listFiles()).filter(f->f.getName().endsWith(".json")).count()<=75,"R8 initialization removes unrelated bodies while permitting current and four reserve batches");
            until=SystemClock.elapsedRealtime()+25000;while(!shown("查看更新")&&SystemClock.elapsedRealtime()<until)Thread.sleep(100);
            check(shown("查看更新"),"actual local computation stages an update so the test does not request live source collection");
            // Reintroduce controlled disk acquisitions for the upcoming batch,
            // without seeding progress, feedback, session scope or a fake callback.
            for(Map.Entry<String,byte[]> entry:payloads.entrySet())if(!before.contains(entry.getKey()))try(FileOutputStream out=new FileOutputStream(files.get(entry.getKey()))){out.write(entry.getValue());}
            Map<String,Long> inodes=new HashMap<>();for(Map.Entry<String,File> entry:files.entrySet())if(entry.getValue().isFile())inodes.put(entry.getKey(),android.system.Os.stat(entry.getValue().getPath()).st_ino);try(FileOutputStream out=new FileOutputStream(orphan)){out.write("{}".getBytes(StandardCharsets.UTF_8));}
            long next=active();ui(()->count[0]=view(home.getWindow().getDecorView(),ListView.class).getCount());Set<String> after=batchUrls(next,count[0]);report.append("BATCH AFTER snapshot=").append(next).append(" count=").append(count[0]).append(" refreshing=").append(shown("正在刷新")).append(" oldTitleVisible=").append(shown(candidates.get(0).getString("title"))).append(" urls=").append(after).append('\n');check(next!=first&&!before.equals(after)&&!shown("正在刷新")&&shown(new JSONObject(string("SELECT payload FROM snapshot_rows WHERE snapshot="+next+" AND position=0")).getString("title")),"real update dot accepts and renders a different finite content batch");waitBatchPrepared(after);
            boolean overlap=false,kept=true;for(String url:after)if(inodes.containsKey(url)){overlap=true;kept&=files.get(url).isFile()&&android.system.Os.stat(files.get(url).getPath()).st_ino==inodes.get(url);}
            until=SystemClock.elapsedRealtime()+5000;while(SystemClock.elapsedRealtime()<until&&orphan.exists())Thread.sleep(30);
            check(overlap&&kept,"prepared body files retain their inode across actual refresh without redundant rewriting");check(!orphan.exists()&&Arrays.stream(root.listFiles()).filter(f->f.getName().endsWith(".json")).allMatch(f->eligibleFiles.contains(f.getName()))&&Arrays.stream(root.listFiles()).filter(f->f.getName().endsWith(".json")).count()<=75,"replacement removes unrelated bodies without deleting eligible reserve content");
            until=SystemClock.elapsedRealtime()+5000;while(shown("正在刷新")&&SystemClock.elapsedRealtime()<until)Thread.sleep(20);check(!shown("正在刷新"),"refresh indicator completes independently of remaining model/cache work");
        }catch(Throwable error){failures++;report.append("ERROR ").append(android.util.Log.getStackTraceString(error)).append('\n');}
        finally{ui(()->{if(home!=null&&!home.isFinishing())home.finish();});test.waitForIdleSync();}
        report.append("scope=framework-only R8 finite batch, controlled disk acquisitions and real preloader/body evidence; not live network/login or phone energy\nchecks=").append(checks).append(" failures=").append(failures).append('\n');Bundle result=new Bundle();result.putString("stream",report.toString());test.finish(failures==0?Activity.RESULT_OK:Activity.RESULT_CANCELED,result);
    }
    void runRefresh(){runRefresh(false);}
    void runRefresh(boolean news){
        try{
            if(!isolatedReplayTarget())throw new IllegalStateException("Dedicated flow package required");
            check((context().getApplicationInfo().flags&ApplicationInfo.FLAG_DEBUGGABLE)==0,"refresh target is non-debuggable/minified; no production-class reflection");
            launch();waitHome(10000);ui(home::finish);test.waitForIdleSync();Thread.sleep(700);home=null;
            seed();long now=System.currentTimeMillis();
            for(int n=6;n<30;n++){String title="离线刷新合成候选第"+n+"项",url="https://www.v2ex.com/t/"+(now+n+1000);JSONObject value=new JSONObject(candidates.get(0).toString()).put("url",url).put("title",title).put("rank",n+1);candidates.add(value);ids.add(hash("V2EX\n"+url));hashes.add(hash("hot-title-v2\n"+title+"\n"+value.getString("snippet")));}
            if(news)for(int n=0;n<candidates.size();n++){String url="https://www.thepaper.cn/newsDetail_forward_"+(now+n+1000);candidates.get(n).put("source","THEPAPER").put("url",url);ids.set(n,hash("THEPAPER\n"+url));}
            persistSeed(now);launch();waitHome(10000);waitText(candidates.get(0).getString("title"),10000);
            int[] homeCount={0};ui(()->homeCount[0]=view(home.getWindow().getDecorView(),ListView.class).getCount());
            check(homeCount[0]>0&&homeCount[0]<20,"actual R8 home adapts its finite presentation from a 30-candidate pool");
            String currentExposure="SELECT COUNT(*) FROM feed_exposure WHERE key='member:"+ids.get(0)+"' AND shown_at>0";
            long until=SystemClock.elapsedRealtime()+10000,original=0;while(SystemClock.elapsedRealtime()<until){original=active();if(original>0&&scalar(currentExposure)>0)break;Thread.sleep(100);}
            check(original>0&&scalar(currentExposure)>0,"actual minified home dwell writes this run's visible-card exposure without test-injected seen flags");
            check(scalar("SELECT COUNT(*) FROM feed_exposure WHERE key='member:"+ids.get(25)+"'")==0,"offscreen candidate is not exposed by binding or prefetch");
            String first=string("SELECT event_id FROM snapshot_rows WHERE snapshot="+original+" ORDER BY position LIMIT 1");
            String expected=string("SELECT s.event_id FROM snapshot_rows s WHERE s.snapshot="+original+" AND NOT EXISTS (SELECT 1 FROM feed_exposure e WHERE e.key='event:'||s.event_id AND e.shown_at>0) ORDER BY s.position LIMIT 1");
            report.append("refreshFixture original=").append(original).append(" first=").append(first).append(" expected=").append(expected).append(" currentMemberExposed=").append(scalar(currentExposure)).append('\n');
            long profile=scalar("SELECT value FROM meta WHERE key='profile'");
            check(expected!=null&&!expected.equals(first),"fixture has a measured visible first card and an eligible unseen candidate");
            click(shown("查看更新")?"查看更新":"刷新");until=SystemClock.elapsedRealtime()+10000;while(active()==original&&SystemClock.elapsedRealtime()<until)Thread.sleep(50);long refreshed=active();
            check(refreshed!=original&&expected.equals(string("SELECT event_id FROM snapshot_rows WHERE snapshot="+refreshed+" ORDER BY position LIMIT 1")),"real minified update dot presents first unseen same-band candidate");
            check(scalar("SELECT COUNT(*) FROM snapshot_rows WHERE snapshot="+refreshed+" AND json_extract(payload,'$.refreshBasePosition')=1")==30,"classified band metadata survives R8 and real snapshot persistence");
            until=SystemClock.elapsedRealtime()+10000;while(shown("正在刷新")&&SystemClock.elapsedRealtime()<until)Thread.sleep(20);test.waitForIdleSync();
            check(!shown("正在刷新"),"actual refreshed R8 home completes its busy indication after presentation");
            int[] beforeBottom={0};ui(()->{ListView list=view(home.getWindow().getDecorView(),ListView.class);beforeBottom[0]=list.getCount();list.setSelectionFromTop(beforeBottom[0]-1,0);});test.waitForIdleSync();Thread.sleep(300);
            ui(()->homeCount[0]=view(home.getWindow().getDecorView(),ListView.class).getCount());check(homeCount[0]==beforeBottom[0]&&homeCount[0]>0,"scrolling to the actual R8 batch bottom does not append cards");
        }catch(Throwable error){failures++;report.append("ERROR ").append(android.util.Log.getStackTraceString(error)).append('\n');}
        finally{ui(()->{if(home!=null&&!home.isFinishing())home.finish();});test.waitForIdleSync();}
        report.append("checks=").append(checks).append(" failures=").append(failures).append('\n');Bundle result=new Bundle();result.putString("stream",report.toString());test.finish(failures==0?Activity.RESULT_OK:Activity.RESULT_CANCELED,result);
    }
    private void dump(AccessibilityNodeInfo node,int depth){if(node==null||depth>9)return;if(node.getText()!=null){Rect rect=new Rect();node.getBoundsInScreen(rect);report.append("UI ").append(node.getClassName()).append(" visible=").append(node.isVisibleToUser()).append(" bounds=").append(rect).append(' ').append(node.getText()).append('\n');}for(int n=0;n<node.getChildCount();n++)dump(node.getChild(n),depth+1);}
    private void screenshot(String name)throws Exception{android.graphics.Bitmap bitmap=automation().takeScreenshot();if(bitmap==null)throw new IOException("Screenshot unavailable");File directory=context().getExternalFilesDir(null);if(directory==null)throw new IOException("Screenshot directory unavailable");try(FileOutputStream out=new FileOutputStream(new File(directory,name))){bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,out);}finally{bitmap.recycle();}}
}

