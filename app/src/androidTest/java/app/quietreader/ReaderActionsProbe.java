package app.quietreader;

import android.app.*;
import android.content.*;
import android.graphics.Bitmap;
import android.graphics.drawable.GradientDrawable;
import android.os.*;
import android.view.*;
import android.webkit.WebView;
import android.widget.*;
import java.io.*;
import java.lang.reflect.Field;
import java.util.concurrent.*;
import static app.quietreader.Models.*;

/** Real reader toolbar and matching action sheet, with no live account or source requests. */
final class ReaderActionsProbe {
    private final Instrumentation test;private final boolean dark;private MainActivity reader;private Repository repo;private int checks,failures;private final StringBuilder report=new StringBuilder();
    ReaderActionsProbe(Instrumentation test,boolean dark){this.test=test;this.dark=dark;}
    private Object field(String name){try{Field value=MainActivity.class.getDeclaredField(name);value.setAccessible(true);return value.get(reader);}catch(Exception error){throw new IllegalStateException(error);}}
    private void ui(Runnable action){test.runOnMainSync(action);test.waitForIdleSync();}
    private void check(boolean good,String name){checks++;if(!good)failures++;report.append(good?"PASS ":"FAIL ").append(name).append('\n');}
    private View find(View view,String label){if(label.contentEquals(view.getContentDescription()==null?"":view.getContentDescription())||view instanceof TextView&&label.contentEquals(((TextView)view).getText()))return view;if(view instanceof ViewGroup)for(int n=0;n<((ViewGroup)view).getChildCount();n++){View found=find(((ViewGroup)view).getChildAt(n),label);if(found!=null)return found;}return null;}
    private View toolbar(){
        View more=find(reader.getWindow().getDecorView(),"更多选项");
        if(more==null||!(more.getParent() instanceof View))throw new IllegalStateException("Reader toolbar button missing");
        return (View)more.getParent();
    }
    void run(){
        Context context=test.getTargetContext();
        SharedPreferences prefs=context.getSharedPreferences("appearance",0);
        boolean had=prefs.contains("mode");int previous=prefs.getInt("mode",0);
        SharedPreferences readerPrefs=context.getSharedPreferences("MainActivity",0);
        boolean hadFont=readerPrefs.contains("font");int previousFont=readerPrefs.getInt("font",14);
        String database="test-ui-reader-actions-"+java.util.UUID.randomUUID()+".db";
        SettingsActivity settings=null;DiscoveryActivity home=null;
        try{
            prefs.edit().putInt("mode",dark?2:1).commit();Item item=new Item(Source.V2EX,"统一菜单合成正文","https://www.v2ex.com/t/"+System.currentTimeMillis(),"");Document body=new Document();body.url=item.url;body.title=item.title;body.byline="实际作者";body.blocks.add(new Block("text","这是已准备好的阅读正文。".repeat(120)));ArticleVersion.capture(item,body);
            ui(()->{repo=new Repository(test.getTargetContext());repo.cacheArticle(body);});reader=(MainActivity)test.startActivitySync(new Intent(test.getTargetContext(),MainActivity.class).putExtra("discovery_item",item.json().toString()).putExtra("direct_reader",true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TASK));
            long until=SystemClock.elapsedRealtime()+7000;while(field("readerWeb")==null&&SystemClock.elapsedRealtime()<until)Thread.sleep(40);
            ui(()->{check(field("readerWeb") instanceof WebView,"cached article uses the unified reader");check(find(reader.getWindow().getDecorView(),"V2EX")==null&&find(reader.getWindow().getDecorView(),"New")==null,"reader toolbar contains no source name or brand");View more=find(reader.getWindow().getDecorView(),"更多选项");check(more!=null&&more.performClick(),"actual toolbar opens reader controls");});
            ui(()->{Dialog opened=(Dialog)field("readerActions");if(opened!=null)opened.dismiss();});
            long renderUntil=SystemClock.elapsedRealtime()+7000;boolean[] rendered={false};
            while(!rendered[0]&&SystemClock.elapsedRealtime()<renderUntil){ui(()->{WebView web=(WebView)field("readerWeb");rendered[0]=web.getContentHeight()*web.getScale()>web.getHeight()+200;});Thread.sleep(30);}
            int[] readerHeight={0};ui(()->{WebView web=(WebView)field("readerWeb");readerHeight[0]=web.getHeight();check(find(reader.getWindow().getDecorView(),"返回")==null,"reader has no redundant back button");web.scrollTo(0,500);});Thread.sleep(150);
            ui(()->{View bar=toolbar();check(bar.getTranslationY()<0,"reader downward browsing hides toolbar");check(((WebView)field("readerWeb")).getHeight()==readerHeight[0],"hide does not resize WebView");});Thread.sleep(200);
            ui(()->{check(toolbar().getTranslationY()<0,"reader idle keeps toolbar hidden");((WebView)field("readerWeb")).scrollTo(0,200);});Thread.sleep(150);
            ui(()->{check(toolbar().getTranslationY()==0,"reader upward browsing restores toolbar");find(reader.getWindow().getDecorView(),"更多选项").performClick();});
            Dialog sheet=(Dialog)field("readerActions");test.waitForIdleSync();Thread.sleep(200);
            ui(()->{
                check(sheet!=null&&sheet.isShowing(),"reader action sheet is visible");check((sheet.getWindow().getAttributes().gravity&Gravity.VERTICAL_GRAVITY_MASK)==Gravity.BOTTOM,"controls open as a bottom sheet");
                View root=sheet.getWindow().getDecorView();float density=reader.getResources().getDisplayMetrics().density;
                for(String label:new String[]{"重新读取","来源 / 登录"}){View row=find(root,label);android.graphics.Rect rect=new android.graphics.Rect();check(row!=null&&row.getGlobalVisibleRect(rect)&&rect.height()>=48*density-1,"visible minimum touch target: "+label);if(row!=null)check(((TextView)row).getCurrentTextColor()==Theme.ink(reader),"page text palette: "+label);}
                check(find(root,"阅读字号")==null&&find(root,"外观")==null&&find(root,"阅读设置")==null,
                        "reader action sheet leaves appearance controls in Discovery settings");
                View row=find(root,"重新读取");check(row!=null&&((View)row.getParent()).getBackground() instanceof GradientDrawable&&((GradientDrawable)((View)row.getParent()).getBackground()).getColor().getDefaultColor()==Theme.background(reader),"sheet surface matches the reader palette");
            });
            Bitmap shot=test.getUiAutomation().takeScreenshot();if(shot==null)throw new IOException("Missing menu screenshot");try(FileOutputStream out=new FileOutputStream(new File(test.getTargetContext().getExternalFilesDir(null),"minimal-reader-menu-"+(dark?"dark":"light")+".png"))){shot.compress(Bitmap.CompressFormat.PNG,100,out);}finally{shot.recycle();}
            ui(sheet::dismiss);
            // Restore the saved value in finally. Start appearance settings with a fresh font preference.
            readerPrefs.edit().remove("font").commit();
            home=(DiscoveryActivity)test.startActivitySync(new Intent(context,DiscoveryActivity.class)
                    .putExtra("test_skip_fetch",true).putExtra("test_database",database)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            DiscoveryActivity discovery=home;
            ui(()->{View button=find(discovery.getWindow().getDecorView(),"设置");
                check(button!=null&&button.performClick(),"Discovery settings button is clickable");});
            Instrumentation.ActivityMonitor monitor=test.addMonitor(SettingsActivity.class.getName(),null,false);
            try{
                ui(()->{View row=find(discovery.getWindow().getDecorView(),"阅读外观");
                    android.graphics.Rect bounds=new android.graphics.Rect();
                    float density=discovery.getResources().getDisplayMetrics().density;
                    check(row!=null&&row.getGlobalVisibleRect(bounds)&&bounds.height()>=48*density-1,
                            "Discovery appearance has a visible minimum touch target");
                    check(row instanceof TextView&&((TextView)row).getCurrentTextColor()==Theme.ink(discovery),
                            "Discovery appearance row uses the current theme");
                    check(row!=null&&row.performClick(),"Discovery appearance action is clickable");});
                settings=(SettingsActivity)test.waitForMonitorWithTimeout(monitor,5000);
                check(settings!=null&&!sheet.isShowing(),"Discovery appearance opens reading settings");
            }finally{test.removeMonitor(monitor);}
            if(settings!=null){
                SettingsActivity appearance=settings;
                ui(()->{
                    View root=appearance.getWindow().getDecorView();
                    View control=find(root,"阅读字号，14 至 28");
                    check(control instanceof SeekBar&&((SeekBar)control).getMin()==14&&((SeekBar)control).getMax()==28,
                            "reading settings exposes the 14 through 28 font range");
                    check(control instanceof SeekBar&&((SeekBar)control).getProgress()==14&&find(root,"阅读字号 · 14")!=null,
                            "a fresh font preference defaults to 14 in reading settings");
                });
            }
        }catch(Throwable error){failures++;report.append("ERROR ").append(error.getClass().getSimpleName()).append(':').append(error.getMessage()).append('\n');}
        finally{
            SettingsActivity end=settings;DiscoveryActivity endHome=home;
            ui(()->{if(end!=null)end.finish();if(endHome!=null)endHome.finish();if(reader!=null)reader.finish();if(repo!=null)repo.close();});
            SharedPreferences.Editor edit=prefs.edit();
            if(had)edit.putInt("mode",previous);else edit.remove("mode");edit.commit();
            SharedPreferences.Editor fontEdit=readerPrefs.edit();
            if(hadFont)fontEdit.putInt("font",previousFont);else fontEdit.remove("font");fontEdit.commit();
            context.deleteDatabase(database);
        }
        Bundle result=new Bundle();result.putString("stream",report.append("checks=").append(checks).append(" failures=").append(failures).append('\n').toString());test.finish(failures==0?Activity.RESULT_OK:Activity.RESULT_CANCELED,result);
    }
}
