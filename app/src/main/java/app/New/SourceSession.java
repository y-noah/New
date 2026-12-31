package app.New;

import android.content.Context;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.CookieManager;
import static app.New.Models.*;

/** Platform defaults for the supported source views. */
final class SourceSession {
    static boolean authenticatedZhihu(String url){
        return UrlPolicy.belongs(Source.ZHIHU,url)&&authenticatedZhihuCookie(CookieManager.getInstance().getCookie(url));
    }
    static boolean authenticatedZhihuCookie(String cookie){return !cookieValue(cookie,"z_c0").isEmpty();}
    static boolean authenticatedWeibo(String url){
        if(!VideoPolicy.weiboTopic(url))return false;
        CookieManager cookies=CookieManager.getInstance();
        return authenticatedWeiboCookie(cookies.getCookie(url))
                ||authenticatedWeiboCookie(cookies.getCookie(WeiboPost.searchPeer(url)));
    }
    static boolean authenticatedWeiboCookie(String cookie){
        String mobile=cookieValue(cookie,"MLOGIN");
        return "1".equals(mobile)||(!"0".equals(mobile)&&!cookieValue(cookie,"SUB").isEmpty());
    }
    private static String cookieValue(String cookie,String name){
        if(cookie==null)return "";
        for(String field:cookie.split(";")){
            int at=field.indexOf('=');
            if(at>0&&name.equals(field.substring(0,at).trim()))return field.substring(at+1).trim();
        }
        return "";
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
    static boolean webOnly(Context context,Item item){
        if(item.source==Source.ZHIHU&&!ZhihuAnswers.firstPage(item).isEmpty()&&authenticatedZhihu(item.url))return false;
        return usesWeb(context,item);
    }
    static boolean usesWeb(Context context,Item item){
        // Visiting the login page must not disable the topic reader. It uses the same
        // scoped cookies and retains the browser fallback for incomplete pages.
        if(item.source==Source.TIEBA&&TiebaTopic.isTopic(item.url))return false;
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
        if(source==Source.CLS&&ArticleAccess.clsVerification(document))return true;
        if(document.loginRequired||ArticleText.incomplete(document))return false;
        if(source==Source.BAIDU&&document.sourceUnavailable&&BaiduNews.topic(document.url))return true;
        // Hupu may hydrate the authenticated response after the server-rendered
        // shell. Try the existing shared WebView before presenting its login gate.
        if(source==Source.HUPU&&document.sourceUnavailable)return HupuDiscussion.accessDenied(document);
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
