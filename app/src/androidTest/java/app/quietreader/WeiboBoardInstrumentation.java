package app.quietreader;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.os.Bundle;
import android.webkit.*;
import java.io.ByteArrayInputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import static app.quietreader.Models.*;

/** Controlled source collection and explicit Weibo WebView fallback. */
public final class WeiboBoardInstrumentation extends Instrumentation {
    private Activity activity;
    private int checks,failures;
    private final StringBuilder report=new StringBuilder();

    @Override public void onCreate(Bundle args){super.onCreate(args);start();}

    private void check(boolean ok,String label){
        checks++;
        if(!ok)failures++;
        report.append(ok?"PASS ":"FAIL ").append(label).append('\n');
    }

    private void webFallback(String title)throws Exception{
        AtomicReference<DynamicBoard> board=new AtomicReference<>();
        AtomicReference<List<Item>> rows=new AtomicReference<>();
        AtomicReference<Exception> error=new AtomicReference<>();
        CountDownLatch done=new CountDownLatch(1);
        byte[] fixture=("<html><body><div id='pl_top_realtimehot'><table><tr><td class='td-02'>"
                +"<a href='/weibo?q="+title+"'>"+title+"</a></td></tr></table></div></body></html>")
                .getBytes(StandardCharsets.UTF_8);
        runOnMainSync(()->{
            try{
                DynamicBoard reader=new DynamicBoard(activity,Source.WEIBO,new Repository.Result<List<Item>>(){
                    public void success(List<Item> value){rows.set(value);done.countDown();}
                    public void failure(String why){done.countDown();}
                });
                board.set(reader);
                Field field=DynamicBoard.class.getDeclaredField("web");
                field.setAccessible(true);
                WebView web=(WebView)field.get(reader);
                WebViewClient delegate=web.getWebViewClient();
                check(web.getSettings().getCacheMode()==WebSettings.LOAD_NO_CACHE,"fallback uses current source HTML");
                check(web.getSettings().getDomStorageEnabled()&&CookieManager.getInstance().acceptThirdPartyCookies(web),
                        "fallback retains session configuration");
                web.setWebViewClient(new WebViewClient(){
                    @Override public WebResourceResponse shouldInterceptRequest(WebView w,WebResourceRequest r){
                        return new WebResourceResponse("text/html","UTF-8",new ByteArrayInputStream(fixture));
                    }
                    @Override public void onPageCommitVisible(WebView w,String url){delegate.onPageCommitVisible(w,url);}
                    @Override public void onPageFinished(WebView w,String url){delegate.onPageFinished(w,url);}
                    @Override public boolean shouldOverrideUrlLoading(WebView w,WebResourceRequest r){return delegate.shouldOverrideUrlLoading(w,r);}
                });
                web.stopLoading();
                web.loadDataWithBaseURL(Source.WEIBO.boardPage(),new String(fixture,StandardCharsets.UTF_8),"text/html","UTF-8",null);
            }catch(Exception failure){error.set(failure);done.countDown();}
        });
        try{
            check(done.await(10,TimeUnit.SECONDS),"fallback completes");
            if(error.get()!=null)throw error.get();
            List<Item> prepared=rows.get();
            check(prepared!=null&&prepared.size()==1&&title.equals(prepared.get(0).title),"fallback parses the controlled current WebView");
        }finally{if(board.get()!=null)runOnMainSync(board.get()::close);}
    }

    private void cancelledFallback()throws Exception{
        AtomicReference<Exception> error=new AtomicReference<>();
        runOnMainSync(()->{
            try{
                int[] callbacks={0};
                DynamicBoard board=new DynamicBoard(activity,Source.WEIBO,new Repository.Result<List<Item>>(){
                    public void success(List<Item> value){callbacks[0]++;}
                    public void failure(String why){callbacks[0]++;}
                });
                board.close();
                Method fail=DynamicBoard.class.getDeclaredMethod("fail");
                fail.setAccessible(true);
                fail.invoke(board);
                check(callbacks[0]==0,"closed fallback does not deliver late results");
            }catch(Exception failure){error.set(failure);}
        });
        if(error.get()!=null)throw error.get();
    }

    @Override public void onStart(){
        String database="test-ui-weibo-board-"+System.nanoTime()+".db";
        try{
            new HotSourceCollectorProbe(this,this::check).run();
            Intent intent=new Intent(getTargetContext(),DiscoveryActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    .putExtra("test_skip_fetch",true).putExtra("test_database",database);
            activity=startActivitySync(intent);
            webFallback("QR_WEB_FIRST");
            webFallback("QR_WEB_SECOND");
            cancelledFallback();
        }catch(Throwable error){
            failures++;
            report.append("ERROR ").append(android.util.Log.getStackTraceString(error)).append('\n');
        }finally{
            if(activity!=null){runOnMainSync(activity::finish);waitForIdleSync();}
            getTargetContext().deleteDatabase(database);
        }
        report.append("checks=").append(checks).append(" failures=").append(failures).append('\n');
        Bundle result=new Bundle();
        result.putString("stream",report.toString());
        finish(failures==0?Activity.RESULT_OK:Activity.RESULT_CANCELED,result);
    }
}
