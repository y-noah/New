package app.New;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.webkit.*;
import android.widget.*;
import java.io.ByteArrayInputStream;
import java.util.Collections;

/** One-image, script-free preview. Each retry owns a new WebView; old callbacks are ignored. */
final class ImagePreview {
    interface Loader { WebResourceResponse load() throws Exception; }
    interface GalleryLoader { WebResourceResponse load(String url) throws Exception; }
    private static final String PAGE="https://new.invalid/image-preview";
    private final Activity activity;
    private final java.util.List<String> urls;
    private int index;
    private final boolean dark;
    private final java.util.function.Consumer<String> invalidate;
    private final Runnable cancelLoad;
    private final java.util.function.Supplier<GalleryLoader> beginLoad;
    private Button previous,next;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final LinearLayout layout;
    private final TextView status;
    private final ProgressBar progress;
    private final AlertDialog dialog;
    private TextView compactTitle;
    private volatile WebView current;
    private volatile boolean closed;
    private boolean settled,checking;
    private Runnable slow,inspectionTimeout,navigation;

    ImagePreview(Activity activity,String url,boolean dark,Loader loader,Runnable invalidate){
        this(activity,Collections.singletonList(url),0,dark,u->loader.load(),u->invalidate.run());
    }
    ImagePreview(Activity activity,java.util.List<String> urls,int index,boolean dark,GalleryLoader loader,java.util.function.Consumer<String> invalidate){
        this(activity,urls,index,dark,loader,invalidate,()->{},()->loader);
    }
    ImagePreview(Activity activity,java.util.List<String> urls,int index,boolean dark,GalleryLoader loader,java.util.function.Consumer<String> invalidate,Runnable cancelLoad,java.util.function.Supplier<GalleryLoader> beginLoad){
        this.cancelLoad=cancelLoad;this.beginLoad=beginLoad;
        this.activity=activity;this.urls=new java.util.ArrayList<>(urls);this.index=index;this.dark=dark;this.invalidate=invalidate;
        int padding=(int)(16*activity.getResources().getDisplayMetrics().density);
        layout=new LinearLayout(activity);layout.setOrientation(LinearLayout.VERTICAL);
        layout.setBackgroundColor(dark?0xff1f2025:0xfffafafa);
        status=new TextView(activity);status.setTextSize(14);status.setTextColor(dark?0xff9b9da7:0xff696c76);
        status.setPadding(padding,padding,padding,padding);status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);layout.addView(status);
        progress=new ProgressBar(activity,null,android.R.attr.progressBarStyleHorizontal);progress.setIndeterminate(true);layout.addView(progress);
        if(urls.size()>1){
            LinearLayout nav=new LinearLayout(activity);
            previous=new Button(activity);previous.setText("上一张");previous.setOnClickListener(v->move(-1));nav.addView(previous,new LinearLayout.LayoutParams(0,-2,1));
            next=new Button(activity);next.setText("下一张");next.setOnClickListener(v->move(1));nav.addView(next,new LinearLayout.LayoutParams(0,-2,1));layout.addView(nav);
        }
        AlertDialog.Builder builder=new AlertDialog.Builder(activity).setTitle("正文图片 · 双指缩放").setView(layout).setNegativeButton("重试",null).setPositiveButton("关闭",null);
        if(activity.getResources().getConfiguration().orientation==android.content.res.Configuration.ORIENTATION_LANDSCAPE){
            compactTitle=new TextView(activity);compactTitle.setTextSize(16);compactTitle.setTextColor(dark?0xffcdcfd5:0xff30323a);
            compactTitle.setPadding(padding,padding/2,padding,padding/2);builder.setCustomTitle(compactTitle);
            status.setTextSize(12);status.setPadding(padding,0,padding,0);
        }
        dialog=builder.create();
        dialog.setOnDismissListener(ignored->{closed=true;release();});
    }
    void show(){
        dialog.show();
        if(activity.getResources().getConfiguration().orientation==android.content.res.Configuration.ORIENTATION_LANDSCAPE)
            dialog.getWindow().setLayout(android.view.ViewGroup.LayoutParams.MATCH_PARENT,android.view.ViewGroup.LayoutParams.MATCH_PARENT);
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener(v->{if(closed)return;invalidate.accept(urls.get(index));start();});start();
    }
    private void move(int delta){int target=index+delta;if(closed||target<0||target>=urls.size())return;index=target;start();}
    void dismiss(){dialog.dismiss();}
    private boolean active(WebView web){return !closed&&web==current;}
    private void release(){
        cancelLoad.run();
        if(slow!=null)handler.removeCallbacks(slow);
        if(inspectionTimeout!=null)handler.removeCallbacks(inspectionTimeout);
        if(navigation!=null)handler.removeCallbacks(navigation);
        WebView old=current;current=null;checking=false;
        if(old!=null){old.getSettings().setJavaScriptEnabled(false);old.stopLoading();layout.removeView(old);old.destroy();}
    }
    private void finish(WebView web,boolean ready,String message){
        if(!active(web)||settled)return;
        settled=true;checking=false;web.getSettings().setJavaScriptEnabled(false);
        if(slow!=null)handler.removeCallbacks(slow);
        if(inspectionTimeout!=null)handler.removeCallbacks(inspectionTimeout);
        progress.setVisibility(View.GONE);status.setText(message);
        if(compactTitle!=null&&ready)status.setVisibility(View.GONE);
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setEnabled(true);
    }
    private void start(){
        if(closed)return;release();final GalleryLoader pageLoader=beginLoad.get();settled=false;
        final String url=urls.get(index);
        String title="正文图片 "+(index+1)+" / "+urls.size()+" · 双指缩放";
        if(compactTitle!=null)compactTitle.setText(title);else dialog.setTitle(title);
        if(previous!=null){previous.setEnabled(index>0);next.setEnabled(index+1<urls.size());}
        status.setText("正在加载图片…");status.setVisibility(View.VISIBLE);progress.setVisibility(View.VISIBLE);dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setEnabled(false);
        WebView web=new WebView(activity);current=web;
        web.setOnTouchListener(new View.OnTouchListener(){
            float x,y;boolean multiple;float initialScale;
            public boolean onTouch(View v,android.view.MotionEvent event){
                if(event.getActionMasked()==android.view.MotionEvent.ACTION_DOWN){x=event.getX();y=event.getY();multiple=false;if(initialScale==0)initialScale=web.getScale();}
                if(event.getPointerCount()>1)multiple=true;
                if(event.getActionMasked()==android.view.MotionEvent.ACTION_UP&&!multiple&&urls.size()>1&&web.getScale()<=initialScale*1.05f){
                    float dx=event.getX()-x,dy=event.getY()-y;
                    if(Math.abs(dx)>80*activity.getResources().getDisplayMetrics().density&&Math.abs(dx)>Math.abs(dy)*2){
                        int delta=dx<0?1:-1;if(index+delta>=0&&index+delta<urls.size()){handler.post(()->{if(active(web))move(delta);});return true;}
                    }
                }
                return false;
            }
        });
        WebSettings settings=web.getSettings();settings.setJavaScriptEnabled(false);settings.setAllowFileAccess(false);settings.setAllowContentAccess(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);settings.setCacheMode(WebSettings.LOAD_NO_CACHE);
        settings.setBuiltInZoomControls(true);settings.setDisplayZoomControls(false);settings.setUseWideViewPort(true);settings.setLoadWithOverviewMode(true);
        Theme.configureWeb(web,false);
        if(android.os.Build.VERSION.SDK_INT<=27)web.setLayerType(View.LAYER_TYPE_SOFTWARE,null);
        // Reserve controls first, then give the image the remaining measured space.
        // A fixed image height can extend under the buttons in landscape/large fonts.
        layout.setMinimumHeight((int)(activity.getResources().getDisplayMetrics().heightPixels*.75));
        layout.addView(web,new LinearLayout.LayoutParams(-1,0,1));
        final String html="<!doctype html><html lang='zh-CN'><head><meta charset='utf-8'><meta name='viewport' content='width=device-width,initial-scale=1'><meta http-equiv='Content-Security-Policy' content=\"default-src 'none'; img-src https:; style-src 'unsafe-inline'; base-uri 'none'; form-action 'none'\"><style>body{margin:0;background:"+(dark?"#1f2025;color:#cdcfd5":"#fafafa;color:#30323a")+"}img{width:100%;height:auto}</style></head><body><img src='"+ReaderHtml.escape(url)+"' alt='图片暂不可用'></body></html>";
        web.setWebViewClient(new WebViewClient(){
            @Override public boolean shouldOverrideUrlLoading(WebView w,WebResourceRequest request){return true;}
            @Override public WebResourceResponse shouldInterceptRequest(WebView w,WebResourceRequest request){
                if(!active(w))return unavailable();
                String requested=request.getUrl().toString();
                if(request.isForMainFrame()&&PAGE.equals(requested))return new WebResourceResponse("text/html","UTF-8",200,"OK",Collections.singletonMap("Cache-Control","no-store"),new ByteArrayInputStream(html.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
                if(!url.equals(requested))return unavailable();
                try{WebResourceResponse response=pageLoader.load(url);if(response==null||!active(w))throw new java.io.IOException("Missing image response");return response;}
                catch(Exception failure){handler.post(()->finish(w,false,"图片加载失败，请点「重试」。"));return unavailable();}
            }
            @Override public void onReceivedError(WebView w,WebResourceRequest request,WebResourceError error){
                if(request.isForMainFrame()||url.equals(request.getUrl().toString()))finish(w,false,"图片加载失败，请点「重试」。");
            }
            @Override public void onReceivedHttpError(WebView w,WebResourceRequest request,WebResourceResponse response){
                if(request.isForMainFrame()||url.equals(request.getUrl().toString()))finish(w,false,"图片加载失败，请点「重试」。");
            }
            @Override public void onPageFinished(WebView w,String page){
                if(!active(w)||settled||checking||!PAGE.equals(w.getUrl()))return;
                checking=true;
                // Fixed read-only inspection of our escaped one-image document, never a source page.
                // CSP forbids page scripts and navigation; scripting is off before status is changed.
                inspectionTimeout=()->finish(w,false,"图片尚未显示，请点「重试」。");handler.postDelayed(inspectionTimeout,3000);
                w.getSettings().setJavaScriptEnabled(true);
                w.evaluateJavascript("(document.images.length===1&&document.images[0].complete&&document.images[0].naturalWidth>0&&document.images[0].naturalHeight>0)?'ready':'unavailable'",result->{
                    if(!active(w)||!checking)return;
                    boolean ready="\"ready\"".equals(result);finish(w,ready,ready?"图片已显示 · 双指缩放查看细节":"图片未能显示，请点「重试」。");
                });
            }
        });
        slow=()->{if(active(web)){status.setText("图片加载较慢，可以重试或关闭后继续阅读。");dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setEnabled(true);}};
        handler.postDelayed(slow,15000);
        // Serve the exact own document like the main reader. Do not rely on a data-document
        // base URL becoming the WebView's actual committed URL. Mount before navigation.
        navigation=()->{if(active(web))web.loadUrl(PAGE);};handler.post(navigation);
    }
    private static WebResourceResponse unavailable(){return new WebResourceResponse("text/plain","utf-8",404,"Unavailable",Collections.emptyMap(),new ByteArrayInputStream(new byte[0]));}
}
