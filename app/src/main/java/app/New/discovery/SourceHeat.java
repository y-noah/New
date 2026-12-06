package app.New.discovery;

import java.util.DoubleSummaryStatistics;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Comparable position within an actual source hot list, never a sum of raw counts. */
public final class SourceHeat {
    private static final Pattern COUNT=Pattern.compile("^(\\d{1,14}(?:\\.\\d{1,4})?)\\s*([万亿]?)\\s*(热度|阅读|热搜指数|讨论)?$");
    private SourceHeat(){}
    public static double strength(HotCandidate item){
        switch(item.source){
            case ZHIHU:case WEIBO:case HUPU:case CLS:case V2EX:case SOLIDOT:case ITHOME:
            case AASTOCKS:case HK01_FINANCE:
            case THEPAPER:case BBC:case NYT:case BAIDU:case TIEBA:case QBITAI:
                return Math.log(2)/Math.log(item.sourceRank+1.0);
            default:return 0; // Newest-first feeds are not popularity measurements.
        }
    }

    /** Use only numeric fields with the unit emitted by that source's adapter. */
    static double metric(HotCandidate item){
        String unit;
        switch(item.source){
            case ZHIHU:unit="热度";break;
            case WEIBO:unit="";break;
            case CLS:unit="阅读";break;
            case BAIDU:unit="热搜指数";break;
            case TIEBA:unit="讨论";break;
            default:return Double.NaN;
        }
        Matcher match=COUNT.matcher(item.rawHeat);
        if(!match.matches()||!unit.equals(match.group(3)==null?"":match.group(3)))return Double.NaN;
        String magnitude=match.group(2);
        double scale="亿".equals(magnitude)?1e8:"万".equals(magnitude)?1e4:1;
        return Math.log1p(Double.parseDouble(match.group(1))*scale);
    }

    /** A multiplicative change relative to other values on the same platform. */
    static double relativeMetric(double value,DoubleSummaryStatistics source){
        if(Double.isNaN(value)||source==null||source.getCount()<2)return 0;
        return Math.max(-1,Math.min(1,(value-source.getAverage())/Math.log(4)));
    }
}
