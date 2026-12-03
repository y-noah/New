package app.quietreader.discovery;

import app.quietreader.Models.Source;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/** Selectable labels with stable identity. Service issues extend the news vocabulary. */
public enum EditorialTopic {
    SMS_VERIFICATION_FAILURE("收不到短信验证码"),
    ACCOUNT_VERIFICATION("账号身份验证"),
    FACE_VERIFICATION("人脸核验"),
    REGIONAL_SUBSCRIPTIONS("跨区订阅"),
    AI_SUBSCRIPTIONS("AI 服务订阅"),
    DIGITAL_SUBSCRIPTIONS("数字服务订阅"),
    IDENTIFICATION_TECHNOLOGY("识别技术"), // IPTC Media Topics 20000762
    ARTIFICIAL_INTELLIGENCE("人工智能"),  // IPTC Media Topics 20001298
    INFORMATION_SECURITY("网络安全"),
    BATTERY_STORAGE("电池和储能"),
    TICKET_BOOKING("演出门票"),
    JOB_RECRUITMENT("招聘求职"),
    BASKETBALL(/* IPTC 20000851 */ "篮球", "[篮籃]球|[男女][篮籃]|[篮籃][协協]|(?i:\\b(?:NBA|WNBA|CBA|WCBA|FIBA)\\b)"
            +"|[杨楊]毅[^。！？!?\\n]{0,24}(?:打不[过過]|[输輸]给|[输輸]給|不[敌敵]|[赛賽]后|[賽赛]後|[评評]球)"),
    FOOTBALL(/* IPTC 20001065 */ "足球", "足球|[男女]足|英超|中超|西甲|意甲|德甲|法甲|欧冠|歐冠|足[协協]|(?i:\\bFIFA\\b)"),
    TABLE_TENNIS(/* IPTC 20001083 */ "乒乓球", "乒乓(?:球|联[赛賽]|球[协協][会會])|[国國][乒乓]|(?i:\\bWTT\\b)"),
    TENNIS(/* IPTC 20001085 */ "网球", "[网網]球|温[网網]|溫[网網]|[澳法美][网網](?:公开赛|公開賽|[夺奪]冠|首[轮輪]|[决決][赛賽])"),
    BADMINTON(/* IPTC 20000847 */ "羽毛球", "羽毛球|[国國]羽|[汤湯]姆斯杯|[苏蘇]迪曼杯|尤伯杯"),
    EARTHQUAKES(/* IPTC 20000153 */ "地震", "[发發]生[0-9.]+[级級]地震|地震|震[级級]|[余餘]震"),
    TROPICAL_CYCLONES(/* IPTC 20001280 */ "台风与飓风", "[台颱][风風](?:[预預]警|[来來][袭襲]|生成|逼近|[来來]了|[路径徑]|登[陆陸]|消息|影[响響])"
            +"|[强強][台颱][风風]|[颶飓][风風]|[热熱][带帶][气氣][旋漩]|(?:第\\s*\\d+\\s*[号號]|[双雙])[台颱][风風]"),
    FLOODING(/* IPTC 20000154 */ "洪水与内涝", "洪[涝澇]|[内內][涝澇]|防汛|抗洪|洪峰|洪水"),
    WILDFIRES(/* IPTC 20001202 */ "山火", "森林火灾|森林火災|山林火灾|山林火災|山火"),
    ROAD_ACCIDENTS(/* IPTC 20000147 */ "道路交通事故", "交通事故|[车車][祸禍]|[连連][环環]追尾|高速公路[^。！？\\n]{0,12}追尾"),
    CLIMATE_CHANGE(/* IPTC 20000418 */ "气候变化", "[气氣]候[变變]化|全球[变變][暖煖]|[温溫]室[气氣][体體]|碳[减減]排"),
    COLLEGE_EDUCATION(/* IPTC 20000405 */ "高等教育", "高等教育|[硕碩]士招生|博士招生|研究生招生|研究生[报報]考|本科招生|本科[录錄]取"),
    VACCINES(/* IPTC 20000477 */ "疫苗", "疫苗"),
    INFECTIOUS_DISEASE(/* IPTC 20000448 */ "传染病", "[传傳]染病|流感|猴痘|麻疹|登革[热熱]|[诺諾]如病毒|呼吸道合胞病毒"),
    CYBERCRIME(/* IPTC 20000086 */ "网络犯罪", "网络犯罪|網絡犯罪|[电電]信[诈詐][骗騙]|[电電][诈詐]|[网網][络絡][诈詐][骗騙]|[网網][路絡]釣魚"),
    SEMICONDUCTORS(/* IPTC 20000230 */ "半导体与芯片", "半[导導][体體]|[晶芯]片[组組]|晶[圆圓][厂廠]?|光刻机|光刻機|芯片(?:[制製]造|[设設][计計]|[产產]能)|(?i:AI)\\s*芯片|[纳納]米制程"),
    SOLAR_POWER(/* IPTC 20001209 */ "太阳能发电", "光伏|太[阳陽]能[发發][电電]|太阳能电站|太陽能電站"),
    SPACE_EXPLORATION(/* IPTC 20000739 */ "太空探索", "[载載]人(?:航天|登月)|[飞飛]船[对對]接|月球探[测測]|火星探[测測]|天[宫宮]空[间間]站"),
    AIR_TRAVEL(/* IPTC 20000338 */ "航空运输", "航班(?:取消|延[误誤]|[复復]航)|客机[运運]力|客機運力|航空客[运運]|民航客[运運]"),
    FILM(/* IPTC 20000005 */ "电影", "[电電]影(?:票房|[节節]|上映|首映|[终終]映)|院[线線](?:[电電]影|上映)|[贺賀][岁歲][档檔]"),
    FOREIGN_EXCHANGE(/* IPTC 20000391 */ "外汇市场", "[汇匯]率|外[汇匯](?:市[场場]|[储儲][备備]|交易)|人民[币幣][兑兌]|美元指[数數]"),
    MONETARY_POLICY(/* IPTC 20000379 */ "货币政策", "[货貨][币幣]政策|降准|[缩縮]表|[联聯][储儲]局|美[联聯][储儲]|(?:央行|[联聯][储儲]|基准利率)[^。！？\\n]{0,20}(?:[加降]息|利率)"),
    INFLATION(/* IPTC 20000370 */ "通货膨胀", "通[货貨]膨[胀脹]|通[胀脹]|消[费費]者物[价價]指数|(?:核心|非核心)?CPI[^。！？\\n]{0,10}(?:同比|[环環]比|上[涨漲]|下降)"),
    TRADE_POLICY(/* IPTC 20000377 */ "贸易政策", "[贸貿]易政策|[贸貿]易[协協][定議]|[关關][税稅](?:政策|[战戰]|[减減]免)|反[倾傾][销銷][税稅]|[进進]出口管制"),
    STOCK_MARKET("股票与证券", "上[证證]指数|沪深300|滬深300|A股|股票(?:回[购購]|交易|上市|基金)|[港美沪滬]股|股市|[证證][券劵]交易|(?i:\\b(?:IPO|ETF)\\b)"),
    HOUSING("房地产", "房地[产產]|房[贷貸]|房[价價]|[楼樓]市|存量住房|住宅成交|商品房"),
    DATING("婚恋相亲", "相[亲親](?!相[爱愛])|[征徵]婚|婚[恋戀]交友|婚介|婚[恋戀]平台|脱[单單]交友");

