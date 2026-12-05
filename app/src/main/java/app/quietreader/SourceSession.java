package app.quietreader;

import android.content.Context;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.CookieManager;
import static app.quietreader.Models.*;

/** Platform defaults for the supported source views. */
final class SourceSession {
    static boolean authenticatedZhihu(String url){return authenticatedZhihuCookie(CookieManager.getInstance().getCookie(url));}
    static boolean authenticatedZhihuCookie(String cookie){
        if(cookie==null)return false;
        for(String field:cookie.split(";")){String value=field.trim();int at=value.indexOf('=');if(at>0&&"z_c0".equals(value.substring(0,at).trim())&&!value.substring(at+1).trim().isEmpty())return true;}
        return false;
    }
    static boolean desktop(Context context,Source source){
        return context.getSharedPreferences("source-session",0).getBoolean(source.name()+"-desktop",source!=Source.WEIBO);
    }
    static void setDesktop(Context context,Source source,boolean desktop){
        context.getSharedPreferences("source-session",0).edit().putBoolean(source.name()+"-desktop",desktop).apply();
    }
    static void preferWeb(Context context,Source source){
        if(!remembersWeb(source))return;
        context.getSharedPreferences("source-session",0).edit().putBoolean(source.name()+"-web",true).apply();
    }
    static boolean usesWeb(Context context,Item item){
        return !(item.source==Source.WEIBO&&VideoPolicy.weiboTopic(item.url))&&usesWeb(context,item.source);
    }
    static boolean usesWeb(Context context,Source source){
        // V2EX and Hupu render their thread/replies in the HTML. Send the shared account
        // cookies through Repository first; a past login visit must not force
        // scripts/analytics to run on every read. Hupu's public thread repeatedly
        // rotates request cookies in WebView; the same shared-cookie native read
        // obtains its complete current page without changing the session.
        // Failed/restricted extraction still falls back to the shared WebView.
        // BBC public article state is present in the native response; a past source-page
        // visit must not force the generic DOM route which lacks its structured body.
        return requiresWeb(source,remembersWeb(source)
                &&context.getSharedPreferences("source-session",0).getBoolean(source.name()+"-web",false));
    }
    private static boolean remembersWeb(Source source){return source==Source.WEIBO||source==Source.TIEBA;}
    static boolean requiresWeb(Source source,boolean remembered){
        // Visiting login does not make a server-rendered article require JavaScript.
        // Both routes still use the shared source cookies; native failure keeps its browser fallback.
        return source==Source.ZHIHU||remembersWeb(source)&&remembered;
    }
    static boolean nativeDocumentReady(Source source,Document document){
        // A native login response may be an unhydrated session/challenge shell.
        // The explicit reader must try its shared browser once before requiring
        // a manual source visit. Dynamic results are delivered directly, so this
        // cannot create a native/browser retry loop.
        if(document.loginRequired)return false;
        // Hupu may hydrate the authenticated response after the server-rendered
        // shell. Try the existing shared WebView before presenting its login gate.
        if(source==Source.HUPU&&document.sourceUnavailable)return false;
        // A parser's missing article state is not a successfully acquired body.
        // The existing foreground caller tries its browser once; browser results
        // are rendered directly and never fed back into this native decision.
        // Explicit video/permission statuses remain terminal.
        if(document.sourceUnavailable&&!document.filteredVideo&&!document.unsupportedVideo&&!document.videoTopic&&document.filteredVideos==0)return false;
        return document.canPresent();
    }
    // Acquisition uses the mobile search response; the user's source/login viewport stays independent.
    static String readingUserAgent(Context context,Source source){return source==Source.BAIDU?WebSettings.getDefaultUserAgent(context):userAgent(context,source);}
    static String userAgent(Context context,Source source){return desktop(context,source)?Repository.DESKTOP_UA:WebSettings.getDefaultUserAgent(context);}
    static void configure(Context context,Source source,WebView web){
        WebSettings settings=web.getSettings();
        settings.setJavaScriptEnabled(true);settings.setDomStorageEnabled(true);
        settings.setUserAgentString(userAgent(context,source));
        // Desktop Tieba omits viewport metadata. Use Android's desktop CSS viewport
        // so its virtual list is not initialized with a narrow mobile reply window.
        // The native WebView remains the size of the existing foreground surface.
        if(source==Source.TIEBA&&desktop(context,source)){
            settings.setUseWideViewPort(true);settings.setLoadWithOverviewMode(true);
        }
        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(web,source==Source.WEIBO);
    }
}
