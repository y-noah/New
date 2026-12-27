package app.New;

/** Reject old completion callbacks/snapshots while a replacement source is navigating. */
final class ReadNavigation {
    private String pending="";
    private long revision;
    void begin(String url){pending=url;revision++;}
    long revision(){return revision;}
    boolean pending(){return !pending.isEmpty();}
    boolean ready(String callback,String current){
        if(callback==null||callback.isEmpty()||!callback.equals(current))return false;
        if(pending()&&!pending.equals(callback))return false;
        pending="";return true;
    }
    // A ready DOM can still be an empty topic shell while scripts fetch its posts.
    // Real bodies and confirmed permission denials do not need the extra wait.
    static boolean settled(Models.Document doc,int samples,boolean stable){
        if(!stable||samples<2)return false;
        return samples>=5||!doc.loginRequired&&!ArticleText.incomplete(doc)&&(!doc.sourceUnavailable||HupuDiscussion.accessDenied(doc));
    }
    static int recheckDelay(Models.Document doc,int samples){
        // Reconfirm real content promptly. Preserve the longer hydration window for gates.
        if(doc!=null&&doc.hasContent()&&!doc.loginRequired&&!doc.sourceUnavailable)return 180;
        return doc==null&&samples<=2?400:1200;
    }
    static boolean topicExhausted(int samples){return samples>=5;}
    boolean current(long observed){return !pending()&&revision==observed;}
}
