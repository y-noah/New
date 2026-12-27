package app.New;

/** Acquisition outcome retained across asynchronous delivery; no account information. */
final class ArticleFailure {
    private static final long EARLY_FOREGROUND_FAILURE_MS=5_000;
    enum Kind { TRANSIENT, OFFLINE, SESSION_CHANGED, AUTH, RATE_LIMIT, PERMANENT, UNKNOWN }
    final Kind kind;
    final String message;
    final int httpStatus;
    final long retryAt;
    final java.util.List<Models.Item> topicPosts;
    final String topicIntro;
    ArticleFailure withTopicPosts(java.util.List<Models.Item> posts,String intro){
        return new ArticleFailure(kind,message,httpStatus,retryAt,java.util.List.copyOf(posts),intro);
    }
    ArticleFailure(Kind kind,String message){this(kind,message,0,0);}
    private ArticleFailure(Kind kind,String message,int httpStatus,long retryAt){this(kind,message,httpStatus,retryAt,java.util.List.of(),"");}
    private ArticleFailure(Kind kind,String message,int httpStatus,long retryAt,java.util.List<Models.Item> posts,String intro){
        topicIntro=intro;topicPosts=posts;this.kind=kind;this.message=message;this.httpStatus=httpStatus;this.retryAt=retryAt;}
    static ArticleFailure unknown(String message){return new ArticleFailure(Kind.UNKNOWN,message);}
    static ArticleFailure session(){return new ArticleFailure(Kind.SESSION_CHANGED,"登录或缓存状态已变化，请重新读取");}
    static ArticleFailure http(String message,int status,long retryAt){
        Kind kind=status==401||status==403?Kind.AUTH:status==429?Kind.RATE_LIMIT:status==408||status==425||status>=500&&status<=599?Kind.TRANSIENT:status>=400?Kind.PERMANENT:Kind.UNKNOWN;
        return new ArticleFailure(kind,message,status,retryAt);
    }
    static ArticleFailure from(Exception error){
        String message=Repository.explain(error);
        if(error instanceof Repository.HttpFailure){Repository.HttpFailure http=(Repository.HttpFailure)error;return http(message,http.status,http.retryAt);}
        if(error instanceof java.net.SocketTimeoutException)return new ArticleFailure(Kind.TRANSIENT,"连接超时，请检查网络后重试。");
        if(error instanceof java.net.UnknownHostException||error instanceof java.net.SocketException)return new ArticleFailure(Kind.TRANSIENT,"连接中断，请检查网络后重试。");
        if(error instanceof javax.net.ssl.SSLException||error instanceof SecurityException)return new ArticleFailure(Kind.PERMANENT,message);
        return unknown(message);
    }
    boolean retryable(){return kind==Kind.TRANSIENT;}
    boolean retryForeground(long foregroundWaitMillis,long now,boolean retried){
        return !retried&&retryAt<=now&&(kind==Kind.SESSION_CHANGED||retryable()&&foregroundWaitMillis>=0&&foregroundWaitMillis<EARLY_FOREGROUND_FAILURE_MS);
    }
    private boolean nytTransportFailure(Models.Source source){return source==Models.Source.NYT&&kind==Kind.TRANSIENT&&httpStatus==0;}
    boolean mayFallbackFromNative(Models.Source source){return topicPosts.isEmpty()&&!nytTransportFailure(source)&&mayFallback();}
    ArticleFailure forNativeArticle(Models.Source source){
        return nytTransportFailure(source)?new ArticleFailure(kind,"纽约时报中文网连接失败。请确认当前网络可访问来源后重试。"):this;
    }
    boolean mayFallback(){return kind!=Kind.RATE_LIMIT&&kind!=Kind.PERMANENT&&retryAt<=System.currentTimeMillis();}
}
