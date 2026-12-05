package app.quietreader.discovery;

import app.quietreader.Models.Source;
import java.util.*;

/** Source-owned categories used by feed filters and finance metadata. */
public enum ContentCategory {
    ALL("全部"),TECH("科技"),SOCIETY("社会"),LIFE("生活"),SCIENCE("科学"),CULTURE("文化"),RELATIONSHIPS("婚恋相亲"),
    AI("人工智能"),PROGRAMMING("软件开发"),DEVICES("数码设备"),STOCKS("股票与证券"),
    REAL_ESTATE("房地产"),BUSINESS("企业与产业"),MONETARY_POLICY("货币政策与汇率"),CHINA_ECONOMY("大陆综合财经"),
    FINANCE("财经"),EDUCATION("教育与升学"),PUBLIC_SAFETY("公共安全"),LABOR("就业与劳动"),
    PUBLIC_POLICY("公共政策"),DIPLOMACY("国际关系"),DEFENSE("军事与国防"),
    HEALTH("健康与医疗"),TRAVEL("出行与旅游"),FAMILY("家庭与育儿"),FOOD("美食与餐饮"),SPORTS("体育赛事"),
    SPACE("航天与天文"),ENVIRONMENT("气候与环境"),BIOLOGY("生物与医学研究"),
    FILM("影视与演出"),BOOKS("文学与阅读"),GAMES("游戏"),OTHER("其他");
    public final String label;
    ContentCategory(String label){this.label=label;}
    public static ContentCategory parse(String value){try{return valueOf(value);}catch(Exception ignored){return ALL;}}
    public static ContentCategory of(HotCandidate candidate){return of(candidate.source,candidate.sourceTag);}
    public static ContentCategory of(Source source,String tag){
        if(source==Source.AASTOCKS||source==Source.HK01_FINANCE)return parse(tag);
        if(source==Source.THEPAPER){
            // These are exact source-owned columns verified against the public
            // hotNews nodeInfo, not title keywords or a platform-wide category.
            if("对齐Lab".equals(tag))return TECH;
            if("有戏".equals(tag))return CULTURE;
            if(Arrays.asList("教育家","澎湃防务","浦江头条","一号专案","大国外交","中国政库","自贸区连线","全球速报").contains(tag))return SOCIETY;
            // Commentary and other broad/unknown columns do not establish topic.
            return OTHER;
        }
        if(source!=Source.V2EX||tag==null||!tag.startsWith("node:"))return OTHER;
        String node=tag.substring(5);
        if(Arrays.asList("programmer","python","java","javascript","android","ios","apple","linux","devops","hardware","nas","database","cloud").contains(node))return TECH;
        if(Arrays.asList("travel","health","pet","parenting","coffee","cooking","fitness").contains(node))return LIFE;
        if(Arrays.asList("science","astronomy","physics","biology").contains(node))return SCIENCE;
        if(Arrays.asList("books","movies","music","photography").contains(node))return CULTURE;
        return OTHER;
    }
}
