package app.quietreader.discovery;

import app.quietreader.Models.Source;
import java.util.*;

/** Eligibility is a source contract, not a platform preference or popularity bonus. */
public final class HotSourceCatalog {
    private HotSourceCatalog(){}
    public static final List<Source> HOT=Collections.unmodifiableList(Arrays.asList(Source.ZHIHU,Source.WEIBO,Source.HUPU,Source.CLS,Source.AASTOCKS,Source.HK01_FINANCE,Source.V2EX,Source.ITHOME,Source.SOLIDOT,Source.INFOQ,Source.QBITAI,Source.LEIPHONE_AI,Source.THEPAPER,Source.BBC,Source.NYT,Source.BAIDU,Source.TIEBA));
    public static boolean contentEligible(HotCandidate candidate){return !candidate.video;}
    public static boolean defaultEnabled(Source source){return eligible(source);}
    public static boolean eligible(Source source){return HOT.contains(source);}
    public static boolean hasChineseTitle(String title){return title!=null&&title.codePoints().anyMatch(cp->Character.UnicodeScript.of(cp)==Character.UnicodeScript.HAN);}
}
