package app.New;

import java.util.*;

/** Cache identity, separate from the complete cookies still sent to the source. */
final class ArticleCookies {
    private ArticleCookies(){}
    static String fingerprint(String url,String raw){return app.New.discovery.HotCandidate.hash(identity(url,raw));}
    static String fingerprint(String url,String raw,String peerCookie){
        String peer=WeiboPost.searchPeer(url);
        String initial=fingerprint(url,raw);
        if(peer.isEmpty())return initial;
        return app.New.discovery.HotCandidate.hash("weibo-search-v1:"+initial+":"+fingerprint(peer,peerCookie));
    }
    // A linked post belongs to its originating search. Read cookies from the
    // post path, using that origin's account boundary on the matching host.
    // Standalone posts still carry their complete, independent cache identity.
    static String linkedFingerprint(String origin,String target,String raw){
        String peer=WeiboPost.searchPeer(origin);
        if(!peer.isEmpty()&&!WeiboPost.id(target).isEmpty()){
            return fingerprint(UrlPolicy.host(target).equals(UrlPolicy.host(origin))?origin:peer,raw);
        }
        return fingerprint(target,raw);
    }
    static String identity(String url,String raw){
        if(raw==null)raw="";
        if("bbs.hupu.com".equals(UrlPolicy.host(url))&&!HupuDiscussion.threadId(url).isEmpty()){
            List<String> fields=new ArrayList<>();
            for(String field:raw.split(";")){
                String value=field.trim();
                // The forum rotates this per-thumbnail cache marker while the thread loads.
                if(!value.isEmpty()&&!cookieName(value).matches("^\\.thumbcache_[0-9a-fA-F]{32}$"))fields.add(value);
            }
            return String.join("; ",fields);
        }
        if(VideoPolicy.weiboTopic(url)&&"m.weibo.cn".equals(UrlPolicy.host(url))){
            List<String> fields=new ArrayList<>();
            for(String field:raw.split(";")){
                String value=field.trim();
                // The mobile search rewrites this entry context as it navigates.
                // mweibo_short_token and every account or unknown field still count.
                if(!value.isEmpty()&&!cookieName(value).equals("M_WEIBOCN_PARAMS"))fields.add(value);
            }
            return "weibo-mobile-search-v2;"+String.join("; ",fields);
        }
        // Cookie header order and analytics/CSRF request context are not account
        // changes. Keep authentication, device/risk and every unknown cookie.
        // Stable sorting retains relative order of duplicate-name path cookies.
        if(zhihuContent(url)){
            boolean authenticated=false;
            for(String field:raw.split(";")){String value=field.trim();if(cookieName(value).equals("z_c0")&&value.indexOf('=')>=0&&!value.substring(value.indexOf('=')+1).trim().isEmpty())authenticated=true;}
            List<String> fields=new ArrayList<>();
            for(String field:raw.split(";")){
                String value=field.trim(),name=cookieName(value);
                if(name.equals("_xsrf")||name.equals("_zap")||name.equals("_gid")||name.equals("_gat")||name.equals("_ga")||name.startsWith("_ga_")||name.startsWith("_gat_"))continue;
                if(name.matches("Hm_(?:lpvt|lvt)_[a-fA-F0-9]{32}"))continue;
                // These page-context fields rotate on every ordinary authenticated
                // navigation. Only use the narrower boundary when z_c0 is present;
                // its complete value and all device/unknown fields remain identity.
                if(authenticated&&(name.equals("BEC")||name.equals("JOID")||name.equals("osd")||name.equals("SESSIONID")))continue;
                if(!value.isEmpty())fields.add(value);
            }
            fields.sort(Comparator.comparing(ArticleCookies::cookieName));
            return "zhihu-content-v2;"+String.join("; ",fields);
        }
        // Search rewrites page/risk/experiment fields on every load. Separate the
        // account/session identity from that request context; send ALL cookies as usual.
        boolean search=false,tieba=false;
        try{java.net.URI uri=java.net.URI.create(url);tieba=UrlPolicy.https(url)&&"tieba.baidu.com".equals(uri.getHost())&&(uri.getPath().matches("/p/\\d+/?")||TiebaTopic.isTopic(url));search=tieba||UrlPolicy.https(url)&&"www.baidu.com".equals(uri.getHost())&&"/s".equals(uri.getPath());}catch(Exception ignored){}
        if(!search)return raw;
        List<String> fields=new ArrayList<>();
        for(String field:raw.split(";")){
            int at=field.indexOf('=');if(at<=0)continue;String name=field.substring(0,at).trim().toUpperCase(Locale.ROOT);
            // Search and anonymous topic -> new-PC-post navigation rotate these
            // visitor/analytics fields. HMACCOUNT even contains the substring
            // ACCOUNT, but is a statistics identifier, not an account session.
            if(Set.of("BAIDUID","BAIDUID_BFESS","BAIDU_WISE_UID","HMACCOUNT").contains(name))continue;
            // Baidu search's COOKIE_SESSION is per-navigation analytics context,
            // not the passport login. Loading another prefetch must not invalidate
            // earlier search bodies. Keep BDUSS/PTOKEN/STOKEN and unknown sessions.
            if(!tieba&&name.equals("COOKIE_SESSION"))continue;
            if(name.matches("BDUSS.*|[PS]TOKEN.*|PASSID.*|.*(?:SESSION|AUTH|TOKEN|LOGIN|USER|ACCOUNT).*|.*UID|SID|SSON"))fields.add(field.trim());
        }
        Collections.sort(fields);return (tieba?"tieba-account-v2;":"baidu-account-v2;")+String.join("; ",fields);
    }
    private static String cookieName(String field){int at=field.indexOf('=');return at>0?field.substring(0,at).trim():field;}
    private static boolean zhihuContent(String url){
        try{java.net.URI uri=java.net.URI.create(url);return UrlPolicy.https(url)&&"www.zhihu.com".equals(uri.getHost())&&uri.getPort()==-1&&uri.getPath().matches("/question/[1-9][0-9]*(?:/answer/[1-9][0-9]*)?/?");}catch(Exception ignored){return false;}
    }
}
