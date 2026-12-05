package app.quietreader;

import android.content.Context;
import android.content.SharedPreferences;

/** One-time cleanup of persisted reader records from discontinued sources. */
final class RetiredReaderData {
    private static final String CLEANED="retired-reader-data-v2";

    private RetiredReaderData(){}

    static void clean(Context context){
        SharedPreferences migration=context.getSharedPreferences("source-session",0);
        if(migration.getBoolean(CLEANED,false))return;
        SharedPreferences history=context.getSharedPreferences("reading-history",0);
        SharedPreferences.Editor edit=history.edit();
        for(String url:history.getAll().keySet())if(retiredUrl(url))edit.remove(url);
        SharedPreferences reader=context.getSharedPreferences("MainActivity",0);
        boolean savedRemoved=!reader.contains("saved")||reader.edit().remove("saved").commit();
        if(savedRemoved&&edit.commit()&&new ArticleDiskCache(context).clearRetiredSources())
            migration.edit().putBoolean(CLEANED,true).apply();
    }

    static boolean retiredUrl(String url){
        String host=UrlPolicy.host(url);
        return UrlPolicy.domain(host,"douyin.com")||UrlPolicy.domain(host,"xiaohongshu.com")
                ||UrlPolicy.domain(host,"bilibili.com");
    }
}
