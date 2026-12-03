package app.quietreader.discovery;

import app.quietreader.Models.Source;
import java.util.*;
import java.util.regex.Pattern;

/** Source categories and conservative title evidence for explicit feedback. */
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
    public boolean specific(){return this!=ALL&&this!=OTHER;}
    public String target(Source source){return source.name()+"/"+name();}
    public ContentCategory parent(){
        switch(this){
            case AI:case PROGRAMMING:case DEVICES:return TECH;
            case STOCKS:case REAL_ESTATE:case BUSINESS:case MONETARY_POLICY:case CHINA_ECONOMY:return FINANCE;
            case RELATIONSHIPS:case EDUCATION:case PUBLIC_SAFETY:case LABOR:case PUBLIC_POLICY:case DIPLOMACY:case DEFENSE:return SOCIETY;
            case HEALTH:case TRAVEL:case FAMILY:case FOOD:case SPORTS:return LIFE;
            case SPACE:case ENVIRONMENT:case BIOLOGY:return SCIENCE;
            case FILM:case BOOKS:case GAMES:return CULTURE;
            default:return this;
        }
    }
    public boolean fine(){return specific()&&parent()!=this;}
    boolean includes(ContentCategory category){return this==category||this==category.parent();}
    public static List<ContentCategory> topics(){return List.of(TECH,FINANCE,SOCIETY,LIFE,SCIENCE,CULTURE);}
    public List<ContentCategory> subtopics(){
        List<ContentCategory> result=new ArrayList<>();
        for(ContentCategory category:values())if(category.fine()&&category.parent()==this)result.add(category);
        return result;
    }
    static boolean validBlock(String scope,String target){
        if("article".equals(scope))return target.matches("[a-f0-9]{64}");
        String[] parts=target.split("@",-1);
        if(parts.length>2||parts.length==2&&!parts[1].matches("[a-f0-9]{64}"))return false;
        target=parts[0];
        if("category".equals(scope))return parse(target).specific();
        if(!"source_category".equals(scope))return false;
        int slash=target.indexOf('/');
        if(slash<1)return false;
        String platform=target.substring(0,slash);
        return HotSourceCatalog.HOT.stream().anyMatch(source->source.name().equals(platform))
            &&parse(target.substring(slash+1)).specific();
    }
    public static ContentCategory feedbackCategory(HotCandidate candidate){
        ContentCategory label=sourceEvidence(candidate.source,candidate.sourceTag);
        if(label.fine()&&label!=CHINA_ECONOMY)return label;
        // A general column is context, not a classification of every article
        // in that column. Strong title evidence can override it.
        List<ContentCategory> title=matching(candidate.title,OTHER);
        if(!title.isEmpty())return resolve(title,label);
        // Summaries may mention several unrelated things. Only use a unique
        // supported leaf and do not infer from arbitrary single words.
        ContentCategory context=label.specific()?label.parent():OTHER;
        List<ContentCategory> summary=matching(candidate.snippet,context);
        if(summary.size()==1)return summary.get(0);
        return label;
    }

    private static ContentCategory resolve(List<ContentCategory> found,ContentCategory context){
        if(found.size()==1)return found.get(0);
        if(context.specific()){
            List<ContentCategory> sameTopic=new ArrayList<>();
            for(ContentCategory category:found)if(category.parent()==context.parent())sameTopic.add(category);
            if(sameTopic.size()==1)return sameTopic.get(0);
        }
        ContentCategory broad=found.get(0).parent();
        for(ContentCategory category:found)if(category.parent()!=broad)return OTHER;
        return broad;
    }

    private static ContentCategory sourceEvidence(Source source,String tag){
        if(source==Source.CLS)return FINANCE;
        if(source==Source.ITHOME||source==Source.INFOQ||source==Source.LEIPHONE_AI||source==Source.QBITAI)return TECH;
        if(source==Source.THEPAPER){
            if("对齐Lab".equals(tag))return AI;
            if("教育家".equals(tag))return EDUCATION;
            if("澎湃防务".equals(tag))return DEFENSE;
            if("大国外交".equals(tag))return DIPLOMACY;
        }
        if(source==Source.V2EX){
            if(List.of("node:programmer","node:python","node:java","node:javascript","node:devops","node:database","node:cloud").contains(tag))return PROGRAMMING;
            if(List.of("node:android","node:ios","node:apple","node:hardware","node:nas").contains(tag))return DEVICES;
            if("node:travel".equals(tag))return TRAVEL;
            if("node:movies".equals(tag))return FILM;
            if("node:books".equals(tag))return BOOKS;
        }
        ContentCategory mapped=of(source,tag);
        // These finance adapter tags were inferred from title text, not
        // publisher-assigned categories. Use the common classifier first.
        if((source==Source.AASTOCKS||source==Source.HK01_FINANCE)&&mapped==CHINA_ECONOMY)return FINANCE;
        return mapped;
    }

    private static List<ContentCategory> matching(String text,ContentCategory topic){
        List<ContentCategory> result=new ArrayList<>();
        for(Map.Entry<ContentCategory,Pattern> rule:RULES.entrySet()){
            ContentCategory category=rule.getKey();
            if((topic==OTHER||category.parent()==topic)&&rule.getValue().matcher(text).find())result.add(category);
        }
        return result;
    }

    private static Map<ContentCategory,Pattern> rules(){
        Map<ContentCategory,String> expressions=new EnumMap<>(ContentCategory.class);
        expressions.put(AI,"人工[智知]能|大[语語]言模型|(?:AI|生成式)大模型|(?i:ChatGPT|DeepSeek|Gemini)[- ]?[A-Za-z0-9]*|AI(?:芯片|助手|智能体|智能體|生成|搜索|算力|模型|代理)|模型(?:推理|训[练練])");
        expressions.put(STOCKS,"上[证證]指数|沪深300|滬深300|A股|股票(?:回[购購]|交易|上市|基金)|[港美沪滬]股|股市|(?:证券|證券)交易|(?:深|沪|滬|港)交所|(?i:IPO|ETF)\\b");
        expressions.put(RELATIONSHIPS,"相[亲親]|[征徵]婚|婚[恋戀]交友|婚介|婚[恋戀]平台|脱[单單]交友");
        expressions.put(REAL_ESTATE,"房地[产產]|房[贷貸]|房[价價]|[楼樓]市|[买買]房|存量住房|住宅成交|商品房");
        expressions.put(MONETARY_POLICY,"央行|[联聯][储儲]局|美[联聯][储儲]|(?:降|加)息|降准|[汇匯]率|[货貨][币幣]政策|人民币(?:兑|兌)|人民幣(?:兑|兌)|[国國][债債]收益率");
        expressions.put(PROGRAMMING,"[编編]程[语語]言|[软軟]件[开開][发發]|[资資]料[库庫]|数据[库庫]|(?i:Python|JavaScript|Kubernetes|PostgreSQL)\\b|[开開]源(?:[软軟]件|[项項]目|框架)|[开開][发發]者工具");
        expressions.put(DEVICES,"(?:[发發]布|[测測][评評]|[换換][购購])新?(?:手机|手機|平板|[电電][脑腦])|[屏螢]幕[评評][测測]|相机[评評][测測]|新款[数數][码碼]|(?i:iPhone|iPad|Pixel) ?[0-9]+");
        expressions.put(BUSINESS,"企[业業](?:[并併][购購]|裁[员員]|[财財][报報]|收[购購])|季度[财財][报報]|[营營]收同比|供[应應][链鏈]|制造[业業]投[资資]|新能源汽[车車](?:出口|[销銷]量)");
        expressions.put(CHINA_ECONOMY,"[国國][内內]生[产產][总總]值|[国國]家[统統][计計]局|[货貨]物[进進]出口|消[费費]者物[价價]指数");
        expressions.put(EDUCATION,"高考|中考|招生[计計][划劃]|[录錄]取分[数數][线線]|[义義][务務]教育|升[学學]考[试試]|研究生招生");
        expressions.put(PUBLIC_SAFETY,"交通事故|刑事立案|公安通[报報]|火[灾災]事故|特大火[灾災]|失[联聯]搜救|食品安全通[报報]");
        expressions.put(LABOR,"失[业業]率|最低工[资資]|[劳勞][动動]仲裁|[劳勞][动動]合同|公[务務][员員]招[录錄]|就[业業]市[场場]");
        expressions.put(PUBLIC_POLICY,"征求意[见見]稿|市政府出台|[户戶]籍改革|医保政策|民生政策|[个個]税改革|人大常委[会會]");
        expressions.put(DIPLOMACY,"外交部[发發]言人|首[脑腦][会會][谈談]|外交[会會]晤|恢[复復]邦交|[联聯]合[国國]安理[会會]");
        expressions.put(DEFENSE,"[军軍]事演[习習]|航空母[舰艦]|防空[导導][弹彈]|[军軍]事部署|空[军軍][战戰]机|[军軍]事[冲衝]突");
        expressions.put(HEALTH,"[医醫][疗療]指南|[临臨]床[诊診][断斷]|疫苗接[种種]|慢性病管理|健康体[检檢]|季[节節]性流感");
        expressions.put(TRAVEL,"出境游|[签簽][证證]政策|旅[游遊]攻略|旅游[线線]路|[铁鐵]路客[运運]|航班取消|航班延[误誤]");
        expressions.put(FAMILY,"育[儿兒]假|幼[儿兒]托育|婴幼儿|嬰幼兒|家庭教育|亲子教育|親子教育");
        expressions.put(FOOD,"家常菜|小吃做法|餐饮指南|餐飲指南|美食推荐|美食推薦");
        expressions.put(SPORTS,"世界杯|[奥奧]运[会會]|(?i:NBA|CBA|F1)\\b|英超|欧冠|歐冠|球[队隊](?:[夺奪]冠|晋[级級])|网球公开赛|網球公開賽");
        expressions.put(SPACE,"[载載]人航天|天[宫宮]空[间間]站|[卫衛]星[发發]射|火箭[发發]射|登月|月球探[测測]|系外行星|天文望[远遠][镜鏡]|返回[舱艙]");
        expressions.put(ENVIRONMENT,"[气氣]候[变變]化|碳排放|全球[变變]暖|自然保[护護][区區]|[环環]境污染|[温溫]室[气氣]体");
        expressions.put(BIOLOGY,"基因[组組](?:研究|[测測]序)|[临臨]床[试試][验驗]|[药藥]物研[发發]|[细細]胞研究|蛋白[质質][结結][构構]");
        expressions.put(FILM,"[电電]影[节節]|[电電]影票房|[电電][视視][剧劇]|[剧劇]集[开開]播|演唱[会會]|[剧劇]院演出");
        expressions.put(BOOKS,"文学[奖獎]|文學[奖獎]|新[书書][发發]布|[书書]展|出版[长長]篇|[图圖][书書][馆館]");
        expressions.put(GAMES,"[游遊][戏戲][发發]售|[游遊][戏戲]版[号號]|手游[开開]服|[电電]竞[联聯][赛賽]|電競聯賽");
        Map<ContentCategory,Pattern> compiled=new EnumMap<>(ContentCategory.class);
        expressions.forEach((category,expression)->compiled.put(category,Pattern.compile(expression)));
        return compiled;
    }

    private static final Map<ContentCategory,Pattern> RULES=rules();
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
