package app.New;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.text.TextUtils;
import android.view.Gravity;
import android.widget.*;
import app.New.Models.Item;

/** Native preview only. Reading progress starts after the actual body is painted. */
final class ReaderLoadStatus {
    private ReaderLoadStatus(){}

    static long remaining(long started,long now){
        return Math.max(0,3000-Math.max(0,now-started));
    }

    static String summary(Item item){
        String snippet=item.snippet.trim();
        return item.title!=null&&item.title.contains(snippet)?"":snippet;
    }

    static String reason(ArticleFailure error){
        if(error.httpStatus==404)return "来源未找到这篇内容，链接可能已失效。";
        if(error.httpStatus==410)return "来源已移除这篇内容。";
        if(error.httpStatus==401)return "来源需要登录，请在来源页确认账号后重新读取。";
        if(error.httpStatus==403)return "来源限制了访问，请在来源页确认权限。";
        if(error.httpStatus==429)return "来源限制了访问频率，请稍后再试。";
        if(error.httpStatus>=500&&error.httpStatus<600)return "来源服务暂时不可用，请稍后再试。";
        return error.message;
    }

    static void draw(LinearLayout content,Item item,String title,String message,int ink,int muted,int accent){
        Context context=content.getContext();
        int gap=Math.round(4*context.getResources().getDisplayMetrics().density);
        content.removeAllViews();
        boolean loading=title.startsWith("正在");
        if(loading&&item!=null){
            TextView headline=label(context,item.title,19,ink,4);
            headline.setTypeface(null,Typeface.BOLD);
            headline.setPadding(0,3*gap,0,2*gap);
            content.addView(headline);
            content.addView(label(context,item.source.label,12,muted,1));
            String snippet=summary(item);
            if(!snippet.isEmpty()){
                TextView preview=label(context,snippet,15,ink,4);
                preview.setPadding(0,4*gap,0,0);
                content.addView(preview);
            }
        }
        LinearLayout heading=new LinearLayout(context);
        heading.setGravity(Gravity.CENTER_VERTICAL);
        heading.setPadding(0,5*gap,0,3*gap);
        if(loading){
            ProgressBar spinner=new ProgressBar(context);
            spinner.setIndeterminateTintList(ColorStateList.valueOf(accent));
            spinner.setContentDescription("加载中");
            LinearLayout.LayoutParams size=new LinearLayout.LayoutParams(4*gap,4*gap);
            size.setMarginEnd(2*gap);
            heading.addView(spinner,size);
        }
        TextView h=label(context,title,loading?14:18,loading?muted:ink,2);
        if(!loading)h.setTypeface(null,Typeface.BOLD);
        heading.addView(h,new LinearLayout.LayoutParams(0,-2,1));
        content.addView(heading);
        if(!message.isEmpty()){
            TextView detail=label(context,message,15,muted,Integer.MAX_VALUE);
            detail.setPadding(0,0,0,4*gap);
            content.addView(detail);
        }
    }

    private static TextView label(Context context,String text,int size,int color,int lines){
        TextView label=new TextView(context);
        label.setText(text);
        label.setTextSize(size);
        label.setTextColor(color);
        label.setIncludeFontPadding(false);
        label.setLineSpacing(0,1.35f);
        label.setMaxLines(lines);
        label.setEllipsize(TextUtils.TruncateAt.END);
        return label;
    }
}