    public final String label;
    private final Pattern aliases;
    EditorialTopic(String label){this(label,null);}
    EditorialTopic(String label,String aliases){
        this.label=label;
        this.aliases=aliases==null?null:Pattern.compile(aliases);
    }
    private static final EditorialTopic[] CATALOGUE=values();

    private static final Pattern AI=Pattern.compile("(?i:\\b(?:gemini|chatgpt|claude|codex|deepseek|midjourney)\\b)|大[语語]言模型|生成式[\\s]*AI|人工智能助手|AI[\\s]*(?:助手|会员|會員|工具)");
    private static final Pattern AI_NODE=Pattern.compile("node:(?:gemini|openai|claude|codex|ai|llm)");
    private static final Pattern SUBSCRIPTION=Pattern.compile("[订訂][阅閱]|[会會][员員](?:[续續][费費]|套餐|价格)|年[费費]|月[费費]|年[付繳]|月[付繳]|[买買][了的]?\\s*(?:一年|[0-9]{1,4}\\s*(?:[档檔]|[块塊]|元))");
    private static final Pattern REGION=Pattern.compile("[土美日港加印尼][区區]|土耳其[区區]|跨[区區]|[转轉][区區]|海外[区區]|海外[账賬]号");
    private static final Pattern SMS=Pattern.compile("短信|簡訊|手机[号號]|手機[号號]|[认認][证證][码碼]|[验驗][证證][码碼]");
    private static final Pattern DELIVERY_FAILURE=Pattern.compile("(?:收|接收|发|發)不到|无法(?:直接)?(?:[发發]送|收到|接收)|無法(?:直接)?(?:[发發]送|收到|接收)|"
            +"(?:[没沒]|未)收到|[发發]送(?:不出|失[败敗])|(?:不能|未能)(?:[发發]送|收到)");
    private static final Pattern ACCOUNT=Pattern.compile("[账賬][号號](?:身份)?[验驗][证證]|[账賬][户戶](?:[实實]名|[认認][证證]|[验驗][证證])|身份(?:[验驗][证證]|核[验驗]|[认認][证證])|"
            +"手机[号號](?:[认認][证證]|[验驗][证證])|手機[号號](?:[认認][证證]|[验驗][证證])|[实實]名[认認][证證]|(?i:\\bKYC\\b)|(?:短信|簡訊)[验驗][证證][码碼]");
    private static final Pattern FACE=Pattern.compile("人[脸臉]|刷[脸臉]|面部[识識][别別]");
    private static final Pattern ID_TECH=Pattern.compile("生物[识識][别別]|指[纹紋][识識][别別]|虹膜[识識][别別]|射[频頻][识識][别別]");
    private static final Pattern SECURITY=Pattern.compile("勒索[软軟]件|[鱼魚]叉式[钓釣][鱼魚]|[钓釣][鱼魚][邮郵]件|数据泄露|[資资]料外[洩泄]|网络安全|網絡安全");
    private static final Pattern BATTERY=Pattern.compile("固[态態][电電]池|[锂鋰]离子[电電]池|[锂鋰]離子[电電]池|[储儲]能(?:[电電]池|系[统統]|[电電]站)|[动動]力[电電]池");
    private static final Pattern TICKETS=Pattern.compile("演唱[会會](?:[门門]票|票[务務]|[开開]票)|[购購]票[抢搶]票|[剧劇][场場][门門]票");
    private static final Pattern HIRING=Pattern.compile("招聘|求[职職]面[试試]|校[园園]招聘|投[递遞][简簡][历歷]|社招[岗崗]位");
    private static final Pattern SENTENCE=Pattern.compile("[。！？!?；;\\n]+");

