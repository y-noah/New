package app.New.discovery;

import app.New.Models.Source;
import java.text.Normalizer;
import java.util.*;
import java.util.regex.*;

/** Whole-claim variants only. Never use partial similarity or a chain of pair matches. */
final class EventHeadlineVariants {
    private static final long DAY=86_400_000L,OFFSET=8*3_600_000L;
    private static final Pattern ACTION=Pattern.compile("发生|致歉|道歉|连任|发布|开售|上线|上市|开通|启用|实施");
    private static final Pattern GAP=Pattern.compile("(?<![a-z0-9])\\s+|\\s+(?![a-z0-9])");
    private static final Pattern STOP=Pattern.compile("[!。]$");
    private static final Pattern DISPUTED=Pattern.compile("尚未|并未|不会|未曾|从未|拒绝|未能|疑似|传闻|否认|辟谣|澄清|不实|并非|造谣|谣言|推翻|未获|系假");
    private static final Pattern LABEL=Pattern.compile("^(?:快讯|突发|刚刚|最新消息)[:丨|]");
    private static final Pattern UNSAFE=Pattern.compile("疑似|网传|据传|可能|预计|计划|尚未|将于|拟|否认|辟谣|反驳|不实|并未|尚无|是否|如何|评论|解读|后续|再度|再次|非正式|某|这家|当地|该公司|这款|[?]");
    private static final Pattern LAUNCH=Pattern.compile("^(.{2,32}?)(?:正式)?(发布|开售|上线|上市|开通|启用|实施)(.{0,80})$");
    private static final Pattern QUAKE=Pattern.compile("^([\\p{IsHan}]{3,18})发生(?:([1-9](?:\\.[0-9])?)级地震|地震,震级为([1-9](?:\\.[0-9])?)级)$");
    private static final Pattern COMPENSATION=Pattern.compile("^([a-z0-9\\p{IsHan}]{3,20})(?:致歉|道歉),?(?:并)?(?:公布|发布|宣布)(补偿|赔偿)方案$");
    private static final Pattern INCUMBENT=Pattern.compile("^([\\p{IsHan}]{2,10})总统([\\p{IsHan}·]{2,16})(?:成功|赢得)连任$");
    private static final Pattern WINNER=Pattern.compile("^([\\p{IsHan}·]{2,16})(?:成功|赢得)连任,当选([\\p{IsHan}]{2,10})新一任总统$");

    private EventHeadlineVariants(){}
    private static long day(long time){return Math.floorDiv(time+OFFSET,DAY);}
    private static String compact(String text){
        return GAP.matcher(Normalizer.normalize(text,Normalizer.Form.NFKC).toLowerCase(Locale.ROOT)).replaceAll("");
    }
    private static String claim(HotCandidate c){
        if(c.video||c.source==Source.V2EX||c.observedAt<=0||c.observedAt>Long.MAX_VALUE-OFFSET)return null;
        if(c.publishedAt!=null&&(c.publishedAt<=0||c.publishedAt>c.observedAt+600_000||day(c.publishedAt)!=day(c.observedAt)))return null;
        if(!ACTION.matcher(c.title).find())return null;
        String title=STOP.matcher(LABEL.matcher(compact(c.title)).replaceFirst("")).replaceFirst("");
        if(UNSAFE.matcher(title).find())return null;
        Matcher winner=WINNER.matcher(title);
        if(winner.matches())return "reelected/"+winner.group(2)+"/"+winner.group(1);
        Matcher president=INCUMBENT.matcher(title);
        if(president.matches())return "reelected/"+president.group(1)+"/"+president.group(2);
        Matcher remedy=COMPENSATION.matcher(title);
        if(remedy.matches())return "remedy/"+remedy.group(1)+"/"+remedy.group(2);
        Matcher quake=QUAKE.matcher(title);
        if(quake.matches())return "quake/"+quake.group(1)+"/"+(quake.group(2)==null?quake.group(3):quake.group(2));
        if(title.length()<12||title.indexOf('/')>=0)return null;
        Matcher launch=LAUNCH.matcher(title);
        if(!launch.matches())return null;
        return "launch/"+launch.group(1)+"/"+launch.group(2)+"/"+launch.group(3);
    }

    /** Extend existing groups atomically. If a member fails any guard, keep its entire group. */
    static void combine(Map<String,List<FeedStore.Row>> buckets){
        Map<String,List<String>> keys=new HashMap<>();
        for(Map.Entry<String,List<FeedStore.Row>> bucket:buckets.entrySet()){
            HotCandidate first=bucket.getValue().get(0).candidate;
            String claim=claim(first);
            if(claim!=null)keys.computeIfAbsent(claim+"\n"+day(first.observedAt),k->new ArrayList<>()).add(bucket.getKey());
        }
        for(Map.Entry<String,List<String>> family:keys.entrySet()){
            List<String> ids=family.getValue();
            if(ids.size()<2)continue;
            List<FeedStore.Row> members=new ArrayList<>();
            for(String id:ids)members.addAll(buckets.get(id));
            if(!verified(family.getKey(),members))continue;
            buckets.put(ids.get(0),members);
            for(int i=1;i<ids.size();i++)buckets.remove(ids.get(i));
        }
    }

    private static boolean verified(String key,List<FeedStore.Row> members){
        Set<Source> sources=EnumSet.noneOf(Source.class);
        boolean published=false;
        String excerpt="";
        for(FeedStore.Row member:members){
            HotCandidate c=member.candidate;
            if(!sources.add(c.source)||!key.equals(claim(c)+"\n"+day(c.observedAt)))return false;
            published|=c.publishedAt!=null;
            String text=compact(c.snippet);
            if(text.isEmpty()||text.equals(compact(c.title)))continue;
            // No unannotated headline can bridge two differing substantive excerpts.
            if((!excerpt.isEmpty()&&!excerpt.equals(text))||DISPUTED.matcher(text).find())return false;
            excerpt=text;
        }
        if(!published)return false;
        if(excerpt.isEmpty())return true;
        if(!key.startsWith("remedy/"))return false;
        String[] fields=key.substring(0,key.indexOf('\n')).split("/");
        return excerpt.contains(fields[1])&&excerpt.contains(fields[2])&&(excerpt.contains("致歉")||excerpt.contains("道歉"));
    }
}
