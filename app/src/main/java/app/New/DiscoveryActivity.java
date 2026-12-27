package app.New;

import android.app.*;
import android.os.Bundle;
import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.*;
import android.widget.*;
import app.New.discovery.*;
import org.json.*;
import java.text.SimpleDateFormat;
import java.util.*;
import static app.New.Models.*;

/** Single reading feed with a separate unified article reader. */
public final class DiscoveryActivity extends Activity implements DiscoveryController.Listener {
    private static final String SOURCE_HOT_PAGE="sourceHot";
    private DiscoveryController controller;
    private TopicPreparation topicPreparation;
    private ListView list;

    private FeedNavigationLayout navigation;
    private final FeedExposureTracker exposure=new FeedExposureTracker();
    private final Runnable reportExposure=this::sampleExposure;
    private final ViewTreeObserver.OnGlobalLayoutListener exposureLayout=this::sampleExposure;
    private Set<String> feedIdentities=Collections.emptySet();
    private boolean exposureForeground;
    private final Rows adapter=new Rows();
    private ArticleReadHistory readHistory;
    private List<FeedStore.Row> feed=Collections.emptyList(),pendingSearch=Collections.emptyList(),warmingTopics=Collections.emptyList();
    private Map<Source,JSONObject> sources=new EnumMap<>(Source.class);
    private String page="feed";
    private Source hotSource;
    private List<FeedStore.Row> sourceHotRows=Collections.emptyList();
    private JSONObject sourceHotState;
    private boolean sourceHotUnavailable,sourceHotRefreshing;
    private long sourceHotRequest;
    private long interruptedBoardRevision=-1;
    private int sourceListPosition,sourceListOffset;
    private int feedPosition,feedOffset;
    private int ink,muted,bg,paper,line,accent;
    private TextView brand,updates,settingsButton,searchButton,sourcesButton;
    private EditText searchInput;
    private List<FeedStore.Row> searchRows=Collections.emptyList();
    private String searchMessage="输入关键词搜索热搜池";
    private final android.os.Handler searchHandler=new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable runSearch=this::searchPool;
    private RefreshIndicatorDrawable refreshIndicator;
    private boolean refreshing;
    private ViewTreeObserver.OnPreDrawListener refreshDraw;
    private Runnable refreshDrawFallback;
    private long refreshDrawEpoch;
    private boolean loading,newest,feedReceived,emptyConfirmed,recommendationsExhausted;
    private final Runnable confirmEmpty=()->{if(feedReceived&&feed.isEmpty()&&!loading){emptyConfirmed=true;adapter.notifyDataSetChanged();}};
    private void settleEmpty(){
        searchHandler.removeCallbacks(confirmEmpty);
        if(!feed.isEmpty()||loading){emptyConfirmed=false;return;}
        if(feedReceived&&!emptyConfirmed)searchHandler.postDelayed(confirmEmpty,1200);
    }
    private boolean updateAvailable;
    private Source loginReturn;
    private String restoreAnchor;
    private int restorePosition,restoreOffset;
    private HotCandidate startupReadCandidate;
    private boolean startupReadWaiting;
    private boolean openingReader;
    private boolean topicScrolling,previewPending;
    private long startupReadEpoch;
    private boolean nativeFeedReady,startupForeground,readerDrawQueued;
    private ViewTreeObserver.OnPreDrawListener readerDraw;
    private final Runnable releaseReaderStartup=()->{readerDrawQueued=false;if(startupForeground&&!isFinishing()&&!isDestroyed())ReaderStartup.releaseDeferred();};
    @Override public void onCreate(Bundle state){
        Theme.apply(this);super.onCreate(state);readHistory=new ArticleReadHistory(this,ArticleReadHistory.database(this,getIntent().getStringExtra("test_database")));BackNavigation.install(this,this::back);
        topicPreparation=new TopicPreparation(this,this::publishPreparedTopics,(item,doc)->{if(controller!=null)controller.topicPrepared(item,doc);});
        java.lang.ref.WeakReference<DiscoveryActivity> startupOwner=new java.lang.ref.WeakReference<>(this);
        ReaderStartup.defer(getApplicationContext(),()->{DiscoveryActivity owner=startupOwner.get();if(owner!=null&&!owner.isDestroyed()&&owner.controller!=null)owner.controller.readerReady();});
        boolean dark=Theme.dark(this);ink=Theme.ink(this);bg=Theme.background(this);accent=Theme.accent(this);
        muted=dark?0xffa5a9b3:0xff717680;paper=dark?0xff1b1d22:0xffffffff;line=dark?0xff2b2d33:0xffe9eaed;
        if(state!=null){page=state.getString("page","feed");restoreAnchor=state.getString("feedAnchor");restorePosition=state.getInt("feedPosition");restoreOffset=state.getInt("feedOffset");try{String source=state.getString("loginReturn");if(source!=null)loginReturn=Source.valueOf(source);}catch(Exception ignored){}}
        if(state!=null){
            interruptedBoardRevision=state.getLong("interruptedBoardRevision",-1);
            sourceListPosition=state.getInt("sourceListPosition");
            sourceListOffset=state.getInt("sourceListOffset",dp(48));
            try{hotSource=Source.valueOf(state.getString("hotSource",""));}catch(IllegalArgumentException ignored){}
        }
        if(SOURCE_HOT_PAGE.equals(page)&&!HotSourceCatalog.eligible(hotSource))page="sources";
        if(!"sources".equals(page)&&!"search".equals(page)&&!sourceHotPage()&&!settingsPage())page="feed";
        layout();
        if(state!=null)searchInput.setText(state.getString("searchQuery",""));
        boolean testSkip=(getApplicationInfo().flags&android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE)!=0&&getIntent().getBooleanExtra("test_skip_fetch",false);
        // Saved UI state must not disable foreground prefetch for the new owner.
        // The controller checks source freshness before issuing any refresh.
        controller=new DiscoveryController(this,this,!testSkip,null,state==null?null:state.getString("sourceFilter"),state==null);
    }
    private int dp(float value){return Math.round(value*getResources().getDisplayMetrics().density);}
    private void readerAfterNativeDraw(){
        if(!ReaderStartup.deferred()||!nativeFeedReady||!startupForeground||readerDrawQueued||list==null||isFinishing()||isDestroyed())return;
        readerDrawQueued=true;
        readerDraw=()->{if(readerDraw!=null){list.getViewTreeObserver().removeOnPreDrawListener(readerDraw);readerDraw=null;}list.postOnAnimation(releaseReaderStartup);return true;};
        list.getViewTreeObserver().addOnPreDrawListener(readerDraw);list.invalidate();
    }
    private TextView text(String value,int size,int color){TextView view=new ActionTextView(this);view.setText(value);view.setTextSize(size);view.setTextColor(color);view.setIncludeFontPadding(false);return view;}
    private LinearLayout column(){LinearLayout view=new LinearLayout(this);view.setOrientation(LinearLayout.VERTICAL);return view;}
    private GradientDrawable surface(int color){GradientDrawable shape=new GradientDrawable();shape.setColor(color);shape.setCornerRadius(dp(12));shape.setStroke(dp(1),line);return shape;}
    private TextView button(String title,Runnable action){TextView view=text(title,14,accent);view.setGravity(Gravity.CENTER);view.setMinHeight(dp(48));view.setMinWidth(dp(48));view.setPadding(dp(8),dp(8),dp(8),dp(8));view.setContentDescription(title);view.setFocusable(true);view.setOnClickListener(v->action.run());return view;}
    private void layout(){
        LinearLayout root=column();root.setBackgroundColor(bg);root.setFitsSystemWindows(true);root.setPadding(dp(18),0,dp(18),0);
        root.setOnApplyWindowInsetsListener((v,insets)->{root.setPadding(dp(18)+insets.getSystemWindowInsetLeft(),insets.getSystemWindowInsetTop(),dp(18)+insets.getSystemWindowInsetRight(),insets.getSystemWindowInsetBottom());return insets;});setContentView(root);
        LinearLayout top=new LinearLayout(this);top.setGravity(Gravity.CENTER_VERTICAL);top.setBackgroundColor(bg);
        LinearLayout heading=new LinearLayout(this);heading.setGravity(Gravity.CENTER_VERTICAL);heading.setBaselineAligned(false);
        brand=text("",18,ink);brand.setIncludeFontPadding(false);brand.setTypeface(null,Typeface.BOLD);brand.setSingleLine(true);brand.setEllipsize(android.text.TextUtils.TruncateAt.END);heading.addView(brand,new LinearLayout.LayoutParams(-1,-2));
        searchInput=new EditText(this);searchInput.setSingleLine(true);searchInput.setTextSize(13);searchInput.setTextColor(ink);searchInput.setHintTextColor(muted);searchInput.setHint("搜索整个热搜池");searchInput.setContentDescription("搜索整个热搜池");searchInput.setBackground(new android.graphics.drawable.InsetDrawable(surface(paper),0,dp(9),0,dp(9)));searchInput.setPadding(dp(12),0,dp(12),0);searchInput.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(HotPoolSearch.MAX_QUERY)});searchInput.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);searchInput.setInputType(android.text.InputType.TYPE_CLASS_TEXT);heading.addView(searchInput,new LinearLayout.LayoutParams(-1,-1));
        searchInput.addTextChangedListener(new android.text.TextWatcher(){public void beforeTextChanged(CharSequence s,int start,int count,int after){}public void onTextChanged(CharSequence s,int start,int before,int count){queueSearch();}public void afterTextChanged(android.text.Editable s){}});
        searchInput.setOnEditorActionListener((v,action,event)->{if(action!=android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH)return false;searchHandler.removeCallbacks(runSearch);searchPool();hideSearchKeyboard();return true;});
        top.addView(heading,new LinearLayout.LayoutParams(0,dp(48),1));
        searchButton=button("搜索热搜",this::showSearch);searchButton.setTextSize(13);searchButton.setTextColor(muted);searchButton.setGravity(Gravity.CENTER_VERTICAL|Gravity.START);searchButton.setBackground(new android.graphics.drawable.InsetDrawable(surface(paper),0,dp(9),0,dp(9)));searchButton.setPadding(dp(12),0,dp(12),0);android.graphics.drawable.Drawable searchIcon=getDrawable(R.drawable.ic_search_outline).mutate();searchIcon.setTint(muted);searchIcon.setBounds(0,0,dp(14),dp(14));searchButton.setCompoundDrawables(searchIcon,null,null,null);searchButton.setCompoundDrawablePadding(dp(6));searchButton.setContentDescription("搜索热搜池");heading.addView(searchButton,new LinearLayout.LayoutParams(-1,dp(48)));
        sourcesButton=button("来源",()->show("sources"));
        sourcesButton.setContentDescription("内容来源");
        sourcesButton.setTooltipText("内容来源");
        sourcesButton.setSingleLine(true);
        sourcesButton.setPadding(0,0,0,0);
        top.addView(sourcesButton,new LinearLayout.LayoutParams(dp(56),dp(48)));
        updates=button("",this::updateAndReturnToTop);refreshIndicator=new RefreshIndicatorDrawable(accent,getResources().getDisplayMetrics().density);refreshIndicator.setBounds(0,0,dp(20),dp(20));updates.setCompoundDrawables(refreshIndicator,null,null,null);top.addView(updates,new LinearLayout.LayoutParams(dp(48),dp(48)));
        settingsButton=button("",()->{if(!"feed".equals(page))back();else preferences();});settingsButton.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,dp(24));top.addView(settingsButton,new LinearLayout.LayoutParams(dp(48),dp(48)));
        list=new ListView(this);configureListFocus();list.setVerticalScrollBarEnabled(false);list.setDivider(null);list.setCacheColorHint(bg);list.setSelector(android.R.color.transparent);list.setClipToPadding(false);list.setPadding(0,dp(48),0,dp(12));list.setAdapter(adapter);
        navigation=new FeedNavigationLayout(this,list,top,()->controller!=null&&("feed".equals(page)||sourceHotPage()),()->{if(sourceHotPage())refreshSourceHot();else refreshFeed();});
        navigation.observeToolbarVisibility(this::updateRefreshAnimation);
        list.setOnScrollListener(new AbsListView.OnScrollListener(){public void onScrollStateChanged(AbsListView view,int state){navigation.scrollState(state);topicScrolling=state!=0;if(topicPreparation!=null)topicPreparation.interacting(topicScrolling);if(!topicScrolling){if(sourceHotPage()&&hotSource==Source.TIEBA)planTopics();publishPreparedTopics();if(previewPending)updatePreviews();}if(controller!=null)controller.scrollState(state);}public void onScroll(AbsListView view,int first,int count,int total){View child=list.getChildAt(0);navigation.scrolled(first,child==null?0:child.getTop());if("feed".equals(page)&&!feed.isEmpty()){feedPosition=first;feedOffset=child==null?0:child.getTop();if(controller!=null)controller.scrollViewport(first,count,feedOffset);}else if(sourceHotPage()&&count>0){
            if(!topicScrolling&&hotSource==Source.TIEBA)planTopics();
            planBoard(first,count);
        }sampleExposure();}});
        list.getViewTreeObserver().addOnGlobalLayoutListener(exposureLayout);
        root.addView(navigation,new LinearLayout.LayoutParams(-1,0,1));
        pageHeading();
    }
    private void refreshFeed(){remember();controller.refreshRecommendations();if(list!=null)list.post(reportExposure);}
    private void showSearch(){show("search");searchInput.requestFocus();queueSearch();searchInput.post(()->{if("search".equals(page)&&hasWindowFocus())((android.view.inputmethod.InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).showSoftInput(searchInput,android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);});}
    private void hideSearchKeyboard(){if(searchInput!=null)((android.view.inputmethod.InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(searchInput.getWindowToken(),0);}
    private void queueSearch(){
        if(!"search".equals(page)||controller==null)return;
        searchHandler.removeCallbacks(runSearch);controller.cancelSearch();searchRows=Collections.emptyList();pendingSearch=Collections.emptyList();searchMessage="正在查找…";adapter.notifyDataSetChanged();searchHandler.postDelayed(runSearch,250);
    }
    private void searchPool(){
        if(!"search".equals(page)||controller==null)return;
        String query=searchInput.getText().toString();
        controller.searchPool(query,result->{
            if(!"search".equals(page))return;
            pendingSearch=result.rows;planTopics();publishPreparedTopics();searchInput.setHint("搜索热搜池 · "+result.poolSize+" 条");
            searchMessage=result.poolSize==0?"热搜池暂无内容，请返回首页刷新":query.trim().isEmpty()?"输入关键词，在整个热搜池的 "+result.poolSize+" 条内容中查找":"热搜池里没有相关热搜";
            adapter.notifyDataSetChanged();
        },()->{if("search".equals(page)){searchRows=Collections.emptyList();searchMessage="暂时无法读取热搜池，请重新搜索";adapter.notifyDataSetChanged();}});
    }
    private void pauseExposure(){if(list!=null)list.removeCallbacks(reportExposure);exposure.pause();}
    private void sampleExposure(){
        updateRefreshAnimation();
        if(list==null||controller==null||!exposureForeground||!hasWindowFocus()||!"feed".equals(page)||feed.isEmpty()||isFinishing()||isDestroyed()){pauseExposure();return;}
        if(ReaderStartup.pending()){list.removeCallbacks(reportExposure);list.postDelayed(reportExposure,100);return;}
        list.removeCallbacks(reportExposure);android.graphics.Rect viewport=new android.graphics.Rect();
        Map<String,Double> fractions=new LinkedHashMap<>();
        if(list.getGlobalVisibleRect(viewport)){
            viewport.top=Math.max(viewport.top,navigation.toolbarBottom());
            for(int n=0;n<list.getChildCount();n++){View row=list.getChildAt(n);Object tag=row.getTag();if(!(tag instanceof String)||!feedIdentities.contains(tag)||row.getWidth()<=0||row.getHeight()<=0)continue;
                android.graphics.Rect visible=new android.graphics.Rect();if(row.getGlobalVisibleRect(visible)&&visible.intersect(viewport))fractions.put((String)tag,(double)visible.width()*visible.height()/((double)row.getWidth()*row.getHeight()));
            }
        }
        long now=android.os.SystemClock.elapsedRealtime();exposure.viewport(fractions,now);Set<String> seen=exposure.matured(now);if(!seen.isEmpty())controller.exposed(seen);
        long due=exposure.dueAt();if(due>=0)list.postDelayed(reportExposure,Math.max(1,due-now));
    }
    private void updateAndReturnToTop(){
        if(sourceHotPage()){refreshSourceHot();return;}
        if(refreshing)return;
        if(!"feed".equals(page))show("feed");
        restoreAnchor=null;feedPosition=0;feedOffset=0;
        list.setSelectionFromTop(0,0);
        refreshFeed();
    }
    private void configureListFocus(){
        boolean focusRows="sources".equals(page)||sourceHotPage();
        list.setItemsCanFocus(focusRows);
        if(focusRows)list.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
    }
    private void selectPosition(int position,int offset){list.setSelectionFromTop(position,offset-list.getPaddingTop());}
    private void remember(){if(controller!=null)controller.remember(feedPosition,feedOffset);}
    private void show(String next){
        pauseExposure();
        remember();boolean changed=!page.equals(next);int returnPosition=feedPosition,returnOffset=feedOffset;
        if(changed){cancelStartupRead();sourceHotRefreshing=false;interruptedBoardRevision=-1;}
        if(!"search".equals(next)){searchHandler.removeCallbacks(runSearch);controller.cancelSearch();hideSearchKeyboard();}
        page=next;planTopics();controller.feedPage("feed".equals(page));pageHeading();
        // Different pages have unrelated row identities. Reset ListView's sync
        // state so it cannot carry a partial card offset into the source list.
        configureListFocus();
        if(changed)list.setAdapter(adapter);else adapter.notifyDataSetChanged();
        if("feed".equals(page))selectPosition(returnPosition,returnOffset);
        else if("sources".equals(page)&&sourceListPosition>0)selectPosition(sourceListPosition,sourceListOffset);
        else list.setSelectionFromTop(0,0);
        if("sources".equals(page))controller.readSources();
    }
    private void pageHeading(){
        boolean plain="feed".equals(page)||"settings".equals(page)||"search".equals(page);brand.setVisibility(plain?View.GONE:View.VISIBLE);
        searchInput.setVisibility("search".equals(page)?View.VISIBLE:View.GONE);searchButton.setVisibility("feed".equals(page)?View.VISIBLE:View.GONE);updates.setVisibility("search".equals(page)?View.GONE:View.VISIBLE);
        brand.setText(sourceHotPage()?hotSource.label+"热榜":"sources".equals(page)?"内容来源":"storage".equals(page)?"缓存与存储":"");
        updateStatusDescription();
        boolean feedPage="feed".equals(page);navigation.feedPage(feedPage);
        sourcesButton.setVisibility(feedPage?View.VISIBLE:View.GONE);
        settingsButton.setText(feedPage?"":"‹");
        android.graphics.drawable.Drawable icon=feedPage?getDrawable(R.drawable.ic_settings_outline).mutate():null;
        if(icon!=null){icon.setTint(accent);icon.setBounds(0,0,dp(20),dp(20));}
        // A centered drawable replaces the platform-dependent emoji gear.
        settingsButton.setCompoundDrawables(icon,null,null,null);
        settingsButton.setContentDescription(feedPage?"设置":"返回");
        updateToolbar();
    }
    private boolean refreshBusy(){
        if(sourceHotPage())return sourceHotRefreshing||sourceHotState!=null&&"REFRESHING".equals(sourceHotState.optString("status"));
        return refreshing||loading&&feed.isEmpty();
    }
    private void updateToolbar(){updates.setContentDescription(sourceHotPage()?"刷新热榜":refreshBusy()?"正在刷新":updateAvailable?"查看更新":"刷新");updates.setEnabled(true);updates.setAlpha(1f);refreshIndicator.busy(refreshBusy());updateRefreshAnimation();updateStatusDescription();}
    private void updateRefreshAnimation(){if(refreshIndicator!=null)refreshIndicator.animate(exposureForeground&&hasWindowFocus()&&("feed".equals(page)||sourceHotPage())&&navigation!=null&&navigation.toolbarVisible());}
    @Override public void exhausted(boolean value){if(recommendationsExhausted!=value){recommendationsExhausted=value;adapter.notifyDataSetChanged();}}
    @Override public void refreshWork(boolean running){refreshing=running;if(!running)clearRefreshDraw();updateToolbar();}
    private void updateStatusDescription(){
        if(android.os.Build.VERSION.SDK_INT>=30)updates.setStateDescription(refreshBusy()?"正在刷新":null);
        settingsButton.setContentDescription("feed".equals(page)?"设置":"返回");
    }
    private String time(long value){return new SimpleDateFormat("MM-dd HH:mm",Locale.CHINA).format(new Date(value));}
    private void prepareReader(HotCandidate candidate,boolean retry){
        startupReadCandidate=candidate;if(startupReadWaiting)return;startupReadWaiting=true;
        String requestedPage=page;long requestedEpoch=startupReadEpoch;
        Toast.makeText(this,"正在准备阅读…",Toast.LENGTH_SHORT).show();
        java.lang.ref.WeakReference<DiscoveryActivity> startupOwner=new java.lang.ref.WeakReference<>(this);
        Runnable ready=()->{DiscoveryActivity owner=startupOwner.get();if(owner==null||owner.startupReadEpoch!=requestedEpoch)return;owner.startupReadWaiting=false;HotCandidate selected=owner.startupReadCandidate;owner.startupReadCandidate=null;if(selected!=null&&!owner.isFinishing()&&!owner.isDestroyed()&&owner.hasWindowFocus()&&requestedPage.equals(owner.page))owner.open(selected);};
        if(retry)ReaderStartup.retry(getApplicationContext(),ready);else ReaderStartup.prepare(getApplicationContext(),ready);
    }
    Document preparedTopicForOpen(Item item){return TopicPreparation.supports(item)?topicPreparation.ready(item):null;}
    private void open(HotCandidate candidate){
        if(openingReader)return;
        long openedAt=android.os.SystemClock.elapsedRealtime();
        Item selected=candidate.readerItem();Document prepared=preparedTopicForOpen(selected);
        hideSearchKeyboard();
        if(ReaderStartup.failed()){new AlertDialog.Builder(this).setMessage("阅读器暂时未准备好，可以重试准备。当前列表会保留。").setNegativeButton("取消",null).setPositiveButton("重试准备",(dialog,which)->prepareReader(candidate,true)).show();return;}
        if(ReaderStartup.pending()){prepareReader(candidate,false);return;}
        openingReader=true;String preparedToken=prepared==null?null:PreparedTopicHandoff.offer(selected,prepared);remember();String prefetchPlan=controller.readerPrefetchPlan(candidate);String handoff=controller.handoff(selected);controller.stop(true);
        try{startActivity(new Intent(this,MainActivity.class).putExtra("discovery_item",candidate.readerItem().json().toString()).putExtra("discovery_candidate",candidate.json().toString()).putExtra("reader_prefetch_plan",prefetchPlan).putExtra("test_database",getIntent().getStringExtra("test_database")).putExtra("article_handoff",handoff).putExtra("prepared_topic",preparedToken).putExtra("reader_open_started",openedAt).putExtra("direct_reader",true));}
        catch(RuntimeException failure){ArticleHandoff.cancel(handoff);throw failure;}
    }
    private void planBoard(int first,int count){
        if(controller!=null&&sourceHotPage()&&sourceHotState!=null&&sourceHotState.optBoolean("enabled"))
            controller.boardViewport(sourceHotRows,first,count);
    }
    private boolean sourceHotPage(){return SOURCE_HOT_PAGE.equals(page);}
    private void showSourceHot(Source source){
        sourceListPosition=list.getFirstVisiblePosition();
        View first=list.getChildAt(0);
        sourceListOffset=first==null?list.getPaddingTop():first.getTop();
        hotSource=source;
        sourceHotRows=Collections.emptyList();
        sourceHotState=null;
        sourceHotUnavailable=false;
        show(SOURCE_HOT_PAGE);
        loadSourceHot(true);
    }
    private void loadSourceHot(boolean refreshIfStale){loadSourceHot(refreshIfStale,false);}
    private void loadSourceHot(boolean refreshIfStale,boolean manualResult){
        if(sourceHotRefreshing&&!manualResult)return;
        Source source=hotSource;
        long request=++sourceHotRequest;
        controller.readSourceHot(source,(rows,state)->{
            if(!sourceHotPage()||source!=hotSource||request!=sourceHotRequest)return;
            if(manualResult){
                sourceHotRefreshing=false;
                if(state==null)error("暂时无法读取热榜，点击刷新重试");
                else if(!"READY".equals(state.optString("status")))error(sourceStatus(state,false));
                else{
                    boolean same=rows.size()==sourceHotRows.size();
                    for(int i=0;same&&i<rows.size();i++){
                        HotCandidate before=sourceHotRows.get(i).candidate,after=rows.get(i).candidate;
                        same=before.id.equals(after.id)&&before.title.equals(after.title);
                    }
                    Toast.makeText(this,same?"已刷新，榜单暂无变化":"热榜已更新",Toast.LENGTH_SHORT).show();
                    if(!same)list.setSelectionFromTop(0,0);
                }
            }
            sourceHotUnavailable=state==null;
            if(state!=null){sourceHotRows=rows;sourceHotState=state;}
            nativeShellReady();
            adapter.notifyDataSetChanged();
            if(source==Source.TIEBA&&!topicScrolling)planTopics();
            list.post(()->planBoard(list.getFirstVisiblePosition(),list.getChildCount()));
            updateToolbar();
            if(!manualResult&&state!=null){
                // Leaving for a reader cancels foreground requests. Resume only a
                // still-uncommitted board, after the previous writer has drained.
                boolean interrupted=interruptedBoardRevision==state.optLong("committed");
                interruptedBoardRevision=-1;
                if(interrupted&&state.optBoolean("enabled")&&state.optLong("retryAt")<=System.currentTimeMillis())
                    controller.refreshSourceHot(source,null);
                else if(refreshIfStale)controller.refreshSourceHotIfStale(source,state);
            }
        });
    }
    @Override public void videoRemoved(Source source){
        if(sourceHotPage()&&source==hotSource&&!sourceHotRefreshing)loadSourceHot(false);
    }
    private void refreshSourceHot(){
        if(sourceHotRefreshing)return;
        if(sourceHotState!=null&&!sourceHotState.optBoolean("enabled")){
            error("来源已关闭，请在内容来源中启用后刷新");
            return;
        }
        if(sourceHotState!=null&&sourceHotState.optLong("retryAt")>System.currentTimeMillis()){
            error(sourceStatus(sourceHotState,false));
            return;
        }
        Source source=hotSource;
        long request=++sourceHotRequest;
        sourceHotRefreshing=true;
        if(!controller.refreshSourceHot(source,()->{
            if(sourceHotPage()&&source==hotSource&&sourceHotRefreshing&&request==sourceHotRequest)loadSourceHot(false,true);
        })){
            sourceHotRefreshing=false;
            error("热榜尚未准备好，请稍后重试");
            loadSourceHot(false);
        }
        updateToolbar();
    }
    private String sourceHotMessage(){
        if(sourceHotUnavailable)return "暂时无法读取热榜，点击刷新重试";
        if(sourceHotState==null)return "正在读取热榜…";
        return sourceStatus(sourceHotState);
    }
    private void sourceMenu(Source source){
        JSONObject state=sources.get(source);String message=state==null?"":state.optString("error");
        long retry=state==null?0:state.optLong("retryAt");if(retry>System.currentTimeMillis())message+=(message.isEmpty()?"":"\n")+"可重试时间："+time(retry);
        new AlertDialog.Builder(this).setTitle(source.label+(message.isEmpty()?"":" · 来源状态")).setItems(new String[]{"登录 / 打开来源页","刷新候选","通过网页读取",message.isEmpty()?"查看最近更新":"查看失败详情"},(d,n)->{
            remember();
            if(n==0){controller.stop();startActivityForResult(new Intent(this,LoginActivity.class).putExtra("source",source.name()).putExtra("url",source.login).putExtra("board",true),201);loginReturn=source;}
            else if(n==1)controller.refreshSourceHot(source,null);
            else if(n==2)controller.retryBrowser(source);
            else{JSONObject current=sources.get(source);new AlertDialog.Builder(this).setTitle(source.label).setMessage(sourceStatus(current)+sourceChanges(current)+(current==null||current.optString("error").isEmpty()?"":"\n"+current.optString("error"))).setPositiveButton("关闭",null).show();}
        }).show();
    }
    private String sourceChanges(JSONObject state){
        if(state==null||state.optLong("lastChangedAt")<=0)return "";
        return "\n最近内容变化："+time(state.optLong("lastChangedAt"))+"\n近 24 小时新上榜："+state.optInt("newCount24h")+" 条";
    }
    private String sourceStatus(JSONObject state){return sourceStatus(state,true);}
    private String sourceStatus(JSONObject state,boolean includeSuccess){
        if(state==null)return "正在读取本机状态";
        String value=state.optString("status"),label;
        switch(value){case "READY":label="已检查";break;case "REFRESHING":label="正在刷新";break;case "OFFLINE":label="离线，保留缓存";break;case "LOGIN_REQUIRED":label="需登录或访问受限";break;case "RATE_LIMITED":label="平台限制了刷新频率";break;case "STALE":label="本机缓存";break;case "EMPTY":label="尚未获取";break;default:label="暂未取得新内容";}
        long last=state.optLong("lastSuccessAt");return (!state.optBoolean("enabled")?"已关闭 · ":"")+label+(includeSuccess&&last>0?"\n最近成功："+time(last):"")+(state.optLong("retryAt")>System.currentTimeMillis()?"\n可重试："+time(state.optLong("retryAt")):"");
    }
    private void chooseReadingSource(FeedStore.Row row){
        String[] labels=new String[row.entries.size()];
        for(int index=0;index<labels.length;index++){
            HotCandidate entry=row.entries.get(index);
            labels[index]=entry.source.label+" · "+entry.title;
        }
        new AlertDialog.Builder(this).setTitle("选择阅读来源")
            .setItems(labels,(dialog,index)->open(row.entries.get(index)))
            .setNegativeButton("关闭",null).show();
    }
    private boolean settingsPage(){return "settings".equals(page)||"storage".equals(page);}
    private String[] settingsEntries(){
        return "storage".equals(page)
            ?new String[]{"本机数据占用","清理阅读缓存","清理推荐缓存"}
            :new String[]{"阅读外观","缓存与存储","推荐页数与总量"};
    }
    private void preferences(){show("settings");}
    private void settingAction(int index){
        if("storage".equals(page)){storageAction(index);return;}
        switch(index){
            case 0:startActivityForResult(new Intent(this,SettingsActivity.class),301);break;
            case 1:storageOptions();break;
            case 2:recommendationWindowOptions();break;
        }
    }
    private void recommendationWindowOptions(){
        int minimum=RecommendationWindow.MIN_PAGES;
        String[] options=new String[RecommendationWindow.MAX_PAGES-minimum+1];
        for(int n=0;n<options.length;n++){
            int pages=n+minimum;
            options[n]=pages+" 页 · "+RecommendationWindow.sizeForPages(pages)+" 条";
        }
        int[] selection={controller.recommendationPages()-minimum};
        new AlertDialog.Builder(this).setTitle("推荐页数与总量")
            .setSingleChoiceItems(options,selection[0],(dialog,index)->selection[0]=index)
            .setNegativeButton("取消",null)
            .setPositiveButton("保存",(dialog,which)->controller.setRecommendationPages(selection[0]+minimum))
            .show();
    }
    private void storageOptions(){show("storage");}
    private void storageAction(int index){
        if(index==0)controller.storageStatus(message->{if(!isFinishing()&&!isDestroyed())new AlertDialog.Builder(this).setTitle("本机数据占用").setMessage(message).setPositiveButton("返回",(d,which)->storageOptions()).show();});
        else if(index==1)new AlertDialog.Builder(this).setTitle("清理阅读缓存？").setMessage("清除已预读和已阅读的正文及图片副本，再次打开可能需要加载。阅读进度和平台登录保留。").setNegativeButton("取消",null).setPositiveButton("清理",(d,which)->controller.clearArticleCache()).show();
        else new AlertDialog.Builder(this).setTitle("清理推荐缓存？").setMessage("将清理热门列表和推荐缓存，需要刷新后重新获取。平台登录保留。").setNegativeButton("取消",null).setPositiveButton("清理",(d,which)->controller.clearRecommendationCache()).show();
    }
    @Override public void newPresentation(){pauseExposure();exposure.newPresentation();}
    private void clearRefreshDraw(){
        refreshDrawEpoch++;
        if(refreshDrawFallback!=null){searchHandler.removeCallbacks(refreshDrawFallback);refreshDrawFallback=null;}
        if(refreshDraw!=null&&list!=null){
            if(list.getViewTreeObserver().isAlive())list.getViewTreeObserver().removeOnPreDrawListener(refreshDraw);
            refreshDraw=null;
        }
    }
    @Override public void beforeFeedDraw(Runnable complete){
        clearRefreshDraw();
        if(list==null||!"feed".equals(page)||!exposureForeground||!list.isShown()||!list.isAttachedToWindow()){
            complete.run();return;
        }
        long epoch=refreshDrawEpoch;
        // Complete in the presentation frame when available. A suspended or
        // obscured window can stop producing frames even after the list commits.
        Runnable finish=()->{if(epoch==refreshDrawEpoch){clearRefreshDraw();complete.run();}};
        refreshDraw=()->{finish.run();return true;};
        refreshDrawFallback=finish;
        list.getViewTreeObserver().addOnPreDrawListener(refreshDraw);
        searchHandler.postDelayed(finish,1500);
        list.invalidate();
    }
    @Override public void previewReady(){
        if(topicScrolling)previewPending=true;
        else updatePreviews();
    }
    private void updatePreviews(){
        previewPending=false;
        if(!"feed".equals(page)&&!sourceHotPage())return;
        List<FeedStore.Row> rows=displayedRows();
        for(int i=0;i<list.getChildCount();i++){
            int index=list.getFirstVisiblePosition()+i;
            if(index>=rows.size())break;
            FeedStore.Row row=rows.get(index);
            View child=list.getChildAt(i);
            if(row.eventId.equals(child.getTag())&&child instanceof ViewGroup wrapper
                    &&wrapper.getChildAt(0) instanceof Card card&&card.summary.getVisibility()==View.GONE)
                card.showPreview(controller.bodyPreview(row.candidate));
        }
    }
    @Override public void nativeShellReady(){
        nativeFeedReady=true;readerAfterNativeDraw();
    }
    @Override public void feed(List<FeedStore.Row> rows,int position,int offset,boolean newest){
        pauseExposure();feedIdentities=new HashSet<>();for(FeedStore.Row row:rows)feedIdentities.add(row.eventId);
        nativeFeedReady=true;readerAfterNativeDraw();
        if(restoreAnchor!=null){position=Math.min(restorePosition,Math.max(0,rows.size()-1));for(int n=0;n<rows.size();n++)if(EventGroups.matches(rows.get(n),restoreAnchor)){position=n;break;}offset=restoreOffset;restoreAnchor=null;}
        feedReceived=true;feed=rows;if(!refreshing)planTopics();settleEmpty();this.newest=newest;feedPosition=position;feedOffset=offset;
        updateToolbar();
        if("feed".equals(page)){adapter.notifyDataSetChanged();if(position==0&&offset==0)list.setSelectionFromTop(0,0);else selectPosition(position,offset);}
    }
    @Override public boolean preparesTopics(){return true;}
    @Override public void prepareTopics(List<FeedStore.Row> candidates){warmingTopics=candidates;planTopics();}
    private void planTopics(){
        if(topicPreparation==null)return;
        List<Item> items=new ArrayList<>();
        if(sourceHotPage()&&hotSource==Source.TIEBA&&list!=null){
            for(int i=Math.max(0,list.getFirstVisiblePosition());i<=list.getLastVisiblePosition()&&i<sourceHotRows.size();i++)
                items.add(sourceHotRows.get(i).candidate.readerItem());
        }
        if("search".equals(page))for(FeedStore.Row row:pendingSearch)items.add(row.candidate.readerItem());
        for(List<FeedStore.Row> rows:List.of(feed,searchRows,warmingTopics))for(FeedStore.Row row:rows)items.add(row.candidate.readerItem());
        topicPreparation.plan(items);
    }
    private boolean topicPrepared(FeedStore.Row row){Item item=row.candidate.readerItem();return !TopicPreparation.supports(item)||topicPreparation.ready(item)!=null;}
    private void publishPreparedTopics(){
        ArticleSessionSnapshot.run(this::publishTopicSnapshot);
    }
    private void publishTopicSnapshot(){
        if(topicPreparation==null||topicScrolling)return;
        List<FeedStore.Row> nextSearch=TopicPublication.select(pendingSearch,searchRows,this::topicPrepared);
        if(searchRows.equals(nextSearch))return;
        searchRows=nextSearch;
        planTopics();
        if("search".equals(page))adapter.notifyDataSetChanged();
    }
    @Override public void sources(Map<Source,JSONObject> states){
        sources=states;
        if("sources".equals(page))adapter.notifyDataSetChanged();
        if(sourceHotPage()&&sourceHotState!=null&&!sourceHotRefreshing){
            JSONObject state=states.get(hotSource);
            if(state==null)return;
            if(state.optLong("committed")!=sourceHotState.optLong("committed"))loadSourceHot(false);
            else{
                sourceHotState=state;
                if(sourceHotRows.isEmpty())adapter.notifyDataSetChanged();
                updateToolbar();
            }
        }
    }
    @Override public void onTrimMemory(int level){super.onTrimMemory(level);if(PrefetchPolicy.memoryPressure(level)&&controller!=null)controller.memoryPressure();}
    @Override public void state(boolean loading,boolean updateAvailable){boolean changed=this.loading!=loading;this.loading=loading;settleEmpty();this.updateAvailable=updateAvailable;updateToolbar();updateStatusDescription();if(changed&&feed.isEmpty()&&"feed".equals(page))adapter.notifyDataSetChanged();}
    @Override public void error(String message){nativeFeedReady=true;readerAfterNativeDraw();Toast.makeText(this,message,Toast.LENGTH_SHORT).show();}
    // Leaving the home feed exits this app task, including any older home entry.
    // Inner settings/source pages still return within the current activity.
    private void back(){if(sourceHotPage())show("sources");else if(settingsPage()&&!"settings".equals(page))show("settings");else if(!"feed".equals(page))show("feed");else finishAffinity();}
    @Override public void onBackPressed(){back();}
    @Override protected void onResume(){super.onResume();adapter.notifyDataSetChanged();exposureForeground=true;startupForeground=true;openingReader=false;if(topicPreparation!=null){planTopics();publishPreparedTopics();topicPreparation.resume();}if(!ReaderStartup.pending()){java.lang.ref.WeakReference<DiscoveryActivity> ownerRef=new java.lang.ref.WeakReference<>(this);ReaderStartup.defer(getApplicationContext(),()->{DiscoveryActivity owner=ownerRef.get();if(owner!=null&&!owner.isDestroyed()&&owner.controller!=null)owner.controller.readerReady();});}readerAfterNativeDraw();if(controller!=null){controller.feedPage("feed".equals(page));controller.start();if(loginReturn!=null){Source source=loginReturn;loginReturn=null;controller.refreshSourceHot(source,null);}}if(list!=null)list.post(reportExposure);if("search".equals(page))searchPool();if(sourceHotPage())loadSourceHot(sourceHotState==null);}
    @Override protected void onPostResume(){super.onPostResume();updateRefreshAnimation();}
    @Override protected void onPause(){exposureForeground=false;updateRefreshAnimation();pauseExposure();super.onPause();}
    @Override public void onWindowFocusChanged(boolean focused){super.onWindowFocusChanged(focused);updateRefreshAnimation();if(focused)sampleExposure();else pauseExposure();}
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);if(request==301){recreate();return;}
    }
    private void cancelStartupRead(){startupReadEpoch++;startupReadCandidate=null;startupReadWaiting=false;}
    private long pendingBoardRevision(){
        if(sourceHotPage()&&refreshBusy())return sourceHotState==null?0:sourceHotState.optLong("committed");
        return interruptedBoardRevision;
    }
    @Override protected void onStop(){interruptedBoardRevision=pendingBoardRevision();sourceHotRefreshing=false;sourceHotRequest++;if(topicPreparation!=null)topicPreparation.pause();searchHandler.removeCallbacks(runSearch);if(controller!=null)controller.cancelSearch();clearRefreshDraw();startupForeground=false;readerDrawQueued=false;if(list!=null){list.removeCallbacks(releaseReaderStartup);if(readerDraw!=null){list.getViewTreeObserver().removeOnPreDrawListener(readerDraw);readerDraw=null;}}cancelStartupRead();remember();if(controller!=null)controller.stop();super.onStop();}
    @Override protected void onSaveInstanceState(Bundle out){remember();out.putString("page",page);out.putString("searchQuery",searchInput.getText().toString());if(controller!=null)out.putString("sourceFilter",controller.sourceFilter());out.putInt("sourceListPosition",sourceListPosition);out.putInt("sourceListOffset",sourceListOffset);if(sourceHotPage()){out.putString("hotSource",hotSource.name());out.putLong("interruptedBoardRevision",pendingBoardRevision());}out.putInt("feedPosition",feedPosition);out.putInt("feedOffset",feedOffset);out.putString("feedAnchor",feedPosition<feed.size()?feed.get(feedPosition).eventId:"");if(loginReturn!=null)out.putString("loginReturn",loginReturn.name());super.onSaveInstanceState(out);}
    @Override protected void onDestroy(){if(topicPreparation!=null)topicPreparation.close();searchHandler.removeCallbacks(confirmEmpty);searchHandler.removeCallbacks(runSearch);clearRefreshDraw();pauseExposure();if(list!=null&&list.getViewTreeObserver().isAlive())list.getViewTreeObserver().removeOnGlobalLayoutListener(exposureLayout);if(controller!=null)controller.close();super.onDestroy();}
    @Override public int feedCapacity(List<FeedStore.Row> candidates){return Math.min(FeedBatch.SIZE,candidates.size());}
    private final class Card extends LinearLayout {
        final TextView title,summary,meta;final LinearLayout body;
        Card(){super(DiscoveryActivity.this);setOrientation(HORIZONTAL);setBaselineAligned(false);setGravity(Gravity.TOP);setPadding(dp(12),dp(10),dp(12),dp(6));
            body=column();addView(body,new LayoutParams(LayoutParams.MATCH_PARENT,LayoutParams.WRAP_CONTENT));
            title=text("",16,ink);title.setLineSpacing(dp(3),1);title.setTypeface(null,Typeface.BOLD);body.addView(title);
            summary=text("",12,muted);summary.setMaxLines(1);summary.setEllipsize(android.text.TextUtils.TruncateAt.END);summary.setPadding(0,dp(6),0,0);body.addView(summary);
            meta=text("",11,muted);meta.setPadding(0,dp(4),0,0);body.addView(meta);
        }
        void bind(FeedStore.Row row,int index){
            content(row,index);
            HotCandidate candidate=row.candidate;
            setBackground(surface(paper));
            setFocusable(sourceHotPage()?View.FOCUSABLE:View.FOCUSABLE_AUTO);
            setOnClickListener(v->open(candidate));
            boolean grouped=row.entries.size()>1;
            setOnLongClickListener(grouped?v->{chooseReadingSource(row);return true;}:null);
            setLongClickable(grouped);
        }
        void content(FeedStore.Row row,int index){
            HotCandidate candidate=row.candidate;boolean seen=readHistory.seen(candidate);title.setText(candidate.title);title.setTextSize(15);title.setTextColor(seen?muted:ink);
            meta.setText((seen?"已读 · ":"")+candidate.source.label+(row.entries.size()>1?" · "+row.entries.size()+" 个来源入口":"")+" · "+(candidate.publishedAt==null?"获取于 "+time(candidate.observedAt):"来源时间 "+time(candidate.publishedAt)));
            String preview=HotCandidate.clean(candidate.snippet,1600);
            String normalized=preview.replaceAll("[\\p{P}\\p{Z}\\s]","").toLowerCase(Locale.ROOT);
            String heading=candidate.title.replaceAll("[\\p{P}\\p{Z}\\s]","").toLowerCase(Locale.ROOT);
            if(normalized.isEmpty()||heading.contains(normalized))preview=controller.bodyPreview(candidate);
            showPreview(preview);
        }
        void showPreview(String preview){
            if(preview.codePointCount(0,preview.length())>36)preview=HotCandidate.clean(preview,36)+"…";
            summary.setText(preview);summary.setVisibility(preview.isEmpty()?View.GONE:View.VISIBLE);
        }
    }
    private final class SourceCard extends LinearLayout {
        final LinearLayout details;
        final TextView title,status,enter;
        final Switch enabled;
        SourceCard(){
            super(DiscoveryActivity.this);
            setPadding(dp(12),dp(12),dp(8),dp(12));setGravity(Gravity.CENTER_VERTICAL);setBackground(surface(paper));
            details=column();details.setFocusable(true);
            title=text("",18,ink);status=text("",12,muted);status.setPadding(0,dp(8),0,0);
            details.addView(title);details.addView(status);addView(details,new LayoutParams(0,-2,1));
            enabled=new Switch(DiscoveryActivity.this);enabled.setMinHeight(dp(48));enabled.setMinWidth(dp(48));addView(enabled);
            enter=button("进入",()->{});addView(enter);
        }
        void bind(Source source){
            JSONObject state=sources.get(source);title.setText(source.label+" · "+source.category);status.setText(sourceStatus(state));
            details.setOnClickListener(v->sourceMenu(source));
            enabled.setOnCheckedChangeListener(null);enabled.setChecked(state!=null&&state.optBoolean("enabled"));enabled.setEnabled(state!=null);
            enabled.setContentDescription("启用"+source.label);enabled.setOnCheckedChangeListener((v,on)->{remember();controller.enable(source,on);});
            enter.setContentDescription("进入"+source.label+"热榜");enter.setOnClickListener(v->showSourceHot(source));
        }
    }
    private List<FeedStore.Row> displayedRows(){return sourceHotPage()?sourceHotRows:"search".equals(page)?searchRows:feed;}
    private final class Rows extends BaseAdapter {
        @Override public int getViewTypeCount(){return 4;}
        @Override public int getItemViewType(int position){if(settingsPage())return 3;if("sources".equals(page))return 1;int count=displayedRows().size();return count==0?2:0;}
        @Override public int getCount(){if(settingsPage())return settingsEntries().length;if("sources".equals(page))return HotSourceCatalog.HOT.size();int count=displayedRows().size();return count==0?1:count;}
        @Override public Object getItem(int position){return position;}
        @Override public long getItemId(int position){return position;}
        @Override public View getView(int position,View recycled,android.view.ViewGroup parent){
            int type=getItemViewType(position);LinearLayout wrapper=recycled instanceof LinearLayout?(LinearLayout)recycled:column();wrapper.setPadding(0,dp(5),0,dp(5));
            if(type==3){wrapper.removeAllViews();TextView value=button(settingsEntries()[position],()->settingAction(position));value.setTextSize(16);value.setTextColor(ink);value.setGravity(Gravity.CENTER_VERTICAL|Gravity.START);value.setPadding(dp(14),dp(12),dp(14),dp(12));value.setMinHeight(dp(56));value.setBackground(surface(paper));wrapper.addView(value,new LinearLayout.LayoutParams(-1,-2));return wrapper;}
            if(type==2){wrapper.removeAllViews();
                if("feed".equals(page)&&!emptyConfirmed&&!recommendationsExhausted){
                    for(int n=0;n<4;n++){LinearLayout skeleton=column();skeleton.setPadding(dp(12),dp(16),dp(12),dp(16));skeleton.setBackground(surface(paper));
                        View headline=new View(DiscoveryActivity.this);headline.setBackground(surface(line));skeleton.addView(headline,new LinearLayout.LayoutParams(dp(230),dp(12)));
                        View detail=new View(DiscoveryActivity.this);detail.setBackground(surface(line));LinearLayout.LayoutParams detailSize=new LinearLayout.LayoutParams(dp(140),dp(8));detailSize.topMargin=dp(14);skeleton.addView(detail,detailSize);
                        LinearLayout.LayoutParams spacing=new LinearLayout.LayoutParams(-1,-2);spacing.bottomMargin=dp(10);wrapper.addView(skeleton,spacing);
                    }return wrapper;
                }
                TextView value=text("search".equals(page)?searchMessage:sourceHotPage()?sourceHotMessage():recommendationsExhausted?"暂时没有可推荐的未读内容":loading?"正在获取热门话题…":(!"all".equals(controller.sourceFilter())?"这个来源暂无话题":"尚无话题"),14,muted);value.setPadding(dp(8),dp(12),dp(8),dp(12));value.setTextColor(muted);wrapper.addView(value);return wrapper;}
            if(type==1){SourceCard card=wrapper.getChildCount()>0&&wrapper.getChildAt(0) instanceof SourceCard?(SourceCard)wrapper.getChildAt(0):new SourceCard();wrapper.removeAllViews();wrapper.addView(card);card.bind(HotSourceCatalog.HOT.get(position));return wrapper;}
            Card card=wrapper.getChildCount()>0&&wrapper.getChildAt(0) instanceof Card?(Card)wrapper.getChildAt(0):new Card();wrapper.removeAllViews();wrapper.addView(card);
            card.bind(displayedRows().get(position),position);wrapper.setTag(displayedRows().get(position).eventId);return wrapper;
        }
    }
}