    private static boolean appears(Pattern pattern,String text){return pattern.matcher(text).find();}

    public static List<EditorialTopic> classify(HotCandidate candidate,String originalBody){
        Set<EditorialTopic> result=new LinkedHashSet<>();
        String summary=candidate.title+"\n"+candidate.snippet;
        result.addAll(serviceTopics(candidate,summary));
        addCatalogueMatches(result,candidate.title);
        addCatalogueMatches(result,candidate.snippet);
        if(!originalBody.isBlank()){
            result.addAll(serviceTopics(candidate,summary+"\n"+originalBody));
            addCatalogueMatches(result,originalBody);
        }
        return List.copyOf(result);
    }

    static void matchRequested(HotCandidate candidate,String body,Set<String> requested,Set<String> hits){
        String summary=candidate.title+"\n"+candidate.snippet;
        String text=summary+"\n"+body;
        Set<EditorialTopic> service=null;
        for(String key:requested){
            EditorialTopic topic=TopicKeywords.editorialTopic(key);
            if(topic==null)continue;
            if(topic.aliases!=null){
                if(appears(topic.aliases,text))hits.add(key);
            }else{
                if(service==null){
                    service=new LinkedHashSet<>(serviceTopics(candidate,summary));
                    if(!body.isBlank())service.addAll(serviceTopics(candidate,text));
                }
                if(service.contains(topic))hits.add(key);
            }
        }
    }

    private static void addCatalogueMatches(Set<EditorialTopic> result,String text){
        if(text.isBlank())return;
        for(EditorialTopic topic:CATALOGUE)if(topic.aliases!=null&&appears(topic.aliases,text))result.add(topic);
    }

    private static List<EditorialTopic> serviceTopics(HotCandidate candidate,String text){
        boolean smsFailure=false;
        for(String clause:SENTENCE.split(text))if(appears(SMS,clause)&&appears(DELIVERY_FAILURE,clause)){
            smsFailure=true;break;
        }
        boolean account=smsFailure||appears(ACCOUNT,text);
        boolean face=appears(FACE,text);
        boolean paid=appears(SUBSCRIPTION,text);
        boolean regional=paid&&appears(REGION,text);
        boolean ai=appears(AI,text)||candidate.source==Source.V2EX&&AI_NODE.matcher(candidate.sourceTag).matches();
        List<EditorialTopic> result=new ArrayList<>();
        if(smsFailure)result.add(SMS_VERIFICATION_FAILURE);
        if(account)result.add(ACCOUNT_VERIFICATION);
        if(face&&account)result.add(FACE_VERIFICATION);
        if(regional)result.add(REGIONAL_SUBSCRIPTIONS);
        if(paid&&ai)result.add(AI_SUBSCRIPTIONS);
        else if(paid&&!regional)result.add(DIGITAL_SUBSCRIPTIONS);
        if(appears(ID_TECH,text)||face&&!account)result.add(IDENTIFICATION_TECHNOLOGY);
        if(ai&&!paid)result.add(ARTIFICIAL_INTELLIGENCE);
        if(appears(SECURITY,text))result.add(INFORMATION_SECURITY);
        if(appears(BATTERY,text))result.add(BATTERY_STORAGE);
        if(appears(TICKETS,text))result.add(TICKET_BOOKING);
        if(appears(HIRING,text))result.add(JOB_RECRUITMENT);
        return result;
    }

    static EditorialTopic parse(String token){try{return valueOf(token);}catch(IllegalArgumentException error){return null;}}
}
